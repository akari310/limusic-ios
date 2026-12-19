package com.simohypers.limusic.data.dataStore

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import com.simohypers.limusic.common.SETTINGS_FILENAME
import com.simohypers.limusic.data.io.iosFilesDir
import createDataStore

actual fun createDataStoreInstance(): DataStore<Preferences> =
    createDataStore(
        producePath = { "${iosFilesDir()}/datastore/$SETTINGS_FILENAME.preferences_pb" },
    )
