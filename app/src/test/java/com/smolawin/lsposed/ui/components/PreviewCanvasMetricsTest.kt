package com.smolawin.lsposed.ui.components

import com.smolawin.lsposed.config.SizeSpecMode
import com.smolawin.lsposed.config.WindowConfig
import com.smolawin.lsposed.config.WindowSizeCalculator
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PreviewCanvasMetricsTest {

    @Test
    fun hitTestStrictlyMatchesDrawnBlueWindowBoxOnly() {
        // Portrait phone 1080 x 2400 inside a wide 900 x 600 px preview canvas
        val cfg = WindowConfig(
            sizeMode = SizeSpecMode.PERCENTAGE,
            widthPercent = 60,
            heightPercent = 50,
            offsetXPx = 0,
            offsetYPx = 0
        )
        val geo = WindowSizeCalculator.calculate(1080, 2400, cfg)!!
        val m = computePreviewCanvasMetrics(
            canvasWidth = 900f,
            canvasHeight = 600f,
            padPx = 20f,
            physicalWidth = 1080,
            physicalHeight = 2400,
            winLeftPx = geo.left.toFloat(),
            winTopPx = geo.top.toFloat(),
            winWidthPx = geo.targetWidth.toFloat(),
            winHeightPx = geo.targetHeight.toFloat()
        )

        val cx = m.winLeft + m.winWidth / 2f
        val cy = m.winTop + m.winHeight / 2f

        // Center and corners inside the blue window must hit
        assertTrue(m.containsInBlueWindow(cx, cy))
        assertTrue(m.containsInBlueWindow(m.winLeft + 1f, m.winTop + 1f))
        assertTrue(m.containsInBlueWindow(m.winLeft + m.winWidth - 1f, m.winTop + m.winHeight - 1f))

        // Black border inside phone frame but outside blue box must NOT hit
        assertFalse(m.containsInBlueWindow(m.screenLeft + 2f, cy))
        assertFalse(m.containsInBlueWindow(m.screenLeft + m.screenWidth - 2f, cy))
        assertFalse(m.containsInBlueWindow(cx, m.screenTop + 2f))
        assertFalse(m.containsInBlueWindow(cx, m.screenTop + m.screenHeight - 2f))

        // Empty card margins outside phone bezel on left and right must NOT hit
        assertFalse(m.containsInBlueWindow(10f, cy))
        assertFalse(m.containsInBlueWindow(890f, cy))
    }

    @Test
    fun hitTestTracksOffsetBlueBoxAccurately() {
        val cfg = WindowConfig(
            sizeMode = SizeSpecMode.PERCENTAGE,
            widthPercent = 40,
            heightPercent = 40,
            offsetXPx = 300,
            offsetYPx = -600
        )
        val geo = WindowSizeCalculator.calculate(1080, 2400, cfg)!!
        val m = computePreviewCanvasMetrics(
            canvasWidth = 900f,
            canvasHeight = 600f,
            padPx = 20f,
            physicalWidth = 1080,
            physicalHeight = 2400,
            winLeftPx = geo.left.toFloat(),
            winTopPx = geo.top.toFloat(),
            winWidthPx = geo.targetWidth.toFloat(),
            winHeightPx = geo.targetHeight.toFloat()
        )

        // Screen center is now outside the top-right-shifted blue box
        val screenCenterX = m.screenLeft + m.screenWidth / 2f
        val screenCenterY = m.screenTop + m.screenHeight / 2f
        assertFalse(m.containsInBlueWindow(screenCenterX, screenCenterY))

        // Actual shifted blue box center must hit
        assertTrue(m.containsInBlueWindow(m.winLeft + m.winWidth / 2f, m.winTop + m.winHeight / 2f))
    }
}
