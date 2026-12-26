package com.smolawin.lsposed.config

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class WindowConfigSerializationTest {

    @Test
    fun roundTripsAllWindowConfigFields() {
        val original = WindowConfig(
            enabled = true,
            sizeMode = SizeSpecMode.ASPECT_SCALE,
            widthPx = 1920,
            heightPx = 1080,
            widthPercent = 82,
            heightPercent = 88,
            aspectW = 4,
            aspectH = 3,
            aspectScalePercent = 85,
            autoSwapOrientation = false,
            offsetXPx = -40,
            offsetYPx = 65,
            mode = WindowMode.DECOR_PADDING,
            immersiveMode = false,
            blockBorderTouch = true,
            dpiMode = DpiMode.AUTO_SCALE,
            customDpi = 380,
            spoofDisplayMetrics = true,
            constrainFullscreenDialogs = false,
            pauseInMultiWindow = false,
            debugLogging = true
        )

        val restored = WindowConfig.fromJson(JSONObject(original.toJson().toString()))
        assertEquals(original, restored)
    }

    @Test
    fun loadsLegacyV1ConfigWithSafeDefaults() {
        val legacyJson = JSONObject("""{"enabled":true,"widthPx":1440,"heightPx":900,"mode":0,"deadzoneMarginPx":24}""")
        val restored = WindowConfig.fromJson(legacyJson)

        assertEquals(SizeSpecMode.EXACT_PX, restored.sizeMode)
        assertEquals(1440, restored.widthPx)
        assertEquals(900, restored.heightPx)
        assertEquals(DpiMode.KEEP_ORIGINAL, restored.dpiMode)
        assertEquals(true, restored.blockBorderTouch)
        assertEquals(true, restored.constrainFullscreenDialogs)
        assertEquals(true, restored.pauseInMultiWindow)
        assertEquals(1, PresetProfile.BUILT_IN_PROFILES.size)
    }

    @Test
    fun roundTripsPresetProfile() {
        val profile = PresetProfile(
            id = "user_1",
            name = "音游配置",
            config = WindowConfig(
                sizeMode = SizeSpecMode.PERCENTAGE,
                widthPercent = 78,
                heightPercent = 92
            )
        )
        val restored = PresetProfile.fromJson(JSONObject(profile.toJson().toString()))
        assertNotNull(restored)
        assertEquals(profile.id, restored!!.id)
        assertEquals(profile.name, restored.name)
        assertEquals(profile.config, restored.config)
    }
}
