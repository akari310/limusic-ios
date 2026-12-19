package com.simohypers.limusic.expect.ui

import coil3.transform.Transformation
import com.simohypers.limusic.ui.screen.player.content.immersive.CoverPreBlurSpec

/**
 * A Coil transformation that turns a decoded cover into the pre-blurred copy [spec] describes
 * (CoverPreBlur), off the main thread, and lets Coil's memory cache keep it under [spec]'s cache key.
 */
internal expect fun coverPreBlurTransformation(spec: CoverPreBlurSpec): Transformation
