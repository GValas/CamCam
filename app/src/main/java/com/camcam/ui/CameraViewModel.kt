package com.camcam.ui

import android.app.Application
import android.graphics.Bitmap
import androidx.camera.core.ImageProxy
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.camcam.describe.Gemma3nDescriber
import com.camcam.describe.SceneDescriberApi
import com.camcam.detection.Detection
import com.camcam.detection.ObjectDetector
import com.camcam.detection.toUprightBitmap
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

    // Heavy engines are created lazily on first use.
    private val detector by lazy { ObjectDetector(getApplication()) }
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

    /** Called from the CameraX analyzer thread for each (latest) frame. */
    fun analyze(image: ImageProxy) {
        try {
            val bitmap = image.toUprightBitmap()
            _frameAspect.value = bitmap.width.toFloat() / bitmap.height
            _detections.value = detector.detect(bitmap)
        } catch (t: Throwable) {
            // A bad frame should never crash the live preview.
        } finally {
            image.close()
        }
    }

    /** Describe a freshly captured still image, on demand. */
    fun describeScene(bitmap: Bitmap) {
        viewModelScope.launch {
            _description.value = DescriptionState.Loading("Préparation du modèle…")
            try {
                val ready = withContext(Dispatchers.Default) {
                    describer.ensureReady { bytes ->
                        _description.value = DescriptionState.Loading("Téléchargement du modèle… ${bytes / 1_000_000} Mo")
                    }
                }
                if (!ready) {
                    _description.value = DescriptionState.Error("Description on-device non disponible sur cet appareil.")
                    return@launch
                }
                _description.value = DescriptionState.Loading("Analyse de la scène…")
                val text = withContext(Dispatchers.Default) { describer.describe(bitmap) }
                _description.value = DescriptionState.Ready(text)
            } catch (t: Throwable) {
                _description.value = DescriptionState.Error(t.message ?: "Erreur inconnue")
            }
        }
    }

    fun dismissDescription() {
        _description.value = DescriptionState.Idle
    }

    override fun onCleared() {
        detector.close()
        describer.close()
    }
}
