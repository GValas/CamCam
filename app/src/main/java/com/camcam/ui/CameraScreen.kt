package com.camcam.ui

import android.content.Context
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import kotlinx.coroutines.guava.await
import com.camcam.detection.toUprightBitmap
import java.util.concurrent.Executors

@Composable
fun CameraScreen(viewModel: CameraViewModel) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val detections by viewModel.detections.collectAsState()
    val frameAspect by viewModel.frameAspect.collectAsState()
    val description by viewModel.description.collectAsState()

    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    val imageCapture = remember { ImageCapture.Builder().build() }
    val previewView = remember {
        PreviewView(context).apply {
            // FIT_CENTER: the whole frame is visible (letterboxed), so the
            // overlay can map normalized box coords linearly.
            scaleType = PreviewView.ScaleType.FIT_CENTER
        }
    }

    // Front (selfie) vs back camera, and the bound Camera (for zoom control).
    var lensFacing by remember { mutableStateOf(CameraSelector.LENS_FACING_BACK) }
    var camera by remember { mutableStateOf<Camera?>(null) }

    // Re-bind whenever the selected camera changes; keep the Camera for zoom.
    LaunchedEffect(lensFacing) {
        camera = bindCamera(
            context = context,
            lifecycleOwner = lifecycleOwner,
            previewView = previewView,
            imageCapture = imageCapture,
            analysisExecutor = analysisExecutor,
            lensFacing = lensFacing,
            onFrame = viewModel::analyze,
        )
    }

    // Pinch-to-zoom: scale the current zoom ratio, clamped to the camera's range.
    val transformableState = rememberTransformableState { zoomChange, _, _ ->
        val cam = camera ?: return@rememberTransformableState
        val zoomState = cam.cameraInfo.zoomState.value
        val current = zoomState?.zoomRatio ?: 1f
        val min = zoomState?.minZoomRatio ?: 1f
        val max = zoomState?.maxZoomRatio ?: 1f
        cam.cameraControl.setZoomRatio((current * zoomChange).coerceIn(min, max))
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .transformable(transformableState),
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { previewView },
        )

        DetectionOverlay(
            detections = detections,
            frameAspect = frameAspect,
            mirrorX = lensFacing == CameraSelector.LENS_FACING_FRONT,
            modifier = Modifier.fillMaxSize(),
        )

        // Flip between back and front (selfie) camera.
        FloatingActionButton(
            onClick = {
                lensFacing = if (lensFacing == CameraSelector.LENS_FACING_BACK) {
                    CameraSelector.LENS_FACING_FRONT
                } else {
                    CameraSelector.LENS_FACING_BACK
                }
            },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 24.dp, bottom = 32.dp),
        ) {
            Icon(Icons.Filled.Cameraswitch, contentDescription = "Changer de caméra")
        }

        ExtendedFloatingActionButton(
            onClick = {
                imageCapture.takePicture(
                    ContextCompat.getMainExecutor(context),
                    object : ImageCapture.OnImageCapturedCallback() {
                        override fun onCaptureSuccess(image: ImageProxy) {
                            val bitmap = image.toUprightBitmap()
                            image.close()
                            viewModel.describeScene(bitmap)
                        }

                        override fun onError(exception: ImageCaptureException) {
                            // ignored for the prototype
                        }
                    },
                )
            },
            icon = { Icon(Icons.Filled.PhotoCamera, contentDescription = null) },
            text = { Text("Décrire la scène") },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 32.dp),
        )
    }

    DescriptionSheet(state = description, onDismiss = viewModel::dismissDescription)
}

private suspend fun bindCamera(
    context: Context,
    lifecycleOwner: androidx.lifecycle.LifecycleOwner,
    previewView: PreviewView,
    imageCapture: ImageCapture,
    analysisExecutor: java.util.concurrent.ExecutorService,
    lensFacing: Int,
    onFrame: (ImageProxy) -> Unit,
): Camera {
    val provider = ProcessCameraProvider.getInstance(context).await()

    val preview = Preview.Builder().build().also {
        it.surfaceProvider = previewView.surfaceProvider
    }

    val analysis = ImageAnalysis.Builder()
        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
        .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
        .build()
        .also { it.setAnalyzer(analysisExecutor, onFrame) }

    val selector = CameraSelector.Builder().requireLensFacing(lensFacing).build()

    provider.unbindAll()
    return provider.bindToLifecycle(
        lifecycleOwner,
        selector,
        preview,
        analysis,
        imageCapture,
    )
}
