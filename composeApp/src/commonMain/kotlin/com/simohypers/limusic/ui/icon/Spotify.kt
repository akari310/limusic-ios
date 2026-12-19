package com.simohypers.limusic.ui.icon

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** Spotify as a line icon: Tabler Icons' brand-spotify (MIT, Paweł Kuna), drawn in the theme's ink. */
val LimusicIcons.Spotify: ImageVector by lazy {
    val builder =
        ImageVector.Builder(
            name = "Spotify",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        )
    SPOTIFY_PATHS.forEach {
        builder.addPath(
            pathData = addPathNodes(it),
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        )
    }
    builder.build()
}

private val SPOTIFY_PATHS =
    listOf(
        "M3 12a9 9 0 1 0 18 0a9 9 0 1 0 -18 0",
        "M8 11.973c2.5 -1.473 5.5 -.973 7.5 .527",
        "M9 15c1.5 -1 4 -1 5 .5",
        "M7 9c2 -1 6 -2 10 .5",
    )
