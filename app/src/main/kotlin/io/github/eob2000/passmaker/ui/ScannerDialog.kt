package io.github.eob2000.passmaker.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.eob2000.passmaker.pkpass.CodeReader
import io.github.eob2000.passmaker.pkpass.ReadCode
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** A full-screen camera that closes on the first code it reads. Frames stay in memory. */
@Composable
fun ScannerDialog(onRead: (ReadCode) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    fun granted() = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    var allowed by remember { mutableStateOf(granted()) }
    var refused by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        allowed = it
        refused = !it
    }
    LaunchedEffect(Unit) { if (!allowed) ask.launch(Manifest.permission.CAMERA) }
    // Back from system settings, where it may have been allowed.
    LifecycleResumeEffect(Unit) {
        allowed = granted()
        onPauseOrDispose { }
    }

    Dialog(onDismiss, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            if (allowed) {
                CameraView(onRead)
                Box(
                    Modifier.align(Alignment.Center).padding(40.dp).fillMaxWidth().aspectRatio(1f)
                        .border(3.dp, Color.White, RoundedCornerShape(24.dp)),
                )
            }
            Column(
                Modifier.align(if (allowed) Alignment.BottomCenter else Alignment.Center).safeDrawingPadding().padding(32.dp),
                Arrangement.spacedBy(16.dp),
                Alignment.CenterHorizontally,
            ) {
                if (allowed) {
                    Text("Hold the code inside the square", color = Color.White, textAlign = TextAlign.Center)
                } else if (refused) {
                    Text("PassMaker needs the camera to scan a code.", color = Color.White, textAlign = TextAlign.Center)
                    Button({
                        context.startActivity(
                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
                        )
                    }) { Text("Open settings") }
                }
            }
            IconButton(onDismiss, Modifier.align(Alignment.TopStart).safeDrawingPadding().padding(8.dp)) {
                Icon(Icons.Filled.Close, "Close", tint = Color.White)
            }
        }
    }
}

@Composable
private fun CameraView(onRead: (ReadCode) -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val latest by rememberUpdatedState(onRead)
    val worker = remember { Executors.newSingleThreadExecutor() }
    val controller = remember {
        val main = ContextCompat.getMainExecutor(context)
        val done = AtomicBoolean(false)
        LifecycleCameraController(context).apply {
            setEnabledUseCases(CameraController.IMAGE_ANALYSIS)
            imageAnalysisResolutionSelector = ResolutionSelector.Builder()
                .setResolutionStrategy(
                    ResolutionStrategy(android.util.Size(1280, 720), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER),
                ).build()
            imageAnalysisBackpressureStrategy = ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST
            setImageAnalysisAnalyzer(worker) { frame ->
                val code = frame.use { if (done.get()) null else CodeReader.readFrame(it.luma(), it.width, it.height) }
                if (code != null && done.compareAndSet(false, true)) main.execute { latest(code) }
            }
            initializationFuture.addListener({
                // A device with only a front camera still gets a scanner.
                if (runCatching { !hasCamera(CameraSelector.DEFAULT_BACK_CAMERA) }.getOrDefault(false)) {
                    cameraSelector = CameraSelector.DEFAULT_FRONT_CAMERA
                }
            }, main)
        }
    }
    DisposableEffect(owner) {
        runCatching { controller.bindToLifecycle(owner) }
        onDispose {
            controller.unbind()
            worker.shutdown()
        }
    }
    AndroidView({ PreviewView(it).apply { this.controller = controller } }, Modifier.fillMaxSize())
}

/** The brightness plane without the padding at the end of each row. */
private fun ImageProxy.luma(): ByteArray {
    val plane = planes[0]
    val out = ByteArray(width * height)
    for (y in 0 until height) {
        plane.buffer.position(y * plane.rowStride)
        plane.buffer.get(out, y * width, width)
    }
    return out
}
