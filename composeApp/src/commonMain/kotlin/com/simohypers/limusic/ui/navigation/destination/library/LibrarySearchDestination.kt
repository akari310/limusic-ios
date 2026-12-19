package com.simohypers.limusic.ui.navigation.destination.library

import kotlinx.serialization.Serializable

@Serializable
data class LibrarySearchDestination(
    val initialFilter: String? = null,
)
