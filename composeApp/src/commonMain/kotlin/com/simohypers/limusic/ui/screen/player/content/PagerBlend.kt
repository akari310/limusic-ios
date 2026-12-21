package com.simohypers.limusic.ui.screen.player.content

import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import coil3.size.Size
import com.simohypers.limusic.expect.ui.toImageBitmap
import com.simohypers.limusic.logger.Logger
import com.simohypers.limusic.ui.theme.ANDROID_PICK_SIZE
import com.simohypers.limusic.ui.theme.AccentEngine
import com.simohypers.limusic.ui.theme.LocalAccentEngine
import com.simohypers.limusic.ui.theme.androidThemeColor
import com.simohypers.limusic.ui.theme.artworkPickerPixels
import com.simohypers.limusic.ui.theme.pickArtworkColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.floor

/*
 * What a player style needs to change its page WITH the covers on a swipe or a skip (the skip
 * buttons slide the pager too), instead of after the new song's cover has loaded: where the pager
 * sits between two covers, and the colours of the covers around it, read before they are needed.
 */

/** The page the pager is on, or the one it has just slid past; the page after it is coming in. */
internal fun PagerState.pageBelow(): Int = floor(currentPage + currentPageOffsetFraction + PAGE_SETTLE_SLACK).toInt()

/** How far the pager has slid from [below] on to the page after it, 0 when it is on [below]. */
internal fun PagerState.slidPast(below: Int): Float = (currentPage + currentPageOffsetFraction - below).coerceIn(0f, 1f)

/**
 * The cover the artwork picker reads for [page]: desktop's own thumbnail URL when the row came
 * over Device Link ([Track.pickerCoverUrl]), else the track's last thumbnail, which is what
 * `SongEntity.thumbnails` and desktop's `playback.now.thumbnail` carry. Taking the largest instead
 * was reading an 800x450 that desktop never sees, and the extra resampling put a near-black
 * cover's bucket mean a byte off, under the picker's cutoff.
 */
internal fun NowPlayingContentState.pageCover(
    page: Int,
    engine: AccentEngine,
): String? =
    artworkQueue.getOrNull(page)?.let { track ->
        when (engine) {
            AccentEngine.ANDROID -> track.thumbnails?.maxByOrNull { it.width * it.height }?.url
            AccentEngine.WINDOWS -> track.pickerCoverUrl ?: track.thumbnails?.lastOrNull()?.url
        }
    }

/** The sharpest cover for [page], for drawing; [pageCover] is the URL the accent picker reads. */
internal fun NowPlayingContentState.pageDisplayCover(page: Int): String? = artworkQueue.getOrNull(page)?.thumbnails?.maxByOrNull { it.width * it.height }?.url

/**
 * The cover colour of the page the pager is on, blended into the next page's as the pager slides,
 * for "Adapt colors to artwork". The covers either side are read ahead. Null for a cover without
 * a colour (the theme's own accent then); while a cover is still being read the last colour holds.
 */
@Composable
internal fun rememberPagerCoverColor(state: NowPlayingContentState): Color? {
    val pager = state.artworkPagerState
    val below by remember(pager) { derivedStateOf { pager.pageBelow() } }
    val engine = LocalAccentEngine.current
    val from = state.pageCover(below, engine)
    val to = state.pageCover(below + 1, engine)
    val colors = rememberCoverColors(listOfNotNull(state.pageCover(below - 1, engine), from, to, state.pageCover(below + 2, engine)), engine)
    val read = from != null && colors.containsKey(from)
    val fromColor = from?.let { colors[it] }
    val toColor = to?.let { colors[it] }
    val held = remember { arrayOfNulls<Color>(1) }
    val color by remember(pager, read, fromColor, toColor) {
        derivedStateOf {
            when {
                !read -> held[0]
                fromColor != null && toColor != null -> lerp(fromColor, toColor, pager.slidPast(below))
                else -> fromColor
            }
        }
    }
    held[0] = color
    return color
}

/** [coverColor] of each of [urls], filled in as they are read; a url read with no colour maps to null. */
@Composable
private fun rememberCoverColors(
    urls: List<String>,
    engine: AccentEngine,
): Map<String, Color?> {
    val context = LocalPlatformContext.current
    // Keyed on the engine: a cached pick belongs to the picker that made it.
    val colors = remember(engine) { mutableStateMapOf<String, Color?>() }
    LaunchedEffect(urls, engine) {
        for (url in urls) if (!colors.containsKey(url)) colors[url] = coverColor(context, url, engine)
    }
    return colors
}

/** The colour "Adapt colors to artwork" takes from the cover at [url]; null for a colourless or unreadable one. */
internal suspend fun coverColor(
    context: PlatformContext,
    url: String,
    engine: AccentEngine,
): Color? {
    val loader = SingletonImageLoader.get(context)
    val reqSize =
        when (engine) {
            AccentEngine.ANDROID -> Size(ANDROID_PICK_SIZE, ANDROID_PICK_SIZE)
            AccentEngine.WINDOWS -> Size.ORIGINAL
        }
    val image =
        loader
            .execute(ImageRequest.Builder(context).data(url).size(reqSize).build())
            .image ?: return null
    val bitmap = image.toImageBitmap()
    Logger.i("ArtworkAccent", "cover ${bitmap.width}x${bitmap.height} ${bitmap.config} engine=${engine.name} url=$url")
    return when (engine) {
        AccentEngine.ANDROID ->
            withContext(Dispatchers.Default) {
                runCatching { androidThemeColor(bitmap) }
                    .onSuccess { c ->
                        val hex = c?.let { (it.toArgb() and 0xFFFFFF).toString(16).padStart(6, '0') } ?: "null"
                        Logger.i("ArtworkAccent", "android120 seed=#$hex")
                    }.onFailure { Logger.w("ArtworkAccent", "pick failed: $it") }
                    .getOrNull()
            }
        AccentEngine.WINDOWS ->
            withContext(Dispatchers.Default) {
                val diskBytes: suspend () -> ByteArray? = {
                    val cache = loader.diskCache
                    cache?.openSnapshot(url)?.use { snap ->
                        cache.fileSystem.read(snap.data) { readByteArray() }
                    }
                }
                runCatching { pickArtworkColor(artworkPickerPixels(bitmap, url, engine, diskBytes)) }
                    .onFailure { Logger.w("ArtworkAccent", "pick failed: $it") }
                    .getOrNull()
            }
    }
}

// How close to a page the pager has to be to count as on it, so a settled pager's float error never
// reads as having just left the page before.
private const val PAGE_SETTLE_SLACK = 0.001f
