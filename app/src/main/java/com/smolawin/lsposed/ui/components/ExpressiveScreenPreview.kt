package com.smolawin.lsposed.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.smolawin.lsposed.config.ResolvedWindowGeometry
import com.smolawin.lsposed.config.WindowConfig
import com.smolawin.lsposed.config.WindowSizeCalculator
import com.smolawin.lsposed.ui.theme.TabularNumericStyle
import com.smolawin.lsposed.ui.theme.rememberExpressiveSpatialSpring
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Pure pixel-exact layout geometry shared between drawing and pointer hit-testing so the
 * draggable and double-tappable area matches the drawn blue window box 1:1.
 */
internal data class PreviewCanvasMetrics(
    val scale: Float,
    val screenLeft: Float,
    val screenTop: Float,
    val screenWidth: Float,
    val screenHeight: Float,
    val winLeft: Float,
    val winTop: Float,
    val winWidth: Float,
    val winHeight: Float
) {
    fun containsInBlueWindow(x: Float, y: Float): Boolean {
        return x >= winLeft &&
            x <= winLeft + winWidth &&
            y >= winTop &&
            y <= winTop + winHeight
    }
}

internal fun computePreviewCanvasMetrics(
    canvasWidth: Float,
    canvasHeight: Float,
    padPx: Float,
    physicalWidth: Int,
    physicalHeight: Int,
    winLeftPx: Float,
    winTopPx: Float,
    winWidthPx: Float,
    winHeightPx: Float
): PreviewCanvasMetrics {
    val availW = (canvasWidth - padPx * 2f).coerceAtLeast(1f)
    val availH = (canvasHeight - padPx * 2f).coerceAtLeast(1f)
    val pW = physicalWidth.coerceAtLeast(1).toFloat()
    val pH = physicalHeight.coerceAtLeast(1).toFloat()

    val scale = minOf(availW / pW, availH / pH)
    val screenW = pW * scale
    val screenH = pH * scale
    val sLeft = (canvasWidth - screenW) / 2f
    val sTop = (canvasHeight - screenH) / 2f

    return PreviewCanvasMetrics(
        scale = scale,
        screenLeft = sLeft,
        screenTop = sTop,
        screenWidth = screenW,
        screenHeight = screenH,
        winLeft = sLeft + winLeftPx * scale,
        winTop = sTop + winTopPx * scale,
        winWidth = (winWidthPx * scale).coerceAtLeast(4f),
        winHeight = (winHeightPx * scale).coerceAtLeast(4f)
    )
}

/**
 * Interactive Compose Canvas preview of the physical display, pure-black border zone,
 * and centered/offset target window.
 *
 * Hit-testing is strictly confined to the drawn blue window rectangle:
 * - Touching outside the blue box (black border or card whitespace) passes straight through
 *   so parent LazyColumn / BottomSheet scrolling is never hijacked and double-taps outside do nothing.
 * - Dragging inside the blue box moves the window 1:1 with magnetic center snapping and zero release jump.
 * - Double-tapping inside the blue box resets offsets to (0, 0).
 */
