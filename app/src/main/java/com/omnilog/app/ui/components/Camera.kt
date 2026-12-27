package com.omnilog.app.ui.components

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.compose.CameraXViewfinder
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceRequest
import androidx.camera.core.UseCase
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.omnilog.app.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation
import java.util.concurrent.Executors

/** Full-size camera picture with [useCase] attached. Asks for the camera permission first. */
@Composable
fun CameraPreview(useCase: UseCase, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    fun check() = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    var granted by remember { mutableStateOf(check()) }
    var denied by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it; denied = !it }
    LaunchedEffect(Unit) { if (!granted) launcher.launch(Manifest.permission.CAMERA) }
    LifecycleResumeEffect(Unit) { granted = check(); onPauseOrDispose { } }

    Box(modifier, Alignment.Center) {
        when {
            granted -> BoundCamera(useCase)
            denied -> Column(Modifier.padding(40.dp), Arrangement.spacedBy(16.dp), Alignment.CenterHorizontally) {
                Text(stringResource(R.string.camera_denied), color = Color.White, textAlign = TextAlign.Center)
                Button({
                    context.startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
                    )
                }) { Text(stringResource(R.string.open_settings)) }
            }
        }
    }
}

@Composable
private fun BoundCamera(useCase: UseCase) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var request by remember { mutableStateOf<SurfaceRequest?>(null) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(useCase, owner) {
        val preview = Preview.Builder().build().apply { setSurfaceProvider { request = it } }
        var provider: ProcessCameraProvider? = null
        try {
            provider = ProcessCameraProvider.awaitInstance(context)
            provider.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, useCase)
            awaitCancellation()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("Camera", "Could not open the camera", e)
            failed = true
        } finally {
            provider?.unbind(preview, useCase)
        }
    }
    if (failed) Text(stringResource(R.string.camera_failed), Modifier.padding(40.dp), Color.White, textAlign = TextAlign.Center)
    else request?.let { CameraXViewfinder(it, Modifier.fillMaxSize()) }
}

/** Camera that calls [onScanned] once with the first product barcode it sees. */
@androidx.annotation.OptIn(ExperimentalGetImage::class)
@Composable
fun BarcodeCamera(onScanned: (String) -> Unit, modifier: Modifier = Modifier) {
    val callback by rememberUpdatedState(onScanned)
    val analysis = remember {
        ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
    }
    DisposableEffect(analysis) {
        val executor = Executors.newSingleThreadExecutor()
        val scanner = BarcodeScanning.getClient(
            BarcodeScannerOptions.Builder()
                .setBarcodeFormats(Barcode.FORMAT_EAN_13, Barcode.FORMAT_EAN_8, Barcode.FORMAT_UPC_A, Barcode.FORMAT_UPC_E)
                .build(),
        )
        var done = false
        analysis.setAnalyzer(executor) { proxy ->
            val media = proxy.image
            if (media == null || done) {
                proxy.close()
                return@setAnalyzer
            }
            scanner.process(InputImage.fromMediaImage(media, proxy.imageInfo.rotationDegrees))
                .addOnSuccessListener { codes ->
                    val code = codes.firstNotNullOfOrNull { it.rawValue }
                    if (code != null && !done) {
                        done = true
                        callback(code)
                    }
                }
                .addOnCompleteListener { proxy.close() }
        }
        onDispose {
            analysis.clearAnalyzer()
            scanner.close()
            executor.shutdown()
        }
    }
    CameraPreview(analysis, modifier)
}
