package com.camcam.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.camcam.detection.Detection

/**
 * Draws detection boxes over the camera preview.
 *
 * Boxes are normalized to the analyzed frame. We reproduce CameraX's FIT_CENTER
 * scaling (the whole frame visible, letterboxed) so normalized coords map linearly
 * onto the displayed rectangle.
 */
@Composable
fun DetectionOverlay(
    detections: List<Detection>,
    frameAspect: Float,
    modifier: Modifier = Modifier,
    mirrorX: Boolean = false,
    showLabels: Boolean = true,
) {
    val textMeasurer: TextMeasurer = rememberTextMeasurer()
    val boxColor = Color(0xFF00E676)

    Canvas(modifier = modifier) {
        if (frameAspect <= 0f) return@Canvas

        val viewAspect = size.width / size.height
        val drawW: Float
        val drawH: Float
        if (frameAspect > viewAspect) {
            drawW = size.width
            drawH = size.width / frameAspect
        } else {
            drawH = size.height
            drawW = size.height * frameAspect
        }
        val offX = (size.width - drawW) / 2f
        val offY = (size.height - drawH) / 2f

        for (d in detections) {
            // Front camera preview is mirrored by CameraX, but analysis coords are not,
            // so flip the box horizontally to keep labels aligned with what's shown.
            val boxLeft = if (mirrorX) 1f - d.box.right else d.box.left
            val boxRight = if (mirrorX) 1f - d.box.left else d.box.right
            val left = offX + boxLeft * drawW
            val top = offY + d.box.top * drawH
            val w = (boxRight - boxLeft) * drawW
            val h = (d.box.bottom - d.box.top) * drawH

            drawRect(
                color = boxColor,
                topLeft = Offset(left, top),
                size = Size(w, h),
                style = Stroke(width = 3.dp.toPx()),
            )

            if (!showLabels) continue

            val label = "${d.label} ${(d.score * 100).toInt()}%"
            val layout = textMeasurer.measure(label)
            drawRect(
                color = boxColor,
                topLeft = Offset(left, (top - layout.size.height).coerceAtLeast(0f)),
                size = Size(layout.size.width.toFloat() + 8f, layout.size.height.toFloat()),
            )
            drawText(
                textMeasurer = textMeasurer,
                text = label,
                topLeft = Offset(left + 4f, (top - layout.size.height).coerceAtLeast(0f)),
                style = TextStyle(color = Color.Black),
            )
        }
    }
}
