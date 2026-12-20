package com.example.trafficsigndetector

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.util.Log
import androidx.camera.core.ImageProxy
import org.tensorflow.lite.Interpreter
import org.tensorflow.lite.support.common.FileUtil
import java.io.BufferedReader
import java.io.InputStreamReader
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

class YOLODetector(
    private val context: Context,
    private val modelAssetName: String = "yolov8_vest.tflite" // <-- Verify exact filename in app/src/main/assets/
) {

    private lateinit var interpreter: Interpreter
    private var labels = mutableListOf<String>()

    private val inputSize = 640
    private val confidenceThreshold = 0.10f
    private val iouThreshold = 0.45f

    private var isInputNCHW = true
    private var isOutputTransposed = false
    private var numChannels = 0
    private var numPredictions = 0

    // Reusable buffers to avoid per-frame GC spikes
    private val inputBuffer: ByteBuffer = ByteBuffer
        .allocateDirect(1 * 3 * inputSize * inputSize * 4)
        .order(ByteOrder.nativeOrder())
    private val pixelBuffer = IntArray(inputSize * inputSize)

    // Reusable letterbox canvas & paint (YOLO standard gray 114,114,114)
    private val letterboxBitmap: Bitmap =
        Bitmap.createBitmap(inputSize, inputSize, Bitmap.Config.ARGB_8888)
    private val letterboxCanvas = Canvas(letterboxBitmap)
    private val letterboxPaint = Paint(Paint.FILTER_BITMAP_FLAG)

    init {
        loadModel()
        loadLabels()
    }

    private fun loadModel() {
        val model = FileUtil.loadMappedFile(context, modelAssetName)

        val options = Interpreter.Options().apply {
            setNumThreads(4)
        }

        interpreter = Interpreter(model, options)
        interpreter.allocateTensors()

        val inputShape = interpreter.getInputTensor(0).shape()
        val outputShape = interpreter.getOutputTensor(0).shape()
        Log.d("YOLO_SHAPE", "Input tensor shape: ${inputShape.contentToString()}")
        Log.d("YOLO_SHAPE", "Output tensor shape: ${outputShape.contentToString()}")

        // [1, 3, 640, 640] = NCHW (planar); [1, 640, 640, 3] = NHWC (interleaved RGB)
        isInputNCHW = (inputShape.size == 4 && inputShape[1] == 3)

        // [1, 51, 8400] vs [1, 8400, 51]
        if (outputShape[1] > outputShape[2]) {
            isOutputTransposed = true
            numPredictions = outputShape[1]
            numChannels = outputShape[2]
        } else {
            isOutputTransposed = false
            numChannels = outputShape[1]
            numPredictions = outputShape[2]
        }
    }

    private fun loadLabels() {
        BufferedReader(InputStreamReader(context.assets.open("classes.txt"))).use { reader ->
            reader.forEachLine { line ->
                if (line.isNotBlank()) {
                    labels.add(line.trim())
                }
            }
        }
        Log.d("YOLO_SHAPE", "Loaded ${labels.size} class labels")
    }

    /**
     * Scales source bitmap proportionally into a 640x640 letterboxed canvas with gray (114,114,114) borders.
     * Returns Triple(scaleFactor, padX, padY) in 640x640 space so boxes map back accurately.
     */
    private fun drawLetterbox(source: Bitmap): Triple<Float, Float, Float> {
        val scale = min(
            inputSize.toFloat() / source.width,
            inputSize.toFloat() / source.height
        )
        val scaledW = source.width * scale
        val scaledH = source.height * scale
        val padX = (inputSize - scaledW) / 2f
        val padY = (inputSize - scaledH) / 2f

        letterboxCanvas.drawColor(Color.rgb(114, 114, 114))

        val matrix = Matrix().apply {
            postScale(scale, scale)
            postTranslate(padX, padY)
        }
        letterboxCanvas.drawBitmap(source, matrix, letterboxPaint)

        return Triple(scale, padX, padY)
    }

    private fun bitmapToBuffer(bitmap: Bitmap): ByteBuffer {
        inputBuffer.rewind()
        bitmap.getPixels(pixelBuffer, 0, inputSize, 0, 0, inputSize, inputSize)
        val totalPixels = inputSize * inputSize

        if (isInputNCHW) {
            // Channels-first [1, 3, 640, 640]: R plane, then G plane, then B plane
            for (i in 0 until totalPixels) {
                inputBuffer.putFloat(((pixelBuffer[i] shr 16) and 0xFF) / 255f)
            }
            for (i in 0 until totalPixels) {
                inputBuffer.putFloat(((pixelBuffer[i] shr 8) and 0xFF) / 255f)
            }
            for (i in 0 until totalPixels) {
                inputBuffer.putFloat((pixelBuffer[i] and 0xFF) / 255f)
            }
        } else {
            // Channels-last [1, 640, 640, 3]: interleaved R, G, B per pixel
            for (i in 0 until totalPixels) {
                val px = pixelBuffer[i]
                inputBuffer.putFloat(((px shr 16) and 0xFF) / 255f)
                inputBuffer.putFloat(((px shr 8) and 0xFF) / 255f)
                inputBuffer.putFloat((px and 0xFF) / 255f)
            }
        }

        inputBuffer.rewind()
        return inputBuffer
    }

    private fun processOutput(
        output: Array<Array<FloatArray>>,
        imageWidth: Int,
        imageHeight: Int,
        scale: Float,
        padX: Float,
        padY: Float
    ): List<Detection> {
        val detections = mutableListOf<Detection>()
        val maxClasses = min(labels.size, numChannels - 4)

        for (i in 0 until numPredictions) {
            val cxRaw = if (isOutputTransposed) output[0][i][0] else output[0][0][i]
            val cyRaw = if (isOutputTransposed) output[0][i][1] else output[0][1][i]
            val wRaw = if (isOutputTransposed) output[0][i][2] else output[0][2][i]
            val hRaw = if (isOutputTransposed) output[0][i][3] else output[0][3][i]

            var bestScore = -1f
            var bestClass = -1

            for (c in 0 until maxClasses) {
                val rawScore = if (isOutputTransposed) output[0][i][4 + c] else output[0][4 + c][i]
                val score = if (rawScore in 0f..1f) rawScore else 1f / (1f + exp(-rawScore))

                if (score > bestScore) {
                    bestScore = score
                    bestClass = c
                }
            }

            if (bestScore < confidenceThreshold || bestClass == -1) {
                continue
            }

            // Convert coordinates to 640x640 letterbox pixel space first
            val isNormalized = cxRaw <= 1.0f && cyRaw <= 1.0f && wRaw <= 1.0f && hRaw <= 1.0f
            val cx640 = if (isNormalized) cxRaw * inputSize else cxRaw
            val cy640 = if (isNormalized) cyRaw * inputSize else cyRaw
            val w640 = if (isNormalized) wRaw * inputSize else wRaw
            val h640 = if (isNormalized) hRaw * inputSize else hRaw

            // Remove letterbox padding and rescale back to rotatedBitmap dimensions
            val x1 = ((cx640 - w640 / 2f) - padX) / scale
            val y1 = ((cy640 - h640 / 2f) - padY) / scale
            val x2 = ((cx640 + w640 / 2f) - padX) / scale
            val y2 = ((cy640 + h640 / 2f) - padY) / scale

            detections.add(
                Detection(
                    x1.coerceIn(0f, imageWidth.toFloat()),
                    y1.coerceIn(0f, imageHeight.toFloat()),
                    x2.coerceIn(0f, imageWidth.toFloat()),
                    y2.coerceIn(0f, imageHeight.toFloat()),
                    bestScore,
                    labels[bestClass]
                )
            )
        }

        return nonMaxSuppression(detections)
    }

    fun detect(
        imageProxy: ImageProxy,
        callback: (List<Detection>, Int, Int) -> Unit
    ) {
        val bitmap = imageProxy.toBitmap()

        val rotationDegrees = imageProxy.imageInfo.rotationDegrees.toFloat()
        val rotatedBitmap = if (rotationDegrees != 0f) {
            val matrix = Matrix().apply { postRotate(rotationDegrees) }
            Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        } else {
            bitmap
        }

        val (scale, padX, padY) = drawLetterbox(rotatedBitmap)
        val input = bitmapToBuffer(letterboxBitmap)

        val dim1 = if (isOutputTransposed) numPredictions else numChannels
        val dim2 = if (isOutputTransposed) numChannels else numPredictions
        val output = Array(1) { Array(dim1) { FloatArray(dim2) } }

        interpreter.run(input, output)

        val detections = processOutput(
            output,
            rotatedBitmap.width,
            rotatedBitmap.height,
            scale,
            padX,
            padY
        )

        callback(detections, rotatedBitmap.width, rotatedBitmap.height)
    }

    private fun nonMaxSuppression(detections: List<Detection>): List<Detection> {
        val result = mutableListOf<Detection>()
        val sorted = detections.sortedByDescending { it.score }.toMutableList()

        while (sorted.isNotEmpty()) {
            val current = sorted.removeAt(0)
            result.add(current)

            val iterator = sorted.iterator()
            while (iterator.hasNext()) {
                val next = iterator.next()
                if (calculateIoU(current, next) > iouThreshold) {
                    iterator.remove()
                }
            }
        }

        return result.take(3)
    }

    private fun calculateIoU(a: Detection, b: Detection): Float {
        val x1 = max(a.x1, b.x1)
        val y1 = max(a.y1, b.y1)
        val x2 = min(a.x2, b.x2)
        val y2 = min(a.y2, b.y2)

        val intersection = max(0f, x2 - x1) * max(0f, y2 - y1)
        val areaA = (a.x2 - a.x1) * (a.y2 - a.y1)
        val areaB = (b.x2 - b.x1) * (b.y2 - b.y1)
        val union = areaA + areaB - intersection

        return if (union > 0f) intersection / union else 0f
    }

    fun close() {
        interpreter.close()
    }
}