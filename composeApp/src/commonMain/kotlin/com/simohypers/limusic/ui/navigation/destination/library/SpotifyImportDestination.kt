package com.simohypers.limusic.ui.navigation.destination.library

import kotlinx.serialization.Serializable

/** The Spotify import; [link] is a Spotify link shared to Limusic, read on arrival. */
@Serializable
data class SpotifyImportDestination(
    val link: String? = null,
)
