package com.smolawin.lsposed.ui

import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import androidx.appcompat.app.AppCompatActivity
import com.smolawin.lsposed.config.WindowConfig
import com.smolawin.lsposed.databinding.ActivityTouchTestBinding
import org.json.JSONObject

/**
 * Fullscreen touch-isolation test bench running the exact same [com.smolawin.lsposed.hook.TouchBorderFilter]
 * engine used by the LSPosed hook, allowing live verification of palm rejection and multi-touch isolation.
 */
class TouchTestActivity : AppCompatActivity() {

    private lateinit var binding: ActivityTouchTestBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Must call setContentView BEFORE touching window.insetsController / decorView!
        binding = ActivityTouchTestBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val cfgJson = intent.getStringExtra(EXTRA_CONFIG_JSON)
        val config = if (cfgJson != null) {
            runCatching { WindowConfig.fromJson(JSONObject(cfgJson)) }.getOrDefault(WindowConfig())
        } else {
            WindowConfig()
        }

        binding.btnReset.setOnClickListener { binding.canvasView.resetStats() }
        binding.btnExit.setOnClickListener { finish() }
        binding.canvasView.onStatsChanged = { blocked, active, pairs, geo ->
            val sizeStr = if (geo != null) "${geo.targetWidth}×${geo.targetHeight}" else "--"
            binding.tvHud.text = "窗口:$sizeStr | 拦截黑边:$blocked | 内区手指:$active | 完整点击:$pairs"
        }
        binding.canvasView.configure(config)

        binding.root.post { configureFullscreenWindow() }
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
    }

    companion object {
        const val EXTRA_CONFIG_JSON = "extra_config_json"
    }
}
