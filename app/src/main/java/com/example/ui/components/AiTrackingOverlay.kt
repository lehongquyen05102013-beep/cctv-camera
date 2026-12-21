package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.dp
import com.example.ai.AiControlZone
import com.example.ai.AiSteeringCommand
import com.example.ai.TargetCategory
import com.example.ai.TrackState
import com.example.ai.TrackedObject
import com.example.ui.theme.CautionAmber
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.TelemetryCyan

/**
 * High-contrast VMS Canvas overlay displaying live ByteTrack bounding boxes,
 * Tracking IDs, object class labels, confidence scores, tracking state,
 * control zone boundaries, deadzone reticle, and PTZ steering vector.
 */
@Composable
fun AiTrackingOverlay(
    tracks: List<TrackedObject>,
    controlZone: AiControlZone,
    deadzone: Float,
    steering: AiSteeringCommand,
    showControlZone: Boolean,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        if (w <= 1f || h <= 1f) return@Canvas

        val dashEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)

        // Control zone boundary (only regions inside trigger PTZ)
        if (showControlZone) {
            drawRect(
                color = TelemetryCyan.copy(alpha = 0.35f),
                topLeft = Offset(controlZone.left * w, controlZone.top * h),
                size = Size(
                    width = (controlZone.right - controlZone.left).coerceAtLeast(0.05f) * w,
                    height = (controlZone.bottom - controlZone.top).coerceAtLeast(0.05f) * h
                ),
                style = Stroke(width = 1.5f, pathEffect = dashEffect)
            )

            // Center deadzone box
            val dzW = w * deadzone.coerceIn(0.06f, 0.45f)
            val dzH = h * deadzone.coerceIn(0.06f, 0.45f)
            drawRect(
                color = Color.White.copy(alpha = 0.28f),
                topLeft = Offset((w - dzW) * 0.5f, (h - dzH) * 0.5f),
                size = Size(dzW, dzH),
                style = Stroke(width = 1.2f)
            )
        }

        val textPaint = android.graphics.Paint().apply {
            isAntiAlias = true
            textSize = 11.dp.toPx()
            color = android.graphics.Color.WHITE
            typeface = android.graphics.Typeface.create(android.graphics.Typeface.MONOSPACE, android.graphics.Typeface.BOLD)
        }
        val bgPaint = android.graphics.Paint().apply {
            isAntiAlias = true
            style = android.graphics.Paint.Style.FILL
        }

        tracks.forEach { tr ->
            val left = tr.box.x1 * w
            val top = tr.box.y1 * h
            val boxW = (tr.box.x2 - tr.box.x1).coerceAtLeast(0.01f) * w
            val boxH = (tr.box.y2 - tr.box.y1).coerceAtLeast(0.01f) * h

            val boxColor = when {
                tr.state == TrackState.LOST -> CautionAmber
                tr.isPrimaryTarget -> SignalEmerald
                tr.category == TargetCategory.PERSON -> TelemetryCyan
                tr.category == TargetCategory.CAR ||
                    tr.category == TargetCategory.MOTORCYCLE ||
                    tr.category == TargetCategory.BICYCLE ||
                    tr.category == TargetCategory.VEHICLE_OTHER -> Color(0xFF60A5FA)
                tr.category == TargetCategory.ANIMAL -> Color(0xFFF472B6)
                else -> Color(0xFFA78BFA)
            }

            // Main rectangle
            drawRect(
                color = boxColor.copy(alpha = if (tr.state == TrackState.LOST) 0.55f else 0.92f),
                topLeft = Offset(left, top),
                size = Size(boxW, boxH),
                style = Stroke(
                    width = if (tr.isPrimaryTarget) 3f else 2f,
                    pathEffect = if (tr.state == TrackState.LOST) dashEffect else null
                )
            )

            // Corner brackets for primary target
            if (tr.isPrimaryTarget) {
                val len = minOf(boxW, boxH) * 0.22f
                val stroke = 4.5f
                drawLine(boxColor, Offset(left, top), Offset(left + len, top), stroke)
                drawLine(boxColor, Offset(left, top), Offset(left, top + len), stroke)
                drawLine(boxColor, Offset(left + boxW, top), Offset(left + boxW - len, top), stroke)
                drawLine(boxColor, Offset(left + boxW, top), Offset(left + boxW, top + len), stroke)
                drawLine(boxColor, Offset(left, top + boxH), Offset(left + len, top + boxH), stroke)
                drawLine(boxColor, Offset(left, top + boxH), Offset(left, top + boxH - len), stroke)
                drawLine(boxColor, Offset(left + boxW, top + boxH), Offset(left + boxW - len, top + boxH), stroke)
                drawLine(boxColor, Offset(left + boxW, top + boxH), Offset(left + boxW, top + boxH - len), stroke)

                // Vector from center to target when PTZ tracking steers
                val center = Offset(w * 0.5f, h * 0.5f)
                val targetCenter = Offset(tr.box.centerX * w, tr.box.centerY * h)
                if (steering.targetTrackId == tr.trackId && steering.shouldMove) {
                    drawLine(
                        color = SignalEmerald.copy(alpha = 0.85f),
                        start = center,
                        end = targetCenter,
                        strokeWidth = 2.2f,
                        pathEffect = dashEffect
                    )
                }
                drawCircle(color = SignalEmerald, radius = 5f, center = targetCenter)
            }

            // Label chip: "#ID • Người • 86%"
            val confPct = (tr.confidence * 100f).toInt()
            val statusSuffix = if (tr.state == TrackState.LOST) " [Khuất]" else ""
            val label = "#${tr.trackId} ${tr.labelVi} $confPct%$statusSuffix"
            val textW = textPaint.measureText(label)
            val padX = 6.dp.toPx()
            val chipH = 17.dp.toPx()
            val chipTop = (top - chipH - 2f).coerceAtLeast(2f)
            val chipLeft = left.coerceIn(0f, (w - textW - padX * 2f).coerceAtLeast(0f))

            bgPaint.color = android.graphics.Color.argb(
                215,
                (boxColor.red * 255).toInt(),
                (boxColor.green * 255).toInt(),
                (boxColor.blue * 255).toInt()
            )
            // Keep label readable with dark translucent backdrop
            bgPaint.color = android.graphics.Color.argb(215, 10, 16, 28)
            drawContext.canvas.nativeCanvas.drawRoundRect(
                chipLeft,
                chipTop,
                chipLeft + textW + padX * 2f,
                chipTop + chipH,
                6f,
                6f,
                bgPaint
            )
            textPaint.color = android.graphics.Color.argb(
                255,
                (boxColor.red * 255).toInt(),
                (boxColor.green * 255).toInt(),
                (boxColor.blue * 255).toInt()
            )
            drawContext.canvas.nativeCanvas.drawText(
                label,
                chipLeft + padX,
                chipTop + chipH - 4.5.dp.toPx(),
                textPaint
            )
        }
    }
}
