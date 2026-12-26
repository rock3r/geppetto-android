// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.ui.scan

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.util.Log
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.compose.CameraXViewfinder
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceRequest
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.sebastiano.geppetto.app.R
import dev.sebastiano.geppetto.app.ui.UiText
import java.util.concurrent.Executors
import kotlinx.coroutines.awaitCancellation

/** Whether this device has a camera to scan with. */
fun canScan(context: Context): Boolean = context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)

private fun mayUseCamera(context: Context) = context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

/** Scans the code that Geppetto Helper shows on the Mac. [onRead] gets each code's text; it says what is wrong with it, or `null`. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScanScreen(onRead: (String) -> UiText?, onBack: () -> Unit) {
    val context = LocalContext.current
    var allowed by remember { mutableStateOf(mayUseCamera(context)) }
    var refused by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<UiText?>(null) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        allowed = granted
        refused = !granted
    }
    LaunchedEffect(Unit) { if (!allowed) ask.launch(Manifest.permission.CAMERA) }
    // The user can come back from Android's settings.
    LifecycleResumeEffect(Unit) {
        allowed = mayUseCamera(context)
        onPauseOrDispose {}
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.scan_title)) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back)) } },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).padding(horizontal = 16.dp).fillMaxSize(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(
                stringResource(R.string.scan_text),
                style = MaterialTheme.typography.bodyLarge,
            )
            val picture = Modifier.weight(1f).padding(bottom = 16.dp)
            when {
                allowed -> {
                    problem?.let { Text(it.text(), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.error) }
                    Camera(onText = { problem = onRead(it) }, onFailure = { problem = it }, modifier = picture)
                }
                refused -> CameraRefused(onOpenSettings = {
                    context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
                })
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun CameraRefused(onOpenSettings: () -> Unit) {
    Text(
        stringResource(R.string.scan_camera_refused),
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Button(onClick = onOpenSettings, shapes = ButtonDefaults.shapes(), modifier = Modifier.heightIn(min = 56.dp)) { Text(stringResource(R.string.scan_open_settings)) }
}

@Composable
private fun Camera(onText: (String) -> Unit, onFailure: (UiText) -> Unit, modifier: Modifier) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val currentOnText by rememberUpdatedState(onText)
    var request by remember { mutableStateOf<SurfaceRequest?>(null) }
    LaunchedEffect(owner) {
        val executor = Executors.newSingleThreadExecutor()
        val provider = try {
            ProcessCameraProvider.awaitInstance(context)
        } catch (error: Exception) {
            executor.shutdown()
            Log.w("Scan", "no camera", error)
            onFailure(UiText(R.string.scan_camera_failed, error.javaClass.simpleName))
            return@LaunchedEffect
        }
        val preview = Preview.Builder().build().apply { setSurfaceProvider { request = it } }
        val analysis = ImageAnalysis.Builder()
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            // The usual 640 × 480 is too coarse for a code with several addresses in it.
            .setResolutionSelector(
                ResolutionSelector.Builder()
                    .setResolutionStrategy(ResolutionStrategy(Size(1920, 1080), ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER))
                    .build(),
            )
            .build()
        val reader = QrReader()
        analysis.setAnalyzer(executor) { image ->
            val text = image.use { reader.read(it) }
            if (text != null) context.mainExecutor.execute { currentOnText(text) }
        }
        try {
            val camera = if (provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)) CameraSelector.DEFAULT_BACK_CAMERA else CameraSelector.DEFAULT_FRONT_CAMERA
            provider.bindToLifecycle(owner, camera, preview, analysis)
            awaitCancellation()
        } catch (error: IllegalArgumentException) {
            Log.w("Scan", "no usable camera", error)
            onFailure(UiText(R.string.scan_no_camera))
        } finally {
            provider.unbind(preview, analysis)
            executor.shutdown()
        }
    }
    Box(modifier.fillMaxSize().clip(RoundedCornerShape(28.dp)).background(Color.Black)) {
        request?.let { CameraXViewfinder(surfaceRequest = it, modifier = Modifier.fillMaxSize()) }
    }
}

/** The first plane of a camera picture is its brightness, one byte for each pixel. */
private fun QrReader.read(image: ImageProxy): String? {
    val plane = image.planes[0]
    val bytes = ByteArray(plane.rowStride * image.height)
    // The last row can end before its stride does.
    plane.buffer.rewind()
    plane.buffer.get(bytes, 0, minOf(bytes.size, plane.buffer.remaining()))
    return read(bytes, plane.rowStride, image.width, image.height)
}
