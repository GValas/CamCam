package com.camcam.detection

import android.graphics.RectF

/**
 * One detected object.
 *
 * @param label   COCO class name (e.g. "person", "cup").
 * @param score   confidence in [0,1].
 * @param box      bounding box in **normalized** [0,1] coordinates relative to the
 *                 analyzed frame (origin top-left). The overlay maps these onto the
 *                 view, so the detector never needs to know view pixel sizes.
 */
data class Detection(
    val label: String,
    val score: Float,
    val box: RectF,
)
