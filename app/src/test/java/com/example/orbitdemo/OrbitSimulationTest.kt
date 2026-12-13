package com.example.orbitdemo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot

class OrbitSimulationTest {

    @Test
    fun anglesAdvanceBySpeed() {
        val sim = OrbitSimulation()
        val orb = sim.orbs[0]
        val before = orb.angle
        repeat(20) { sim.update(0.05f) }
        assertEquals(before + orb.angularSpeed, orb.angle, 1e-3f)
    }

    @Test
    fun orbPositionStaysOnOrbitRadius() {
        val sim = OrbitSimulation()
        repeat(37) { sim.update(1f / 60f) }
        for (orb in sim.orbs) {
            val (x, y) = sim.orbPosition(orb)
            val dist = hypot(x - sim.centerX, y - sim.centerY)
            assertEquals(orb.orbitRadius, dist, 1e-5f)
        }
    }

    @Test
    fun dragSmoothsInsteadOfTeleporting() {
        val sim = OrbitSimulation()
        sim.dragTo(0.3f, 0f)
        sim.update(1f / 60f)
        assertTrue(sim.centerX > 0f)
        assertTrue(sim.centerX < 0.1f)
        repeat(240) { sim.update(1f / 60f) }
        assertEquals(0.3f, sim.centerX, 0.002f)
    }

    @Test
    fun dragTargetIsClamped() {
        val sim = OrbitSimulation()
        sim.dragTo(10f, -10f)
        repeat(180) { sim.update(1f / 60f) }
        assertTrue(sim.centerX <= 0.35f + 0.002f)
        assertTrue(sim.centerY >= -0.35f - 0.002f)
    }

    @Test
    fun springReturnsCenterAfterFling() {
        val sim = OrbitSimulation()
        sim.dragTo(0.3f, 0f)
        repeat(120) { sim.update(1f / 60f) }
        sim.endDrag(1.5f, 0f)
        repeat(240) { sim.update(1f / 60f) }
        assertTrue(abs(sim.centerX) < 0.05f)
    }

    @Test
    fun strongFlingStaysBounded() {
        val sim = OrbitSimulation()
        sim.endDrag(3f, 3f)
        var maxAbs = 0f
        repeat(240) {
            sim.update(1f / 60f)
            maxAbs = maxOf(maxAbs, abs(sim.centerX), abs(sim.centerY))
        }
        assertTrue("maxAbs=$maxAbs", maxAbs <= 0.451f)
    }

    @Test
    fun flingMovesCenterImmediately() {
        val sim = OrbitSimulation()
        sim.endDrag(2f, 0f)
        sim.update(0.1f)
        assertTrue(sim.centerX > 0.05f)
    }

    @Test
    fun hugeDeltaIsClamped() {
        val sim = OrbitSimulation()
        val orb = sim.orbs[0]
        val before = orb.angle
        sim.update(10f)
        assertEquals(before + orb.angularSpeed * 0.05f, orb.angle, 1e-4f)
    }

    @Test
    fun ringTiltOscillatesWithinRange() {
        val sim = OrbitSimulation()
        var min = Float.MAX_VALUE
        var max = -Float.MAX_VALUE
        repeat(600) {
            sim.update(1f / 60f)
            min = minOf(min, sim.ringTilt)
            max = maxOf(max, sim.ringTilt)
        }
        assertTrue(min >= -0.371f)
        assertTrue(max <= -0.229f)
        assertTrue(max - min > 0.05f)
    }
}
