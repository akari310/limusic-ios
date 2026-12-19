package com.simohypers.limusic.kotlinytmusicscraper

import platform.Foundation.NSLocale

private fun localeParts(): List<String> =
    NSLocale.currentLocale.localeIdentifier.split('_', '-', '@').filter { it.isNotEmpty() }

actual fun getCountry(): String = localeParts().getOrNull(1)?.takeIf { it.length == 2 } ?: "US"

actual fun getLanguage(): String = localeParts().firstOrNull()?.takeIf { it.length == 2 } ?: "en"
