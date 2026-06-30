package com.camcam.detection

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import com.google.ai.edge.litert.Accelerator
import com.google.ai.edge.litert.CompiledModel
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** I/O dtype of the exported model — this is about the tensor boundary, not the weights. */
enum class ModelPrecision { FLOAT32, INT8 }

/**
 * Real-time object detector backed by a YOLO11 model in LiteRT (`.tflite`) format.
 *
 * Supports two export flavors, selected by [precision]:
 *  - **FLOAT32** (default) — input/output tensors are float32. This also covers the
 *    common Ultralytics `int8=True` export, which keeps **float I/O** with internal
 *    int8 weights (you get the speed/size win with no quant handling). Just point
 *    [modelAsset] at the smaller file.
 *  - **INT8** — full-integer export with **int8 I/O**. Here we must quantize the input
 *    and dequantize the output ourselves, because the LiteRT 2.1.0 API does not expose
 *    the tensors' quantization params. Pass them via [inputScale]/[inputZeroPoint] and
 *    [outputScale]/[outputZeroPoint] — read them from your model (see README_MODELS.md).
 *
 * Assumptions (Ultralytics defaults):
 *  - input  : [1, 640, 640, 3], RGB, float in [0,1] (or quantized equivalent)
 *  - output : [1, 84, 8400] — 4 box coords (cx,cy,w,h) + 80 class scores per anchor,
 *             box coords normalized to [0,1] of the letterboxed 640x640 input.
 */
