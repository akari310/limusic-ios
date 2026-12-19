package com.simohypers.limusic.kotlinytmusicscraper

import platform.Foundation.NSLocale
import platform.Foundation.NSLocaleCountryCode
import platform.Foundation.NSLocaleLanguageCode
import platform.Foundation.currentLocale

private fun localeParts(): List<String> =
    listOf(
        NSLocale.currentLocale.objectForKey(NSLocaleLanguageCode) as? String ?: "",
        NSLocale.currentLocale.objectForKey(NSLocaleCountryCode) as? String ?: "",
    )

actual fun getCountry(): String = localeParts().getOrNull(1)?.takeIf { it.length == 2 } ?: "US"

actual fun getLanguage(): String = localeParts().firstOrNull()?.takeIf { it.length == 2 } ?: "en"
