package com.simohypers.limusic.ui.component

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection

@Composable
internal fun rememberLyricLayoutDirection(text: String): LayoutDirection =
    remember(text) {
        if (firstStrongIsRtl(text)) LayoutDirection.Rtl else LayoutDirection.Ltr
    }

/**
 * The bidi algorithm's paragraph level: the first strong character decides the base direction.
 * Hebrew, Arabic, Syriac, Thaana, NKo and the presentation forms count as RTL; Latin, Greek and
 * Cyrillic as LTR. No strong character falls back to LTR.
 */
private fun firstStrongIsRtl(text: String): Boolean {
    for (ch in text) {
        when (ch) {
            in '\u0590'..'\u08FF', in '\uFB1D'..'\uFDFF', in '\uFE70'..'\uFEFF' -> return true
            in 'A'..'Z', in 'a'..'z', in '\u00C0'..'\u02AF', in '\u0370'..'\u052F' -> return false
        }
    }
    return false
}

/**
 * A lyric and its subtitles share an edge, while each text keeps its own reading direction.
 * [alignmentText] is the original lyric when rendering a translation or romanization.
 */
@Composable
internal fun LyricText(
    text: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    alignmentText: String = text,
    color: Color = Color.Unspecified,
    maxLines: Int = Int.MAX_VALUE,
    minLines: Int = 1,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    // A duet's other singer: the text sits on the far side of its reading direction.
    far: Boolean = false,
) {
    val alignmentDirection = rememberLyricLayoutDirection(alignmentText)
    val readingDirection = rememberLyricLayoutDirection(text)
    // Scope the marquee's direction to the text, without mirroring the surrounding player.
    CompositionLocalProvider(LocalLayoutDirection provides readingDirection) {
        Text(
            text = text,
            style = style.copy(textDirection = TextDirection.ContentOrLtr),
            modifier = modifier,
            textAlign = if ((alignmentDirection == LayoutDirection.Rtl) != far) TextAlign.Right else TextAlign.Left,
            color = color,
            maxLines = maxLines,
            minLines = minLines,
            overflow = overflow,
            softWrap = softWrap,
        )
    }
}
