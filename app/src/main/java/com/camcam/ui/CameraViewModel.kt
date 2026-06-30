package com.camcam.ui

import android.app.Application
import android.graphics.Bitmap
import androidx.camera.core.ImageProxy
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.camcam.data.SettingsStore
import com.camcam.describe.Gemma3nDescriber
import com.camcam.describe.SceneDescriberApi
import com.camcam.detection.Detection
import com.camcam.detection.ObjectDetector
import com.camcam.detection.scaledDown
import com.camcam.detection.toUprightBitmap
import com.camcam.util.Speaker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** UI state for the on-demand scene description. */
sealed interface DescriptionState {
    data object Idle : DescriptionState
    data class Loading(val message: String) : DescriptionState
    data class Ready(val text: String) : DescriptionState
    data class Error(val message: String) : DescriptionState
}

class CameraViewModel(app: Application) : AndroidViewModel(app) {

    private val settings = SettingsStore(app)
    private val speaker by lazy { Speaker(getApplication()) }

    // Heavy engines are created lazily on first use.
    private val detector by lazy {
        ObjectDetector(getApplication()).also { it.confThreshold = settings.confThreshold }
    }
    private val describer: SceneDescriberApi by lazy {
        // Gemma 3n (French), model pushed to the app's external files dir (see README).
        val modelPath = getApplication<Application>()
            .getExternalFilesDir(null)?.resolve("gemma-3n.task")?.absolutePath.orEmpty()
        Gemma3nDescriber(getApplication(), modelPath)
    }

    private val _detections = MutableStateFlow<List<Detection>>(emptyList())
    val detections: StateFlow<List<Detection>> = _detections.asStateFlow()

    /** Aspect ratio (w/h) of the analyzed frame, so the overlay can letterbox correctly. */
    private val _frameAspect = MutableStateFlow(0f)
    val frameAspect: StateFlow<Float> = _frameAspect.asStateFlow()

    private val _description = MutableStateFlow<DescriptionState>(DescriptionState.Idle)
    val description: StateFlow<DescriptionState> = _description.asStateFlow()

    /** Last inference time in ms (0 = not measured yet) — drives the FPS chip. */
    private val _inferenceMs = MutableStateFlow(0L)
    val inferenceMs: StateFlow<Long> = _inferenceMs.asStateFlow()

    // --- user settings exposed as state ---------------------------------------
    private val _labelsVisible = MutableStateFlow(settings.labelsVisible)
    val labelsVisible: StateFlow<Boolean> = _labelsVisible.asStateFlow()

    private val _confThreshold = MutableStateFlow(settings.confThreshold)
    val confThreshold: StateFlow<Float> = _confThreshold.asStateFlow()

    private val _speakEnabled = MutableStateFlow(settings.speakEnabled)
    val speakEnabled: StateFlow<Boolean> = _speakEnabled.asStateFlow()

    private val _history = MutableStateFlow(settings.history())
    val history: StateFlow<List<String>> = _history.asStateFlow()

    /** Last camera the user picked, restored on launch. */
    val initialLensFacing: Int get() = settings.lensFacing

    /** Called from the CameraX analyzer thread for each (latest) frame. */
    fun analyze(image: ImageProxy) {
        try {
            val bitmap = image.toUprightBitmap()
            _frameAspect.value = bitmap.width.toFloat() / bitmap.height
            _detections.value = detector.detect(bitmap)
            _inferenceMs.value = detector.lastInferenceMs
        } catch (t: Throwable) {
            // A bad frame should never crash the live preview.
        } finally {
            image.close()
        }
    }

    /** Describe a freshly captured still image, on demand. */
    fun describeScene(bitmap: Bitmap) {
        // Ground the prompt with what the live detector currently sees.
        val hint = summarize(_detections.value)
        viewModelScope.launch {
            _description.value = DescriptionState.Loading("Préparation du modèle…")
            try {
                val ready = withContext(Dispatchers.Default) {
                    describer.ensureReady { bytes ->
                        _description.value = DescriptionState.Loading("Téléchargement du modèle… ${bytes / 1_000_000} Mo")
                    }
                }
                if (!ready) {
                    _description.value = DescriptionState.Error("Modèle de description introuvable. Importe le fichier Gemma (.task).")
                    return@launch
                }
                _description.value = DescriptionState.Loading("Analyse de la scène…")
                // Shrink the full-res capture: faster, still plenty of detail for Gemma.
                val small = withContext(Dispatchers.Default) { bitmap.scaledDown(768) }
                val text = withContext(Dispatchers.Default) { describer.describe(small, hint) }
                _description.value = DescriptionState.Ready(text)
                _history.value = settings.addHistory(text)
                if (_speakEnabled.value) speaker.speak(text)
            } catch (t: Throwable) {
                _description.value = DescriptionState.Error(t.message ?: "Erreur inconnue")
            }
        }
    }

    fun dismissDescription() {
        _description.value = DescriptionState.Idle
        speaker.stop()
    }

    fun replayCurrentDescription() {
        (_description.value as? DescriptionState.Ready)?.let { speaker.speak(it.text) }
    }

    fun speakText(text: String) = speaker.speak(text)

    // --- settings mutations ----------------------------------------------------
    fun setLabelsVisible(v: Boolean) { _labelsVisible.value = v; settings.labelsVisible = v }

    fun setSpeakEnabled(v: Boolean) {
        _speakEnabled.value = v
        settings.speakEnabled = v
        if (!v) speaker.stop()
    }

    fun setConfThreshold(v: Float) {
        _confThreshold.value = v
        settings.confThreshold = v
        detector.confThreshold = v
    }

    fun rememberLensFacing(lens: Int) { settings.lensFacing = lens }

    fun clearHistory() { _history.value = settings.clearHistory() }

    /** French summary like "2 personne, 1 chaise" used to ground the description. */
    private fun summarize(dets: List<Detection>): String {
        if (dets.isEmpty()) return ""
        return dets.groupingBy { it.label }.eachCount()
            .entries.sortedByDescending { it.value }
            .joinToString(", ") { (label, n) -> "$n $label" }
    }

    override fun onCleared() {
        detector.close()
        describer.close()
        speaker.shutdown()
    }
}
