package com.camcam.detection

import android.graphics.Bitmap
import android.graphics.Matrix
import androidx.camera.core.ImageProxy

/**
 * Convert a CameraX [ImageProxy] into an upright [Bitmap].
 *
 * CameraX (1.3+) provides `ImageProxy.toBitmap()`; we then rotate by the frame's
 * `rotationDegrees` so the bitmap matches what the user sees on screen — important
 * so detection boxes line up with the preview.
 */
fun ImageProxy.toUprightBitmap(): Bitmap {
    val raw = toBitmap()
    val degrees = imageInfo.rotationDegrees
    if (degrees == 0) return raw
    val m = Matrix().apply { postRotate(degrees.toFloat()) }
    return Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true)
}
