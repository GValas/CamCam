package com.camcam.describe

import android.graphics.Bitmap

/**
 * Common contract for on-device scene description. The only implementation is
 * [Gemma3nDescriber] — Gemma 3n via MediaPipe (French, needs a model file). The
 * interface is kept so an alternative engine could be swapped in later.
 */
interface SceneDescriberApi {
    /** Ensure the model is ready (download or load). @return true if usable. */
    suspend fun ensureReady(onProgress: (Long) -> Unit = {}): Boolean

    /**
     * Describe the image in one sentence.
     * @param hint optional French summary of detected objects (from YOLO) to ground the
     *             description, e.g. "2 personnes, 1 chaise". Empty = image only.
     */
    suspend fun describe(bitmap: Bitmap, hint: String = ""): String

    fun close()
}
