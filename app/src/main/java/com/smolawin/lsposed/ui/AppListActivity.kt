package com.smolawin.lsposed.ui

import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.smolawin.lsposed.BuildConfig
import com.smolawin.lsposed.R
import com.smolawin.lsposed.config.ConfigStore
import com.smolawin.lsposed.config.DpiMode
import com.smolawin.lsposed.config.SizeSpecMode
import com.smolawin.lsposed.config.WindowConfig
import com.smolawin.lsposed.config.WindowMode
import com.smolawin.lsposed.databinding.ActivityAppListBinding
import com.smolawin.lsposed.databinding.DialogAppConfigBinding
import com.smolawin.lsposed.databinding.ItemAppOverrideBinding
import java.util.concurrent.Executors

class AppListActivity : AppCompatActivity() {

    private lateinit var binding: ActivityAppListBinding
    private lateinit var prefsHandle: ConfigStore.PrefsHandle
    private val ioExecutor = Executors.newSingleThreadExecutor()

    private data class AppEntry(
        val appName: String,
        val packageName: String,
        val icon: Drawable,
        val isSystem: Boolean
    )

    private var allApps: List<AppEntry> = emptyList()
    private var overrides: MutableMap<String, WindowConfig> = mutableMapOf()
    private var queryText: String = ""
    private var showSystemApps: Boolean = false

