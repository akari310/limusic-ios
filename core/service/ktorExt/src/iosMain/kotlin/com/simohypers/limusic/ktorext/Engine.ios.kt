package com.simohypers.limusic.ktorext

import io.ktor.client.engine.HttpClientEngineConfig
import io.ktor.client.engine.HttpClientEngineFactory
import io.ktor.client.engine.darwin.Darwin

actual fun getEngine(): HttpClientEngineFactory<HttpClientEngineConfig> = Darwin

/**
 * Darwin's NSURLSession manages its own connection pool; dropping idle connections is a no-op.
 * Kept so app startup code shared with Android can call it on every platform.
 */
fun dropIdleConnections() = Unit
