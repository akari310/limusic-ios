package com.simohypers.limusic.ui.icon

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

// The stats page's parts of the day, the same icons as desktop's: Hugeicons free set (MIT), line
// icons, so stroked rather than filled like the Material ones.
val LimusicIcons.Sunrise: ImageVector get() = sunrise
val LimusicIcons.Sun: ImageVector get() = sun
val LimusicIcons.Sunset: ImageVector get() = sunset
val LimusicIcons.Moon: ImageVector get() = moon

private const val HORIZON =
    "M18.3633 10.6357L16.9491 12.05M3 17H5M5.63657 10.6356L7.05078 12.0498M21 17H19M21 20H3" +
        "M16 17C16 14.7909 14.2091 13 12 13C9.79086 13 8 14.7909 8 17"

private val sunrise by lazy {
    lineIcon("Sunrise", "M9.5 6.5C9.99153 5.9943 11.2998 4 12 4M14.5 6.5C14.0085 5.9943 12.7002 4 12 4M12 4V10$HORIZON")
}

private val sunset by lazy {
    lineIcon("Sunset", "M9.5 7.5C9.99153 8.0057 11.2998 10 12 10M14.5 7.5C14.0085 8.0057 12.7002 10 12 10M12 10V4$HORIZON")
}

private val sun by lazy {
    lineIcon(
        "Sun",
        "M17 12C17 14.7614 14.7614 17 12 17C9.23858 17 7 14.7614 7 12C7 9.23858 9.23858 7 12 7C14.7614 7 17 9.23858 17 12Z" +
            "M12 2V3.5M12 20.5V22M19.0708 19.0713L18.0101 18.0106M5.98926 5.98926L4.9286 4.9286M22 12H20.5M3.5 12H2" +
            "M19.0713 4.92871L18.0106 5.98937M5.98975 18.0107L4.92909 19.0714",
    )
}

private val moon by lazy {
    lineIcon(
        "Moon",
        "M21.5 14.0784C20.3003 14.7189 18.9301 15.0821 17.4751 15.0821C12.7491 15.0821 8.91792 11.2509 8.91792 6.52485" +
            "C8.91792 5.06986 9.28105 3.69968 9.92163 2.5C5.66765 3.49698 2.5 7.31513 2.5 11.8731" +
            "C2.5 17.1899 6.8101 21.5 12.1269 21.5C16.6849 21.5 20.503 18.3324 21.5 14.0784Z",
    )
}

private fun lineIcon(
    name: String,
    path: String,
): ImageVector =
    ImageVector
        .Builder(name = name, defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
        .addPath(
            pathData = addPathNodes(path),
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 1.5f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ).build()
