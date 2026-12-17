package com.example.photoexifwatermark

import android.graphics.*
import kotlin.math.max
import kotlin.math.min

object WatermarkRenderer {

    fun render(item: PhotoItem): Bitmap {
        val base = item.originalBitmap
        val w = base.width
        val h = base.height
        val output = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        canvas.drawBitmap(base, 0f, 0f, null)

        val vis = item.config.visible
        val lines = mutableListOf<String>()
        if (vis.showLocation && item.locationName.isNotBlank()) lines.add("📍 ${item.locationName.trim()}")
        if (vis.showCoord) {
            item.formattedCoordLines().forEachIndexed { idx, line ->
                lines.add(if (idx == 0) "🧭 $line" else "🗺️ $line")
            }
        }
        if (vis.showDateTime && item.dateTime.isNotBlank()) lines.add("🕒 ${item.dateTime.trim()}")
        if (vis.showCamera && item.cameraInfo.isNotBlank()) lines.add("📷 ${item.cameraInfo.trim()}")
        if (vis.showNote && item.note.isNotBlank()) lines.add("📝 ${item.note.trim()}")

        if (lines.isEmpty()) return output

        val shortSide = min(w, h).toFloat()
        val fontSize = max(24f, shortSide * 0.026f * item.config.fontSizeScale)
        val margin = shortSide * 0.035f
        val padding = fontSize * 0.75f
        val lineSpacing = fontSize * 0.42f

        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = item.config.textColor
            textSize = fontSize
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            if (item.config.style == WatermarkStyle.SHADOW) {
                setShadowLayer(fontSize * 0.25f, 0f, fontSize * 0.08f, Color.argb(220, 0, 0, 0))
            }
        }

        val maxAllowedTextW = w - margin * 2 - padding * 2
        val maxTextW = min(maxAllowedTextW, lines.maxOf { textPaint.measureText(it) })
        val fm = textPaint.fontMetrics
        val singleLineH = fm.descent - fm.ascent
        val totalTextH = lines.size * singleLineH + (lines.size - 1) * lineSpacing

        val boxW = maxTextW + padding * 2
        val boxH = totalTextH + padding * 2

        val (boxX, boxY) = when (item.config.position) {
            WatermarkPosition.BOTTOM_LEFT -> margin to (h - margin - boxH)
            WatermarkPosition.BOTTOM_RIGHT -> (w - margin - boxW) to (h - margin - boxH)
            WatermarkPosition.TOP_LEFT -> margin to margin
            WatermarkPosition.TOP_RIGHT -> (w - margin - boxW) to margin
            WatermarkPosition.BOTTOM_CENTER -> ((w - boxW) / 2f) to (h - margin - boxH)
        }

        val boxRect = RectF(boxX, boxY, boxX + boxW, boxY + boxH)

        when (item.config.style) {
            WatermarkStyle.CARD -> {
                val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.argb(145, 0, 0, 0)
                    style = Paint.Style.FILL
                }
                val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.argb(75, 255, 255, 255)
                    style = Paint.Style.STROKE
                    strokeWidth = max(2f, fontSize * 0.06f)
                }
                val r = fontSize * 0.55f
                canvas.drawRoundRect(boxRect, r, r, bgPaint)
                canvas.drawRoundRect(boxRect, r, r, strokePaint)
            }

            WatermarkStyle.GRADIENT -> {
                val isTop = item.config.position == WatermarkPosition.TOP_LEFT || item.config.position == WatermarkPosition.TOP_RIGHT
                val gradH = min(h * 0.5f, boxH + margin * 3f)
                val gradPaint = Paint().apply {
                    shader = if (isTop) {
                        LinearGradient(0f, 0f, 0f, gradH, Color.argb(195, 0, 0, 0), Color.TRANSPARENT, Shader.TileMode.CLAMP)
                    } else {
                        LinearGradient(0f, h.toFloat(), 0f, h - gradH, Color.argb(195, 0, 0, 0), Color.TRANSPARENT, Shader.TileMode.CLAMP)
                    }
                }
                if (isTop) canvas.drawRect(0f, 0f, w.toFloat(), gradH, gradPaint)
                else canvas.drawRect(0f, h - gradH, w.toFloat(), h.toFloat(), gradPaint)
            }

            WatermarkStyle.SHADOW -> Unit
        }

        val isRight = (item.config.position == WatermarkPosition.BOTTOM_RIGHT || item.config.position == WatermarkPosition.TOP_RIGHT) &&
            item.config.style != WatermarkStyle.CARD
        val isCenter = item.config.position == WatermarkPosition.BOTTOM_CENTER && item.config.style != WatermarkStyle.CARD

        textPaint.textAlign = when {
            isRight -> Paint.Align.RIGHT
            isCenter -> Paint.Align.CENTER
            else -> Paint.Align.LEFT
        }
        val textX = when {
            isRight -> boxRect.right - padding
            isCenter -> boxRect.centerX()
            else -> boxRect.left + padding
        }

        var baselineY = boxRect.top + padding - fm.ascent
        lines.forEach { line ->
            canvas.drawText(line, textX, baselineY, textPaint)
            baselineY += singleLineH + lineSpacing
        }

        return output
    }
}
