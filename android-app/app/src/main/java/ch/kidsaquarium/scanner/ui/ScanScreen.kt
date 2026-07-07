package ch.kidsaquarium.scanner.ui

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import ch.kidsaquarium.scanner.AppViewModel
import ch.kidsaquarium.scanner.scan.LiveMarkerAnalyzer
import ch.kidsaquarium.scanner.scan.StabilityTracker
import java.io.File
import java.util.concurrent.Executors

/**
 * Live scanning screen: an ImageAnalysis use case runs marker detection on every
 * preview frame; when all 4 corners are stable for a few frames, a high-res
 * photo is captured automatically and fed into the full processing pipeline.
 * A manual shutter and a photo-picker import remain as fallbacks.
 */
@Composable
fun ScanScreen(vm: AppViewModel) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val mainExecutor = remember(context) { ContextCompat.getMainExecutor(context) }

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> hasCameraPermission = granted }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) permissionLauncher.launch(Manifest.permission.CAMERA)
    }

    val photoPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? -> uri?.let { vm.processPhoto(it) } }

    // ---------- live scan state ----------
    val quadFoundState = remember { mutableStateOf(false) }
    val candidateCountState = remember { mutableStateOf(0) }
    val capturingState = remember { mutableStateOf(false) }
    val warmingUpState = remember { mutableStateOf(true) }
    // 2s warm-up: ignore analysis right after the camera starts (or resumes after
    // a failed capture) so a phone already lying on the sheet doesn't insta-lock.
    val tracker = remember {
        StabilityTracker(requiredFrames = 4, maxMovementFraction = 0.025, warmUpMs = 2000)
    }

    val imageCapture = remember {
        ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
            .build()
    }

    fun takeStillPhoto(auto: Boolean) {
        if (vm.busy || capturingState.value) return
        capturingState.value = true
        android.util.Log.i("KidsAquarium", "capture: taking still photo (auto=$auto, stableFrames=${tracker.stableFrames})")
        val file = File.createTempFile("scan_", ".jpg", context.cacheDir)
        val options = ImageCapture.OutputFileOptions.Builder(file).build()
        imageCapture.takePicture(
            options,
            mainExecutor,
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                    vm.processPhoto(Uri.fromFile(file), auto = auto)
                    capturingState.value = false
                }

                override fun onError(exception: ImageCaptureException) {
                    capturingState.value = false
                    tracker.reset()
                    android.util.Log.e("KidsAquarium", "capture: ImageCapture failed (auto=$auto)", exception)
                    android.widget.Toast.makeText(
                        context,
                        "Foto fehlgeschlagen / capture failed: ${exception.message}",
                        android.widget.Toast.LENGTH_LONG,
                    ).show()
                }
            },
        )
    }

    val analyzer = remember {
        LiveMarkerAnalyzer { feedback ->
            mainExecutor.execute {
                if (vm.busy || capturingState.value) return@execute
                val steady = tracker.update(feedback.corners, feedback.width, feedback.height)
                warmingUpState.value = tracker.isWarmingUp
                if (tracker.isWarmingUp) {
                    // grace period: keep the dots off and the neutral banner up
                    quadFoundState.value = false
                    candidateCountState.value = 0
                } else {
                    quadFoundState.value = feedback.corners != null
                    candidateCountState.value = feedback.candidateCount
                    if (steady) takeStillPhoto(auto = true)
                }
            }
        }
    }
    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }

    // Pause analysis while capturing/processing; reset trackers when it resumes.
    LaunchedEffect(vm.busy, capturingState.value) {
        val active = !vm.busy && !capturingState.value
        analyzer.enabled = active
        if (active) {
            tracker.reset() // also restarts the 2s warm-up grace
            quadFoundState.value = false
            warmingUpState.value = true
        }
    }

    var cameraProvider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    DisposableEffect(Unit) {
        onDispose {
            cameraProvider?.unbindAll()
            analysisExecutor.shutdown()
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        if (hasCameraPermission) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    PreviewView(ctx).also { previewView ->
                        val future = ProcessCameraProvider.getInstance(ctx)
                        future.addListener({
                            try {
                                val provider = future.get()
                                cameraProvider = provider
                                val preview = Preview.Builder().build().also {
                                    it.setSurfaceProvider(previewView.surfaceProvider)
                                }
                                val analysis = ImageAnalysis.Builder()
                                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                    .setResolutionSelector(
                                        ResolutionSelector.Builder()
                                            .setResolutionStrategy(
                                                ResolutionStrategy(
                                                    Size(1280, 720),
                                                    ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER,
                                                )
                                            )
                                            .build()
                                    )
                                    .build()
                                    .also { it.setAnalyzer(analysisExecutor, analyzer) }
                                provider.unbindAll()
                                provider.bindToLifecycle(
                                    lifecycleOwner,
                                    CameraSelector.DEFAULT_BACK_CAMERA,
                                    preview,
                                    imageCapture,
                                    analysis,
                                )
                            } catch (_: Exception) {
                                // camera unavailable (e.g. emulator) — import still works
                            }
                        }, ContextCompat.getMainExecutor(ctx))
                    }
                },
            )

            CornerIndicators(found = quadFoundState.value)
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text("📷", fontSize = 56.sp)
                Text(
                    "Kamera-Erlaubnis nötig!\nCamera permission needed.",
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.titleMedium,
                )
                Spacer(Modifier.height(16.dp))
                Button(onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) }) {
                    Text("Erlauben / Allow")
                }
            }
        }

        // ---------- status banner ----------
        val statusText = when {
            vm.busy || capturingState.value -> "🪄 Verarbeite…\nProcessing…"
            !hasCameraPermission -> "📷 Kamera erlauben\nAllow the camera"
            warmingUpState.value -> "📄⏳ Richte die Kamera auf das Blatt\nPoint the camera at the sheet"
            quadFoundState.value -> "✋ Halte still!\nHold still!"
            candidateCountState.value > 0 -> "🔍 Suche die 4 Ecken…\nLooking for the 4 corners…"
            else -> "📄 Richte die Kamera auf das Blatt\nPoint the camera at the sheet"
        }
        Text(
            statusText,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .windowInsetsPadding(
                    WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
                )
                .padding(horizontal = 24.dp, vertical = 12.dp)
                .background(Color(0xE0053654), RoundedCornerShape(22.dp))
                .padding(horizontal = 22.dp, vertical = 14.dp),
            color = Color.White,
            textAlign = TextAlign.Center,
            fontSize = 21.sp,
            fontWeight = FontWeight.Bold,
            lineHeight = 28.sp,
        )

        // ---------- bottom controls ----------
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(
                    WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)
                )
                .fillMaxWidth()
                .padding(20.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Button(
                onClick = {
                    photoPicker.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                },
                modifier = Modifier
                    .weight(1f)
                    .height(80.dp),
                shape = MaterialTheme.shapes.extraLarge,
                colors = ButtonDefaults.buttonColors(containerColor = SeaGreen),
                enabled = !vm.busy && !capturingState.value,
            ) {
                Text("🖼\nImport", fontSize = 16.sp, textAlign = TextAlign.Center)
            }

            Button(
                onClick = { if (hasCameraPermission) takeStillPhoto(auto = false) },
                modifier = Modifier
                    .weight(2f)
                    .height(80.dp),
                shape = MaterialTheme.shapes.extraLarge,
                enabled = hasCameraPermission && !vm.busy && !capturingState.value,
            ) {
                if (vm.busy || capturingState.value) {
                    CircularProgressIndicator(modifier = Modifier.size(32.dp), color = Color.White)
                } else {
                    Text("📸  Foto!", fontSize = 24.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        if (vm.busy) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0x8801579B)),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = Color.White)
                    Spacer(Modifier.height(12.dp))
                    Text("Zaubere dein Tier… 🪄", color = Color.White, fontSize = 18.sp)
                }
            }
        }
    }
}

/**
 * Four corner dots overlaying the preview: they all flip to green with a check
 * as soon as the full marker quad is locked, translucent otherwise. (Honest
 * per-corner attribution isn't possible with cluttered scenes — neighbouring
 * sheets have markers too — so the dots light up together.)
 */
@Composable
private fun CornerIndicators(found: Boolean) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 24.dp, vertical = 8.dp),
    ) {
        val alignments = listOf(
            Alignment.TopStart, Alignment.TopEnd,
            Alignment.BottomStart, Alignment.BottomEnd,
        )
        for (i in 0 until 4) {
            val isFound = found
            val color by animateColorAsState(
                targetValue = if (isFound) Color(0xFF43D96B) else Color(0x55FFFFFF),
                label = "cornerDot$i",
            )
            Box(
                modifier = Modifier
                    .align(alignments[i])
                    .padding(
                        top = if (i < 2) 128.dp else 0.dp,
                        bottom = if (i >= 2) 116.dp else 0.dp,
                    )
                    .size(52.dp)
                    .background(color, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    if (isFound) "✓" else "◻",
                    color = if (isFound) Color.White else Color(0xCCFFFFFF),
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}
