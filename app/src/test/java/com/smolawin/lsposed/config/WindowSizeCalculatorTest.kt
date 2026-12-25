package com.smolawin.lsposed.config

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class WindowSizeCalculatorTest {

    @Test
    fun exactPxCentersTargetWindowAndComputesPadding() {
        val cfg = WindowConfig(
            sizeMode = SizeSpecMode.EXACT_PX,
            widthPx = 1920,
            heightPx = 1080,
            autoSwapOrientation = true
        )
        val geo = WindowSizeCalculator.calculate(2560, 1600, cfg)!!
        assertEquals(1920, geo.targetWidth)
        assertEquals(1080, geo.targetHeight)
        assertEquals(320, geo.padLeft)
        assertEquals(320, geo.padRight)
        assertEquals(260, geo.padTop)
        assertEquals(260, geo.padBottom)
    }

    @Test
    fun exactPxAutoSwapsOrientation() {
        val cfg = WindowConfig(
            sizeMode = SizeSpecMode.EXACT_PX,
            widthPx = 1920,
            heightPx = 1080,
            autoSwapOrientation = true
        )
        val geo = WindowSizeCalculator.calculate(1600, 2560, cfg)!!
        assertEquals(1080, geo.targetWidth)
        assertEquals(1920, geo.targetHeight)
        assertEquals(260, geo.padLeft)
        assertEquals(320, geo.padTop)
    }

    @Test
    fun exactPxRespectsDisabledAutoSwapAndClamps() {
        val cfg = WindowConfig(
            sizeMode = SizeSpecMode.EXACT_PX,
            widthPx = 1920,
            heightPx = 1080,
            autoSwapOrientation = false
        )
        val geo = WindowSizeCalculator.calculate(1600, 2560, cfg)!!
        assertEquals(1600, geo.targetWidth)
        assertEquals(1080, geo.targetHeight)
    }

    @Test
    fun percentageModeScalesFoldableAndSwapsOrientation() {
        val cfg = WindowConfig(
            sizeMode = SizeSpecMode.PERCENTAGE,
            widthPercent = 80,
            heightPercent = 90,
            autoSwapOrientation = true
        )
        // Portrait 1000 x 2000 -> matches config (80 < 90) -> 800 x 1800
        val portrait = WindowSizeCalculator.calculate(1000, 2000, cfg)!!
        assertEquals(800, portrait.targetWidth)
        assertEquals(1800, portrait.targetHeight)

        // Landscape 2000 x 1000 -> swaps to 90% width x 80% height -> 1800 x 800
        val landscape = WindowSizeCalculator.calculate(2000, 1000, cfg)!!
        assertEquals(1800, landscape.targetWidth)
        assertEquals(800, landscape.targetHeight)
    }

    @Test
    fun aspectScaleModeFitsAndScalesCleanly() {
        val cfg = WindowConfig(
            sizeMode = SizeSpecMode.ASPECT_SCALE,
            aspectW = 16,
            aspectH = 9,
            aspectScalePercent = 90,
            autoSwapOrientation = true
        )
        // 2560 x 1600 (16:10) -> 16:9 fits width=2560, height=1440 -> * 0.9 = 2304 x 1296
        val geo = WindowSizeCalculator.calculate(2560, 1600, cfg)!!
        assertEquals(2304, geo.targetWidth)
        assertEquals(1296, geo.targetHeight)
    }

    @Test
    fun clampsOffsetsSoWindowNeverLeavesScreen() {
        val cfg = WindowConfig(
            widthPx = 1000,
            heightPx = 1000,
            offsetXPx = 9999,
            offsetYPx = -9999
        )
        val geo = WindowSizeCalculator.calculate(1400, 1600, cfg)!!
        assertEquals(200, geo.offsetX)
        assertEquals(-300, geo.offsetY)
        assertEquals(400, geo.left)
        assertEquals(0, geo.top)
        assertEquals(1400, geo.right)
        assertEquals(1000, geo.bottom)
    }

    @Test
    fun computesDpiModesCorrectly() {
        val geo = WindowSizeCalculator.calculate(
            2000,
            1000,
            WindowConfig(sizeMode = SizeSpecMode.PERCENTAGE, widthPercent = 75, heightPercent = 75)
        )!!
        assertNotNull(geo)
        assertEquals(0.75f, geo.scaleFactor, 0.001f)

        assertNull(WindowSizeCalculator.computeTargetDpi(480, geo, WindowConfig(dpiMode = DpiMode.KEEP_ORIGINAL)))
        assertEquals(
            360,
            WindowSizeCalculator.computeTargetDpi(480, geo, WindowConfig(dpiMode = DpiMode.AUTO_SCALE))
        )
        assertEquals(
            320,
            WindowSizeCalculator.computeTargetDpi(
                480,
                geo,
                WindowConfig(dpiMode = DpiMode.CUSTOM_DPI, customDpi = 320)
            )
        )
    }

    @Test
    fun fitAspectMatchesPortraitAndLandscapeCorrectly() {
        // Tall portrait phone (1080 x 2400) -> 16:9 should produce 1080 x 1920 (9:16 portrait), NOT 1080 x 608
        assertEquals(1080 to 1920, WindowSizeCalculator.fitAspect(1080, 2400, 16.0, 9.0))
        assertEquals(1080 to 1440, WindowSizeCalculator.fitAspect(1080, 2400, 4.0, 3.0))
        assertEquals(1080 to 1080, WindowSizeCalculator.fitAspect(1080, 2400, 1.0, 1.0))

        // Shorter portrait tablet (1080 x 1600) -> 16:9 constrained by height -> 900 x 1600
        assertEquals(900 to 1600, WindowSizeCalculator.fitAspect(1080, 1600, 16.0, 9.0))

        // Wide landscape phone (2400 x 1080) -> 16:9 -> 1920 x 1080
        assertEquals(1920 to 1080, WindowSizeCalculator.fitAspect(2400, 1080, 16.0, 9.0))
        assertEquals(1440 to 1080, WindowSizeCalculator.fitAspect(2400, 1080, 4.0, 3.0))
    }
}
