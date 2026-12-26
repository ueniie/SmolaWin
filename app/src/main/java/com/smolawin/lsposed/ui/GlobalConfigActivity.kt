package com.smolawin.lsposed.ui

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.smolawin.lsposed.R
import com.smolawin.lsposed.config.ConfigStore
import com.smolawin.lsposed.config.PresetProfile
import com.smolawin.lsposed.config.WindowConfig
import com.smolawin.lsposed.hook.DisplayHelper
import com.smolawin.lsposed.hook.ModuleStatus
import com.smolawin.lsposed.ui.screens.MainScreen
import com.smolawin.lsposed.ui.theme.SmolaWinTheme
import org.json.JSONObject
import java.util.UUID

/**
 * Global default configuration, presets, backup/restore, and live touch test bench.
 */
class GlobalConfigActivity : ComponentActivity() {

    private lateinit var prefsHandle: ConfigStore.PrefsHandle
    private var currentConfig by mutableStateOf(WindowConfig())
    private var savedConfig by mutableStateOf(WindowConfig())
    private var profiles by mutableStateOf<List<PresetProfile>>(emptyList())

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
            val loaded = ConfigStore.loadGlobalConfig(prefsHandle.prefs)
            currentConfig = loaded
            savedConfig = loaded
            profiles = ConfigStore.loadAllProfiles(prefsHandle.prefs)
            Toast.makeText(this, R.string.toast_import_ok, Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(this, R.string.toast_import_fail, Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val (physW, physH) = DisplayHelper.getRealDisplaySize(this)
        val systemDpi = resources.displayMetrics.densityDpi

        prefsHandle = ConfigStore.openModulePrefs(this)
        val persistedCfg = ConfigStore.loadGlobalConfig(prefsHandle.prefs)
        val restoredDraft = savedInstanceState?.getString(KEY_DRAFT_CONFIG)?.let { raw ->
            runCatching { WindowConfig.fromJson(JSONObject(raw)) }.getOrNull()
        }
        currentConfig = restoredDraft ?: persistedCfg
        savedConfig = persistedCfg
        profiles = ConfigStore.loadAllProfiles(prefsHandle.prefs)

        val isActive = ModuleStatus.isModuleActive() && prefsHandle.isWorldReadable

        setContent {
            SmolaWinTheme {
                MainScreen(
                    isModuleActive = isActive,
                    physicalWidth = physW,
                    physicalHeight = physH,
                    systemDpi = systemDpi,
                    config = currentConfig,
                    savedConfig = savedConfig,
                    profiles = profiles,
                    onBack = { finish() },
                    onConfigChange = { currentConfig = it },
                    onSaveConfig = { cfg ->
                        ConfigStore.saveGlobalConfig(prefsHandle.prefs, cfg)
                        savedConfig = cfg
                    },
                    onSaveProfile = { name, cfg ->
                        val profile = PresetProfile(
                            id = "user_${UUID.randomUUID()}",
                            name = name,
                            config = cfg,
                            builtIn = false
                        )
                        ConfigStore.saveUserProfile(prefsHandle.prefs, profile)
                        profiles = ConfigStore.loadAllProfiles(prefsHandle.prefs)
                    },
                    onDeleteProfile = { id ->
                        ConfigStore.deleteUserProfile(prefsHandle.prefs, id)
                        profiles = ConfigStore.loadAllProfiles(prefsHandle.prefs)
                    },
                    onLaunchTouchTest = { cfg ->
                        startActivity(
                            Intent(this, TouchTestActivity::class.java).apply {
                                putExtra(TouchTestActivity.EXTRA_CONFIG_JSON, cfg.toJson().toString())
                            }
                        )
                    },
                    onExportBackup = {
                        exportLauncher.launch("smolawin_backup.json")
                    },
                    onImportBackup = {
                        importLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                    }
                )
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_DRAFT_CONFIG, currentConfig.toJson().toString())
    }

    companion object {
        private const val KEY_DRAFT_CONFIG = "draft_config_json"
    }
}
