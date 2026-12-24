package com.winlator.cmod.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GamePerformanceBoosterTest {

    @Test
    fun targetWorkDurationRespectsFpsBounds() {
        assertEquals(16_666_666L, GamePerformanceBooster.computeTargetNs(60.0))
        assertEquals(8_333_333L, GamePerformanceBooster.computeTargetNs(120.0))
        assertEquals(4_166_667L, GamePerformanceBooster.computeTargetNs(240.0))
        assertEquals(16_666_666L, GamePerformanceBooster.computeTargetNs(20.0))
        assertEquals(4_000_000L, GamePerformanceBooster.computeTargetNs(500.0))
    }

    @Test
    fun holdingPaceAvoidsLowFpsFalsePositivesOnHighRefreshPanels() {
        // Explicit FPS cap
        assertTrue(GamePerformanceBooster.isHoldingPace(60.0, 120.0, 60))
        assertTrue(GamePerformanceBooster.isHoldingPace(30.0, 120.0, 30))
        assertFalse(GamePerformanceBooster.isHoldingPace(45.0, 120.0, 60))
        // Uncapped 60Hz and 120Hz panels
        assertTrue(GamePerformanceBooster.isHoldingPace(59.0, 60.0, 0))
        assertTrue(GamePerformanceBooster.isHoldingPace(60.0, 120.0, 0))
        assertFalse("30 FPS on uncapped 120Hz must keep boosting", GamePerformanceBooster.isHoldingPace(30.0, 120.0, 0))
        assertFalse("40 FPS on uncapped 120Hz must keep boosting", GamePerformanceBooster.isHoldingPace(40.0, 120.0, 0))
        assertFalse("30 FPS on uncapped 60Hz must keep boosting", GamePerformanceBooster.isHoldingPace(30.0, 60.0, 0))
        assertFalse(GamePerformanceBooster.isHoldingPace(5.0, 60.0, 0))
    }

    @Test
    fun ignoredProcessesHandleKernel15CharTruncation() {
        assertTrue(GamePerformanceBooster.isIgnoredProcess("steamwebhelper."))
        assertTrue(GamePerformanceBooster.isIgnoredProcess("steamservice.ex"))
        assertTrue(GamePerformanceBooster.isIgnoredProcess("wineserver"))
        assertFalse(GamePerformanceBooster.isIgnoredProcess("enderliliesstea"))
    }

    @Test
    fun reportWorkDurationScalesWithDeficitAndThermalHeadroom() {
        val target = 10_000_000L
        val holding = GamePerformanceBooster.computeReportWorkNs(target, 60.0, 60.0, true, Float.NaN)
        assertTrue("Holding pace should stay inside budget", holding < target)

        val boosting = GamePerformanceBooster.computeReportWorkNs(target, 30.0, 60.0, false, Float.NaN)
        assertTrue("Deficit should push above target", boosting > target)

        val thermallyRamped = GamePerformanceBooster.computeReportWorkNs(target, 30.0, 60.0, false, 0.92f)
        assertTrue("Thermal ramp should reduce boost gain", thermallyRamped in target until boosting)
    }

    @Test
    fun selectThreadsUsesHysteresisAndGraphicsBonus() {
        val loads = mapOf(
            101 to GamePerformanceBooster.ThreadLoad(101, "game-main", 0.72, 0.0),
            102 to GamePerformanceBooster.ThreadLoad(102, "dxvk-submit", 0.45, 0.12),
            103 to GamePerformanceBooster.ThreadLoad(103, "worker", 0.30, 0.0),
            104 to GamePerformanceBooster.ThreadLoad(104, "prev-hot", 0.25, 0.0)
        )
        val picked = GamePerformanceBooster.selectThreads(setOf(104), loads)
        assertArrayEquals(intArrayOf(104, 101, 102), picked)
    }
}
