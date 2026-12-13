package com.example.orbitdemo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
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
    fun anglesStayWrappedAfterLongRun() {
        val sim = OrbitSimulation()
        repeat(2000) { sim.update(1f / 60f) }
        for (orb in sim.orbs) {
            assertTrue(orb.angle >= 0f && orb.angle < 2 * PI.toFloat())
        }
    }

    @Test
    fun orbScenePointStaysOnOrbitInXZPlane() {
        val sim = OrbitSimulation()
        repeat(37) { sim.update(1f / 60f) }
        for (orb in sim.orbs) {
            val (x, y, z) = sim.orbScenePoint(orb)
            val dist3d = kotlin.math.sqrt(x * x + y * y + z * z)
            assertEquals(orb.orbitRadius, dist3d, 1e-5f)
        }
    }

    @Test
    fun projectPointIdentityCamera() {
        val sim = OrbitSimulation()
        sim.rotateBy(0f, -0.55f)
        sim.rollBy(0f)
        val px = sim.projectPoint(1f, 0f, 0f)
        assertEquals(1f, px.first, 1e-5f)
        assertEquals(0f, px.second, 1e-5f)
        assertEquals(1f, px.third, 1e-5f)
        val py = sim.projectPoint(0f, 1f, 0f)
        assertEquals(0f, py.first, 1e-5f)
        assertEquals(-1f, py.second, 1e-5f)
    }

    @Test
    fun yaw90MovesXToMinusZ() {
        val sim = OrbitSimulation()
        sim.rotateBy((PI / 2).toFloat(), -0.55f)
        val p = sim.projectPoint(1f, 0f, 0f)
        assertEquals(0f, p.first, 1e-4f)
        assertTrue(p.third < 0.9f)
    }

    @Test
    fun pitchIsClamped() {
        val sim = OrbitSimulation()
        sim.rotateBy(0f, 10f)
        assertEquals(1.45f, sim.pitch, 1e-6f)
        sim.rotateBy(0f, -10f)
        assertEquals(-1.45f, sim.pitch, 1e-6f)
    }

    @Test
    fun rollWrapsAround() {
        val sim = OrbitSimulation()
        sim.rollBy(7f)
        assertTrue(sim.roll >= 0f && sim.roll < 2 * PI.toFloat())
        assertEquals(7f - 2 * PI.toFloat(), sim.roll, 1e-4f)
    }

    @Test
    fun cameraFlingDecays() {
        val sim = OrbitSimulation()
        sim.endCameraDrag(2f, 0f, 0f)
        sim.update(0.1f)
        assertTrue(sim.yaw > 0.05f)
        repeat(240) { sim.update(1f / 60f) }
        assertTrue(abs(sim.velYaw) < 0.05f)
    }

    @Test
    fun cameraVelocityIsClamped() {
        val sim = OrbitSimulation()
        sim.endCameraDrag(99f, -99f, 99f)
        assertEquals(4f, sim.velYaw, 1e-6f)
        assertEquals(-4f, sim.velPitch, 1e-6f)
        assertEquals(4f, sim.velRoll, 1e-6f)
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
    fun fitScaleKeepsSceneInsideFrame() {
        val sim = OrbitSimulation()
        sim.rotateBy(0.7f, 0.5f)
        sim.rollBy(0.4f)
        val pts = mutableListOf<Triple<Float, Float, Float>>()
        for (i in 0 until 72) {
            val a = i / 72f * 2 * PI.toFloat()
            pts += sim.projectPoint(kotlin.math.cos(a) * 0.82f, 0f, kotlin.math.sin(a) * 0.82f)
            pts += sim.projectPoint(sim.ringPoint(a).first, sim.ringPoint(a).second, sim.ringPoint(a).third)
        }
        val maxX = pts.maxOf { abs(it.first) }
        val maxY = pts.maxOf { abs(it.second) }
        val scale = OrbitSimulation.fitScale(maxX, maxY, 1000f, 2000f)
        for (p in pts) {
            assertTrue(abs(p.first * scale) <= 420f + 0.01f)
            assertTrue(abs(p.second * scale) <= 840f + 0.01f)
        }
    }

    @Test
    fun motionBlurLengthScalesAndCaps() {
        assertEquals(0f, OrbitSimulation.motionBlurLength(0f, 50f), 1e-6f)
        assertEquals(4.5f, OrbitSimulation.motionBlurLength(100f, 50f), 1e-5f)
        assertEquals(110f, OrbitSimulation.motionBlurLength(10000f, 50f), 1e-4f)
    }

    @Test
    fun clockwiseTwistMovesRightPointDown() {
        // Конвенция знака фикса ревью: View передаёт rollBy(-delta), где delta>0 —
        // поворот пальцев по часовой стрелке в экранных координатах (Y вниз).
        // Точка справа при этом должна уйти вниз экрана (screen y > 0).
        val sim = OrbitSimulation()
        sim.rotateBy(0f, -0.55f)
        sim.rollBy(-(PI / 2).toFloat())
        val p = sim.projectPoint(1f, 0f, 0f)
        assertEquals(0f, p.first, 1e-4f)
        assertEquals(1f, p.second, 1e-4f)
    }

    @Test
    fun heldOrbDoesNotAdvanceByBaseSpeed() {
        val sim = OrbitSimulation()
        val orb = sim.orbs[0]
        val before = orb.angle
        sim.holdOrb(orb)
        repeat(20) { sim.update(0.05f) }
        assertEquals(before, orb.angle, 1e-6f)
        sim.spinOrb(orb, 0.3f)
        assertEquals(before + 0.3f, orb.angle, 1e-5f)
        assertTrue(orb.isHeld)
        sim.flingOrb(orb, 2f)
        assertTrue(!orb.isHeld)
    }

    @Test
    fun defaultStateIsInvertedWithIntro() {
        val sim = OrbitSimulation()
        assertEquals(1f, sim.invertT, 1e-6f)
        assertEquals(1f, sim.invertTarget, 1e-6f)
        assertTrue(sim.introActive)
        assertEquals(2.3f, sim.zoom, 1e-6f)
        assertEquals(0.55f, sim.zoomTarget, 1e-6f)
        sim.update(1f / 60f)
        assertTrue(sim.zoom < 2.3f && sim.zoom > 0.55f)
        repeat(80) { sim.update(0.05f) }
        assertTrue(!sim.introActive)
        assertEquals(0.55f, sim.zoom, 1e-3f)
    }

    @Test
    fun pinchCancelsIntro() {
        val sim = OrbitSimulation()
        sim.pinchZoom(1f)
        assertTrue(!sim.introActive)
    }

    @Test
    fun orbitPlanesAutoRotateOppositeDirections() {
        val sim = OrbitSimulation()
        val yaw0Outer = sim.orbitPlanes[0].yaw
        val yaw0Inner = sim.orbitPlanes[1].yaw
        repeat(60) { sim.update(1f / 60f) }
        var dOuter = sim.orbitPlanes[0].yaw - yaw0Outer
        var dInner = sim.orbitPlanes[1].yaw - yaw0Inner
        val tau = 2 * PI.toFloat()
        if (dOuter > PI.toFloat()) dOuter -= tau
        if (dOuter < -PI.toFloat()) dOuter += tau
        if (dInner > PI.toFloat()) dInner -= tau
        if (dInner < -PI.toFloat()) dInner += tau
        assertTrue("dOuter=$dOuter", dOuter < -0.1f)
        assertTrue("dInner=$dInner", dInner > 0.1f)
    }

    @Test
    fun heldPlaneDoesNotAutoRotateButOtherDoes() {
        val sim = OrbitSimulation()
        sim.rotatePlane(0, 0f, 0f)
        val yaw0 = sim.orbitPlanes[0].yaw
        val yaw1 = sim.orbitPlanes[1].yaw
        repeat(60) { sim.update(1f / 60f) }
        assertEquals(yaw0, sim.orbitPlanes[0].yaw, 1e-6f)
        assertTrue(sim.orbitPlanes[1].yaw != yaw1)
    }

    @Test
    fun planePitchAndVelocityAreClamped() {
        val sim = OrbitSimulation()
        sim.rotatePlane(0, 0f, 10f)
        assertEquals(1.2f, sim.orbitPlanes[0].pitch, 1e-6f)
        sim.endPlaneDrag(0, 99f, -99f)
        assertEquals(4f, sim.orbitPlanes[0].velYaw, 1e-6f)
        assertEquals(-4f, sim.orbitPlanes[0].velPitch, 1e-6f)
        assertTrue(!sim.orbitPlanes[0].held)
    }

    @Test
    fun orbitalAngleRoundtripsWithRotatedPlane() {
        val sim = OrbitSimulation()
        sim.rotatePlane(0, 0.7f, 0.1f)
        val orb = sim.orbs[0]
        val scene = sim.orbScenePoint(orb)
        val p = sim.projectPoint(scene.first, scene.second, scene.third)
        val recovered = sim.orbitalAngleFromScreen(p.first / p.third, p.second / p.third, 0)
        var diff = abs(recovered - orb.angle) % (2 * PI.toFloat())
        if (diff > PI.toFloat()) diff = 2 * PI.toFloat() - diff
        assertTrue("diff=$diff", diff < 1e-3f)
    }

    @Test
    fun orbitalAngleDoesNotFlipBeyondHorizon() {
        val sim = OrbitSimulation()
        var prev: Float? = null
        for (syI in 1..16) {
            val sy = -0.8f - syI * 0.1f
            val a = sim.orbitalAngleFromScreen(0f, sy, 1)
            val p = prev
            if (p != null) {
                var d = abs(a - p) % (2 * PI.toFloat())
                if (d > PI.toFloat()) d = 2 * PI.toFloat() - d
                assertTrue("sy=$sy jump=$d", d < 0.5f)
            }
            prev = a
        }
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

    @Test
    fun zoomClampsAndSmooths() {
        val sim = OrbitSimulation()
        sim.pinchZoom(100f)
        assertEquals(2.4f, sim.zoomTarget, 1e-6f)
        sim.pinchZoom(0.001f)
        assertEquals(0.35f, sim.zoomTarget, 1e-6f)

        val sim2 = OrbitSimulation()
        repeat(80) { sim2.update(0.05f) }
        assertTrue(!sim2.introActive)
        assertEquals(0.55f, sim2.zoom, 0.01f)
        sim2.pinchZoom(3.636f)
        sim2.update(1f / 60f)
        assertTrue(sim2.zoom > 0.55f && sim2.zoom < 1.0f)
        repeat(180) { sim2.update(1f / 60f) }
        assertEquals(2f, sim2.zoom, 0.01f)
    }

    @Test
    fun inversionTogglesAndAnimates() {
        val sim = OrbitSimulation()
        sim.toggleInversion()
        assertEquals(0f, sim.invertTarget, 1e-6f)
        sim.update(1f / 60f)
        assertTrue(sim.invertT > 0.7f && sim.invertT < 1f)
        repeat(180) { sim.update(1f / 60f) }
        assertEquals(0f, sim.invertT, 0.01f)
        sim.toggleInversion()
        repeat(180) { sim.update(1f / 60f) }
        assertEquals(1f, sim.invertT, 0.01f)
    }

    @Test
    fun spinOrbMovesAngleAndClearsExtraVelocity() {
        val sim = OrbitSimulation()
        val orb = sim.orbs[0]
        sim.flingOrb(orb, 2f)
        sim.spinOrb(orb, 0.5f)
        assertEquals(0f, orb.extraAngleVel, 1e-6f)
        assertEquals(1.3f, orb.angle, 1e-5f)
    }

    @Test
    fun flingOrbOutrunsBaseSpeedAndDecays() {
        val sim = OrbitSimulation()
        val orb = sim.orbs[0]
        val before = orb.angle
        sim.flingOrb(orb, 3f)
        repeat(30) { sim.update(1f / 60f) }
        var delta = orb.angle - before
        val tau = 2 * PI.toFloat()
        if (delta < 0f) delta += tau
        assertTrue("delta=$delta", delta > 1.1f && delta < 1.6f)
        assertTrue(abs(orb.extraAngleVel) < 1.7f)
    }

    @Test
    fun orbitalAngleRoundtripsThroughProjection() {
        val sim = OrbitSimulation()
        sim.rotateBy(0.6f, 0.25f)
        sim.rollBy(0.4f)
        val orb = sim.orbs[1]
        val scene = sim.orbScenePoint(orb)
        val p = sim.projectPoint(scene.first, scene.second, scene.third)
        val recovered = sim.orbitalAngleFromScreen(p.first / p.third, p.second / p.third)
        var diff = abs(recovered - orb.angle) % (2 * PI.toFloat())
        if (diff > PI.toFloat()) diff = 2 * PI.toFloat() - diff
        assertTrue("diff=$diff", diff < 1e-3f)
    }
}
