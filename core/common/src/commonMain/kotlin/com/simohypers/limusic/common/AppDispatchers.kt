package com.simohypers.limusic.common

import kotlinx.coroutines.CoroutineDispatcher

/**
 * Dispatcher for disk and network-bound work. JVM/Android gets [kotlinx.coroutines.Dispatchers.IO];
 * Kotlin/Native has no public IO dispatcher, so iOS runs its own small thread pool.
 */
expect val ioDispatcher: CoroutineDispatcher
