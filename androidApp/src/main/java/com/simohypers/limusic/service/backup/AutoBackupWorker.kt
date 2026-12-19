package com.simohypers.limusic.service.backup

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.provider.MediaStore
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.simohypers.limusic.common.DB_NAME
import com.simohypers.limusic.common.DOWNLOAD_EXOPLAYER_FOLDER
import com.simohypers.limusic.common.EXOPLAYER_DB_NAME
import com.simohypers.limusic.common.SETTINGS_FILENAME
import com.simohypers.limusic.domain.manager.DataStoreManager
import com.simohypers.limusic.domain.repository.CommonRepository
import com.simohypers.limusic.logger.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import java.io.File
import java.io.FileInputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class AutoBackupWorker(
    private val context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params),
    KoinComponent {

    private val commonRepository: CommonRepository by inject()
    private val dataStoreManager: DataStoreManager by inject()

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        try {
            Logger.i(TAG, "Starting auto backup...")

            // Check if auto backup is still enabled
            val enabled = dataStoreManager.autoBackupEnabled.first()
            if (enabled != DataStoreManager.TRUE) {
                Logger.i(TAG, "Auto backup is disabled, skipping...")
                return@withContext Result.success()
            }

            // WorkManager runs a stopped attempt again; one that already saved its file counts.
            if (System.currentTimeMillis() - dataStoreManager.autoBackupLastTime.first() < MIN_GAP_MS) {
                Logger.i(TAG, "Backed up recently, skipping")
                return@withContext Result.success()
            }

            // Get backup settings
            val backupDownloaded = dataStoreManager.backupDownloaded.first() == DataStoreManager.TRUE
            val maxFiles = dataStoreManager.autoBackupMaxFiles.first()

            // Versions up to 1.1.0-rc.8 zipped here first and left it behind when a run was stopped.
            File(context.cacheDir, "temp_backup.zip").delete()

            val success = saveToDownloads(backupDownloaded)

            // Old backups go only after the new one is complete, so a failed run never leaves none.
            if (success) {
                dataStoreManager.setAutoBackupLastTime(System.currentTimeMillis())
                cleanupOldBackups(maxFiles)

                Logger.i(TAG, "Auto backup completed successfully")
                Result.success()
            } else {
                Logger.e(TAG, "Failed to save backup to Downloads")
                Result.retry()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Logger.e(TAG, "Auto backup failed: ${e.message}")
            Result.retry()
        }
    }

    private suspend fun writeBackup(output: OutputStream, backupDownloaded: Boolean) {
        output.buffered().use { bufferedOutput ->
            ZipOutputStream(bufferedOutput).use { zipOutputStream ->
                // Backup DataStore preferences
                val dataStoreFile = File(context.filesDir, "datastore/$SETTINGS_FILENAME.preferences_pb")
                if (dataStoreFile.exists()) {
                    zipOutputStream.putNextEntry(ZipEntry("$SETTINGS_FILENAME.preferences_pb"))
                    dataStoreFile.inputStream().buffered().use { inputStream ->
                        inputStream.copyTo(zipOutputStream)
                    }
                    zipOutputStream.closeEntry()
                }

                // Checkpoint and backup database
                commonRepository.databaseDaoCheckpoint()
                val dbPath = commonRepository.getDatabasePath()
                FileInputStream(dbPath).use { inputStream ->
                    zipOutputStream.putNextEntry(ZipEntry(DB_NAME))
                    inputStream.copyTo(zipOutputStream)
                    zipOutputStream.closeEntry()
                }

                // Backup downloaded data if enabled
                if (backupDownloaded) {
                    // Backup ExoPlayer database
                    val exoPlayerDb = context.getDatabasePath(EXOPLAYER_DB_NAME)
                    if (exoPlayerDb.exists()) {
                        zipOutputStream.putNextEntry(ZipEntry(EXOPLAYER_DB_NAME))
                        exoPlayerDb.inputStream().buffered().use { inputStream ->
                            inputStream.copyTo(zipOutputStream)
                        }
                        zipOutputStream.closeEntry()
                    }

                    // Backup download folder
                    val downloadFolder = File(context.filesDir, DOWNLOAD_EXOPLAYER_FOLDER)
                    if (downloadFolder.exists() && downloadFolder.isDirectory) {
                        backupFolder(downloadFolder, DOWNLOAD_EXOPLAYER_FOLDER, zipOutputStream)
                    }
                }
            }
        }
    }

    private fun backupFolder(
        folder: File,
        baseName: String,
        zipOutputStream: ZipOutputStream,
    ) {
        if (!folder.exists() || !folder.isDirectory) return

        folder.listFiles()?.forEach { file ->
            if (file.isFile) {
                val entryName = "$baseName/${file.name}"
                zipOutputStream.putNextEntry(ZipEntry(entryName))
                file.inputStream().buffered().use { inputStream ->
                    inputStream.copyTo(zipOutputStream)
                }
                zipOutputStream.closeEntry()
            } else if (file.isDirectory) {
                backupFolder(file, "$baseName/${file.name}", zipOutputStream)
            }
        }
    }

    // Zips straight into Downloads/Limusic. The file stays pending (hidden from other apps and
    // from cleanupOldBackups) until it is complete, and is removed if the run fails.
    private suspend fun saveToDownloads(backupDownloaded: Boolean): Boolean {
        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val fileName = "limusic_backup_$timestamp.zip"
        val resolver = context.contentResolver
        val isQ = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

        val contentValues = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, fileName)
            put(MediaStore.Downloads.MIME_TYPE, "application/zip")
            if (isQ) {
                put(MediaStore.Downloads.RELATIVE_PATH, "Download/Limusic")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
        }

        val uri = try {
            resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, contentValues)
        } catch (e: Exception) {
            Logger.e(TAG, "Error creating backup in Downloads: ${e.message}")
            null
        } ?: return false

        return try {
            val output = resolver.openOutputStream(uri) ?: error("no output stream")
            writeBackup(output, backupDownloaded)
            if (isQ) {
                val published = resolver.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
                check(published == 1) { "could not publish backup" }
            }
            Logger.i(TAG, "Backup saved to Downloads/Limusic/$fileName")
            true
        } catch (e: Exception) {
            // A half-written zip is not a backup; drop it, including when WorkManager stops the run.
            runCatching { resolver.delete(uri, null, null) }
            if (e is CancellationException) throw e
            Logger.e(TAG, "Error saving to Downloads: ${e.message}")
            false
        }
    }

    private fun cleanupOldBackups(maxFiles: Int) {
        try {
            val projection = arrayOf(
                MediaStore.Downloads._ID,
                MediaStore.Downloads.DISPLAY_NAME,
                MediaStore.Downloads.DATE_ADDED
            )

            val selection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                "${MediaStore.Downloads.RELATIVE_PATH} = ? AND ${MediaStore.Downloads.DISPLAY_NAME} LIKE ?"
            } else {
                "${MediaStore.Downloads.DISPLAY_NAME} LIKE ?"
            }

            val selectionArgs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                arrayOf("Download/Limusic/", "limusic_backup_%.zip")
            } else {
                arrayOf("limusic_backup_%.zip")
            }

            val sortOrder = "${MediaStore.Downloads.DATE_ADDED} DESC"

            context.contentResolver.query(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                sortOrder
            )?.use { cursor ->
                val idColumn = cursor.getColumnIndexOrThrow(MediaStore.Downloads._ID)
                val nameColumn = cursor.getColumnIndexOrThrow(MediaStore.Downloads.DISPLAY_NAME)

                val backupFiles = mutableListOf<Pair<Long, String>>()

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idColumn)
                    val name = cursor.getString(nameColumn)
                    if (name.startsWith("limusic_backup_") && name.endsWith(".zip")) {
                        backupFiles.add(id to name)
                    }
                }

                // Delete old files if exceeding maxFiles
                if (backupFiles.size > maxFiles) {
                    val filesToDelete = backupFiles.drop(maxFiles)
                    filesToDelete.forEach { (id, name) ->
                        val deleteUri = android.content.ContentUris.withAppendedId(
                            MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                            id
                        )
                        context.contentResolver.delete(deleteUri, null, null)
                        Logger.i(TAG, "Deleted old backup: $name")
                    }
                }
            }
        } catch (e: Exception) {
            Logger.e(TAG, "Error cleaning up old backups: ${e.message}")
        }
    }

    companion object {
        private const val TAG = "AutoBackupWorker"

        // ponytail: fixed 12 h, under the shortest interval (daily); per-frequency if an hourly one appears
        private const val MIN_GAP_MS = 12 * 60 * 60 * 1000L
    }
}
