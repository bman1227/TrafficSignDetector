package com.example.trafficsigndetector

import android.Manifest
import android.content.ContentValues
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.util.Log
import android.widget.Button
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.MediaStoreOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import android.os.Handler
import android.os.Looper
import androidx.camera.core.CameraEffect
import androidx.camera.core.UseCaseGroup
import androidx.camera.effects.OverlayEffect

class MainActivity : AppCompatActivity() {

    private lateinit var previewView: PreviewView
    private lateinit var overlayView: OverlayView

    private lateinit var btnCapture: Button
    private lateinit var btnRecord: Button

    private var detector: YOLODetector? = null
    private lateinit var cameraExecutor: ExecutorService

    private var imageCapture: ImageCapture? = null
    private var videoCapture: VideoCapture<Recorder>? = null
    private var recording: Recording? = null
    private var isRecording = false

    private val requiredPermissions = arrayOf(
        Manifest.permission.CAMERA,
        Manifest.permission.RECORD_AUDIO
    )

    private val permissionLauncher =
        registerForActivityResult(
            ActivityResultContracts.RequestMultiplePermissions()
        ) { permissions ->
            val allGranted = permissions.values.all { it }
            if (allGranted) {
                startCamera()
            } else {
                Toast.makeText(
                    this,
                    "Permissions required",
                    Toast.LENGTH_LONG
                ).show()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        previewView = findViewById(R.id.previewView)
        previewView.scaleType = PreviewView.ScaleType.FIT_CENTER
        overlayView = findViewById(R.id.overlayView)

        btnCapture = findViewById(R.id.btnCapture)
        btnRecord = findViewById(R.id.btnRecord)

        cameraExecutor = Executors.newSingleThreadExecutor()

        cameraExecutor.execute {
            detector = YOLODetector(context = this)
        }

        btnCapture.setOnClickListener {
            takePhoto()
        }

        btnRecord.setOnClickListener {
            if (recording != null || isRecording) {
                stopRecording()
            } else {
                startRecording()
            }
        }

        if (allPermissionsGranted()) {
            startCamera()
        } else {
            permissionLauncher.launch(requiredPermissions)
        }
    }

    private fun allPermissionsGranted(): Boolean {
        return requiredPermissions.all {
            ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
        }
    }

    private fun startCamera() {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(this)

        cameraProviderFuture.addListener({
            val cameraProvider = cameraProviderFuture.get()

            val preview = Preview.Builder().build().also {
                it.setSurfaceProvider(previewView.surfaceProvider)
            }

            imageCapture = ImageCapture.Builder().build()

            val recorder = Recorder.Builder()
                .setQualitySelector(QualitySelector.from(Quality.HD))
                .build()

            videoCapture = VideoCapture.withOutput(recorder)

            val imageAnalysis = ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()

            var lastFrameTime = System.nanoTime()

            imageAnalysis.setAnalyzer(cameraExecutor) { imageProxy ->
                val currentDetector = detector
                if (currentDetector == null) {
                    imageProxy.close()
                    return@setAnalyzer
                }

                currentDetector.detect(imageProxy) { detections, imgWidth, imgHeight ->
                    val now = System.nanoTime()
                    val fps = 1_000_000_000f / (now - lastFrameTime).coerceAtLeast(1L)
                    lastFrameTime = now

                    runOnUiThread {
                        overlayView.updateFPS(fps)
                        overlayView.setResults(detections, imgWidth, imgHeight)
                    }

                    imageProxy.close()
                }
            }

            val overlayEffect = OverlayEffect(
                CameraEffect.VIDEO_CAPTURE,
                0, // Queue depth (0 = synchronous frame-matched drawing)
                Handler(Looper.getMainLooper())
            ) { error ->
                Log.e("OVERLAY_EFFECT", "OverlayEffect error", error)
            }

            overlayEffect.setOnDrawListener { frame ->
                val canvas = frame.overlayCanvas
                canvas.drawColor(android.graphics.Color.TRANSPARENT, android.graphics.PorterDuff.Mode.CLEAR)

                // Match OverlayView's coordinate space to the video frame buffer
                if (overlayView.width > 0 && overlayView.height > 0) {
                    val scaleX = canvas.width.toFloat() / overlayView.width
                    val scaleY = canvas.height.toFloat() / overlayView.height
                    canvas.save()
                    canvas.scale(scaleX, scaleY)
                    overlayView.draw(canvas)
                    canvas.restore()
                }
                true
            }

            val useCaseGroup = UseCaseGroup.Builder()
                .addUseCase(preview)
                .addUseCase(imageAnalysis)
                .addUseCase(videoCapture!!)
                .addEffect(overlayEffect)
                .build()

            try {
                cameraProvider.unbindAll()

                cameraProvider.bindToLifecycle(
                    this,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    useCaseGroup
                )
            } catch (exc: Exception) {
                Log.e("CAMERA_ERROR", "Camera startup failed", exc)
                Toast.makeText(
                    this,
                    "Camera startup failed: ${exc.message}",
                    Toast.LENGTH_LONG
                ).show()
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun takePhoto() {
        val cameraBitmap = previewView.bitmap ?: return

        val combinedBitmap = Bitmap.createBitmap(
            cameraBitmap.width,
            cameraBitmap.height,
            Bitmap.Config.ARGB_8888
        )

        val canvas = Canvas(combinedBitmap)
        canvas.drawBitmap(cameraBitmap, 0f, 0f, null)
        overlayView.draw(canvas)

        val fileName = "IMG_${System.currentTimeMillis()}.jpg"

        val contentValues = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
        }

        cameraExecutor.execute {
            val uri = contentResolver.insert(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                contentValues
            )

            if (uri != null) {
                contentResolver.openOutputStream(uri)?.use { out ->
                    combinedBitmap.compress(Bitmap.CompressFormat.JPEG, 95, out)
                }
                runOnUiThread {
                    Toast.makeText(this, "Photo with Predictions Saved", Toast.LENGTH_SHORT).show()
                }
            } else {
                runOnUiThread {
                    Toast.makeText(this, "Failed to save photo", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun startRecording() {
        val capture = videoCapture ?: return
        if (recording != null || isRecording) return

        isRecording = true
        btnRecord.isEnabled = false

        val name = "TrafficSign_${System.currentTimeMillis()}.mp4"
        val contentValues = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/TrafficSignDetector")
            }
        }

        val mediaStoreOutput = MediaStoreOutputOptions.Builder(
            contentResolver,
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        ).setContentValues(contentValues).build()

        recording = capture.output
            .prepareRecording(this, mediaStoreOutput)
            .start(ContextCompat.getMainExecutor(this)) { event ->
                when (event) {
                    is VideoRecordEvent.Start -> {
                        btnRecord.isEnabled = true
                        btnRecord.text = "Stop Recording"
                    }
                    is VideoRecordEvent.Finalize -> {
                        isRecording = false
                        recording = null
                        btnRecord.isEnabled = true
                        btnRecord.text = "Record"

                        if (event.hasError()) {
                            Log.e("VideoRecord", "Recording failed: ${event.error}", event.cause)
                        } else {
                            Toast.makeText(
                                this,
                                "Saved: ${event.outputResults.outputUri}",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                }
            }
    }

    private fun stopRecording() {
        btnRecord.isEnabled = false
        recording?.stop()
    }

    override fun onDestroy() {
        super.onDestroy()
        cameraExecutor.shutdown()
        detector?.close()
    }
}