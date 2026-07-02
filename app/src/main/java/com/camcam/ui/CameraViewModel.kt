package com.camcam.ui

import android.app.Application
import android.util.Log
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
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

    // Heavy engines are created lazily on first use. The delegates are kept so
    // onCleared() can close only what was actually created (accessing the property
    // there would *build* an engine just to tear it down).
    private val speakerDelegate = lazy { Speaker(getApplication()) }
    private val speaker by speakerDelegate

    private val detectorDelegate = lazy {
        ObjectDetector(getApplication()).also { it.confThreshold = settings.confThreshold }
    }
    private val detector by detectorDelegate

    private val describerDelegate = lazy<SceneDescriberApi> {
        // Gemma 3n (French), model pushed to the app's external files dir (see README).
        val modelPath = getApplication<Application>()
            .getExternalFilesDir(null)?.resolve("gemma-3n.task")?.absolutePath.orEmpty()
        Gemma3nDescriber(getApplication(), modelPath)
    }
    private val describer by describerDelegate

    private val _detections = MutableStateFlow<List<Detection>>(emptyList())
    val detections: StateFlow<List<Detection>> = _detections.asStateFlow()

    /** Aspect ratio (w/h) of the analyzed frame, so the overlay can letterbox correctly. */
    private val _frameAspect = MutableStateFlow(0f)
    val frameAspect: StateFlow<Float> = _frameAspect.asStateFlow()

    private val _description = MutableStateFlow<DescriptionState>(DescriptionState.Idle)
    val description: StateFlow<DescriptionState> = _description.asStateFlow()

    /** Last inference time in ms (0 = not measured yet) — drives the HUD chip. */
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

    /** Set once if the detector can't start (asset/LiteRT failure) — stops the retry loop. */
    @Volatile
    private var detectorBroken = false

    /** Single in-flight description job: guards against re-entrant taps + allows cancel. */
    private var describeJob: Job? = null

    /** Called from the CameraX analyzer thread for each (latest) frame. */
    fun analyze(image: ImageProxy) {
        try {
            if (detectorBroken) return
            val bitmap = image.toBitmap()
            val degrees = image.imageInfo.rotationDegrees
            val upright = degrees % 180 == 0
            val w = if (upright) bitmap.width else bitmap.height
            val h = if (upright) bitmap.height else bitmap.width
            _frameAspect.value = w.toFloat() / h
            _detections.value = detector.detect(bitmap, degrees)
            _inferenceMs.value = detector.lastInferenceMs
        } catch (t: Throwable) {
            // Une frame ratée ne doit pas tuer la preview, mais une panne d'init du
            // détecteur ne doit pas non plus se rejouer silencieusement à chaque frame.
            detectorBroken = true
            Log.e(TAG, "Détection impossible — analyse désactivée", t)
        } finally {
            image.close()
        }
    }

    /** Describe a freshly captured still image, on demand. Takes ownership of [image]. */
    fun describeScene(image: ImageProxy) {
        if (describeJob?.isActive == true) {
            image.close()
            return
        }
        // Ground the prompt with what the live detector currently sees.
        val hint = summarize(_detections.value)
        describeJob = viewModelScope.launch {
            _description.value = DescriptionState.Loading("Préparation du modèle…")
            try {
                // Decode + rotate + shrink the full-res JPEG off the main thread.
                // finally (pas use) : ferme le proxy même si le job est annulé en plein décodage.
                val small = try {
                    withContext(Dispatchers.Default) { image.toUprightBitmap().scaledDown(768) }
                } finally {
                    image.close()
                }
                val ready = withContext(Dispatchers.Default) { describer.ensureReady() }
                if (!ready) {
                    _description.value = DescriptionState.Error("Modèle de description introuvable. Importe le fichier Gemma (.task).")
                    return@launch
                }
                _description.value = DescriptionState.Loading("Analyse de la scène…")
                val text = withContext(Dispatchers.Default) { describer.describe(small, hint) }
                _description.value = DescriptionState.Ready(text)
                _history.value = settings.addHistory(text)
                if (_speakEnabled.value) speaker.speak(text)
            } catch (t: CancellationException) {
                throw t
            } catch (t: Throwable) {
                _description.value = DescriptionState.Error(t.message ?: "Erreur inconnue")
            }
        }
    }

    /** Called when ImageCapture fails (e.g. tapped mid camera re-bind). */
    fun captureFailed() {
        _description.value = DescriptionState.Error("Échec de la capture, réessaie.")
    }

    fun dismissDescription() {
        // Stop the in-flight generation so the sheet doesn't pop back up on its own.
        describeJob?.cancel()
        _description.value = DescriptionState.Idle
        if (speakerDelegate.isInitialized()) speaker.stop()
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
        if (!v && speakerDelegate.isInitialized()) speaker.stop()
    }

    /** Live update while the slider moves; persisted once via [persistConfThreshold]. */
    fun setConfThreshold(v: Float) {
        _confThreshold.value = v
        if (detectorDelegate.isInitialized()) detector.confThreshold = v
    }

    fun persistConfThreshold() { settings.confThreshold = _confThreshold.value }

    fun rememberLensFacing(lens: Int) {
        settings.lensFacing = lens
        // Drop stale boxes from the previous camera while the re-bind happens.
        _detections.value = emptyList()
        _frameAspect.value = 0f
        _inferenceMs.value = 0L
    }

    fun clearHistory() { _history.value = settings.clearHistory() }

    /** French summary like "2 personne, 1 chaise" used to ground the description. */
    private fun summarize(dets: List<Detection>): String {
        if (dets.isEmpty()) return ""
        return dets.groupingBy { it.label }.eachCount()
            .entries.sortedByDescending { it.value }
            .joinToString(", ") { (label, n) -> "$n $label" }
    }

    override fun onCleared() {
        if (detectorDelegate.isInitialized()) detector.close()
        if (describerDelegate.isInitialized()) describer.close()
        if (speakerDelegate.isInitialized()) speaker.shutdown()
    }

    private companion object {
        const val TAG = "CamCam"
    }
}
