package com.smolawin.lsposed.config

import org.json.JSONObject

data class PresetProfile(
    val id: String,
    val name: String,
    val config: WindowConfig,
    val builtIn: Boolean = false
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("config", config.toJson())
    }

    companion object {
        fun fromJson(json: JSONObject): PresetProfile? {
            val id = json.optString("id", "").trim()
            val name = json.optString("name", "").trim()
            val cfgObj = json.optJSONObject("config") ?: return null
            if (id.isEmpty() || name.isEmpty()) return null
            return PresetProfile(
                id = id,
                name = name,
                config = WindowConfig.fromJson(cfgObj),
                builtIn = false
            )
        }

        val BUILT_IN_PROFILES: List<PresetProfile> = listOf(
            PresetProfile(
                id = "builtin_game_16_9",
                name = "游戏 16:9 (90%)",
                config = WindowConfig(
                    sizeMode = SizeSpecMode.ASPECT_SCALE,
                    aspectW = 16,
                    aspectH = 9,
                    aspectScalePercent = 90,
                    autoSwapOrientation = true,
                    immersiveMode = true,
                    blockBorderTouch = true
                ),
                builtIn = true
            )
        )
    }
}
