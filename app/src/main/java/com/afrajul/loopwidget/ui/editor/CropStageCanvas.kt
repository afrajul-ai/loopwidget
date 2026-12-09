package com.afrajul.loopwidget.ui.editor

import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.afrajul.loopwidget.data.CropTransform
import com.afrajul.loopwidget.data.WidgetScaleMode
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

@Composable
fun CropStageCanvas(
    sourceBitmap: Bitmap,
    transform: CropTransform,
    onTransformChange: (CropTransform) -> Unit,
    onGestureActiveChange: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    val latestTransform by rememberUpdatedState(transform)
    val latestOnTransformChange by rememberUpdatedState(onTransformChange)
    val latestOnGestureActiveChange by rememberUpdatedState(onGestureActiveChange)

    // Pre-allocated native drawing objects to avoid per-frame allocations during 90 Hz gestures
    val drawMatrix = remember { android.graphics.Matrix() }
    val bitmapPaint = remember {
        android.graphics.Paint(
            android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.FILTER_BITMAP_FLAG
        )
    }

    // Internal draw-phase states isolated from parent recomposition
    var liveZoom by remember(sourceBitmap) { mutableFloatStateOf(transform.zoom) }
    val animOffsetX = remember(sourceBitmap) { Animatable(transform.offsetXFraction) }
    val animOffsetY = remember(sourceBitmap) { Animatable(transform.offsetYFraction) }
    var isTouching by remember { mutableStateOf(false) }

    // Sync internal states when external controls (slider, reset, preset chips) update transform
    LaunchedEffect(
        transform.zoom,
        transform.offsetXFraction,
        transform.offsetYFraction,
        transform.scaleMode,
        transform.aspectPreset
    ) {
        if (!isTouching) {
            liveZoom = transform.zoom
            animOffsetX.snapTo(transform.offsetXFraction)
            animOffsetY.snapTo(transform.offsetYFraction)
        }
    }

    val gridAlpha by animateFloatAsState(
        targetValue = if (isTouching) 0.24f else 0f,
        animationSpec = if (isTouching) tween(120) else tween(220),
        label = "cropGridAlpha"
    )

    val borderColor = if (isTouching) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.7f)
    } else {
        MaterialTheme.colorScheme.outlineVariant
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(transform.aspectPreset.ratio)
            .clip(RoundedCornerShape(24.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .border(1.dp, borderColor, RoundedCornerShape(24.dp))
            .semantics {
                contentDescription = "Interactive crop frame. Drag to pan and pinch to zoom."
            }
            .pointerInput(sourceBitmap) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    isTouching = true
                    latestOnGestureActiveChange(true)

                    var currentZoom = latestTransform.zoom
                    var currentOffsetX = latestTransform.offsetXFraction
                    var currentOffsetY = latestTransform.offsetYFraction

                    do {
                        val event = awaitPointerEvent()
                        val canceled = event.changes.any { it.isConsumed }
                        if (!canceled) {
                            val zoomChange = event.calculateZoom()
                            val panChange = event.calculatePan()

                            if (zoomChange != 1f || panChange != Offset.Zero) {
                                currentZoom = (currentZoom * zoomChange).coerceIn(1f, 4f)

                                val boxW = size.width.toFloat().coerceAtLeast(1f)
                                val boxH = size.height.toFloat().coerceAtLeast(1f)
                                val srcW = sourceBitmap.width.toFloat()
                                val srcH = sourceBitmap.height.toFloat()

                                val baseScale = when (latestTransform.scaleMode) {
                                    WidgetScaleMode.FILL -> max(boxW / srcW, boxH / srcH)
                                    WidgetScaleMode.FIT -> min(boxW / srcW, boxH / srcH)
                                }

                                val drawnW = srcW * baseScale * currentZoom
                                val drawnH = srcH * baseScale * currentZoom
                                val maxPanX = max(0f, (drawnW - boxW) / 2f)
                                val maxPanY = max(0f, (drawnH - boxH) / 2f)

                                currentOffsetX = if (maxPanX > 0.5f) {
                                    val rawX = currentOffsetX + (panChange.x / maxPanX)
                                    // Gentle rubber-band resistance beyond bounds while dragging
                                    if (abs(rawX) > 1f) {
                                        val sign = if (rawX > 0f) 1f else -1f
                                        sign * (1f + (abs(rawX) - 1f) * 0.25f).coerceAtMost(1.15f)
                                    } else {
                                        rawX
                                    }
                                } else {
                                    0f
                                }

                                currentOffsetY = if (maxPanY > 0.5f) {
                                    val rawY = currentOffsetY + (panChange.y / maxPanY)
                                    if (abs(rawY) > 1f) {
                                        val sign = if (rawY > 0f) 1f else -1f
                                        sign * (1f + (abs(rawY) - 1f) * 0.25f).coerceAtMost(1.15f)
                                    } else {
                                        rawY
                                    }
                                } else {
                                    0f
                                }

                                liveZoom = currentZoom
                                scope.launch {
                                    animOffsetX.snapTo(currentOffsetX)
                                    animOffsetY.snapTo(currentOffsetY)
                                }

                                event.changes.forEach { change ->
                                    if (change.positionChanged()) {
                                        change.consume()
                                    }
                                }
                            }
                        }
                    } while (event.changes.any { it.pressed })

                    // Clamp to valid [-1f, 1f] range and spring back smoothly on release
                    val clampedX = currentOffsetX.coerceIn(-1f, 1f)
                    val clampedY = currentOffsetY.coerceIn(-1f, 1f)

                    scope.launch {
                        animOffsetX.animateTo(
                            targetValue = clampedX,
                            animationSpec = spring(
                                dampingRatio = 0.85f,
                                stiffness = Spring.StiffnessMediumLow
                            )
                        )
                    }
                    scope.launch {
                        animOffsetY.animateTo(
                            targetValue = clampedY,
                            animationSpec = spring(
                                dampingRatio = 0.85f,
                                stiffness = Spring.StiffnessMediumLow
                            )
                        )
                    }

                    isTouching = false
                    latestOnGestureActiveChange(false)
                    latestOnTransformChange(
                        latestTransform.copy(
                            zoom = currentZoom,
                            offsetXFraction = clampedX,
                            offsetYFraction = clampedY
                        )
                    )
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.matchParentSize()) {
            val boxW = size.width
            val boxH = size.height
            val srcW = sourceBitmap.width.toFloat()
            val srcH = sourceBitmap.height.toFloat()

            val baseScale = when (transform.scaleMode) {
                WidgetScaleMode.FILL -> max(boxW / srcW, boxH / srcH)
                WidgetScaleMode.FIT -> min(boxW / srcW, boxH / srcH)
            }

            val effectiveScale = baseScale * liveZoom
            val drawnW = srcW * effectiveScale
            val drawnH = srcH * effectiveScale

            val maxPanX = max(0f, (drawnW - boxW) / 2f)
            val maxPanY = max(0f, (drawnH - boxH) / 2f)

            val centerX = (boxW / 2f) + (animOffsetX.value * maxPanX)
            val centerY = (boxH / 2f) + (animOffsetY.value * maxPanY)

            drawIntoCanvas { canvas ->
                drawMatrix.reset()
                drawMatrix.postTranslate(-srcW / 2f, -srcH / 2f)
                drawMatrix.postScale(effectiveScale, effectiveScale)
                drawMatrix.postTranslate(centerX, centerY)
                canvas.nativeCanvas.drawBitmap(sourceBitmap, drawMatrix, bitmapPaint)
            }

            // Rule-of-thirds alignment grid visible during active pan/zoom
            if (gridAlpha > 0.005f) {
                val gridColor = Color.White.copy(alpha = gridAlpha)
                val strokePx = 1.dp.toPx()

                val thirdW = boxW / 3f
                val thirdH = boxH / 3f

                drawLine(gridColor, Offset(thirdW, 0f), Offset(thirdW, boxH), strokePx)
                drawLine(gridColor, Offset(thirdW * 2f, 0f), Offset(thirdW * 2f, boxH), strokePx)
                drawLine(gridColor, Offset(0f, thirdH), Offset(boxW, thirdH), strokePx)
                drawLine(gridColor, Offset(0f, thirdH * 2f), Offset(boxW, thirdH * 2f), strokePx)
            }
        }
    }
}
