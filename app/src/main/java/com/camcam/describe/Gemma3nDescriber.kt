// The MediaPipe LLM Inference API is in maintenance mode (Google is migrating to
// LiteRT-LM), so these classes are flagged @Deprecated. They remain the current,
// working way to run Gemma 3n multimodal on Android, so we knowingly use them.
@file:Suppress("DEPRECATION")

package com.camcam.describe

import android.content.Context
import android.graphics.Bitmap
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.genai.llminference.GraphOptions
import com.google.mediapipe.tasks.genai.llminference.LlmInference
import com.google.mediapipe.tasks.genai.llminference.LlmInference.LlmInferenceOptions
import com.google.mediapipe.tasks.genai.llminference.LlmInferenceSession
import com.google.mediapipe.tasks.genai.llminference.LlmInferenceSession.LlmInferenceSessionOptions
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File

/**
 * On-device scene description in **French** using **Gemma 3n** (multimodal) via the
 * MediaPipe LLM Inference API. Fully offline; lets us control the prompt and language.
 *
 * The model is a `.task` / `.litertlm` bundle (Gemma 3n E2B recommended for speed),
 * downloaded from the LiteRT Community on Hugging Face. It is too large for `assets/`,
 * so push it to the device and point [modelPath] at it, e.g.:
 *   `adb push gemma-3n-E2B-it-int4.task /data/local/tmp/llm/model.task`
 * then copy into app storage, or read it directly if accessible.
 */
class Gemma3nDescriber(
    private val context: Context,
    private val modelPath: String,
    private val prompt: String = "Décris cette image en une seule phrase, en français.",
) : SceneDescriberApi {

    @Volatile
    private var llm: LlmInference? = null

    @Volatile
    private var closed = false

    // Sérialise le chargement : deux appels concurrents ne doivent jamais créer
    // deux moteurs de ~3 Go (OOM natif assuré sur téléphone).
    private val initMutex = Mutex()

    override suspend fun ensureReady(): Boolean {
        if (!File(modelPath).exists()) return false
        initMutex.withLock {
            if (closed) return false
            if (llm == null) {
                llm = LlmInference.createFromOptions(
                    context,
                    LlmInferenceOptions.builder()
                        .setModelPath(modelPath)
                        // maxTokens couvre entrée (image ~256 + prompt) ET sortie :
                        // 1024 garde une marge confortable pour la phrase générée.
                        .setMaxTokens(1024)
                        .setMaxNumImages(1)      // enable a single image in the prompt
                        .setMaxTopK(64)
                        .build(),
                )
            }
        }
        return true
    }

    override suspend fun describe(bitmap: Bitmap, hint: String): String {
        val engine = llm ?: error("Engine not ready — call ensureReady() first")
        // Ground the description with what the live detector saw, when available.
        val query = if (hint.isNotBlank()) {
            "Un détecteur d'objets a repéré dans l'image : $hint. " +
                "En t'appuyant sur ces indices quand c'est pertinent (et en ignorant " +
                "ce qui semble faux), décris cette scène en une seule phrase, en français."
        } else {
            prompt
        }
        val session = LlmInferenceSession.createFromOptions(
            engine,
            LlmInferenceSessionOptions.builder()
                .setTopK(64)
                .setTemperature(0.7f)
                .setGraphOptions(
                    GraphOptions.builder().setEnableVisionModality(true).build()
                )
                .build(),
        )
        return session.use {
            it.addQueryChunk(query)
            it.addImage(BitmapImageBuilder(bitmap).build())
            it.generateResponseAsync().await().trim()
        }
    }

    override fun close() {
        closed = true
        llm?.close()
        llm = null
    }
}
