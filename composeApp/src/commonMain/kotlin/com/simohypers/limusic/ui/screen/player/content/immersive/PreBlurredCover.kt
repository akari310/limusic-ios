package com.simohypers.limusic.ui.screen.player.content.immersive

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.isSpecified
import coil3.compose.AsyncImagePainter
import coil3.compose.rememberAsyncImagePainter
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.request.transformations
import com.simohypers.limusic.expect.ui.coverPreBlurTransformation
import com.simohypers.limusic.expect.ui.isLyricsBlurSupported
import kotlin.math.ceil

/**
 * [request]'s picture blurred by [radius] (and faded, when [fadeTransparentAt] and [fadeOpaqueAt]
 * are both given, as Modifier.immersiveFadeBetween fades), drawn as a plain bitmap: blurred once on
 * the CPU when it loads, at 1/[downscale] of the box's size, cached by Coil, and stretched over the
 * box like any picture. No RenderEffect and no offscreen layer, so nothing to reallocate mid-swipe.
 *
 * It reproduces what LowResBlur draws for the same picture — the picture cropped to fill the box's
 * full width and [pictureHeight] from the top (the box's height when unspecified), with, when
 * [mirrored], an upside-down copy below it; drawn into a box 1/[downscale] the size; blurred there
 * by radius / [downscale], clamped at the edges or, when [decal], transparent beyond them; faded at
 * the fade positions / [downscale]; stretched back up — pixel for pixel but for the blur itself, a
 * close CPU approximation of the same Gaussian (CoverPreBlur).
 *
 * The box's size must be fixed by [modifier]. The picture is decoded at the blurred bitmap's size
 * unless [decodeAtBlurSize] is false, in which case [request]'s own size is kept.
 *
 * Until the blurred copy is ready (the first load of a cover, the moment it is blurred, an error)
 * [fallback] — the live blur this replaces — shows in its place, so the box never flashes empty.
 * Below Android 12, where the live path draws no blur, only [fallback] is drawn, as before.
 */
@Composable
internal fun PreBlurredCover(
    request: ImageRequest,
    radius: Dp,
    downscale: Int,
    modifier: Modifier = Modifier,
    pictureHeight: Dp = Dp.Unspecified,
    mirrored: Boolean = false,
    decal: Boolean = false,
    fadeTransparentAt: Dp = Dp.Unspecified,
    fadeOpaqueAt: Dp = Dp.Unspecified,
    decodeAtBlurSize: Boolean = true,
    fallback: @Composable BoxScope.() -> Unit,
) {
    if (!isLyricsBlurSupported()) {
        Box(modifier = modifier, content = fallback)
        return
    }
    BoxWithConstraints(modifier = modifier) {
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        if (!constraints.hasBoundedWidth || !constraints.hasBoundedHeight || width <= 0 || height <= 0) {
            fallback()
        } else {
            val density = LocalDensity.current
            val faded = fadeTransparentAt.isSpecified && fadeOpaqueAt.isSpecified
            val spec =
                remember(width, height, density, radius, downscale, pictureHeight, mirrored, decal, fadeTransparentAt, fadeOpaqueAt) {
                    with(density) {
                        // LowResBlur's small box, and the full-size layout scaled into it.
                        val smallWidth = ((width + downscale - 1) / downscale).coerceAtLeast(1)
                        val smallHeight = ((height + downscale - 1) / downscale).coerceAtLeast(1)
                        val scaleY = smallHeight.toFloat() / height
                        val picture = if (pictureHeight.isSpecified) pictureHeight.roundToPx() else height
                        CoverPreBlurSpec(
                            width = smallWidth,
                            height = smallHeight,
                            pictureWidth = smallWidth.toFloat(),
                            pictureHeight = picture * scaleY,
                            mirrored = mirrored,
                            sigma = CoverPreBlur.sigmaForRadius((radius / downscale).toPx()),
                            decal = decal,
                            fadeTransparentAt = if (faded) (fadeTransparentAt / downscale).toPx() else null,
                            fadeOpaqueAt = if (faded) (fadeOpaqueAt / downscale).toPx() else null,
                        )
                    }
                }
            val blurredRequest =
                remember(request, spec, decodeAtBlurSize) {
                    request
                        .newBuilder()
                        .apply { if (decodeAtBlurSize) size(spec.width, ceil(spec.pictureHeight).toInt().coerceAtLeast(1)) }
                        .transformations(coverPreBlurTransformation(spec))
                        // Swapped in for the live blur, which already faded in with the picture.
                        .crossfade(false)
                        .build()
                }
            // onState only picks the overload; the state is read from painter.state below.
            val painter = rememberAsyncImagePainter(model = blurredRequest, onState = {}, contentScale = ContentScale.FillBounds)
            val state by painter.state.collectAsState()
            if (state !is AsyncImagePainter.State.Success) {
                // Checked again at draw time: a copy already in the memory cache is there before the
                // first frame, before this composition has heard of it (the painter's own flow), and
                // a copy that arrives later redraws this (the collected state) before it recomposes
                // away — no frame of both at once.
                Box(
                    modifier =
                        Modifier
                            .matchParentSize()
                            .drawWithContent {
                                val ready = state is AsyncImagePainter.State.Success || painter.state.value is AsyncImagePainter.State.Success
                                if (!ready) drawContent()
                            },
                    content = fallback,
                )
            }
            Image(
                painter = painter,
                contentDescription = null,
                contentScale = ContentScale.FillBounds,
                modifier = Modifier.matchParentSize(),
            )
        }
    }
}
