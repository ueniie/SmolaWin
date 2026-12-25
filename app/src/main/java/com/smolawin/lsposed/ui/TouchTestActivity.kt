package com.smolawin.lsposed.ui

import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import com.smolawin.lsposed.config.WindowConfig
import org.json.JSONObject

/**
 * Fullscreen touch-isolation test bench so users can test their configured window dimensions
 * and palm-rejection behavior instantly without restarting a target game/app.
 */
class TouchTestActivity : AppCompatActivity() {

    private lateinit var canvasView: TouchTestCanvasView
    private lateinit var hudText: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val cfgJson = intent.getStringExtra(EXTRA_CONFIG_JSON)
        val config = if (cfgJson != null) {
            runCatching { WindowConfig.fromJson(JSONObject(cfgJson)) }.getOrDefault(WindowConfig())
        } else {
            WindowConfig()
        }

        configureFullscreenWindow()

        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
        }

        canvasView = TouchTestCanvasView(this)
        root.addView(
            canvasView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        // Compact floating HUD bar at the top center
        val hudContainer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#CC111827"))
            setPadding(24, 12, 16, 12)
        }

        hudText = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 13f
        }

        val btnReset = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = "重置"
            setTextColor(Color.WHITE)
            setOnClickListener { canvasView.resetStats() }
        }

        val btnExit = MaterialButton(this).apply {
            text = "退出测试"
            setOnClickListener { finish() }
        }

        hudContainer.addView(
            hudText,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )
        hudContainer.addView(
            btnReset,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = 12 }
        )
        hudContainer.addView(
            btnExit,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = 8 }
        )

        root.addView(
            hudContainer,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP
            ).apply {
                topMargin = 32
                marginStart = 24
                marginEnd = 24
            }
        )

        setContentView(root)

        canvasView.onStatsChanged = { blocked, active, pairs, geo ->
            val sizeStr = if (geo != null) "${geo.targetWidth}×${geo.targetHeight}" else "--"
            hudText.text = "窗口:$sizeStr | 已拦截黑边:$blocked | 内区手指:$active | 完整点击:$pairs"
        }
        canvasView.configure(config)
    }

    @Suppress("DEPRECATION")
    private fun configureFullscreenWindow() {
        window.statusBarColor = Color.BLACK
        window.navigationBarColor = Color.BLACK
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

    companion object {
        const val EXTRA_CONFIG_JSON = "extra_config_json"
    }
}
