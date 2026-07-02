package com.camcam.ui

import android.content.Context
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import kotlinx.coroutines.guava.await
import java.util.concurrent.Executors

@Composable
fun CameraScreen(viewModel: CameraViewModel) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val detections by viewModel.detections.collectAsState()
    val frameAspect by viewModel.frameAspect.collectAsState()
    val description by viewModel.description.collectAsState()
    val inferenceMs by viewModel.inferenceMs.collectAsState()
    val labelsVisible by viewModel.labelsVisible.collectAsState()
    val confThreshold by viewModel.confThreshold.collectAsState()
    val speakEnabled by viewModel.speakEnabled.collectAsState()
    val history by viewModel.history.collectAsState()

    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    DisposableEffect(Unit) {
        onDispose { analysisExecutor.shutdown() }
    }
    val imageCapture = remember { ImageCapture.Builder().build() }
    val previewView = remember {
        PreviewView(context).apply { scaleType = PreviewView.ScaleType.FIT_CENTER }
    }

    var lensFacing by remember { mutableIntStateOf(viewModel.initialLensFacing) }
    var camera by remember { mutableStateOf<Camera?>(null) }
    var zoomRatio by remember { mutableFloatStateOf(1f) }
    var torchOn by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var showHistory by remember { mutableStateOf(false) }

    // Re-bind whenever the selected camera changes; keep the Camera for zoom/torch/focus.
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
        zoomRatio = camera?.cameraInfo?.zoomState?.value?.zoomRatio ?: 1f
    }

    // Pinch-to-zoom: scale the current zoom ratio, clamped to the camera's range.
    val transformableState = rememberTransformableState { zoomChange, _, _ ->
        val cam = camera ?: return@rememberTransformableState
        val zoomState = cam.cameraInfo.zoomState.value
        val current = zoomState?.zoomRatio ?: 1f
        val min = zoomState?.minZoomRatio ?: 1f
        val max = zoomState?.maxZoomRatio ?: 1f
        val next = (current * zoomChange).coerceIn(min, max)
        cam.cameraControl.setZoomRatio(next)
        zoomRatio = next
    }

    val hasFlash = camera?.cameraInfo?.hasFlashUnit() == true

    Box(
        modifier = Modifier
            .fillMaxSize()
            .transformable(transformableState)
            .pointerInput(Unit) {
                // Tap-to-focus on the tapped point.
                detectTapGestures { offset ->
                    val cam = camera ?: return@detectTapGestures
                    val point = previewView.meteringPointFactory
                        .createPoint(offset.x, offset.y)
                    cam.cameraControl.startFocusAndMetering(
                        FocusMeteringAction.Builder(point).build()
                    )
                }
            },
    ) {
        AndroidView(modifier = Modifier.fillMaxSize(), factory = { previewView })

        DetectionOverlay(
            detections = detections,
            frameAspect = frameAspect,
            mirrorX = lensFacing == CameraSelector.LENS_FACING_FRONT,
            showLabels = labelsVisible,
            modifier = Modifier.fillMaxSize(),
        )

        // Inference time chip (top-start). On n'affiche que la durée mesurée : le débit
        // réel dépend aussi de la cadence caméra, "1000/ms" serait trompeur.
        if (inferenceMs > 0) {
            Pill(
                text = "${inferenceMs} ms",
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(16.dp),
            )
        }

        // Zoom ratio chip (top-center), only when zoomed in.
        if (zoomRatio > 1.05f) {
            Pill(
                text = "%.1f×".format(zoomRatio),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(16.dp),
            )
        }

        // Top-end: settings + history.
        Column(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SmallFloatingActionButton(onClick = { showSettings = true }) {
                Icon(Icons.Filled.Tune, contentDescription = "Réglages")
            }
            SmallFloatingActionButton(onClick = { showHistory = true }) {
                Icon(Icons.Filled.History, contentDescription = "Historique")
            }
        }

        // Bottom-end: torch (back camera only) + camera switch.
        Column(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 24.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (hasFlash) {
                SmallFloatingActionButton(onClick = {
                    torchOn = !torchOn
                    camera?.cameraControl?.enableTorch(torchOn)
                }) {
                    Icon(
                        if (torchOn) Icons.Filled.FlashOn else Icons.Filled.FlashOff,
                        contentDescription = "Torche",
                    )
                }
            }
            FloatingActionButton(onClick = {
                torchOn = false
                lensFacing = if (lensFacing == CameraSelector.LENS_FACING_BACK) {
                    CameraSelector.LENS_FACING_FRONT
                } else {
                    CameraSelector.LENS_FACING_BACK
                }
                viewModel.rememberLensFacing(lensFacing)
            }) {
                Icon(Icons.Filled.Cameraswitch, contentDescription = "Changer de caméra")
            }
        }

        ExtendedFloatingActionButton(
            onClick = {
                imageCapture.takePicture(
                    ContextCompat.getMainExecutor(context),
                    object : ImageCapture.OnImageCapturedCallback() {
                        override fun onCaptureSuccess(image: ImageProxy) {
                            // Le VM prend possession du proxy et décode hors main thread.
                            viewModel.describeScene(image)
                        }

                        override fun onError(exception: ImageCaptureException) {
                            viewModel.captureFailed()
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

    DescriptionSheet(
        state = description,
        onDismiss = viewModel::dismissDescription,
        onReplay = viewModel::replayCurrentDescription,
    )

    if (showSettings) {
        SettingsSheet(
            confThreshold = confThreshold,
            labelsVisible = labelsVisible,
            speakEnabled = speakEnabled,
            onConfThreshold = viewModel::setConfThreshold,
            onConfThresholdDone = viewModel::persistConfThreshold,
            onLabelsVisible = viewModel::setLabelsVisible,
            onSpeakEnabled = viewModel::setSpeakEnabled,
            onDismiss = { showSettings = false },
        )
    }

    if (showHistory) {
        HistorySheet(
            history = history,
            onSpeak = viewModel::speakText,
            onClear = viewModel::clearHistory,
            onDismiss = { showHistory = false },
        )
    }
}

/** Small translucent rounded label for HUD chips (FPS, zoom). */
@Composable
private fun Pill(text: String, modifier: Modifier = Modifier) {
    Surface(
        color = Color(0xAA000000),
        contentColor = Color.White,
        shape = RoundedCornerShape(50),
        modifier = modifier,
    ) {
        Text(
            text = text,
            fontSize = 13.sp,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
        )
    }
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
