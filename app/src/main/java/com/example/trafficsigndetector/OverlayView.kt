package com.example.trafficsigndetector

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import android.util.Log

class OverlayView(
    context: Context,
    attrs: AttributeSet?
) : View(context, attrs) {

    private var detections = mutableListOf<Detection>()
    private var imageWidth = 480f
    private var imageHeight = 640f

    private var fps = 0f



    private val boxPaint =
        Paint().apply {
            strokeWidth = 6f
            style = Paint.Style.STROKE
            isAntiAlias = true
        }

    private val textPaint =
        Paint().apply {
            color = Color.WHITE
            textSize = 40f
            typeface = Typeface.DEFAULT_BOLD
            isAntiAlias = true
        }

    private val backgroundPaint =
        Paint().apply {
            color = Color.argb(
                200,
                0,
                0,
                0
            )
            style = Paint.Style.FILL
        }

    private val fpsPaint =
        Paint().apply {
            color = Color.YELLOW
            textSize = 50f
            typeface = Typeface.DEFAULT_BOLD
            isAntiAlias = true
        }

    fun setResults(
        results: List<Detection>,
        imgWidth: Int,
        imgHeight: Int
    ) {
        detections.clear()
        detections.addAll(results.take(3))

        imageWidth = imgWidth.toFloat()
        imageHeight = imgHeight.toFloat()

        invalidate()
    }

    fun updateFPS(
        fpsValue: Float
    ) {

        fps = fpsValue

        invalidate()
    }

    private fun getColor(
        label: String
    ): Int {

        return when (label) {

            "stop" ->
                Color.RED

            "yield" ->
                Color.YELLOW

            "school" ->
                Color.MAGENTA

            "speedLimit55" ->
                Color.CYAN

            "doNotEnter" ->
                Color.BLACK

            "pedestrianCrossing" ->
                Color.BLUE

            "turnLeft" ->
                Color.GREEN

            "turnRight" ->
                Color.GREEN

            else ->
                Color.WHITE
        }
    }

    override fun onDraw(
        canvas: Canvas
    ) {
        super.onDraw(canvas)

        drawDetections(canvas)
        drawFPS(canvas)
        drawTopDetections(canvas)
    }

    private fun drawDetections(
        canvas: Canvas
    ) {
        val scale = minOf(
            width / imageWidth,
            height / imageHeight
        )

        val offsetX = (width - imageWidth * scale) / 2f
        val offsetY = (height - imageHeight * scale) / 2f

        for (detection in detections) {
            boxPaint.color = getColor(detection.label)

            val left = detection.x1 * scale + offsetX
            val top = detection.y1 * scale + offsetY
            val right = detection.x2 * scale + offsetX
            val bottom = detection.y2 * scale + offsetY

            canvas.drawRect(
                left,
                top,
                right,
                bottom,
                boxPaint
            )

            val labelText = detection.label
            val confidenceText = "Confidence: ${String.format("%.2f", detection.score * 100f)}%"

            val widestText = maxOf(
                textPaint.measureText(labelText),
                textPaint.measureText(confidenceText)
            )

            val headerHeight = 90f
            val leftLabel = left
            val topLabel = maxOf(0f, top - headerHeight)

            canvas.drawRect(
                leftLabel,
                topLabel,
                leftLabel + widestText + 30f,
                topLabel + headerHeight,
                backgroundPaint
            )

            canvas.drawText(
                labelText,
                leftLabel + 10f,
                topLabel + 35f,
                textPaint
            )

            canvas.drawText(
                confidenceText,
                leftLabel + 10f,
                topLabel + 75f,
                textPaint
            )
        }
    }

    private fun drawFPS(
        canvas: Canvas
    ) {

        canvas.drawText(
            "FPS: ${
                String.format(
                    "%.1f",
                    fps
                )
            }",
            25f,
            60f,
            fpsPaint
        )
    }

    private fun drawTopDetections(
        canvas: Canvas
    ) {
        if (detections.isEmpty()) return

        var yOffset = 130f

        detections.forEachIndexed { index, detection ->
            val rankText = "#${index + 1}: ${detection.label} ${
                String.format("%.2f%%", detection.score * 100f)
            }"

            canvas.drawText(
                rankText,
                25f,
                yOffset,
                fpsPaint
            )

            yOffset += 60f
        }
    }

    fun clear() {
        detections.clear()
        invalidate()
    }
}