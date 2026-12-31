package ru.pult.android.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import ru.pult.android.R
import ru.pult.android.pairing.QrDecoder
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Сканер QR-кода сопряжения внутри приложения (CameraX + ZXing).
 * Разрешение на камеру запрашивается здесь же; код возвращается сразу, как только распознан.
 * Фонарик и отмена — на экране.
 */
@Composable
fun QrScannerScreen(onResult: (String) -> Unit, onCancel: () -> Unit) {
    val context = LocalContext.current
    var granted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED,
        )
    }
    var refused by remember { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        granted = ok
        refused = !ok
    }
    LaunchedEffect(Unit) {
        if (!granted) permission.launch(Manifest.permission.CAMERA)
    }

    if (!granted) {
        PermissionState(
            refused = refused,
            onAllow = { permission.launch(Manifest.permission.CAMERA) },
            onCancel = onCancel,
        )
        return
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    val delivered = remember { AtomicBoolean(false) }
    val analyzer = remember { Executors.newSingleThreadExecutor() }
    var camera by remember { mutableStateOf<Camera?>(null) }
    var provider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    var torch by remember { mutableStateOf(false) }
    var cameraError by remember { mutableStateOf<String?>(null) }
    val bound = remember { AtomicBoolean(false) }

    LaunchedEffect(torch, camera) {
        camera?.cameraControl?.enableTorch(torch)
    }
    DisposableEffect(Unit) {
        onDispose {
            provider?.unbindAll()
            analyzer.shutdown()
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                PreviewView(ctx).apply { scaleType = PreviewView.ScaleType.FILL_CENTER }
            },
            update = { previewView ->
                // Привязка камеры один раз: update вызывается при каждой перерисовке.
                if (bound.compareAndSet(false, true)) {
                val future = ProcessCameraProvider.getInstance(previewView.context)
                future.addListener({
                    try {
                        val cameras = future.get()
                        provider = cameras
                        val preview = Preview.Builder().build().also {
                            it.surfaceProvider = previewView.surfaceProvider
                        }
                        val analysis = ImageAnalysis.Builder()
                            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                            .build()
                        analysis.setAnalyzer(analyzer) { image ->
                            try {
                                if (!delivered.get()) {
                                    val text = QrDecoder.decodeImage(image)
                                    if (text != null && delivered.compareAndSet(false, true)) {
                                        ContextCompat.getMainExecutor(previewView.context).execute { onResult(text) }
                                    }
                                }
                            } finally {
                                image.close()
                            }
                        }
                        cameras.unbindAll()
                        camera = cameras.bindToLifecycle(
                            lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis,
                        )
                    } catch (e: Exception) {
                        cameraError = e.message ?: "camera"
                    }
                }, ContextCompat.getMainExecutor(previewView.context))
                }
            },
        )

        // Рамка для кода по центру и подсказка над кнопками.
        Box(
            modifier = Modifier.align(Alignment.Center).size(260.dp)
                .border(3.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(16.dp)),

        )
        Column(
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .background(Color(0xCC000000)).padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = cameraError?.let { stringResource(R.string.scanner_camera_error, it) }
                    ?: stringResource(R.string.scanner_hint),
                color = Color.White,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = { torch = !torch }) {
                    Text(stringResource(if (torch) R.string.scanner_torch_off else R.string.scanner_torch_on))
                }
                TextButton(onClick = onCancel) {
                    Text(stringResource(R.string.scanner_cancel), color = Color.White)
                }
            }
        }
    }
}

/** Экран без разрешения на камеру: объяснение и повторный запрос. */
@Composable
private fun PermissionState(refused: Boolean, onAllow: () -> Unit, onCancel: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = stringResource(if (refused) R.string.scanner_permission_refused else R.string.scanner_permission_needed),
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(16.dp))
        Button(onClick = onAllow) { Text(stringResource(R.string.scanner_permission_allow)) }
        Spacer(Modifier.height(8.dp))
        TextButton(onClick = onCancel) { Text(stringResource(R.string.scanner_cancel)) }
    }
}
