package com.camcam.detection

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.util.Log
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
    private val iouThreshold: Float = 0.45f,
) {
    /** Min confidence to keep a detection. Written by the UI thread, read by the analyzer. */
    @Volatile
    var confThreshold: Float = 0.25f

    /** Wall-clock time (ms) of the last [detect] call — for the on-screen HUD chip. */
    @Volatile
    var lastInferenceMs: Long = 0L
        private set

    @Volatile
    private var closed = false

    private val inputSize = 640
    private val numClasses = COCO_LABELS.size      // 80
    private val numChannels = 4 + numClasses        // 84
    private val numAnchors = 8400

    // Options(GPU) ne jette jamais : c'est create() qui échoue si le GPU est indisponible.
    private val model: CompiledModel = try {
        CompiledModel.create(context.assets, modelAsset, CompiledModel.Options(Accelerator.GPU))
    } catch (t: Throwable) {
        Log.w(TAG, "GPU indisponible pour LiteRT, repli CPU", t)
        CompiledModel.create(context.assets, modelAsset, CompiledModel.Options(Accelerator.CPU))
    }

    private val inputBuffers = model.createInputBuffers()
    private val outputBuffers = model.createOutputBuffers()

    // Reusable per-frame scratch: letterbox target, pixel buffer and typed input.
    private val lbBitmap = Bitmap.createBitmap(inputSize, inputSize, Bitmap.Config.ARGB_8888)
    private val lbCanvas = Canvas(lbBitmap)
    private val lbPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val lbMatrix = Matrix()
    private val pixels = IntArray(inputSize * inputSize)
    private val floatInput = if (precision == ModelPrecision.FLOAT32)
        FloatArray(inputSize * inputSize * 3) else FloatArray(0)
    private val int8Input = if (precision == ModelPrecision.INT8)
        ByteArray(inputSize * inputSize * 3) else ByteArray(0)

    /**
     * Detect objects on [frame]. [rotationDegrees] (0/90/180/270, CameraX convention) is
     * folded into the letterbox matrix, so no upright full-size copy is ever allocated.
     * Returned boxes are normalized to the **upright** frame.
     */
    @Synchronized
    fun detect(frame: Bitmap, rotationDegrees: Int = 0): List<Detection> {
        if (closed) return emptyList()
        val t0 = System.nanoTime()
        val upright = rotationDegrees % 180 == 0
        val srcW = if (upright) frame.width else frame.height
        val srcH = if (upright) frame.height else frame.width
        val lb = letterbox(frame, rotationDegrees, srcW, srcH)
        writeInput(lbBitmap)
        model.run(inputBuffers, outputBuffers)
        val raw = readOutput()
        val result = decode(raw, srcW, srcH, lb)
        lastInferenceMs = (System.nanoTime() - t0) / 1_000_000
        return result
    }

    // Synchronized avec detect() : on ne libère jamais le modèle natif pendant une inférence.
    @Synchronized
    fun close() {
        if (closed) return
        closed = true
        model.close()
    }

    // --- input preprocessing ---------------------------------------------------

    private fun writeInput(square: Bitmap) {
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

    private data class Letterbox(val scale: Float, val padX: Float, val padY: Float)

    /**
     * Draw [src] rotated by [degrees] + scaled + centered into [lbBitmap] in a single pass.
     * [srcW]/[srcH] are the **upright** dimensions (already swapped for 90/270).
     */
    private fun letterbox(src: Bitmap, degrees: Int, srcW: Int, srcH: Int): Letterbox {
        val size = inputSize
        val scale = min(size.toFloat() / srcW, size.toFloat() / srcH)
        val padX = (size - srcW * scale) / 2f
        val padY = (size - srcH * scale) / 2f

        lbCanvas.drawColor(Color.rgb(114, 114, 114))
        lbMatrix.reset()
        lbMatrix.postRotate(degrees.toFloat())
        // Ramène l'image pivotée dans le repère (0,0)-(srcW,srcH) avant scale + pad.
        when (degrees) {
            90 -> lbMatrix.postTranslate(srcW.toFloat(), 0f)
            180 -> lbMatrix.postTranslate(srcW.toFloat(), srcH.toFloat())
            270 -> lbMatrix.postTranslate(0f, srcH.toFloat())
        }
        lbMatrix.postScale(scale, scale)
        lbMatrix.postTranslate(padX, padY)
        lbCanvas.drawBitmap(src, lbMatrix, lbPaint)
        return Letterbox(scale, padX, padY)
    }

    private companion object {
        const val TAG = "CamCam"
    }
}
