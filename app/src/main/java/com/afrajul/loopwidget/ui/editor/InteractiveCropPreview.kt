package com.afrajul.loopwidget.ui.editor

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.afrajul.loopwidget.data.CropTransform
import com.afrajul.loopwidget.data.WidgetScaleMode
import kotlin.math.max
import kotlin.math.min

@Composable
fun InteractiveCropPreview(
    sourceBitmap: Bitmap,
    transform: CropTransform,
    onTransformChange: (CropTransform) -> Unit,
    modifier: Modifier = Modifier
) {
    val latestTransform by rememberUpdatedState(transform)
    val latestCallback by rememberUpdatedState(onTransformChange)
    val imageBitmap = remember(sourceBitmap) { sourceBitmap.asImageBitmap() }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(transform.aspectPreset.ratio)
            .clip(RoundedCornerShape(20.dp))
            .background(Color(0xFF142834))
            .pointerInput(sourceBitmap) {
                detectTransformGestures { _, pan, zoomChange, _ ->
                    val current = latestTransform
                    val newZoom = (current.zoom * zoomChange).coerceIn(1f, 4f)

                    val boxW = size.width.toFloat().coerceAtLeast(1f)
                    val boxH = size.height.toFloat().coerceAtLeast(1f)
                    val srcW = sourceBitmap.width.toFloat()
                    val srcH = sourceBitmap.height.toFloat()

                    val baseScale = when (current.scaleMode) {
                        WidgetScaleMode.FILL -> max(boxW / srcW, boxH / srcH)
                        WidgetScaleMode.FIT -> min(boxW / srcW, boxH / srcH)
                    }

                    val drawnW = srcW * baseScale * newZoom
                    val drawnH = srcH * baseScale * newZoom
                    val maxPanX = max(0f, (drawnW - boxW) / 2f)
                    val maxPanY = max(0f, (drawnH - boxH) / 2f)

                    val newOffsetX = if (maxPanX > 0.5f) {
                        (current.offsetXFraction + (pan.x / maxPanX)).coerceIn(-1f, 1f)
                    } else {
                        0f
                    }

                    val newOffsetY = if (maxPanY > 0.5f) {
                        (current.offsetYFraction + (pan.y / maxPanY)).coerceIn(-1f, 1f)
                    } else {
                        0f
                    }

                    latestCallback(
                        current.copy(
                            zoom = newZoom,
                            offsetXFraction = newOffsetX,
                            offsetYFraction = newOffsetY
                        )
                    )
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.matchParentSize()) {
            val boxW = size.width
            val boxH = size.height
            val srcW = imageBitmap.width.toFloat()
            val srcH = imageBitmap.height.toFloat()

            val baseScale = when (transform.scaleMode) {
                WidgetScaleMode.FILL -> max(boxW / srcW, boxH / srcH)
                WidgetScaleMode.FIT -> min(boxW / srcW, boxH / srcH)
            }

            val effectiveScale = baseScale * transform.zoom
            val drawnW = srcW * effectiveScale
            val drawnH = srcH * effectiveScale

            val maxPanX = max(0f, (drawnW - boxW) / 2f)
            val maxPanY = max(0f, (drawnH - boxH) / 2f)

            val centerX = (boxW / 2f) + (transform.offsetXFraction * maxPanX)
            val centerY = (boxH / 2f) + (transform.offsetYFraction * maxPanY)

            drawIntoCanvas { canvas ->
                val matrix = android.graphics.Matrix().apply {
                    postTranslate(-srcW / 2f, -srcH / 2f)
                    postScale(effectiveScale, effectiveScale)
                    postTranslate(centerX, centerY)
                }
                val paint = android.graphics.Paint(
                    android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.FILTER_BITMAP_FLAG
                )
                canvas.nativeCanvas.drawBitmap(sourceBitmap, matrix, paint)
            }
        }
    }
}
