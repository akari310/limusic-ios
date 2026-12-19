package com.simohypers.limusic.viewModel

import android.content.Context
import android.provider.OpenableColumns
import com.eygraber.uri.Uri
import com.eygraber.uri.toAndroidUri
import org.koin.mp.KoinPlatform.getKoin

actual suspend fun pickedFileName(uri: Uri): String? {
    val context: Context = getKoin().get()
    return runCatching {
        context.contentResolver.query(uri.toAndroidUri(), arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    }.getOrNull()
}
