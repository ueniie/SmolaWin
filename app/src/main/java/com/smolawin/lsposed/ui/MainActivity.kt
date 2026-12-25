package com.smolawin.lsposed.ui

import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.EditText
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.chip.Chip
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.smolawin.lsposed.R
import com.smolawin.lsposed.config.ConfigStore
import com.smolawin.lsposed.config.DpiMode
import com.smolawin.lsposed.config.PresetProfile
import com.smolawin.lsposed.config.SizeSpecMode
import com.smolawin.lsposed.config.WindowConfig
import com.smolawin.lsposed.config.WindowMode
import com.smolawin.lsposed.databinding.ActivityMainBinding
import com.smolawin.lsposed.hook.DisplayHelper
import com.smolawin.lsposed.hook.ModuleStatus
import java.util.UUID
import kotlin.math.roundToInt

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var prefsHandle: ConfigStore.PrefsHandle
    private var physicalWidth: Int = 1080
    private var physicalHeight: Int = 2400
    private var systemDpi: Int = 420
    private var suppressPreviewUpdates = false

    private val exportLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        val ok = runCatching {
            val json = ConfigStore.exportAllToJson(prefsHandle.prefs)
            contentResolver.openOutputStream(uri)?.use { os ->
                os.write(json.toByteArray(Charsets.UTF_8))
            } != null
        }.getOrDefault(false)
        Toast.makeText(
            this,
            if (ok) R.string.toast_export_ok else R.string.toast_export_fail,
            Toast.LENGTH_SHORT
        ).show()
    }

    private val importLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        val ok = runCatching {
            val text = contentResolver.openInputStream(uri)?.use { ins ->
                ins.bufferedReader(Charsets.UTF_8).readText()
            } ?: return@runCatching false
            ConfigStore.importAllFromJson(prefsHandle.prefs, text)
        }.getOrDefault(false)
        if (ok) {
            loadConfigIntoUi(ConfigStore.loadGlobalConfig(prefsHandle.prefs))
            renderProfilesChips()
            refreshPreview()
            Toast.makeText(this, R.string.toast_import_ok, Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(this, R.string.toast_import_fail, Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val (w, h) = DisplayHelper.getRealDisplaySize(this)
        physicalWidth = w
        physicalHeight = h
        systemDpi = resources.displayMetrics.densityDpi

        prefsHandle = ConfigStore.openModulePrefs(this)

        renderStatusCard()
        loadConfigIntoUi(ConfigStore.loadGlobalConfig(prefsHandle.prefs))
        renderProfilesChips()
        bindListeners()
        refreshPreview()
    }

    private fun renderStatusCard() {
        val active = ModuleStatus.isModuleActive() && prefsHandle.isWorldReadable
        val bgRes = if (active) R.color.status_active_bg else R.color.status_inactive_bg
        val fgRes = if (active) R.color.status_active_fg else R.color.status_inactive_fg

        binding.cardStatus.setCardBackgroundColor(ContextCompat.getColor(this, bgRes))
        val fgColor = ContextCompat.getColor(this, fgRes)
        binding.tvStatusTitle.setTextColor(fgColor)
        binding.tvStatusDesc.setTextColor(fgColor)
        binding.tvScreenInfo.setTextColor(fgColor)

        binding.tvStatusTitle.setText(if (active) R.string.status_active_title else R.string.status_inactive_title)
        binding.tvStatusDesc.setText(if (active) R.string.status_active_desc else R.string.status_inactive_desc)
        binding.tvScreenInfo.text = getString(R.string.screen_info_fmt, physicalWidth, physicalHeight, systemDpi)
    }

    private fun loadConfigIntoUi(cfg: WindowConfig) {
        suppressPreviewUpdates = true
        try {
            when (cfg.sizeMode) {
                SizeSpecMode.EXACT_PX -> binding.toggleSizeMode.check(R.id.btnSizeExact)
                SizeSpecMode.PERCENTAGE -> binding.toggleSizeMode.check(R.id.btnSizePercent)
                SizeSpecMode.ASPECT_SCALE -> binding.toggleSizeMode.check(R.id.btnSizeAspect)
            }
            updateSizeModePanels(cfg.sizeMode)

            binding.etWidth.setText(cfg.widthPx.toString())
            binding.etHeight.setText(cfg.heightPx.toString())
            binding.etWidthPercent.setText(cfg.widthPercent.toString())
            binding.etHeightPercent.setText(cfg.heightPercent.toString())
            binding.etAspectW.setText(cfg.aspectW.toString())
            binding.etAspectH.setText(cfg.aspectH.toString())
            binding.etAspectScale.setText(cfg.aspectScalePercent.toString())

            binding.etOffsetX.setText(cfg.offsetXPx.toString())
            binding.etOffsetY.setText(cfg.offsetYPx.toString())
            binding.etDeadzoneMargin.setText(cfg.deadzoneMarginPx.toString())

            when (cfg.mode) {
                WindowMode.WINDOW_LAYOUT -> binding.rbWindowLayout.isChecked = true
                WindowMode.DECOR_PADDING -> binding.rbDecorPadding.isChecked = true
            }

            when (cfg.dpiMode) {
                DpiMode.KEEP_ORIGINAL -> binding.rbDpiKeep.isChecked = true
                DpiMode.AUTO_SCALE -> binding.rbDpiAuto.isChecked = true
                DpiMode.CUSTOM_DPI -> binding.rbDpiCustom.isChecked = true
            }
            binding.etCustomDpi.setText(cfg.customDpi.toString())
            binding.tilCustomDpi.visibility = if (cfg.dpiMode == DpiMode.CUSTOM_DPI) View.VISIBLE else View.GONE

            binding.swEnabled.isChecked = cfg.enabled
            binding.swBlockBorder.isChecked = cfg.blockBorderTouch
            binding.swAutoSwap.isChecked = cfg.autoSwapOrientation
            binding.swImmersive.isChecked = cfg.immersiveMode
            binding.swConstrainDialogs.isChecked = cfg.constrainFullscreenDialogs
            binding.swPauseMultiWindow.isChecked = cfg.pauseInMultiWindow
            binding.swSpoofMetrics.isChecked = cfg.spoofDisplayMetrics
            binding.swDebugLogging.isChecked = cfg.debugLogging
        } finally {
            suppressPreviewUpdates = false
        }
    }

    private fun updateSizeModePanels(mode: SizeSpecMode) {
        binding.layoutExactPx.visibility = if (mode == SizeSpecMode.EXACT_PX) View.VISIBLE else View.GONE
        binding.layoutPercentage.visibility = if (mode == SizeSpecMode.PERCENTAGE) View.VISIBLE else View.GONE
        binding.layoutAspectScale.visibility = if (mode == SizeSpecMode.ASPECT_SCALE) View.VISIBLE else View.GONE
    }

    private fun renderProfilesChips() {
        val group = binding.chipGroupProfiles
        group.removeAllViews()
        for (profile in ConfigStore.loadAllProfiles(prefsHandle.prefs)) {
            val chip = Chip(this).apply {
                text = profile.name
                isClickable = true
                setOnClickListener {
                    loadConfigIntoUi(profile.config)
                    refreshPreview()
                    Toast.makeText(this@MainActivity, "已载入预设：${profile.name}", Toast.LENGTH_SHORT).show()
                }
                if (!profile.builtIn) {
                    setOnLongClickListener {
                        MaterialAlertDialogBuilder(this@MainActivity)
                            .setTitle("删除预设")
                            .setMessage("确定要删除自定义预设「${profile.name}」吗？")
                            .setNegativeButton(R.string.dialog_cancel, null)
                            .setPositiveButton("删除") { _, _ ->
                                ConfigStore.deleteUserProfile(prefsHandle.prefs, profile.id)
                                renderProfilesChips()
                            }
                            .show()
                        true
                    }
                }
            }
            group.addView(chip)
        }
    }

    private fun bindListeners() {
        val previewWatcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                if (!suppressPreviewUpdates) refreshPreview()
            }
        }

        listOf(
            binding.etWidth,
            binding.etHeight,
            binding.etWidthPercent,
            binding.etHeightPercent,
            binding.etAspectW,
            binding.etAspectH,
            binding.etAspectScale,
            binding.etOffsetX,
            binding.etOffsetY,
            binding.etDeadzoneMargin
        ).forEach { it.addTextChangedListener(previewWatcher) }

        // Interactive drag-to-offset sync from ScreenPreviewView
        binding.screenPreview.onOffsetChanged = { ox, oy ->
            suppressPreviewUpdates = true
            try {
                binding.etOffsetX.setText(ox.toString())
                binding.etOffsetY.setText(oy.toString())
            } finally {
                suppressPreviewUpdates = false
            }
        }

        binding.toggleSizeMode.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            val mode = when (checkedId) {
                R.id.btnSizePercent -> SizeSpecMode.PERCENTAGE
                R.id.btnSizeAspect -> SizeSpecMode.ASPECT_SCALE
                else -> SizeSpecMode.EXACT_PX
            }
            updateSizeModePanels(mode)
            if (!suppressPreviewUpdates) refreshPreview()
        }

        binding.rgDpiMode.setOnCheckedChangeListener { _, checkedId ->
            binding.tilCustomDpi.visibility = if (checkedId == R.id.rbDpiCustom) View.VISIBLE else View.GONE
        }

        binding.swBlockBorder.setOnCheckedChangeListener { _, _ -> refreshPreview() }
        binding.swAutoSwap.setOnCheckedChangeListener { _, _ -> refreshPreview() }

        binding.chipPreset16x9.setOnClickListener { applyAspectPreset(16.0, 9.0) }
        binding.chipPreset4x3.setOnClickListener { applyAspectPreset(4.0, 3.0) }
        binding.chipPreset1x1.setOnClickListener { applyAspectPreset(1.0, 1.0) }
        binding.chipPreset85.setOnClickListener { applyScalePreset(0.85) }
        binding.chipPreset75.setOnClickListener { applyScalePreset(0.75) }
        binding.chipPreset65.setOnClickListener { applyScalePreset(0.65) }

        binding.btnTouchTest.setOnClickListener {
            val cfg = readConfigFromUi()
            startActivity(
                Intent(this, TouchTestActivity::class.java).apply {
                    putExtra(TouchTestActivity.EXTRA_CONFIG_JSON, cfg.toJson().toString())
                }
            )
        }

        binding.btnSaveProfile.setOnClickListener {
            val input = EditText(this).apply {
                hint = "例如：音游 82% / 吃鸡 16:9"
                setPadding(48, 32, 48, 24)
            }
            MaterialAlertDialogBuilder(this)
                .setTitle("保存为自定义预设")
                .setView(input)
                .setNegativeButton(R.string.dialog_cancel, null)
                .setPositiveButton(R.string.dialog_save) { _, _ ->
                    val name = input.text?.toString()?.trim().orEmpty()
                    if (name.isEmpty()) return@setPositiveButton
                    val profile = PresetProfile(
                        id = "user_${UUID.randomUUID()}",
                        name = name,
                        config = readConfigFromUi(),
                        builtIn = false
                    )
                    ConfigStore.saveUserProfile(prefsHandle.prefs, profile)
                    renderProfilesChips()
                    Toast.makeText(this, "预设已保存：$name", Toast.LENGTH_SHORT).show()
                }
                .show()
        }

        binding.btnBackup.setOnClickListener {
            MaterialAlertDialogBuilder(this)
                .setTitle("配置备份与恢复")
                .setItems(arrayOf("导出全部配置为 JSON", "从 JSON 文件导入配置")) { _, which ->
                    when (which) {
                        0 -> exportLauncher.launch("smolawin_backup.json")
                        1 -> importLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                    }
                }
                .show()
        }

        binding.btnPerApp.setOnClickListener {
            startActivity(Intent(this, AppListActivity::class.java))
        }

        binding.btnSave.setOnClickListener {
            if (!validateCurrentInputs()) {
                Toast.makeText(this, R.string.toast_invalid_size, Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val config = readConfigFromUi()
            ConfigStore.saveGlobalConfig(prefsHandle.prefs, config)
            refreshPreview()
            Toast.makeText(this, R.string.toast_saved, Toast.LENGTH_SHORT).show()
        }
    }

    private fun validateCurrentInputs(): Boolean {
        if (binding.rbDpiCustom.isChecked) {
            val dpi = binding.etCustomDpi.text?.toString()?.trim()?.toIntOrNull()
            if (dpi == null || dpi !in WindowConfig.MIN_DPI..WindowConfig.MAX_DPI) {
                return false
            }
        }
        return when (currentSizeMode()) {
            SizeSpecMode.EXACT_PX -> {
                val w = binding.etWidth.text?.toString()?.trim()?.toIntOrNull()
                val h = binding.etHeight.text?.toString()?.trim()?.toIntOrNull()
                w != null && h != null &&
                    w >= WindowConfig.MIN_DIMENSION_PX &&
                    h >= WindowConfig.MIN_DIMENSION_PX
            }

            SizeSpecMode.PERCENTAGE -> {
                val wp = binding.etWidthPercent.text?.toString()?.trim()?.toIntOrNull()
                val hp = binding.etHeightPercent.text?.toString()?.trim()?.toIntOrNull()
                wp != null && hp != null &&
                    wp in WindowConfig.MIN_PERCENT..WindowConfig.MAX_PERCENT &&
                    hp in WindowConfig.MIN_PERCENT..WindowConfig.MAX_PERCENT
            }

            SizeSpecMode.ASPECT_SCALE -> {
                val aw = binding.etAspectW.text?.toString()?.trim()?.toIntOrNull()
                val ah = binding.etAspectH.text?.toString()?.trim()?.toIntOrNull()
                val sc = binding.etAspectScale.text?.toString()?.trim()?.toIntOrNull()
                aw != null && ah != null && sc != null &&
                    aw in 1..100 && ah in 1..100 &&
                    sc in WindowConfig.MIN_PERCENT..WindowConfig.MAX_PERCENT
            }
        }
    }

    private fun currentSizeMode(): SizeSpecMode {
        return when (binding.toggleSizeMode.checkedButtonId) {
            R.id.btnSizePercent -> SizeSpecMode.PERCENTAGE
            R.id.btnSizeAspect -> SizeSpecMode.ASPECT_SCALE
            else -> SizeSpecMode.EXACT_PX
        }
    }

    private fun applyAspectPreset(longRatio: Double, shortRatio: Double) {
        val isLandscape = physicalWidth >= physicalHeight
        val targetW: Int
        val targetH: Int
        if (isLandscape) {
            val ratio = longRatio / shortRatio
            val fitW = (physicalHeight * ratio).roundToInt()
            if (fitW <= physicalWidth) {
                targetW = fitW
                targetH = physicalHeight
            } else {
                targetW = physicalWidth
                targetH = (physicalWidth / ratio).roundToInt()
            }
        } else {
            val ratio = shortRatio / longRatio
            val fitH = (physicalWidth / ratio).roundToInt()
            if (fitH <= physicalHeight) {
                targetW = physicalWidth
                targetH = fitH
            } else {
                targetW = (physicalHeight * ratio).roundToInt()
                targetH = physicalHeight
            }
        }
        setSizeFields(targetW, targetH)
    }

    private fun applyScalePreset(scale: Double) {
        val targetW = (physicalWidth * scale).roundToInt().coerceAtLeast(WindowConfig.MIN_DIMENSION_PX)
        val targetH = (physicalHeight * scale).roundToInt().coerceAtLeast(WindowConfig.MIN_DIMENSION_PX)
        setSizeFields(targetW, targetH)
    }

    private fun setSizeFields(w: Int, h: Int) {
        suppressPreviewUpdates = true
        try {
            binding.etWidth.setText(w.toString())
            binding.etHeight.setText(h.toString())
        } finally {
            suppressPreviewUpdates = false
        }
        refreshPreview()
    }

    private fun readConfigFromUi(): WindowConfig {
        val w = binding.etWidth.text?.toString()?.trim()?.toIntOrNull()
            ?.coerceAtLeast(WindowConfig.MIN_DIMENSION_PX) ?: WindowConfig.DEFAULT_WIDTH_PX
        val h = binding.etHeight.text?.toString()?.trim()?.toIntOrNull()
            ?.coerceAtLeast(WindowConfig.MIN_DIMENSION_PX) ?: WindowConfig.DEFAULT_HEIGHT_PX
        val wp = binding.etWidthPercent.text?.toString()?.trim()?.toIntOrNull()
            ?.coerceIn(WindowConfig.MIN_PERCENT, WindowConfig.MAX_PERCENT) ?: WindowConfig.DEFAULT_PERCENT
        val hp = binding.etHeightPercent.text?.toString()?.trim()?.toIntOrNull()
            ?.coerceIn(WindowConfig.MIN_PERCENT, WindowConfig.MAX_PERCENT) ?: WindowConfig.DEFAULT_PERCENT
        val aw = binding.etAspectW.text?.toString()?.trim()?.toIntOrNull()?.coerceIn(1, 100) ?: 16
        val ah = binding.etAspectH.text?.toString()?.trim()?.toIntOrNull()?.coerceIn(1, 100) ?: 9
        val asc = binding.etAspectScale.text?.toString()?.trim()?.toIntOrNull()
            ?.coerceIn(WindowConfig.MIN_PERCENT, WindowConfig.MAX_PERCENT) ?: 90
        val ox = binding.etOffsetX.text?.toString()?.trim()?.toIntOrNull() ?: 0
        val oy = binding.etOffsetY.text?.toString()?.trim()?.toIntOrNull() ?: 0
        val dz = binding.etDeadzoneMargin.text?.toString()?.trim()?.toIntOrNull()?.coerceAtLeast(0) ?: 0

        val mode = if (binding.rbDecorPadding.isChecked) WindowMode.DECOR_PADDING else WindowMode.WINDOW_LAYOUT
        val dpiMode = when {
            binding.rbDpiAuto.isChecked -> DpiMode.AUTO_SCALE
            binding.rbDpiCustom.isChecked -> DpiMode.CUSTOM_DPI
            else -> DpiMode.KEEP_ORIGINAL
        }
        val customDpi = binding.etCustomDpi.text?.toString()?.trim()?.toIntOrNull()
            ?.coerceIn(WindowConfig.MIN_DPI, WindowConfig.MAX_DPI) ?: WindowConfig.DEFAULT_CUSTOM_DPI

        return WindowConfig(
            enabled = binding.swEnabled.isChecked,
            sizeMode = currentSizeMode(),
            widthPx = w,
            heightPx = h,
            widthPercent = wp,
            heightPercent = hp,
            aspectW = aw,
            aspectH = ah,
            aspectScalePercent = asc,
            autoSwapOrientation = binding.swAutoSwap.isChecked,
            offsetXPx = ox,
            offsetYPx = oy,
            mode = mode,
            immersiveMode = binding.swImmersive.isChecked,
            blockBorderTouch = binding.swBlockBorder.isChecked,
            deadzoneMarginPx = dz,
            dpiMode = dpiMode,
            customDpi = customDpi,
            spoofDisplayMetrics = binding.swSpoofMetrics.isChecked,
            constrainFullscreenDialogs = binding.swConstrainDialogs.isChecked,
            pauseInMultiWindow = binding.swPauseMultiWindow.isChecked,
            debugLogging = binding.swDebugLogging.isChecked
        )
    }

    private fun refreshPreview() {
        val cfg = readConfigFromUi()
        binding.screenPreview.updatePreview(physicalWidth, physicalHeight, cfg)
    }
}