@Composable
fun ExpressiveScreenPreview(
    physicalWidth: Int,
    physicalHeight: Int,
    config: WindowConfig,
    onOffsetChanged: (offsetX: Int, offsetY: Int) -> Unit,
    modifier: Modifier = Modifier,
    canvasHeight: Dp = 216.dp
) {
    val haptic = LocalHapticFeedback.current
    val geometry: ResolvedWindowGeometry? = remember(physicalWidth, physicalHeight, config) {
        WindowSizeCalculator.calculate(physicalWidth, physicalHeight, config)
    }

    val latestGeo by rememberUpdatedState(geometry)
    val latestEnabled by rememberUpdatedState(config.enabled)
    val latestCallback by rememberUpdatedState(onOffsetChanged)

    var isDragging by remember { mutableStateOf(false) }

    val targetLeft = geometry?.left?.toFloat() ?: 0f
    val targetTop = geometry?.top?.toFloat() ?: 0f
    val targetW = geometry?.targetWidth?.toFloat() ?: physicalWidth.toFloat()
    val targetH = geometry?.targetHeight?.toFloat() ?: physicalHeight.toFloat()

    val springSpec = rememberExpressiveSpatialSpring<Float>(dampingRatio = 0.74f, stiffness = 420f)
    val animLeft = remember { Animatable(targetLeft) }
    val animTop = remember { Animatable(targetTop) }
    val animW = remember { Animatable(targetW) }
    val animH = remember { Animatable(targetH) }

    // Snap instantaneously while dragging (zero lag, zero release jump); spring smoothly otherwise.
    LaunchedEffect(targetLeft, targetTop, targetW, targetH, isDragging) {
        if (isDragging) {
            animLeft.snapTo(targetLeft)
            animTop.snapTo(targetTop)
            animW.snapTo(targetW)
            animH.snapTo(targetH)
        } else {
            launch { animLeft.animateTo(targetLeft, animationSpec = springSpec) }
            launch { animTop.animateTo(targetTop, animationSpec = springSpec) }
            launch { animW.animateTo(targetW, animationSpec = springSpec) }
            launch { animH.animateTo(targetH, animationSpec = springSpec) }
        }
    }

    val primaryColor = MaterialTheme.colorScheme.primary
    val primaryContainer = MaterialTheme.colorScheme.primaryContainer
    val tertiaryColor = MaterialTheme.colorScheme.tertiary
    val outlineColor = MaterialTheme.colorScheme.outline

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(canvasHeight)
                .pointerInput(physicalWidth, physicalHeight) {
                    val padPx = 8.dp.toPx()
                    val touchSlop = viewConfiguration.touchSlop
                    val doubleTapSlopPx = 48.dp.toPx()
                    val doubleTapTimeoutMs = viewConfiguration.doubleTapTimeoutMillis
                    val doubleTapMinTimeMs = viewConfiguration.doubleTapMinTimeMillis

                    var lastTapTimeMs = 0L
                    var lastTapPos = Offset.Zero

                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val g = latestGeo ?: run {
                            lastTapTimeMs = 0L
                            return@awaitEachGesture
                        }

                        // Compute exact hit rectangle of the currently rendered blue window box
                        val metrics = computePreviewCanvasMetrics(
                            canvasWidth = size.width.toFloat(),
                            canvasHeight = size.height.toFloat(),
                            padPx = padPx,
                            physicalWidth = physicalWidth,
                            physicalHeight = physicalHeight,
                            winLeftPx = animLeft.value,
                            winTopPx = animTop.value,
                            winWidthPx = animW.value,
                            winHeightPx = animH.value
                        )

                        // Strictly ignore touches outside the blue window box without consuming anything
                        if (!metrics.containsInBlueWindow(down.position.x, down.position.y)) {
                            lastTapTimeMs = 0L
                            return@awaitEachGesture
                        }

                        val maxX = ((physicalWidth - g.targetWidth) / 2).coerceAtLeast(0)
                        val maxY = ((physicalHeight - g.targetHeight) / 2).coerceAtLeast(0)
                        val canMoveX = maxX > 0
                        val canMoveY = maxY > 0

                        var totalDx = 0f
                        var totalDy = 0f
                        var dragStarted = false
                        var dragAbortedToScroll = false
                        val baseOffsetX = g.offsetX
                        val baseOffsetY = g.offsetY
                        var lastEmittedX = g.offsetX
                        var lastEmittedY = g.offsetY
                        var snappedCenterX = g.offsetX == 0
                        var snappedCenterY = g.offsetY == 0
                        var upTimeMs = down.uptimeMillis
                        var upPos = down.position

                        try {
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break

                                if (!change.pressed) {
                                    upTimeMs = change.uptimeMillis
                                    upPos = change.position
                                    if (dragStarted) {
                                        change.consume()
                                    }
                                    break
                                }

                                if (!dragStarted && change.isConsumed) {
                                    dragAbortedToScroll = true
                                    lastTapTimeMs = 0L
                                    break
                                }

                                val delta = change.positionChange()
                                if (delta == Offset.Zero) continue

                                totalDx += delta.x
                                totalDy += delta.y

                                if (!dragStarted) {
                                    val dist = hypot(totalDx.toDouble(), totalDy.toDouble()).toFloat()
                                    if (dist >= touchSlop) {
                                        // Only capture drag if the window can actually move in the dragged direction;
                                        // otherwise yield cleanly to parent vertical scrolling.
                                        val canCaptureDrag = when {
                                            canMoveX && canMoveY -> true
                                            canMoveX -> abs(totalDx) >= abs(totalDy)
                                            canMoveY -> abs(totalDy) >= abs(totalDx)
                                            else -> false
                                        }
                                        if (!canCaptureDrag) {
                                            dragAbortedToScroll = true
                                            lastTapTimeMs = 0L
                                            break
                                        }
                                        dragStarted = true
                                        isDragging = true
                                        lastTapTimeMs = 0L
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                }

                                if (dragStarted) {
                                    change.consume()
                                    val scale = metrics.scale
                                    if (scale > 0f) {
                                        var nextX = if (canMoveX) {
                                            (baseOffsetX + (totalDx / scale).roundToInt()).coerceIn(-maxX, maxX)
                                        } else {
                                            0
                                        }
                                        var nextY = if (canMoveY) {
                                            (baseOffsetY + (totalDy / scale).roundToInt()).coerceIn(-maxY, maxY)
                                        } else {
                                            0
                                        }

                                        if (canMoveX && abs(nextX) <= 18) {
                                            nextX = 0
                                            if (!snappedCenterX) {
                                                snappedCenterX = true
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            }
                                        } else {
                                            snappedCenterX = false
                                        }

                                        if (canMoveY && abs(nextY) <= 18) {
                                            nextY = 0
                                            if (!snappedCenterY) {
                                                snappedCenterY = true
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            }
                                        } else {
                                            snappedCenterY = false
                                        }

                                        if (nextX != lastEmittedX || nextY != lastEmittedY) {
                                            lastEmittedX = nextX
                                            lastEmittedY = nextY
                                            latestCallback(nextX, nextY)
                                        }
                                    }
                                }
                            }
                        } finally {
                            if (dragStarted) {
                                isDragging = false
                            }
                        }

                        // Handle double-tap strictly inside the blue window box
                        if (!dragStarted && !dragAbortedToScroll && metrics.containsInBlueWindow(upPos.x, upPos.y)) {
                            val elapsed = upTimeMs - lastTapTimeMs
                            val tapDist = hypot(
                                (upPos.x - lastTapPos.x).toDouble(),
                                (upPos.y - lastTapPos.y).toDouble()
                            ).toFloat()
                            if (lastTapTimeMs > 0L &&
                                elapsed in doubleTapMinTimeMs..doubleTapTimeoutMs &&
                                tapDist <= doubleTapSlopPx
                            ) {
                                lastTapTimeMs = 0L
                                if (g.offsetX != 0 || g.offsetY != 0) {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    latestCallback(0, 0)
                                }
                            } else {
                                lastTapTimeMs = upTimeMs
                                lastTapPos = upPos
                            }
                        }
                    }
                }
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val pad = 8.dp.toPx()
                val m = computePreviewCanvasMetrics(
                    canvasWidth = size.width,
                    canvasHeight = size.height,
                    padPx = pad,
                    physicalWidth = physicalWidth,
                    physicalHeight = physicalHeight,
                    winLeftPx = animLeft.value,
                    winTopPx = animTop.value,
                    winWidthPx = animW.value,
                    winHeightPx = animH.value
                )
                val corner = CornerRadius(18.dp.toPx(), 18.dp.toPx())

                // Physical pure-black bezel
                drawRoundRect(
                    color = Color(0xFF050608),
                    topLeft = Offset(m.screenLeft, m.screenTop),
                    size = Size(m.screenWidth, m.screenHeight),
                    cornerRadius = corner
                )

                // Diagonal hatch indicating black-border deadzone
                clipRect(
                    m.screenLeft,
                    m.screenTop,
                    m.screenLeft + m.screenWidth,
                    m.screenTop + m.screenHeight
                ) {
                    val hatchStep = 14.dp.toPx()
                    val hatchColor = Color.White.copy(alpha = 0.055f)
                    var hx = m.screenLeft - m.screenHeight
                    while (hx < m.screenLeft + m.screenWidth) {
                        drawLine(
                            color = hatchColor,
                            start = Offset(hx, m.screenTop + m.screenHeight),
                            end = Offset(hx + m.screenHeight, m.screenTop),
                            strokeWidth = 1.dp.toPx()
                        )
                        hx += hatchStep
                    }

                    // Alignment crosshairs while dragging
                    if (isDragging) {
                        val dash = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))
                        drawLine(
                            color = primaryColor.copy(alpha = 0.45f),
                            start = Offset(m.screenLeft + m.screenWidth / 2f, m.screenTop),
                            end = Offset(m.screenLeft + m.screenWidth / 2f, m.screenTop + m.screenHeight),
                            strokeWidth = 1.2.dp.toPx(),
                            pathEffect = dash
                        )
                        drawLine(
                            color = primaryColor.copy(alpha = 0.45f),
                            start = Offset(m.screenLeft, m.screenTop + m.screenHeight / 2f),
                            end = Offset(m.screenLeft + m.screenWidth, m.screenTop + m.screenHeight / 2f),
                            strokeWidth = 1.2.dp.toPx(),
                            pathEffect = dash
                        )
                    }
                }

                // Outer frame stroke
                drawRoundRect(
                    color = outlineColor.copy(alpha = 0.65f),
                    topLeft = Offset(m.screenLeft, m.screenTop),
                    size = Size(m.screenWidth, m.screenHeight),
                    cornerRadius = corner,
                    style = Stroke(width = 1.5.dp.toPx())
                )

                // Active application window (the exact draggable & double-tappable blue box)
                val boxAlpha = if (!latestEnabled) 0.35f else if (isDragging) 0.90f else 0.92f
                val fillColor = if (isDragging) primaryColor.copy(alpha = boxAlpha)
                else primaryContainer.copy(alpha = boxAlpha)

                drawRoundRect(
                    color = fillColor,
                    topLeft = Offset(m.winLeft, m.winTop),
                    size = Size(m.winWidth, m.winHeight),
                    cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx())
                )
                drawRoundRect(
                    color = if (latestEnabled) primaryColor else outlineColor,
                    topLeft = Offset(m.winLeft, m.winTop),
                    size = Size(m.winWidth, m.winHeight),
                    cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx()),
                    style = Stroke(width = 2.dp.toPx())
                )

                // Subtle center drag grip indicator inside the blue box when large enough
                if (m.winWidth >= 28.dp.toPx() && m.winHeight >= 22.dp.toPx()) {
                    val cx = m.winLeft + m.winWidth / 2f
                    val cy = m.winTop + m.winHeight / 2f
                    val halfGrip = minOf(12.dp.toPx(), m.winWidth * 0.22f)
                    drawLine(
                        color = if (isDragging) Color.White.copy(alpha = 0.9f) else primaryColor.copy(alpha = 0.7f),
                        start = Offset(cx - halfGrip, cy),
                        end = Offset(cx + halfGrip, cy),
                        strokeWidth = 2.5.dp.toPx()
                    )
                }

                // Inner deadzone guide if configured
                if (config.deadzoneMarginPx > 0) {
                    val dm = (config.deadzoneMarginPx * m.scale).coerceAtMost(minOf(m.winWidth, m.winHeight) / 4f)
                    if (dm >= 1f) {
                        drawRect(
                            color = tertiaryColor,
                            topLeft = Offset(m.winLeft + dm, m.winTop + dm),
                            size = Size((m.winWidth - dm * 2).coerceAtLeast(1f), (m.winHeight - dm * 2).coerceAtLeast(1f)),
                            style = Stroke(
                                width = 1.5.dp.toPx(),
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 6f))
                            )
                        )
                    }
                }
            }
        }

        // Crisp readout pills placed neatly below the phone preview so the blue box is never obstructed
        if (geometry != null) {
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.secondaryContainer
                ) {
                    Text(
                        text = "${geometry.targetWidth} × ${geometry.targetHeight} px",
                        style = TabularNumericStyle.copy(fontSize = 12.5.sp),
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                    )
                }
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh
                ) {
                    val caption = when {
                        !config.enabled -> "已停用缩放"
                        isDragging -> "偏移 (${geometry.offsetX}, ${geometry.offsetY})"
                        geometry.offsetX != 0 || geometry.offsetY != 0 -> "偏移 (${geometry.offsetX}, ${geometry.offsetY})"
                        config.blockBorderTouch -> "仅蓝框内可拖动/双击居中"
                        else -> "未开启黑边防误触"
                    }
                    Text(
                        text = caption,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }
        }
    }
}
