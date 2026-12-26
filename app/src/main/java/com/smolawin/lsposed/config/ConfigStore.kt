package com.smolawin.lsposed.config

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import com.smolawin.lsposed.BuildConfig
import de.robv.android.xposed.XSharedPreferences
import org.json.JSONArray
import org.json.JSONObject

object ConfigStore {
    const val PREFS_NAME = "smolawin_prefs"
    private const val KEY_GLOBAL_CONFIG = "global_config_json"
    private const val KEY_APP_OVERRIDES = "app_overrides_json"
    private const val KEY_USER_PROFILES = "user_profiles_json"
    private const val EXPORT_FORMAT_VERSION = 2

    data class PrefsHandle(
        val prefs: SharedPreferences,
        val isWorldReadable: Boolean
    )

    @Suppress("DEPRECATION")
    @SuppressLint("WorldReadableFiles")
    fun openModulePrefs(context: Context): PrefsHandle {
        return try {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_WORLD_READABLE)
            PrefsHandle(prefs, isWorldReadable = true)
        } catch (_: SecurityException) {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            PrefsHandle(prefs, isWorldReadable = false)
        }
    }

    fun loadGlobalConfig(prefs: SharedPreferences): WindowConfig {
        val raw = prefs.getString(KEY_GLOBAL_CONFIG, null) ?: return WindowConfig()
        return try {
            WindowConfig.fromJson(JSONObject(raw))
        } catch (_: Throwable) {
            WindowConfig()
        }
    }

    fun saveGlobalConfig(prefs: SharedPreferences, config: WindowConfig) {
        prefs.edit()
            .putString(KEY_GLOBAL_CONFIG, config.toJson().toString())
            .apply()
    }

    fun loadAllAppOverrides(prefs: SharedPreferences): MutableMap<String, WindowConfig> {
        val result = LinkedHashMap<String, WindowConfig>()
        val raw = prefs.getString(KEY_APP_OVERRIDES, null) ?: return result
        val globalFallback = loadGlobalConfig(prefs)
        try {
            val root = JSONObject(raw)
            val keys = root.keys()
            while (keys.hasNext()) {
                val pkg = keys.next()
                val obj = root.optJSONObject(pkg) ?: continue
                result[pkg] = WindowConfig.fromJson(obj, globalFallback).copy(enabled = true)
            }
        } catch (_: Throwable) {
            // Ignore malformed JSON
        }
        return result
    }

    fun saveAppOverride(prefs: SharedPreferences, packageName: String, config: WindowConfig) {
        val all = loadAllAppOverrides(prefs)
        all[packageName] = config.copy(enabled = true)
        writeOverrides(prefs, all)
    }

    fun removeAppOverride(prefs: SharedPreferences, packageName: String) {
        val all = loadAllAppOverrides(prefs)
        if (all.remove(packageName) != null) {
            writeOverrides(prefs, all)
        }
    }

    fun loadUserProfiles(prefs: SharedPreferences): MutableList<PresetProfile> {
        val list = mutableListOf<PresetProfile>()
        val raw = prefs.getString(KEY_USER_PROFILES, null) ?: return list
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                PresetProfile.fromJson(obj)?.let { list.add(it) }
            }
        } catch (_: Throwable) {
            // Ignore malformed JSON
        }
        return list
    }

    fun loadAllProfiles(prefs: SharedPreferences): List<PresetProfile> {
        return PresetProfile.BUILT_IN_PROFILES + loadUserProfiles(prefs)
    }

    fun saveUserProfile(prefs: SharedPreferences, profile: PresetProfile) {
        val list = loadUserProfiles(prefs)
        val idx = list.indexOfFirst { it.id == profile.id }
        if (idx >= 0) {
            list[idx] = profile.copy(builtIn = false)
        } else {
            list.add(profile.copy(builtIn = false))
        }
        writeUserProfiles(prefs, list)
    }

    fun deleteUserProfile(prefs: SharedPreferences, profileId: String) {
        val list = loadUserProfiles(prefs)
        if (list.removeAll { it.id == profileId }) {
            writeUserProfiles(prefs, list)
        }
    }

    fun exportAllToJson(prefs: SharedPreferences): String {
        val root = JSONObject()
        root.put("version", EXPORT_FORMAT_VERSION)
        root.put("global", loadGlobalConfig(prefs).toJson())

        val overridesObj = JSONObject()
        for ((pkg, cfg) in loadAllAppOverrides(prefs)) {
            overridesObj.put(pkg, cfg.toJson())
        }
        root.put("overrides", overridesObj)

        val profilesArr = JSONArray()
        for (profile in loadUserProfiles(prefs)) {
            profilesArr.put(profile.toJson())
        }
        root.put("profiles", profilesArr)
        return root.toString(2)
    }

    fun importAllFromJson(prefs: SharedPreferences, jsonText: String): Boolean {
        return try {
            val root = JSONObject(jsonText)
            val globalObj = root.optJSONObject("global") ?: return false
            val globalCfg = WindowConfig.fromJson(globalObj)

            val overridesMap = LinkedHashMap<String, WindowConfig>()
            val overridesObj = root.optJSONObject("overrides")
            if (overridesObj != null) {
                val keys = overridesObj.keys()
                while (keys.hasNext()) {
                    val pkg = keys.next()
                    val obj = overridesObj.optJSONObject(pkg) ?: continue
                    overridesMap[pkg] = WindowConfig.fromJson(obj, globalCfg).copy(enabled = true)
                }
            }

            val profilesList = mutableListOf<PresetProfile>()
            val profilesArr = root.optJSONArray("profiles")
            if (profilesArr != null) {
                for (i in 0 until profilesArr.length()) {
                    val obj = profilesArr.optJSONObject(i) ?: continue
                    PresetProfile.fromJson(obj)?.let { profilesList.add(it) }
                }
            }

            saveGlobalConfig(prefs, globalCfg)
            writeOverrides(prefs, overridesMap)
            writeUserProfiles(prefs, profilesList)
            true
        } catch (_: Throwable) {
            false
        }
    }

    private fun writeOverrides(prefs: SharedPreferences, overrides: Map<String, WindowConfig>) {
        val root = JSONObject()
        for ((pkg, cfg) in overrides) {
            root.put(pkg, cfg.toJson())
        }
        prefs.edit()
            .putString(KEY_APP_OVERRIDES, root.toString())
            .apply()
    }

    private fun writeUserProfiles(prefs: SharedPreferences, profiles: List<PresetProfile>) {
        val arr = JSONArray()
        for (p in profiles) {
            arr.put(p.toJson())
        }
        prefs.edit()
            .putString(KEY_USER_PROFILES, arr.toString())
            .apply()
    }

    /**
     * Zero-allocation hot-path config reader for hooked app processes.
     * Caches the parsed [WindowConfig] in a @Volatile field and throttles filesystem
     * hasFileChanged() checks; call [forceRefresh] on Activity.onResume for instant updates.
     */
    class HookConfigReader(
        private val targetPackage: String
    ) {
        private val xsp: XSharedPreferences = XSharedPreferences(BuildConfig.APPLICATION_ID, PREFS_NAME)

        @Volatile
        private var cachedConfig: WindowConfig? = null

        @Volatile
        private var lastCheckElapsedMs: Long = 0L

        private var lastGlobalRaw: String? = null
        private var lastOverridesRaw: String? = null

        fun getConfig(): WindowConfig {
            val cached = cachedConfig
            val now = SystemClock.uptimeMillis()
            if (cached != null && (now - lastCheckElapsedMs) < RELOAD_THROTTLE_MS) {
                return cached
            }
            return refreshInternal(force = cached == null, nowMs = now)
        }

        fun forceRefresh(): WindowConfig {
            return refreshInternal(force = true, nowMs = SystemClock.uptimeMillis())
        }

        @Synchronized
        private fun refreshInternal(force: Boolean, nowMs: Long): WindowConfig {
            val existing = cachedConfig
            if (!force && existing != null && (nowMs - lastCheckElapsedMs) < RELOAD_THROTTLE_MS) {
                return existing
            }
            lastCheckElapsedMs = nowMs

            var fileChanged = force || existing == null
            try {
                if (force || !xsp.file.canRead()) {
                    xsp.reload()
                    fileChanged = true
                } else if (xsp.hasFileChanged()) {
                    xsp.reload()
                    fileChanged = true
                }
            } catch (_: Throwable) {
                if (existing != null) return existing
            }

            if (!fileChanged && existing != null) {
                return existing
            }

            val globalRaw = xsp.getString(KEY_GLOBAL_CONFIG, null)
            val overridesRaw = xsp.getString(KEY_APP_OVERRIDES, null)

            if (existing != null && globalRaw == lastGlobalRaw && overridesRaw == lastOverridesRaw) {
                return existing
            }

            val globalCfg = if (globalRaw != null) {
                runCatching { WindowConfig.fromJson(JSONObject(globalRaw)) }.getOrDefault(WindowConfig())
            } else {
                WindowConfig()
            }

            val resolved = if (overridesRaw != null) {
                runCatching {
                    val root = JSONObject(overridesRaw)
                    val appObj = root.optJSONObject(targetPackage)
                    if (appObj != null) WindowConfig.fromJson(appObj, globalCfg).copy(enabled = true) else globalCfg
                }.getOrDefault(globalCfg)
            } else {
                globalCfg
            }

            lastGlobalRaw = globalRaw
            lastOverridesRaw = overridesRaw
            cachedConfig = resolved
            return resolved
        }

        companion object {
            private const val RELOAD_THROTTLE_MS = 1500L
        }
    }
}
