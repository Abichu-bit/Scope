package com.scope.camera

import android.Manifest
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.RectF
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.MediaStore
import android.view.ScaleGestureDetector
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Observer
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.objects.ObjectDetection
import com.google.mlkit.vision.objects.defaults.ObjectDetectorOptions
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.max

class MainActivity : AppCompatActivity() {
    private lateinit var previewView: PreviewView
    private lateinit var overlay: CameraOverlay
    private lateinit var cameraProvider: ProcessCameraProvider
    private var activeCamera: androidx.camera.core.Camera? = null
    private var imageCapture: ImageCapture? = null
    private var imageAnalysis: ImageAnalysis? = null
    private var frontCamera = false
    private var flashEnabled = false
    private var lastAnalysisAt = 0L
    private var lastSavedUri: Uri? = null
    private var customTarget: RectF? = null
    private var exposureIndex = 0
    private val timerHandler = Handler(Looper.getMainLooper())
    private val cameraExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private val detector by lazy {
        ObjectDetection.getClient(
            ObjectDetectorOptions.Builder()
                .setDetectorMode(ObjectDetectorOptions.STREAM_MODE)
                .enableMultipleObjects()
                .build()
        )
    }

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) startCameraProvider()
            else {
                overlay.cameraReady = false
                overlay.cameraError = "Camera permission is off"
                overlay.message = "Allow camera access in Settings"
                overlay.invalidate()
            }
        }

    private val importPhoto =
        registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            if (uri != null) openEditor(uri)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.BLACK
        window.navigationBarColor = android.graphics.Color.BLACK
        window.decorView.systemUiVisibility = 0

        val root = FrameLayout(this).apply { setBackgroundColor(android.graphics.Color.BLACK) }
        previewView = PreviewView(this).apply {
            // TextureView-based rendering is more reliable underneath a custom overlay.
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
            setBackgroundColor(android.graphics.Color.BLACK)
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        overlay = CameraOverlay(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        root.addView(previewView)
        root.addView(overlay)
        setContentView(root)

        overlay.onAction = ::handleAction
        overlay.onFocus = ::focusAt
        overlay.onManualFrame = { frame ->
            customTarget = frame
            overlay.guidanceEnabled = true
            overlay.setDetectedSubject(frame, "Your frame · finding the subject")
            overlay.invalidate()
        }

        val scaleDetector = ScaleGestureDetector(this,
            object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                override fun onScale(detector: ScaleGestureDetector): Boolean {
                    val current = activeCamera?.cameraInfo?.zoomState?.value?.zoomRatio ?: 1f
                    applyZoom(current * detector.scaleFactor)
                    return true
                }
            })
        overlay.scaleDetector = scaleDetector

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED) {
            previewView.post { startCameraProvider() }
        } else {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    private fun startCameraProvider() {
        if (isFinishing || isDestroyed) return
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            try {
                cameraProvider = future.get()
                bindCamera()
            } catch (error: Exception) {
                showCameraError("Camera could not start: " + (error.localizedMessage ?: "unknown error"))
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun bindCamera() {
        if (!::cameraProvider.isInitialized || !::previewView.isInitialized) return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) !=
            PackageManager.PERMISSION_GRANTED) {
            showCameraError("Camera permission is required")
            return
        }

        val lens = if (frontCamera) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
        try {
            if (!cameraProvider.hasCamera(lens)) {
                if (frontCamera) {
                    frontCamera = false
                    overlay.frontCamera = false
                    showCameraError("Front camera is unavailable on this device")
                } else showCameraError("Back camera is unavailable on this device")
                return
            }

            val rotation = previewView.display?.rotation ?: windowManager.defaultDisplay.rotation
            val preview = Preview.Builder()
                .setTargetRotation(rotation)
                .build()
            preview.setSurfaceProvider(previewView.surfaceProvider)

            val ratio = when (overlay.ratioIndex) {
                1 -> Rational(4, 5)
                2 -> Rational(1, 1)
                3 -> Rational(9, 16)
                else -> Rational(3, 4)
            }
            val capture = ImageCapture.Builder()
                .setTargetRotation(rotation)
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                .setTargetAspectRatio(if (overlay.ratioIndex == 3) AspectRatio.RATIO_16_9 else AspectRatio.RATIO_4_3)
                .build()
            capture.flashMode = if (flashEnabled) ImageCapture.FLASH_MODE_ON else ImageCapture.FLASH_MODE_OFF

            val analysis = ImageAnalysis.Builder()
                .setTargetRotation(rotation)
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
            analysis.setAnalyzer(cameraExecutor, ::analyzeFrame)

            cameraProvider.unbindAll()
            activeCamera = cameraProvider.bindToLifecycle(this, lens, preview, capture, analysis)
            imageCapture = capture
            imageAnalysis = analysis
            overlay.cameraError = null
            overlay.cameraReady = false
            overlay.frontCamera = frontCamera
            overlay.flashEnabled = flashEnabled
            overlay.guidanceEnabled = true
            overlay.message = "Point at something interesting"
            activeCamera?.cameraInfo?.zoomState?.observe(this, Observer { state ->
                if (state != null) overlay.setZoomRange(
                    state.minZoomRatio, state.maxZoomRatio, state.zoomRatio
                )
            })
            previewView.previewStreamState.removeObservers(this)
            previewView.previewStreamState.observe(this, Observer { state ->
                if (state == PreviewView.StreamState.STREAMING) {
                    overlay.cameraReady = true
                    overlay.cameraError = null
                    if (overlay.message == "Starting camera…" || overlay.message == "Point at something interesting") {
                        overlay.message = "Point at something interesting"
                    }
                } else if (state == PreviewView.StreamState.IDLE) {
                    overlay.cameraReady = false
                }
                overlay.invalidate()
            })
            overlay.invalidate()
        } catch (error: Exception) {
            // If the device cannot run analysis together with capture, keep the camera usable.
            try {
                cameraProvider.unbindAll()
                val preview = Preview.Builder().setTargetRotation(
                    previewView.display?.rotation ?: 0
                ).build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
                val capture = ImageCapture.Builder()
                    .setTargetRotation(previewView.display?.rotation ?: 0)
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                    .setTargetAspectRatio(AspectRatio.RATIO_4_3)
                    .build()
                activeCamera = cameraProvider.bindToLifecycle(this, lens, preview, capture)
                imageCapture = capture
                imageAnalysis = null
                overlay.cameraError = null
                overlay.cameraReady = true
                overlay.guidanceEnabled = false
                overlay.message = "Live camera · smart framing unavailable"
                Toast.makeText(this, "Live camera ready. Smart scan is unavailable on this camera configuration.", Toast.LENGTH_LONG).show()
            } catch (fallbackError: Exception) {
                showCameraError("Camera error: " + (fallbackError.localizedMessage ?: error.localizedMessage ?: "unknown"))
            }
        }
    }

    @androidx.camera.core.ExperimentalGetImage
    private fun analyzeFrame(proxy: ImageProxy) {
        val now = SystemClock.elapsedRealtime()
        if (!overlay.guidanceEnabled || now - lastAnalysisAt < 280L || proxy.image == null) {
            proxy.close()
            return
        }
        lastAnalysisAt = now
        val mediaImage = proxy.image
        val rotation = proxy.imageInfo.rotationDegrees
        val input = try { InputImage.fromMediaImage(mediaImage!!, rotation) }
        catch (_: Exception) { proxy.close(); return }

        try {
            detector.process(input)
                .addOnSuccessListener { objects ->
                    val selected = objects
                        .filter { it.boundingBox.width() > 18 && it.boundingBox.height() > 18 }
                        .maxByOrNull { it.boundingBox.width().toLong() * it.boundingBox.height().toLong() }
                    val box = selected?.boundingBox
                    val viewBox = if (box != null) mapDetectionToPreview(
                        box.left.toFloat(), box.top.toFloat(), box.right.toFloat(), box.bottom.toFloat(),
                        if (rotation % 180 == 0) proxy.width else proxy.height,
                        if (rotation % 180 == 0) proxy.height else proxy.width
                    ) else null
                    val targetFrame = customTarget
                    val hint = when {
                        viewBox == null -> "Scanning the scene · move slowly"
                        targetFrame != null -> customFrameHint(viewBox, targetFrame)
                        else -> compositionHint(viewBox)
                    }
                    runOnUiThread {
                        if (!isFinishing && !isDestroyed && overlay.guidanceEnabled) {
                            overlay.setDetectedSubject(targetFrame ?: viewBox, hint)
                        }
                    }
                }
                .addOnFailureListener {
                    runOnUiThread {
                        if (!isFinishing && !isDestroyed) overlay.message = "Finding the frame…"
                    }
                }
                .addOnCompleteListener { proxy.close() }
        } catch (_: Exception) {
            proxy.close()
        }
    }

    private fun mapDetectionToPreview(
        left: Float, top: Float, right: Float, bottom: Float, imageWidth: Int, imageHeight: Int
    ): RectF? {
        val vw = previewView.width.toFloat()
        val vh = previewView.height.toFloat()
        if (vw <= 0f || vh <= 0f || imageWidth <= 0 || imageHeight <= 0) return null
        // PreviewView uses FILL_CENTER; mirror its center-crop transform for detector coordinates.
        val scale = max(vw / imageWidth, vh / imageHeight)
        val offsetX = (vw - imageWidth * scale) / 2f
        val offsetY = (vh - imageHeight * scale) / 2f
        return RectF(
            (left * scale + offsetX).coerceIn(0f, vw),
            (top * scale + offsetY).coerceIn(0f, vh),
            (right * scale + offsetX).coerceIn(0f, vw),
            (bottom * scale + offsetY).coerceIn(0f, vh)
        )
    }

    private fun compositionHint(box: RectF): String {
        val targetX = previewView.width * .64f
        val targetY = previewView.height * .36f
        val dx = box.centerX() - targetX
        val dy = box.centerY() - targetY
        if (abs(dy) > previewView.height * .10f) return if (dy > 0) "Move your phone up" else "Move your phone down"
        if (abs(dx) > previewView.width * .12f) return if (dx < 0) "Move your phone right" else "Move your phone left"
        if (box.width() < previewView.width * .16f) return "Try a little more zoom"
        if (box.width() > previewView.width * .70f) return "Take a step back"
        return "Hold steady · ready to shoot"
    }

    private fun customFrameHint(subject: RectF, target: RectF): String {
        val dx = subject.centerX() - target.centerX()
        val dy = subject.centerY() - target.centerY()
        if (abs(dx) > target.width() * .16f) return if (dx < 0) "Move phone right" else "Move phone left"
        if (abs(dy) > target.height() * .16f) return if (dy > 0) "Move phone up" else "Move phone down"
        return "Hold steady · ready to shoot"
    }

    private fun focusAt(x: Float, y: Float) {
        if (!overlay.cameraReady) return
        try {
            val point = previewView.meteringPointFactory.createPoint(x, y)
            activeCamera?.cameraControl?.startFocusAndMetering(
                FocusMeteringAction.Builder(point).build()
            )
            overlay.message = "Focus locked"
            overlay.invalidate()
        } catch (_: Exception) { }
    }

    private fun applyZoom(value: Float) {
        val state = activeCamera?.cameraInfo?.zoomState?.value ?: return
        val target = value.coerceIn(state.minZoomRatio, state.maxZoomRatio)
        activeCamera?.cameraControl?.setZoomRatio(target)
        overlay.setZoomValue(target)
    }

    private fun handleAction(action: String) {
        when {
            action.startsWith("zoom:") -> applyZoom(action.substringAfter(":").toFloatOrNull() ?: 1f)
            action == "ratio" -> {
                overlay.ratioIndex = (overlay.ratioIndex + 1) % 4
                overlay.invalidate()
                bindCamera()
            }
            action == "manual" -> {
                overlay.menuOpen = false
                overlay.exposureOpen = !overlay.exposureOpen
                overlay.invalidate()
            }
            action == "more" -> {
                overlay.exposureOpen = false
                overlay.menuOpen = !overlay.menuOpen
                overlay.invalidate()
            }
            action == "grid" -> {
                overlay.gridEnabled = !overlay.gridEnabled
                overlay.menuOpen = false
                overlay.invalidate()
            }
            action == "flash" -> {
                val hasFlash = activeCamera?.cameraInfo?.hasFlashUnit() == true
                if (!hasFlash) Toast.makeText(this, "Flash is not available on this camera", Toast.LENGTH_SHORT).show()
                else {
                    flashEnabled = !flashEnabled
                    imageCapture?.flashMode = if (flashEnabled) ImageCapture.FLASH_MODE_ON else ImageCapture.FLASH_MODE_OFF
                    overlay.flashEnabled = flashEnabled
                }
                overlay.menuOpen = false
                overlay.invalidate()
            }
            action == "timer" -> {
                overlay.timerSeconds = when (overlay.timerSeconds) { 0 -> 3; 3 -> 10; else -> 0 }
                overlay.menuOpen = false
                overlay.invalidate()
            }
            action == "import" -> { overlay.menuOpen = false; importPhoto.launch("image/*") }
            action == "gallery" -> {
                startActivity(Intent(this, PhotoLibraryActivity::class.java))
            }
            action == "flip" -> {
                frontCamera = !frontCamera
                overlay.frontCamera = frontCamera
                overlay.setDetectedSubject(null, "Switching camera…")
                bindCamera()
            }
            action == "capture" -> capturePhoto()
            action == "scan" -> {
                overlay.guidanceEnabled = !overlay.guidanceEnabled
                if (!overlay.guidanceEnabled) customTarget = null
                overlay.setDetectedSubject(null, if (overlay.guidanceEnabled) "Scanning the scene" else "Smart framing paused")
                overlay.invalidate()
            }
            action == "manualFrame" -> {
                overlay.menuOpen = false
                overlay.exposureOpen = false
                overlay.manualFrameMode = true
                overlay.message = "Draw a frame around your subject"
                overlay.invalidate()
            }
            action == "retry" -> startCameraProvider()
            action == "exposure+" -> adjustExposure(1)
            action == "exposure-" -> adjustExposure(-1)
            action == "dismiss" -> { overlay.menuOpen = false; overlay.exposureOpen = false; overlay.invalidate() }
        }
    }

    private fun adjustExposure(delta: Int) {
        val state = activeCamera?.cameraInfo?.exposureState ?: return
        val range = state.exposureCompensationRange
        exposureIndex = (exposureIndex + delta).coerceIn(range.lower, range.upper)
        activeCamera?.cameraControl?.setExposureCompensationIndex(exposureIndex)
        overlay.message = "Exposure " + (exposureIndex * state.exposureCompensationStep.toFloat()).let {
            String.format(Locale.US, "%+.1f EV", it)
        }
        overlay.invalidate()
    }

    private fun capturePhoto() {
        val capture = imageCapture ?: return
        if (!overlay.cameraReady) {
            Toast.makeText(this, "Camera is not ready yet", Toast.LENGTH_SHORT).show()
            return
        }
        if (overlay.timerSeconds > 0) {
            val seconds = overlay.timerSeconds
            overlay.message = "Taking photo in " + seconds + "…"
            overlay.invalidate()
            timerHandler.postDelayed({ takePhotoNow(capture) }, seconds * 1000L)
        } else takePhotoNow(capture)
    }

    private fun takePhotoNow(capture: ImageCapture) {
        val name = "SCOPE_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            if (android.os.Build.VERSION.SDK_INT >= 29) put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/SCOPE")
        }
        val output = ImageCapture.OutputFileOptions.Builder(
            contentResolver, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values
        ).build()
        capture.flashMode = if (flashEnabled) ImageCapture.FLASH_MODE_ON else ImageCapture.FLASH_MODE_OFF
        capture.takePicture(output, ContextCompat.getMainExecutor(this),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(result: ImageCapture.OutputFileResults) {
                    val uri = result.savedUri
                    if (uri != null) {
                        lastSavedUri = uri
                        openEditor(uri)
                    } else {
                        Toast.makeText(this@MainActivity, "Photo saved to Pictures/SCOPE", Toast.LENGTH_SHORT).show()
                    }
                }
                override fun onError(exception: ImageCaptureException) {
                    Toast.makeText(this@MainActivity,
                        "Capture failed: " + (exception.localizedMessage ?: "unknown error"),
                        Toast.LENGTH_LONG).show()
                }
            })
    }

    private fun openEditor(uri: Uri) {
        startActivity(Intent(this, PhotoEditorActivity::class.java).putExtra(PhotoEditorActivity.EXTRA_URI, uri.toString()))
    }

    private fun showCameraError(message: String) {
        overlay.cameraReady = false
        overlay.cameraError = message
        overlay.message = "Camera unavailable"
        overlay.invalidate()
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        // Kept for OEM permission flows that return through the legacy callback.
        if (requestCode == 42 && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) startCameraProvider()
    }

    override fun onDestroy() {
        timerHandler.removeCallbacksAndMessages(null)
        imageAnalysis?.clearAnalyzer()
        cameraExecutor.shutdown()
        try { detector.close() } catch (_: Exception) { }
        super.onDestroy()
    }
}
