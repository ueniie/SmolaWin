package com.smolawin.lsposed.ui

import android.graphics.Paint
import android.graphics.RectF
import android.os.Build
import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.smolawin.lsposed.config.WindowConfig
import com.smolawin.lsposed.config.WindowSizeCalculator
import com.smolawin.lsposed.hook.TouchBorderFilter
import com.smolawin.lsposed.ui.theme.SmolaWinTheme
import com.smolawin.lsposed.ui.theme.TabularNumericStyle
import org.json.JSONObject

/**
 * Fullscreen Jetpack Compose touch-isolation test bench powered by the exact same
 * [TouchBorderFilter] engine used inside the LSPosed hook.
 */
class TouchTestActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val cfgJson = intent.getStringExtra(EXTRA_CONFIG_JSON)
        val config = if (cfgJson != null) {
            runCatching { WindowConfig.fromJson(JSONObject(cfgJson)) }.getOrDefault(WindowConfig())
        } else {
            WindowConfig()
        }

        setContent {
            SmolaWinTheme(darkTheme = true) {
                TouchTestScreen(
                    config = config,
                    onExit = { finish() }
                )
            }
        }

        // Apply immersive fullscreen strictly AFTER setContent to avoid premature DecorView init.
        window.decorView.post { configureFullscreenWindow() }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            configureFullscreenWindow()
        }
    }

    @Suppress("DEPRECATION")
    private fun configureFullscreenWindow() {
        runCatching {
            window.statusBarColor = android.graphics.Color.BLACK
            window.navigationBarColor = android.graphics.Color.BLACK
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                window.attributes = window.attributes.apply {
                    layoutInDisplayCutoutMode =
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                        } else {
                            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                        }
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                window.setDecorFitsSystemWindows(false)
                window.insetsController?.let { controller ->
                    controller.systemBarsBehavior =
                        WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    controller.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                }
            } else {
                window.decorView.systemUiVisibility =
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                        View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                        View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                        View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                        View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                        View.SYSTEM_UI_FLAG_FULLSCREEN
            }
        }
    }

    companion object {
        const val EXTRA_CONFIG_JSON = "extra_config_json"
    }
}

private class ActiveFingerTrack(
    val id: Int,
    var x: Float,
    var y: Float,
    val path: Path = Path()
)

