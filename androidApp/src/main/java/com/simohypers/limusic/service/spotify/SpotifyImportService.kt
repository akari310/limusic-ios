package com.simohypers.limusic.service.spotify

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.simohypers.limusic.MainActivity
import com.simohypers.limusic.R
import com.simohypers.limusic.data.spotify.Phase
import com.simohypers.limusic.data.spotify.Snapshot
import com.simohypers.limusic.data.spotify.SpotifyImport
import com.simohypers.limusic.logger.Logger
import com.simohypers.limusic.utils.ComposeResUtils
import com.simohypers.limusic.utils.ComposeResUtils.StringType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import java.util.concurrent.TimeUnit

private const val TAG = "SpotifyImportService"
private const val CHANNEL_ID = "spotify_import"
private const val NOTIFICATION_ID = 7101
private const val ACTION_STOP = "com.simohypers.limusic.spotify_import.STOP"

/**
 * Keeps a Spotify import going while the app is in the background, with its progress in a
 * notification and a Stop button. Runs only while the user's own import matches or creates; the
 * background update check has no notification.
 */
class SpotifyImportService :
    Service(),
    KoinComponent {
    private val import: SpotifyImport by inject()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var following = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        if (intent?.action == ACTION_STOP) import.cancel()
        if (!following) {
            following = true
            // Within the five seconds Android allows, so with what is known right now.
            val first = runBlocking { build(import.state.value) }
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                first,
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0,
            )
            scope.launch {
                import.state.collect { s ->
                    if (s == null || !s.running || s.auto) {
                        ServiceCompat.stopForeground(this@SpotifyImportService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                        stopSelf()
                    } else {
                        runCatching { NotificationManagerCompat.from(this@SpotifyImportService).notify(NOTIFICATION_ID, build(s)) }
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private suspend fun build(s: Snapshot?): Notification {
        val open =
            PendingIntent.getActivity(
                this,
                0,
                Intent(this, MainActivity::class.java).setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE,
            )
        val stop =
            PendingIntent.getService(
                this,
                1,
                Intent(this, SpotifyImportService::class.java).setAction(ACTION_STOP),
                PendingIntent.FLAG_IMMUTABLE,
            )
        val matching = s?.phase == Phase.MATCHING
        return NotificationCompat
            .Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.mono)
            .setContentTitle(
                if (matching) {
                    ComposeResUtils.getResString(StringType.SPOTIFY_IMPORT_MATCHING, (s?.done ?: 0).toString(), (s?.total ?: 0).toString())
                } else {
                    ComposeResUtils.getResString(StringType.SPOTIFY_IMPORT_CREATING)
                },
            ).apply {
                if (matching && s != null) {
                    setProgress(s.total, s.done, false)
                } else if (s != null && s.step.second > 0) {
                    setProgress(s.step.second, s.step.first, false)
                } else {
                    setProgress(0, 0, true)
                }
            }.setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(open)
            .addAction(0, ComposeResUtils.getResString(StringType.SPOTIFY_IMPORT_STOP), stop)
            .build()
    }

    companion object {
        private suspend fun ensureChannel(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val manager = context.getSystemService(NotificationManager::class.java)
            if (manager.getNotificationChannel(CHANNEL_ID) != null) return
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, ComposeResUtils.getResString(StringType.SPOTIFY_IMPORT_CHANNEL), NotificationManager.IMPORTANCE_LOW),
            )
        }

        /**
         * Starts the service whenever the user's own import starts running. Called once from the
         * application; an import is only started from the app in front, so the start is allowed.
         */
        suspend fun follow(
            context: Context,
            import: SpotifyImport,
        ) {
            ensureChannel(context)
            var shown = false
            import.state.collect { s ->
                val wanted = s != null && s.running && !s.auto
                if (wanted && !shown) {
                    runCatching { ContextCompat.startForegroundService(context, Intent(context, SpotifyImportService::class.java)) }
                        .onFailure { Logger.w(TAG, "notification not started: ${it.message}") }
                }
                shown = wanted
            }
        }
    }
}

/** Every six hours while online: playlists set to follow their Spotify playlist are brought up to date. */
class SpotifyAutoUpdateWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params),
    KoinComponent {
    private val import: SpotifyImport by inject()

    override suspend fun doWork(): Result {
        runCatching { import.autoPass() }.onFailure { Logger.w(TAG, "background update: ${it.message}") }
        return Result.success()
    }

    companion object {
        fun schedule(context: Context) {
            val request =
                PeriodicWorkRequestBuilder<SpotifyAutoUpdateWorker>(6L, TimeUnit.HOURS)
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                    .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork("Spotify auto update", ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}
