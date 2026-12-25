package com.smolawin.lsposed.ui

import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.smolawin.lsposed.BuildConfig
import com.smolawin.lsposed.config.ConfigStore
import com.smolawin.lsposed.config.WindowConfig
import com.smolawin.lsposed.hook.DisplayHelper
import com.smolawin.lsposed.ui.screens.AppListScreen
import com.smolawin.lsposed.ui.screens.InstalledAppItem
import com.smolawin.lsposed.ui.theme.SmolaWinTheme
import java.util.concurrent.Executors

class AppListActivity : ComponentActivity() {

    private lateinit var prefsHandle: ConfigStore.PrefsHandle
    private val ioExecutor = Executors.newSingleThreadExecutor()

    private var installedApps by mutableStateOf<List<InstalledAppItem>>(emptyList())
    private var isLoading by mutableStateOf(true)
    private var overrides by mutableStateOf<Map<String, WindowConfig>>(emptyMap())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val (physW, physH) = DisplayHelper.getRealDisplaySize(this)
        prefsHandle = ConfigStore.openModulePrefs(this)
        overrides = ConfigStore.loadAllAppOverrides(prefsHandle.prefs).toMap()
        val globalConfig = ConfigStore.loadGlobalConfig(prefsHandle.prefs)

        loadInstalledApps()

        setContent {
            SmolaWinTheme {
                AppListScreen(
                    apps = installedApps,
                    isLoading = isLoading,
                    overrides = overrides,
                    globalConfig = globalConfig,
                    physicalWidth = physW,
                    physicalHeight = physH,
                    onBack = { finish() },
                    onSaveOverride = { pkg, cfg ->
                        ConfigStore.saveAppOverride(prefsHandle.prefs, pkg, cfg)
                        overrides = overrides + (pkg to cfg)
                    },
                    onRemoveOverride = { pkg ->
                        ConfigStore.removeAppOverride(prefsHandle.prefs, pkg)
                        overrides = overrides - pkg
                    },
                    onOpenAppSettings = { pkg ->
                        runCatching {
                            startActivity(
                                Intent(
                                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    Uri.fromParts("package", pkg, null)
                                )
                            )
                        }
                    }
                )
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        ioExecutor.shutdownNow()
    }

    private fun loadInstalledApps() {
        ioExecutor.execute {
            val pm = packageManager
            val list = pm.getInstalledApplications(PackageManager.GET_META_DATA)
                .asSequence()
                .filter { it.packageName != BuildConfig.APPLICATION_ID }
                .map { info ->
                    val label = runCatching { pm.getApplicationLabel(info).toString() }
                        .getOrDefault(info.packageName)
                    val isSys = (info.flags and ApplicationInfo.FLAG_SYSTEM) != 0
                    InstalledAppItem(label, info.packageName, isSys)
                }
                .toList()

            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                installedApps = list
                isLoading = false
            }
        }
    }
}