class ObjectDetector(
    context: Context,
    modelAsset: String = "yolo11m_float32.tflite",
    private val precision: ModelPrecision =
        if (modelAsset.contains("int8")) ModelPrecision.INT8 else ModelPrecision.FLOAT32,
    // INT8 quantization params — only used when precision == INT8.
    // Defaults match a typical Ultralytics full-int8 input mapping [0,1] -> [-128,127].
    private val inputScale: Float = 1f / 255f,
    private val inputZeroPoint: Int = -128,
    private val outputScale: Float = 1f / 255f,
    private val outputZeroPoint: Int = -128,
    /** Min confidence to keep a detection. Mutable so the UI settings can tune it live. */
    var confThreshold: Float = 0.25f,
    private val iouThreshold: Float = 0.45f,
) {
    /** Wall-clock time (ms) of the last [detect] call — for the on-screen FPS counter. */
    @Volatile
    var lastInferenceMs: Long = 0L
        private set
    private val inputSize = 640
    private val numClasses = COCO_LABELS.size      // 80
    private val numChannels = 4 + numClasses        // 84
    private val numAnchors = 8400

    private val model: CompiledModel = run {
        val accel = try {
            CompiledModel.Options(Accelerator.GPU)
        } catch (_: Throwable) {
            CompiledModel.Options(Accelerator.CPU)
        }
        CompiledModel.create(context.assets, modelAsset, accel)
    }

    private val inputBuffers = model.createInputBuffers()
    private val outputBuffers = model.createOutputBuffers()

    // One reusable input scratch buffer of the right type.
    private val floatInput = if (precision == ModelPrecision.FLOAT32)
        FloatArray(inputSize * inputSize * 3) else FloatArray(0)
    private val int8Input = if (precision == ModelPrecision.INT8)
        ByteArray(inputSize * inputSize * 3) else ByteArray(0)

    @Synchronized
    fun detect(frame: Bitmap): List<Detection> {
        val t0 = System.nanoTime()
        val lb = letterbox(frame, inputSize)
        writeInput(lb.bitmap)
        model.run(inputBuffers, outputBuffers)
        val raw = readOutput()
        val result = decode(raw, frame.width, frame.height, lb)
        lastInferenceMs = (System.nanoTime() - t0) / 1_000_000
        return result
    }

    fun close() = model.close()

    // --- input preprocessing ---------------------------------------------------

    private fun writeInput(square: Bitmap) {
        val pixels = IntArray(inputSize * inputSize)
        square.getPixels(pixels, 0, inputSize, 0, 0, inputSize, inputSize)
        when (precision) {
            ModelPrecision.FLOAT32 -> {
                var i = 0
                for (p in pixels) {
                    floatInput[i++] = ((p shr 16) and 0xFF) / 255f
                    floatInput[i++] = ((p shr 8) and 0xFF) / 255f
                    floatInput[i++] = (p and 0xFF) / 255f
                }
                inputBuffers[0].writeFloat(floatInput)
            }
            ModelPrecision.INT8 -> {
                var i = 0
                for (p in pixels) {
                    int8Input[i++] = quantize(((p shr 16) and 0xFF) / 255f)
                    int8Input[i++] = quantize(((p shr 8) and 0xFF) / 255f)
                    int8Input[i++] = quantize((p and 0xFF) / 255f)
                }
                inputBuffers[0].writeInt8(int8Input)
            }
        }
    }

    /** real [0,1] -> int8 quantized byte. */
    private fun quantize(v: Float): Byte {
        val q = (v / inputScale).roundToInt() + inputZeroPoint
        return q.coerceIn(-128, 127).toByte()
    }

    // --- output read + dequant -------------------------------------------------

    private fun readOutput(): FloatArray = when (precision) {
        ModelPrecision.FLOAT32 -> outputBuffers[0].readFloat()
        ModelPrecision.INT8 -> {
            val q = outputBuffers[0].readInt8()
            FloatArray(q.size) { (q[it].toInt() - outputZeroPoint) * outputScale }
        }
    }

    // --- output decoding -------------------------------------------------------

    private fun decode(raw: FloatArray, srcW: Int, srcH: Int, lb: Letterbox): List<Detection> {
        val candidates = ArrayList<Detection>()
        for (a in 0 until numAnchors) {
            var bestCls = -1
            var bestScore = 0f
            for (c in 0 until numClasses) {
                val s = raw[(4 + c) * numAnchors + a]
                if (s > bestScore) {
                    bestScore = s
                    bestCls = c
                }
            }
            if (bestScore < confThreshold || bestCls < 0) continue

            val cx = raw[a] * inputSize
            val cy = raw[numAnchors + a] * inputSize
            val w = raw[2 * numAnchors + a] * inputSize
            val h = raw[3 * numAnchors + a] * inputSize

            val x1 = (cx - w / 2 - lb.padX) / lb.scale
            val y1 = (cy - h / 2 - lb.padY) / lb.scale
            val x2 = (cx + w / 2 - lb.padX) / lb.scale
            val y2 = (cy + h / 2 - lb.padY) / lb.scale

            val box = RectF(
                (x1 / srcW).coerceIn(0f, 1f),
                (y1 / srcH).coerceIn(0f, 1f),
                (x2 / srcW).coerceIn(0f, 1f),
                (y2 / srcH).coerceIn(0f, 1f),
            )
            candidates += Detection(COCO_LABELS[bestCls], bestScore, box)
        }
        return nms(candidates)
    }

    private fun nms(input: List<Detection>): List<Detection> {
        val sorted = input.sortedByDescending { it.score }.toMutableList()
        val kept = ArrayList<Detection>()
        while (sorted.isNotEmpty()) {
            val best = sorted.removeAt(0)
            kept += best
            sorted.removeAll { iou(best.box, it.box) > iouThreshold && it.label == best.label }
        }
        return kept
    }

    private fun iou(a: RectF, b: RectF): Float {
        val interL = max(a.left, b.left)
        val interT = max(a.top, b.top)
        val interR = min(a.right, b.right)
        val interB = min(a.bottom, b.bottom)
        val interW = max(0f, interR - interL)
        val interH = max(0f, interB - interT)
        val inter = interW * interH
        val union = a.width() * a.height() + b.width() * b.height() - inter
        return if (union <= 0f) 0f else inter / union
    }

    // --- letterbox helper ------------------------------------------------------

    private data class Letterbox(val bitmap: Bitmap, val scale: Float, val padX: Float, val padY: Float)

    private fun letterbox(src: Bitmap, size: Int): Letterbox {
        val scale = min(size.toFloat() / src.width, size.toFloat() / src.height)
        val newW = src.width * scale
        val newH = src.height * scale
        val padX = (size - newW) / 2f
        val padY = (size - newH) / 2f

        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.rgb(114, 114, 114))
        val m = Matrix().apply {
            postScale(scale, scale)
            postTranslate(padX, padY)
        }
        canvas.drawBitmap(src, m, Paint(Paint.FILTER_BITMAP_FLAG))
        return Letterbox(out, scale, padX, padY)
    }
}
