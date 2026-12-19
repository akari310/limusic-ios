package com.simohypers.limusic.data.di.loader

/** iOS runs playback in-process; there is no media service to load. */
actual fun loadMediaService() = Unit
