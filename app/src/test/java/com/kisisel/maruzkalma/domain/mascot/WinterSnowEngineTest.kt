package com.kisisel.maruzkalma.domain.mascot

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WinterSnowEngineTest {

    @Test
    fun `edge fade is 1 at center and 0 on all four edges`() {
        assertEquals(1f, edgeFadeAlpha(0.5f, 0.5f), 0.0001f)
        assertEquals(1f, edgeFadeAlpha(0.3f, 0.7f), 0.0001f)
        assertEquals(0f, edgeFadeAlpha(0f, 0.5f), 0.0001f)
        assertEquals(0f, edgeFadeAlpha(1f, 0.5f), 0.0001f)
        assertEquals(0f, edgeFadeAlpha(0.5f, 0f), 0.0001f)
        assertEquals(0f, edgeFadeAlpha(0.5f, 1f), 0.0001f)
    }

    @Test
    fun `edge fade is smooth and monotonic inside outer 25 percent strip`() {
        val a = edgeFadeAlpha(0.05f, 0.5f)
        val b = edgeFadeAlpha(0.125f, 0.5f)
        val c = edgeFadeAlpha(0.20f, 0.5f)
        assertTrue(a > 0f && a < b && b < c && c < 1f)
    }

    @Test
    fun `wind pushes flakes in wind direction and decays to zero`() {
        val engine = WinterSnowEngine(random = Random(5))
        engine.wake()
        engine.step(0.03f)
        val before = engine.u[0]
        engine.applyWind(0.9f)
        assertTrue(engine.windVx > 0.8f)
        engine.step(0.03f)
        assertTrue(engine.u[0] > before)
        repeat(60) { engine.step(0.05f) }
        assertEquals(0f, engine.windVx, 0.0001f)
    }

    @Test
    fun `engine fades out and sleeps after idle then wakes instantly`() {
        val engine = WinterSnowEngine(random = Random(3))
        engine.wake()
        assertTrue(engine.isAnimating)
        repeat(100) { engine.step(0.05f) }
        assertTrue(engine.globalAlpha > 0.99f)
        repeat(300) { engine.step(0.05f) }
        assertEquals(0f, engine.globalAlpha, 0.0001f)
        assertFalse(engine.isAnimating)
        engine.wake()
        assertTrue(engine.isAnimating)
    }

    @Test
    fun `snow accumulation grows over 7s, stays static on sleep, and scatters then regrows`() {
        val engine = WinterSnowEngine(random = Random(7))
        engine.wake()
        assertEquals(0f, engine.snowAccumulation, 0.0001f)

        // ~7.5 sn içinde 1f seviyesine ulaşır
        repeat(150) { engine.step(0.05f) }
        assertEquals(1f, engine.snowAccumulation, 0.001f)

        // 18-20 sn hareketsizlikte yağış uykuya geçer ama birikmiş kar statik kalır
        repeat(300) { engine.step(0.05f) }
        assertFalse(engine.isAnimating)
        assertEquals(0f, engine.globalAlpha, 0.0001f)
        assertEquals(1f, engine.snowAccumulation, 0.001f)

        // Rüzgar/sallama savrulması birikimi yumuşakça azaltır, ardından tekrar birikir
        engine.scatter(impulse = 0.85f, amount = 0.35f)
        assertTrue(engine.isAnimating)
        repeat(12) { engine.step(0.05f) }
        assertTrue(engine.snowAccumulation < 0.8f)

        repeat(100) { engine.step(0.05f) }
        assertTrue(engine.snowAccumulation > 0.95f)
    }

    @Test
    fun `pompom follows tilt with spring lag and swipe impulse swings then settles`() {
        val p = PomPomPhysics()
        p.step(0.016f, gravityTargetDeg = 20f)
        assertTrue(p.angleDeg > 0f && p.angleDeg < 13f)
        repeat(300) { p.step(0.016f, gravityTargetDeg = 20f) }
        assertEquals(13f, p.angleDeg, 0.3f)

        p.reset()
        p.step(0.016f, 0f, swipeImpulseDegPerSec = 120f)
        assertTrue(p.angleDeg > 0f)
        repeat(400) { p.step(0.016f, 0f) }
        assertTrue(p.isSettled(0f))
    }

    @Test
    fun `snow policy requires enabled and foreground and ignores single scale false positive`() {
        assertTrue(WinterSnowPolicy.shouldAnimateSnow(snowEnabled = true, isForeground = true, animationsRemoved = false))
        assertFalse(WinterSnowPolicy.shouldAnimateSnow(snowEnabled = false, isForeground = true, animationsRemoved = false))
        assertFalse(WinterSnowPolicy.shouldAnimateSnow(snowEnabled = true, isForeground = false, animationsRemoved = false))
        assertFalse(WinterSnowPolicy.shouldAnimateSnow(snowEnabled = true, isForeground = true, animationsRemoved = true))

        assertTrue(WinterSnowPolicy.isAnimationsRemoved(0f, 0f, 0f))
        assertFalse(WinterSnowPolicy.isAnimationsRemoved(0f, 1f, 1f))
        assertFalse(WinterSnowPolicy.isAnimationsRemoved(0.5f, 0.5f, 0.5f))
        assertFalse(WinterSnowPolicy.isAnimationsRemoved(1f, 1f, 1f))
    }

    @Test
    fun `winter season helper defaults on only in December through February`() {
        assertTrue(WinterSeasonHelper.isWinterMonth(12))
        assertTrue(WinterSeasonHelper.isWinterMonth(1))
        assertTrue(WinterSeasonHelper.isWinterMonth(2))
        assertFalse(WinterSeasonHelper.isWinterMonth(3))
        assertFalse(WinterSeasonHelper.isWinterMonth(7))
        assertFalse(WinterSeasonHelper.isWinterMonth(11))
    }
}
