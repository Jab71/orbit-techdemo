package com.example.orbitdemo

import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Чистая симуляция технодемки: спутники на орбитах в плоскости XZ,
 * псевдо-3D камера (yaw вокруг Y, pitch вокруг X, roll вокруг Z),
 * перспективная проекция и инерция камеры после флинга.
 *
 * Единицы сцены — доли половины меньшей стороны экрана:
 * внешняя орбита 0.82, внутренняя 0.60, планета 0.256, кольцо 0.47×0.14.
 */
class OrbitSimulation {

    class Orb(
        val orbitRadius: Float,
        var angle: Float,
        val angularSpeed: Float,
        val size: Float
    )

    val orbs: List<Orb> = listOf(
        Orb(0.82f, 0.8f, 0.55f, 0.115f),
        Orb(0.82f, 3.4f, 0.55f, 0.095f),
        Orb(0.82f, 5.0f, 0.55f, 0.080f),
        Orb(0.60f, 2.2f, 1.1f, 0.105f),
        Orb(0.60f, 5.3f, 1.1f, 0.085f)
    )

    var yaw: Float = 0f
        private set
    var pitch: Float = 0.55f
        private set
    var roll: Float = 0f
        private set
    var velYaw: Float = 0f
        private set
    var velPitch: Float = 0f
        private set
    var velRoll: Float = 0f
        private set
    var isDraggingCamera: Boolean = false
        private set

    private var elapsed: Float = 0f

    /** Наклон плоскости кольца планеты: медленно покачивается вокруг -0.30 рад. */
    val ringTilt: Float
        get() = -0.30f + 0.07f * sin(elapsed * 0.8f)

    fun update(dtSeconds: Float) {
        val dt = dtSeconds.coerceIn(0f, 0.05f)
        if (dt == 0f) return
        elapsed += dt
        val period = TAU / 0.8f
        if (elapsed >= period) elapsed -= period

        val velMag = sqrt(velYaw * velYaw + velPitch * velPitch + velRoll * velRoll)
        val boost = 1f + minOf(1f, velMag * 0.25f)
        for (orb in orbs) {
            orb.angle = normalizeAngle(orb.angle + orb.angularSpeed * boost * dt)
        }

        if (!isDraggingCamera) {
            yaw = normalizeAngle(yaw + velYaw * dt)
            pitch += velPitch * dt
            if (pitch > PITCH_LIMIT) {
                pitch = PITCH_LIMIT
                velPitch = 0f
            } else if (pitch < -PITCH_LIMIT) {
                pitch = -PITCH_LIMIT
                velPitch = 0f
            }
            roll = normalizeAngle(roll + velRoll * dt)
            val decay = exp(-1.6f * dt)
            velYaw *= decay
            velPitch *= decay
            velRoll *= decay
        }
    }

    fun rotateBy(dYaw: Float, dPitch: Float) {
        yaw = normalizeAngle(yaw + dYaw)
        pitch = (pitch + dPitch).coerceIn(-PITCH_LIMIT, PITCH_LIMIT)
        velYaw = 0f
        velPitch = 0f
        isDraggingCamera = true
    }

    fun rollBy(dRoll: Float) {
        roll = normalizeAngle(roll + dRoll)
        velRoll = 0f
    }

    fun endCameraDrag(vYaw: Float, vPitch: Float, vRoll: Float) {
        isDraggingCamera = false
        velYaw = vYaw.coerceIn(-MAX_VELOCITY, MAX_VELOCITY)
        velPitch = vPitch.coerceIn(-MAX_VELOCITY, MAX_VELOCITY)
        velRoll = vRoll.coerceIn(-MAX_VELOCITY, MAX_VELOCITY)
    }

    fun orbScenePoint(orb: Orb): Triple<Float, Float, Float> =
        Triple(cos(orb.angle) * orb.orbitRadius, 0f, sin(orb.angle) * orb.orbitRadius)

    fun ringPoint(angleRad: Float): Triple<Float, Float, Float> {
        val tilt = ringTilt
        return Triple(
            cos(angleRad) * RING_A,
            sin(angleRad) * RING_A * sin(tilt),
            sin(angleRad) * RING_A * cos(tilt)
        )
    }

    /**
     * Проекция точки сцены в экранные нормализованные координаты:
     * повороты yaw (Y) → pitch (X) → roll (Z), перспектива 3.4/(3.4−z).
     * Возвращает (x·persp, −y·persp, persp) — y уже перевёрнут под экран.
     */
    fun projectPoint(x: Float, y: Float, z: Float): Triple<Float, Float, Float> {
        val cyw = cos(yaw); val syw = sin(yaw)
        val x1 = x * cyw + z * syw
        val z1 = -x * syw + z * cyw
        val cp = cos(pitch); val sp = sin(pitch)
        val y2 = y * cp - z1 * sp
        val z2 = y * sp + z1 * cp
        val cr = cos(roll); val sr = sin(roll)
        val x3 = x1 * cr - y2 * sr
        val y3 = x1 * sr + y2 * cr
        val persp = CAMERA_DIST / (CAMERA_DIST - z2)
        return Triple(x3 * persp, -y3 * persp, persp)
    }

    companion object {
        const val CAMERA_DIST = 3.4f
        const val PITCH_LIMIT = 1.45f
        const val RING_A = 0.47f

        private const val MAX_VELOCITY = 4.0f
        private const val TAU = 6.2831855f

        fun normalizeAngle(a: Float): Float {
            var r = a % TAU
            if (r < 0f) r += TAU
            return r
        }

        /** Масштаб px на единицу сцены, чтобы проекция не выходила за 84% кадра. */
        fun fitScale(maxAbsX: Float, maxAbsY: Float, width: Float, height: Float): Float {
            if (maxAbsX <= 0f || maxAbsY <= 0f) return 1f
            return minOf(0.42f * width / maxAbsX, 0.42f * height / maxAbsY)
        }

        /** Длина штриха motion blur в px: пропорциональна скорости, с потолком. */
        fun motionBlurLength(speedPxPerSec: Float, diameterPx: Float): Float =
            minOf(speedPxPerSec * 0.045f, diameterPx * 2.2f).coerceAtLeast(0f)
    }
}
