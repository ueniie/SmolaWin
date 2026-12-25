package com.smolawin.lsposed.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.smolawin.lsposed.config.WindowConfig
import com.smolawin.lsposed.config.WindowSizeCalculator
import com.smolawin.lsposed.ui.theme.TabularNumericStyle
import com.smolawin.lsposed.ui.theme.rememberExpressiveSpatialSpring
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Interactive Compose Canvas preview of the physical display, pure-black border zone,
 * and centered/offset target window with Expressive spring morphing and haptic center snap.
 */
@Composable
fun ExpressiveScreenPreview(
    physicalWidth: Int,
    physicalHeight: Int,
    config: WindowConfig,
    onOffsetChanged: (offsetX: Int, offsetY: Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val geometry = remember(physicalWidth, physicalHeight, config) {
        WindowSizeCalculator.calculate(physicalWidth, physicalHeight, config)
    }

    val latestGeo by rememberUpdatedState(geometry)
    val latestCallback by rememberUpdatedState(onOffsetChanged)

    var isDragging by remember { mutableStateOf(false) }
    val activeScaleHolder = remember { floatArrayOf(1f) }
    var dragAccumX by remember { mutableFloatStateOf(0f) }
    var dragAccumY by remember { mutableFloatStateOf(0f) }
    var dragBaseOffsetX by remember { mutableIntStateOf(0) }
    var dragBaseOffsetY by remember { mutableIntStateOf(0) }
    var snappedCenterX by remember { mutableStateOf(false) }
    var snappedCenterY by remember { mutableStateOf(false) }

    val springSpec = rememberExpressiveSpatialSpring<Float>(dampingRatio = 0.74f, stiffness = 420f)

    // Smoothly animate window bounds when presets/modes/double-tap change; stay instantaneous during drag
    val targetLeft = geometry?.left?.toFloat() ?: 0f
    val targetTop = geometry?.top?.toFloat() ?: 0f
    val targetW = geometry?.targetWidth?.toFloat() ?: physicalWidth.toFloat()
    val targetH = geometry?.targetHeight?.toFloat() ?: physicalHeight.toFloat()

    val animLeft by animateFloatAsState(targetLeft, animationSpec = springSpec, label = "winLeft")
    val animTop by animateFloatAsState(targetTop, animationSpec = springSpec, label = "winTop")
    val animW by animateFloatAsState(targetW, animationSpec = springSpec, label = "winW")
    val animH by animateFloatAsState(targetH, animationSpec = springSpec, label = "winH")

    val primaryColor = MaterialTheme.colorScheme.primary
    val primaryContainer = MaterialTheme.colorScheme.primaryContainer
    val tertiaryColor = MaterialTheme.colorScheme.tertiary
    val outlineColor = MaterialTheme.colorScheme.outline

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(228.dp)
            .pointerInput(physicalWidth, physicalHeight) {
                detectTapGestures(
                    onDoubleTap = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        latestCallback(0, 0)
                    }
                )
            }
            .pointerInput(physicalWidth, physicalHeight) {
                detectDragGestures(
                    onDragStart = {
                        val g = latestGeo ?: return@detectDragGestures
                        isDragging = true
                        dragAccumX = 0f
                        dragAccumY = 0f
                        dragBaseOffsetX = g.offsetX
                        dragBaseOffsetY = g.offsetY
                        snappedCenterX = g.offsetX == 0
                        snappedCenterY = g.offsetY == 0
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    },
                    onDragEnd = { isDragging = false },
                    onDragCancel = { isDragging = false },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        val g = latestGeo ?: return@detectDragGestures
                        val scale = activeScaleHolder[0]
                        if (scale <= 0f) return@detectDragGestures

                        dragAccumX += dragAmount.x
                        dragAccumY += dragAmount.y

                        val maxX = (physicalWidth - g.targetWidth) / 2
                        val maxY = (physicalHeight - g.targetHeight) / 2

                        var nextX = (dragBaseOffsetX + (dragAccumX / scale).roundToInt()).coerceIn(-maxX, maxX)
                        var nextY = (dragBaseOffsetY + (dragAccumY / scale).roundToInt()).coerceIn(-maxY, maxY)

                        // Magnetic center snap with tactile click
                        if (abs(nextX) <= 18) {
                            nextX = 0
                            if (!snappedCenterX) {
                                snappedCenterX = true
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                        } else {
                            snappedCenterX = false
                        }

                        if (abs(nextY) <= 18) {
                            nextY = 0
                            if (!snappedCenterY) {
                                snappedCenterY = true
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                        } else {
                            snappedCenterY = false
                        }

                        latestCallback(nextX, nextY)
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val pad = 8.dp.toPx()
            val availW = (size.width - pad * 2).coerceAtLeast(1f)
            val availH = (size.height - pad * 2).coerceAtLeast(1f)
            val pW = physicalWidth.coerceAtLeast(1).toFloat()
            val pH = physicalHeight.coerceAtLeast(1).toFloat()

            val scale = minOf(availW / pW, availH / pH)
            activeScaleHolder[0] = scale
            val drawScreenW = pW * scale
            val drawScreenH = pH * scale
            val sLeft = (size.width - drawScreenW) / 2f
            val sTop = (size.height - drawScreenH) / 2f
            val corner = CornerRadius(18.dp.toPx(), 18.dp.toPx())

            // Physical pure-black bezel
            drawRoundRect(
                color = Color(0xFF050608),
                topLeft = Offset(sLeft, sTop),
                size = Size(drawScreenW, drawScreenH),
                cornerRadius = corner
            )

            // Diagonal hatch indicating black-border deadzone
            clipRect(sLeft, sTop, sLeft + drawScreenW, sTop + drawScreenH) {
                val hatchStep = 14.dp.toPx()
                val hatchColor = Color.White.copy(alpha = 0.055f)
                var hx = sLeft - drawScreenH
                while (hx < sLeft + drawScreenW) {
                    drawLine(
                        color = hatchColor,
                        start = Offset(hx, sTop + drawScreenH),
                        end = Offset(hx + drawScreenH, sTop),
                        strokeWidth = 1.dp.toPx()
                    )
                    hx += hatchStep
                }

                // Alignment crosshairs while dragging
                if (isDragging) {
                    val dash = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))
                    drawLine(
                        color = primaryColor.copy(alpha = 0.45f),
                        start = Offset(sLeft + drawScreenW / 2f, sTop),
                        end = Offset(sLeft + drawScreenW / 2f, sTop + drawScreenH),
                        strokeWidth = 1.2.dp.toPx(),
                        pathEffect = dash
                    )
                    drawLine(
                        color = primaryColor.copy(alpha = 0.45f),
                        start = Offset(sLeft, sTop + drawScreenH / 2f),
                        end = Offset(sLeft + drawScreenW, sTop + drawScreenH / 2f),
                        strokeWidth = 1.2.dp.toPx(),
                        pathEffect = dash
                    )
                }
            }

            // Outer frame stroke
            drawRoundRect(
                color = outlineColor.copy(alpha = 0.65f),
                topLeft = Offset(sLeft, sTop),
                size = Size(drawScreenW, drawScreenH),
                cornerRadius = corner,
                style = Stroke(width = 1.5.dp.toPx())
            )

            // Active application window
            val drawLeft = if (isDragging) targetLeft else animLeft
            val drawTop = if (isDragging) targetTop else animTop
            val drawW = if (isDragging) targetW else animW
            val drawH = if (isDragging) targetH else animH

            val wLeft = sLeft + drawLeft * scale
            val wTop = sTop + drawTop * scale
            val wWidth = (drawW * scale).coerceAtLeast(4f)
            val wHeight = (drawH * scale).coerceAtLeast(4f)

            drawRoundRect(
                color = if (isDragging) primaryColor.copy(alpha = 0.88f) else primaryContainer.copy(alpha = 0.92f),
                topLeft = Offset(wLeft, wTop),
                size = Size(wWidth, wHeight),
                cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx())
            )
            drawRoundRect(
                color = primaryColor,
                topLeft = Offset(wLeft, wTop),
                size = Size(wWidth, wHeight),
                cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx()),
                style = Stroke(width = 2.dp.toPx())
            )

            // Inner deadzone guide if configured
            if (config.deadzoneMarginPx > 0) {
                val dm = (config.deadzoneMarginPx * scale).coerceAtMost(minOf(wWidth, wHeight) / 4f)
                if (dm >= 1f) {
                    drawRect(
                        color = tertiaryColor,
                        topLeft = Offset(wLeft + dm, wTop + dm),
                        size = Size((wWidth - dm * 2).coerceAtLeast(1f), (wHeight - dm * 2).coerceAtLeast(1f)),
                        style = Stroke(
                            width = 1.5.dp.toPx(),
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 6f))
                        )
                    )
                }
            }
        }

        // Crisp tabular pill badge overlaid cleanly at center
        if (geometry != null) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Surface(
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.72f)
                ) {
                    Text(
                        text = "${geometry.targetWidth} × ${geometry.targetHeight} px",
                        style = TabularNumericStyle.copy(fontSize = 13.sp),
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                Surface(
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.56f)
                ) {
                    val caption = when {
                        isDragging -> "偏移 (${geometry.offsetX}, ${geometry.offsetY})"
                        config.blockBorderTouch -> "拖动调位置 · 双击居中"
                        else -> "未开启黑边防误触"
                    }
                    Text(
                        text = caption,
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White.copy(alpha = 0.9f),
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                    )
                }
            }
        }
    }
}