private data class BorderBlockPulse(
    val x: Float,
    val y: Float,
    val createdMs: Long
)

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun TouchTestScreen(
    config: WindowConfig,
    onExit: () -> Unit
) {
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    val geometry = remember(canvasSize, config) {
        if (canvasSize.width > 0 && canvasSize.height > 0) {
            WindowSizeCalculator.calculate(canvasSize.width, canvasSize.height, config)
        } else {
            null
        }
    }

    val filterBounds = remember(geometry, config.deadzoneMarginPx) {
        val g = geometry ?: return@remember RectF()
        val w = g.targetWidth.toFloat()
        val h = g.targetHeight.toFloat()
        val margin = config.deadzoneMarginPx.toFloat().coerceIn(0f, minOf(w, h) / 4f)
        RectF(g.left + margin, g.top + margin, g.right - margin, g.bottom - margin)
    }

    val touchFilter = remember { TouchBorderFilter() }
    val activeFingers = remember { LinkedHashMap<Int, ActiveFingerTrack>() }
    val blockedPulses = remember { ArrayDeque<BorderBlockPulse>(16) }

    var blockedCount by remember { mutableIntStateOf(0) }
    var activeCount by remember { mutableIntStateOf(0) }
    var completedPairs by remember { mutableIntStateOf(0) }
    var drawTick by remember { mutableLongStateOf(0L) }
    var pulseAnimRunning by remember { mutableStateOf(false) }

    val primaryColor = MaterialTheme.colorScheme.primary
    val tertiaryColor = MaterialTheme.colorScheme.tertiary
    val fingerColors = remember {
        listOf(
            Color(0xFF34D399),
            Color(0xFF60A5FA),
            Color(0xFFF472B6),
            Color(0xFFFBBF24),
            Color(0xFFA78BFA),
            Color(0xFF2DD4BF)
        )
    }

    val badgeTextPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.BLACK
            textAlign = Paint.Align.CENTER
            textSize = 30f
            isFakeBoldText = true
        }
    }

    // Reset transient finger state cleanly on orientation/size change
    LaunchedEffect(canvasSize) {
        touchFilter.reset()
        activeFingers.clear()
        blockedPulses.clear()
        activeCount = 0
        pulseAnimRunning = false
        drawTick++
    }

    // Drive fade-out animation only while blocked border rings are alive
    LaunchedEffect(pulseAnimRunning) {
        while (pulseAnimRunning) {
            withFrameMillis {
                val now = android.os.SystemClock.uptimeMillis()
                while (blockedPulses.isNotEmpty() && now - blockedPulses.first().createdMs > 550L) {
                    blockedPulses.removeFirst()
                }
                drawTick = now
                if (blockedPulses.isEmpty()) {
                    pulseAnimRunning = false
                }
            }
        }
    }

    fun applySanitizedEvent(ev: MotionEvent) {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                activeFingers.clear()
                val pid = ev.getPointerId(0)
                val x = ev.getX(0)
                val y = ev.getY(0)
                val f = ActiveFingerTrack(pid, x, y)
                f.path.moveTo(x, y)
                activeFingers[pid] = f
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                val idx = ev.actionIndex
                val pid = ev.getPointerId(idx)
                val x = ev.getX(idx)
                val y = ev.getY(idx)
                val f = ActiveFingerTrack(pid, x, y)
                f.path.moveTo(x, y)
                activeFingers[pid] = f
            }

            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until ev.pointerCount) {
                    val pid = ev.getPointerId(i)
                    val x = ev.getX(i)
                    val y = ev.getY(i)
                    val f = activeFingers[pid]
                    if (f != null) {
                        f.x = x
                        f.y = y
                        f.path.lineTo(x, y)
                    }
                }
            }

            MotionEvent.ACTION_POINTER_UP -> {
                val idx = ev.actionIndex
                activeFingers.remove(ev.getPointerId(idx))
            }

            MotionEvent.ACTION_UP -> {
                completedPairs++
                activeFingers.clear()
            }

            MotionEvent.ACTION_CANCEL -> {
                activeFingers.clear()
            }
        }
        activeCount = activeFingers.size
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .onSizeChanged { canvasSize = it }
                .pointerInteropFilter { event ->
                    if (geometry == null) return@pointerInteropFilter false

                    // Record visual red ring when a touch lands in the black border
                    if (config.blockBorderTouch &&
                        (event.actionMasked == MotionEvent.ACTION_DOWN ||
                            event.actionMasked == MotionEvent.ACTION_POINTER_DOWN)
                    ) {
                        val idx = event.actionIndex
                        val px = event.getX(idx)
                        val py = event.getY(idx)
                        if (!filterBounds.contains(px, py)) {
                            blockedCount++
                            if (blockedPulses.size >= 16) blockedPulses.removeFirst()
                            blockedPulses.addLast(BorderBlockPulse(px, py, android.os.SystemClock.uptimeMillis()))
                            pulseAnimRunning = true
                        }
                    }

                    if (!config.blockBorderTouch) {
                        applySanitizedEvent(event)
                        drawTick++
                        return@pointerInteropFilter true
                    }

                    when (val result = touchFilter.filter(event, filterBounds)) {
                        TouchBorderFilter.Result.PassThrough -> applySanitizedEvent(event)
                        TouchBorderFilter.Result.Drop -> Unit
                        is TouchBorderFilter.Result.Replace -> {
                            try {
                                applySanitizedEvent(result.newEvent)
                            } finally {
                                result.newEvent.recycle()
                            }
                        }
                    }
                    drawTick++
                    true
                }
        ) {
            // Read tick so Compose redraws on touch updates
            @Suppress("UNUSED_VARIABLE")
            val tick = drawTick

            // OLED pure black border background
            drawRect(color = Color.Black, size = size)

            val geo = geometry ?: return@Canvas
            val aLeft = geo.left.toFloat()
            val aTop = geo.top.toFloat()
            val aWidth = geo.targetWidth.toFloat()
            val aHeight = geo.targetHeight.toFloat()

            // Active app window surface + technical grid
            drawRect(
                color = Color(0xFF0B1120),
                topLeft = Offset(aLeft, aTop),
                size = Size(aWidth, aHeight)
            )

            clipRect(aLeft, aTop, aLeft + aWidth, aTop + aHeight) {
                val step = 100f
                val gridColor = Color(0xFF1E293B)
                var gx = aLeft + step
                while (gx < aLeft + aWidth) {
                    drawLine(gridColor, Offset(gx, aTop), Offset(gx, aTop + aHeight), strokeWidth = 2f)
                    gx += step
                }
                var gy = aTop + step
                while (gy < aTop + aHeight) {
                    drawLine(gridColor, Offset(aLeft, gy), Offset(aLeft + aWidth, gy), strokeWidth = 2f)
                    gy += step
                }
            }

            drawRect(
                color = primaryColor,
                topLeft = Offset(aLeft, aTop),
                size = Size(aWidth, aHeight),
                style = Stroke(width = 4f)
            )

            // Optional inner deadzone guide
            if (config.deadzoneMarginPx > 0) {
                drawRect(
                    color = tertiaryColor,
                    topLeft = Offset(filterBounds.left, filterBounds.top),
                    size = Size(filterBounds.width(), filterBounds.height()),
                    style = Stroke(
                        width = 2.5f,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f))
                    )
                )
            }

            // Active finger trails and numbered badges
            for (finger in activeFingers.values) {
                val color = fingerColors[Math.floorMod(finger.id, fingerColors.size)]
                drawPath(
                    path = finger.path,
                    color = color,
                    style = Stroke(width = 7f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
                drawCircle(color = color, radius = 44f, center = Offset(finger.x, finger.y))
                drawIntoCanvas { canvas ->
                    canvas.nativeCanvas.drawText("#${finger.id}", finger.x, finger.y + 10f, badgeTextPaint)
                }
            }

            // Fading red rings on black border where touches were blocked
            if (blockedPulses.isNotEmpty()) {
                val now = android.os.SystemClock.uptimeMillis()
                for (pulse in blockedPulses) {
                    val age = (now - pulse.createdMs).coerceIn(0L, 550L)
                    val progress = age / 550f
                    drawCircle(
                        color = Color(0xFFEF4444).copy(alpha = (1f - progress) * 0.85f),
                        radius = 24f + progress * 48f,
                        center = Offset(pulse.x, pulse.y),
                        style = Stroke(width = 4f)
                    )
                }
            }
        }

        // Center instructional hint (clipped cleanly inside window width)
        if (activeCount == 0 && geometry != null) {
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "手掌按住四周黑边，同时在蓝框内多指点击或划线",
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White.copy(alpha = 0.55f),
                    textAlign = TextAlign.Center
                )
                Text(
                    text = "${geometry.targetWidth} × ${geometry.targetHeight} px",
                    style = TabularNumericStyle.copy(fontSize = 14.sp),
                    color = primaryColor.copy(alpha = 0.78f)
                )
            }
        }

        // Expressive translucent pill HUD at top (clears both status bar & camera cutout)
        Surface(
            shape = CircleShape,
            color = Color(0xD9111827),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .displayCutoutPadding()
                .padding(horizontal = 14.dp, vertical = 12.dp)
                .fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                val sizeLabel = if (geometry != null) "${geometry.targetWidth}×${geometry.targetHeight}" else "--"
                Text(
                    text = "$sizeLabel · 拦截:$blockedCount · 手指:$activeCount · 抬手:$completedPairs",
                    style = TabularNumericStyle.copy(fontSize = 11.5.sp),
                    color = Color.White,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(6.dp))
                FilledTonalButton(
                    onClick = {
                        touchFilter.reset()
                        activeFingers.clear()
                        blockedPulses.clear()
                        blockedCount = 0
                        activeCount = 0
                        completedPairs = 0
                        pulseAnimRunning = false
                        drawTick++
                    },
                    shape = CircleShape,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                ) {
                    Text("重置", style = MaterialTheme.typography.labelMedium)
                }
                Spacer(modifier = Modifier.width(6.dp))
                Button(
                    onClick = onExit,
                    shape = CircleShape,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp)
                ) {
                    Text("退出", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}