    private val adapter = AppAdapter { entry -> openOverrideDialog(entry) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityAppListBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.toolbar.setNavigationOnClickListener { finish() }

        prefsHandle = ConfigStore.openModulePrefs(this)
        overrides = ConfigStore.loadAllAppOverrides(prefsHandle.prefs)

        binding.rvApps.layoutManager = LinearLayoutManager(this)
        binding.rvApps.adapter = adapter

        binding.etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                queryText = s?.toString()?.trim().orEmpty()
                applyFilter()
            }
        })

        binding.swShowSystem.setOnCheckedChangeListener { _, isChecked ->
            showSystemApps = isChecked
            applyFilter()
        }

        loadInstalledApps()
    }

    override fun onDestroy() {
        super.onDestroy()
        ioExecutor.shutdownNow()
    }

    private fun loadInstalledApps() {
        ioExecutor.execute {
            val pm = packageManager
            val installed = pm.getInstalledApplications(PackageManager.GET_META_DATA)
            val entries = installed
                .asSequence()
                .filter { it.packageName != BuildConfig.APPLICATION_ID }
                .map { info ->
                    val label = runCatching { pm.getApplicationLabel(info).toString() }
                        .getOrDefault(info.packageName)
                    val icon = runCatching { pm.getApplicationIcon(info) }
                        .getOrElse { pm.defaultActivityIcon }
                    val isSys = (info.flags and ApplicationInfo.FLAG_SYSTEM) != 0
                    AppEntry(label, info.packageName, icon, isSys)
                }
                .toList()

            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                allApps = entries
                applyFilter()
            }
        }
    }

    private fun applyFilter() {
        val q = queryText.lowercase()
        val filtered = allApps
            .filter { entry ->
                val passesSystem = showSystemApps || !entry.isSystem || overrides.containsKey(entry.packageName)
                val passesQuery = q.isEmpty() ||
                    entry.appName.lowercase().contains(q) ||
                    entry.packageName.lowercase().contains(q)
                passesSystem && passesQuery
            }
            .sortedWith(
                compareByDescending<AppEntry> { overrides.containsKey(it.packageName) }
                    .thenBy { it.appName.lowercase() }
            )
        adapter.submit(filtered, overrides)
    }

    private fun openOverrideDialog(entry: AppEntry) {
        val db = DialogAppConfigBinding.inflate(layoutInflater)
        val globalCfg = ConfigStore.loadGlobalConfig(prefsHandle.prefs)
        val existing = overrides[entry.packageName]
        val current = existing ?: globalCfg

        fun syncPanels(mode: SizeSpecMode) {
            db.layoutAppExact.visibility = if (mode == SizeSpecMode.EXACT_PX) View.VISIBLE else View.GONE
            db.layoutAppPercent.visibility = if (mode == SizeSpecMode.PERCENTAGE) View.VISIBLE else View.GONE
            db.layoutAppAspect.visibility = if (mode == SizeSpecMode.ASPECT_SCALE) View.VISIBLE else View.GONE
        }

        when (current.sizeMode) {
            SizeSpecMode.EXACT_PX -> db.toggleAppSizeMode.check(R.id.btnAppSizeExact)
            SizeSpecMode.PERCENTAGE -> db.toggleAppSizeMode.check(R.id.btnAppSizePercent)
            SizeSpecMode.ASPECT_SCALE -> db.toggleAppSizeMode.check(R.id.btnAppSizeAspect)
        }
        syncPanels(current.sizeMode)

        db.toggleAppSizeMode.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            val m = when (checkedId) {
                R.id.btnAppSizePercent -> SizeSpecMode.PERCENTAGE
                R.id.btnAppSizeAspect -> SizeSpecMode.ASPECT_SCALE
                else -> SizeSpecMode.EXACT_PX
            }
            syncPanels(m)
        }

        db.swAppEnabled.isChecked = current.enabled
        db.etAppWidth.setText(current.widthPx.toString())
        db.etAppHeight.setText(current.heightPx.toString())
        db.etAppWidthPercent.setText(current.widthPercent.toString())
        db.etAppHeightPercent.setText(current.heightPercent.toString())
        db.etAppAspectW.setText(current.aspectW.toString())
        db.etAppAspectH.setText(current.aspectH.toString())
        db.etAppAspectScale.setText(current.aspectScalePercent.toString())
        db.etAppOffsetX.setText(current.offsetXPx.toString())
        db.etAppOffsetY.setText(current.offsetYPx.toString())
        db.etAppDeadzone.setText(current.deadzoneMarginPx.toString())

        if (current.mode == WindowMode.DECOR_PADDING) {
            db.rbAppDecorPadding.isChecked = true
        } else {
            db.rbAppWindowLayout.isChecked = true
        }

        when (current.dpiMode) {
            DpiMode.KEEP_ORIGINAL -> db.rbAppDpiKeep.isChecked = true
            DpiMode.AUTO_SCALE -> db.rbAppDpiAuto.isChecked = true
            DpiMode.CUSTOM_DPI -> db.rbAppDpiCustom.isChecked = true
        }
        db.etAppCustomDpi.setText(current.customDpi.toString())
        db.tilAppCustomDpi.visibility = if (current.dpiMode == DpiMode.CUSTOM_DPI) View.VISIBLE else View.GONE
        db.rgAppDpi.setOnCheckedChangeListener { _, id ->
            db.tilAppCustomDpi.visibility = if (id == R.id.rbAppDpiCustom) View.VISIBLE else View.GONE
        }

        db.swAppBlockBorder.isChecked = current.blockBorderTouch
        db.swAppAutoSwap.isChecked = current.autoSwapOrientation
        db.swAppImmersive.isChecked = current.immersiveMode
        db.swAppConstrainDialogs.isChecked = current.constrainFullscreenDialogs
        db.swAppPauseMultiWindow.isChecked = current.pauseInMultiWindow
        db.swAppSpoofMetrics.isChecked = current.spoofDisplayMetrics

        val builder = MaterialAlertDialogBuilder(this)
            .setTitle(entry.appName)
            .setView(db.root)
            .setNegativeButton(R.string.dialog_cancel, null)
            .setPositiveButton(R.string.dialog_save) { _, _ ->
                val sizeMode = when (db.toggleAppSizeMode.checkedButtonId) {
                    R.id.btnAppSizePercent -> SizeSpecMode.PERCENTAGE
                    R.id.btnAppSizeAspect -> SizeSpecMode.ASPECT_SCALE
                    else -> SizeSpecMode.EXACT_PX
                }
                val w = db.etAppWidth.text?.toString()?.trim()?.toIntOrNull() ?: current.widthPx
                val h = db.etAppHeight.text?.toString()?.trim()?.toIntOrNull() ?: current.heightPx
                val wp = db.etAppWidthPercent.text?.toString()?.trim()?.toIntOrNull() ?: current.widthPercent
                val hp = db.etAppHeightPercent.text?.toString()?.trim()?.toIntOrNull() ?: current.heightPercent
                val aw = db.etAppAspectW.text?.toString()?.trim()?.toIntOrNull() ?: current.aspectW
                val ah = db.etAppAspectH.text?.toString()?.trim()?.toIntOrNull() ?: current.aspectH
                val asc = db.etAppAspectScale.text?.toString()?.trim()?.toIntOrNull() ?: current.aspectScalePercent

                val valid = when (sizeMode) {
                    SizeSpecMode.EXACT_PX -> w >= WindowConfig.MIN_DIMENSION_PX && h >= WindowConfig.MIN_DIMENSION_PX
                    SizeSpecMode.PERCENTAGE -> wp in WindowConfig.MIN_PERCENT..WindowConfig.MAX_PERCENT &&
                        hp in WindowConfig.MIN_PERCENT..WindowConfig.MAX_PERCENT
                    SizeSpecMode.ASPECT_SCALE -> aw in 1..100 && ah in 1..100 &&
                        asc in WindowConfig.MIN_PERCENT..WindowConfig.MAX_PERCENT
                }
                if (!valid) {
                    Toast.makeText(this, R.string.toast_invalid_size, Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }

                val dpiMode = when {
                    db.rbAppDpiAuto.isChecked -> DpiMode.AUTO_SCALE
                    db.rbAppDpiCustom.isChecked -> DpiMode.CUSTOM_DPI
                    else -> DpiMode.KEEP_ORIGINAL
                }
                val customDpi = db.etAppCustomDpi.text?.toString()?.trim()?.toIntOrNull()
                    ?.coerceIn(WindowConfig.MIN_DPI, WindowConfig.MAX_DPI) ?: current.customDpi

                val updated = WindowConfig(
                    enabled = db.swAppEnabled.isChecked,
                    sizeMode = sizeMode,
                    widthPx = w.coerceAtLeast(WindowConfig.MIN_DIMENSION_PX),
                    heightPx = h.coerceAtLeast(WindowConfig.MIN_DIMENSION_PX),
                    widthPercent = wp.coerceIn(WindowConfig.MIN_PERCENT, WindowConfig.MAX_PERCENT),
                    heightPercent = hp.coerceIn(WindowConfig.MIN_PERCENT, WindowConfig.MAX_PERCENT),
                    aspectW = aw.coerceIn(1, 100),
                    aspectH = ah.coerceIn(1, 100),
                    aspectScalePercent = asc.coerceIn(WindowConfig.MIN_PERCENT, WindowConfig.MAX_PERCENT),
                    autoSwapOrientation = db.swAppAutoSwap.isChecked,
                    offsetXPx = db.etAppOffsetX.text?.toString()?.trim()?.toIntOrNull() ?: 0,
                    offsetYPx = db.etAppOffsetY.text?.toString()?.trim()?.toIntOrNull() ?: 0,
                    mode = if (db.rbAppDecorPadding.isChecked) WindowMode.DECOR_PADDING else WindowMode.WINDOW_LAYOUT,
                    immersiveMode = db.swAppImmersive.isChecked,
                    blockBorderTouch = db.swAppBlockBorder.isChecked,
                    deadzoneMarginPx = db.etAppDeadzone.text?.toString()?.trim()?.toIntOrNull()?.coerceAtLeast(0) ?: 0,
                    dpiMode = dpiMode,
                    customDpi = customDpi,
                    spoofDisplayMetrics = db.swAppSpoofMetrics.isChecked,
                    constrainFullscreenDialogs = db.swAppConstrainDialogs.isChecked,
                    pauseInMultiWindow = db.swAppPauseMultiWindow.isChecked,
                    debugLogging = globalCfg.debugLogging
                )
                ConfigStore.saveAppOverride(prefsHandle.prefs, entry.packageName, updated)
                overrides[entry.packageName] = updated
                applyFilter()
                Toast.makeText(this, R.string.toast_saved, Toast.LENGTH_SHORT).show()
            }

        if (existing != null) {
            builder.setNeutralButton(R.string.dialog_reset_global) { _, _ ->
                ConfigStore.removeAppOverride(prefsHandle.prefs, entry.packageName)
                overrides.remove(entry.packageName)
                applyFilter()
            }
        }

        builder.show()
    }

    private inner class AppAdapter(
        private val onClick: (AppEntry) -> Unit
    ) : RecyclerView.Adapter<AppAdapter.ViewHolder>() {

        private var items: List<AppEntry> = emptyList()
        private var currentOverrides: Map<String, WindowConfig> = emptyMap()

        fun submit(newItems: List<AppEntry>, newOverrides: Map<String, WindowConfig>) {
            items = newItems
            currentOverrides = newOverrides.toMap()
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
            val itemBinding = ItemAppOverrideBinding.inflate(
                LayoutInflater.from(parent.context),
                parent,
                false
            )
            return ViewHolder(itemBinding)
        }

        override fun onBindViewHolder(holder: ViewHolder, position: Int) {
            holder.bind(items[position])
        }

        override fun getItemCount(): Int = items.size

        inner class ViewHolder(
            private val itemBinding: ItemAppOverrideBinding
        ) : RecyclerView.ViewHolder(itemBinding.root) {

            fun bind(entry: AppEntry) {
                itemBinding.ivIcon.setImageDrawable(entry.icon)
                itemBinding.tvAppName.text = entry.appName
                itemBinding.tvPackageName.text = entry.packageName

                val override = currentOverrides[entry.packageName]
                val badgeBg = GradientDrawable().apply { cornerRadius = 24f }

                when {
                    override == null -> {
                        itemBinding.tvBadge.setText(R.string.badge_global)
                        badgeBg.setColor(0x22888888)
                        itemBinding.tvBadge.setTextColor(itemBinding.tvPackageName.currentTextColor)
                    }

                    !override.enabled -> {
                        itemBinding.tvBadge.setText(R.string.badge_disabled)
                        badgeBg.setColor(ContextCompat.getColor(this@AppListActivity, R.color.badge_disabled_bg))
                        itemBinding.tvBadge.setTextColor(
                            ContextCompat.getColor(this@AppListActivity, R.color.badge_disabled_fg)
                        )
                    }

                    else -> {
                        itemBinding.tvBadge.text = override.shortSummary()
                        badgeBg.setColor(ContextCompat.getColor(this@AppListActivity, R.color.badge_custom_bg))
                        itemBinding.tvBadge.setTextColor(
                            ContextCompat.getColor(this@AppListActivity, R.color.badge_custom_fg)
                        )
                    }
                }
                itemBinding.tvBadge.background = badgeBg
                itemBinding.root.setOnClickListener { onClick(entry) }
            }
        }
    }
}
