package com.simohypers.limusic.expect

actual fun currentOrientation(): Orientation =
    when (platform.UIKit.UIDevice.currentDevice.orientation) {
        platform.UIKit.UIDeviceOrientation.UIDeviceOrientationLandscapeLeft,
        platform.UIKit.UIDeviceOrientation.UIDeviceOrientationLandscapeRight,
        -> Orientation.LANDSCAPE

        platform.UIKit.UIDeviceOrientation.UIDeviceOrientationPortrait,
        platform.UIKit.UIDeviceOrientation.UIDeviceOrientationPortraitUpsideDown,
        -> Orientation.PORTRAIT

        else -> Orientation.UNSPECIFIED
    }
