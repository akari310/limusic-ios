package com.simohypers.limusic.expect

actual fun copyToClipboard(
    label: String,
    text: String,
) {
    platform.UIKit.UIPasteboard.generalPasteboard.string = text
}
