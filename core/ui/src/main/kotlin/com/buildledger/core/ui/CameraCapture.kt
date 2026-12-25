package com.buildledger.core.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.buildledger.core.designsystem.BlSpace
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.component.BlButton
import com.buildledger.core.designsystem.component.BlIcon
import com.buildledger.core.designsystem.component.BlText
import com.buildledger.core.designsystem.component.blClickable
import java.io.File

/**
 * In-app CameraX viewfinder with a shutter button. Captured JPEGs go to the app cache and are handed to [onCaptured];
 * nothing is written to the shared gallery. Requests the CAMERA permission on first use.
 */
@Composable
fun CameraCapture(modifier: Modifier = Modifier, onCaptured: (File) -> Unit, onError: (String) -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var granted by remember { mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    LaunchedEffect(Unit) { if (!granted) permission.launch(Manifest.permission.CAMERA) }
    if (!granted) {
        Column(modifier.background(BlTheme.colors.surface).padding(BlSpace.xl), horizontalAlignment = Alignment.CenterHorizontally) {
            BlIcon("photo_camera", size = 32.dp, tint = BlTheme.colors.onSurfaceSecondary)
            BlText("Camera permission is needed to take site photos. Photos stay on this device.", BlTheme.type.bodyMd, color = BlTheme.colors.onSurfaceSecondary, textAlign = TextAlign.Center)
            BlButton("Allow camera") { permission.launch(Manifest.permission.CAMERA) }
        }
        return
    }
    val capture = remember { ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build() }
    var busy by remember { mutableStateOf(false) }
    val previewView = remember { PreviewView(context).apply { scaleType = PreviewView.ScaleType.FILL_CENTER } }
    DisposableEffect(owner) {
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            val provider = future.get()
            val preview = Preview.Builder().build().also { it.surfaceProvider = previewView.surfaceProvider }
            runCatching {
                provider.unbindAll()
                provider.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, capture)
            }.onFailure { onError("Camera unavailable: ${it.message}") }
        }, ContextCompat.getMainExecutor(context))
        onDispose { runCatching { future.get().unbindAll() } }
    }
    Box(modifier.background(Color.Black)) {
        AndroidView({ previewView }, Modifier.fillMaxSize())
        Box(
            Modifier.align(Alignment.BottomCenter).padding(BlSpace.lg).size(72.dp).clip(CircleShape).border(4.dp, Color.White, CircleShape)
                .padding(6.dp).clip(CircleShape).background(if (busy) Color.Gray else BlTheme.colors.primary)
                .blClickable(enabled = !busy) {
                    busy = true
                    val dir = File(context.cacheDir, "camera").apply { mkdirs() }
                    val out = File(dir, "IMG_${System.currentTimeMillis()}.jpg")
                    capture.takePicture(ImageCapture.OutputFileOptions.Builder(out).build(), ContextCompat.getMainExecutor(context),
                        object : ImageCapture.OnImageSavedCallback {
                            override fun onImageSaved(r: ImageCapture.OutputFileResults) { busy = false; onCaptured(out) }
                            override fun onError(e: ImageCaptureException) { busy = false; onError(e.message ?: "Capture failed") }
                        })
                },
        )
    }
}
