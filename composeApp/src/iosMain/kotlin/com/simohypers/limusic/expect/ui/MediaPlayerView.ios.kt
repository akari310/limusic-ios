package com.simohypers.limusic.expect.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import com.simohypers.limusic.domain.data.model.metadata.Lyrics
import com.simohypers.limusic.domain.data.model.streams.TimeLine

// The AVPlayer video layer attaches here once the iOS playback transport lands; until then the
// surface stays the black shutter and reports first frame immediately.
@Composable
actual fun MediaPlayerView(
    url: String,
    modifier: Modifier,
    cropToBounds: Boolean,
    onFirstFrame: () -> Unit,
) {
    LaunchedEffect(url) { onFirstFrame() }
    Box(modifier = modifier.background(Color.Black))
}

@Composable
actual fun MediaPlayerViewWithSubtitle(
    modifier: Modifier,
    playerName: String,
    shouldPip: Boolean,
    shouldShowSubtitle: Boolean,
    shouldScaleDownSubtitle: Boolean,
    isInPipMode: Boolean,
    timelineState: TimeLine,
    lyricsData: Lyrics?,
    translatedLyricsData: Lyrics?,
    mainTextStyle: TextStyle,
    translatedTextStyle: TextStyle,
) {
    Box(modifier = modifier.background(Color.Black))
}

@Composable
actual fun rememberVideoAspectRatio(playerName: String): Float? = null

@Composable
actual fun rememberHasPicture(playerName: String): Boolean = true
