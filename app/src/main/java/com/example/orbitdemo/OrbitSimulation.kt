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
        val size: Float,
        var extraAngleVel: Float = 0f,
        var isHeld: Boolean = false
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
    var zoom: Float = 1f
        private set
    var zoomTarget: Float = 1f
        private set
    var invertT: Float = 0f
        private set
    var invertTarget: Float = 0f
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

        val smoothF = 1f - exp(-10f * dt)
        zoom += (zoomTarget - zoom) * smoothF
        if (kotlin.math.abs(zoomTarget - zoom) < 0.0005f) zoom = zoomTarget
        invertT += (invertTarget - invertT) * smoothF
        if (kotlin.math.abs(invertTarget - invertT) < 0.0005f) invertT = invertTarget

        val velMag = sqrt(velYaw * velYaw + velPitch * velPitch + velRoll * velRoll)
        val boost = 1f + minOf(1f, velMag * 0.25f)
        val extraDecay = exp(-1.4f * dt)
        for (orb in orbs) {
            val baseSpeed = if (orb.isHeld) 0f else orb.angularSpeed * boost
            orb.angle = normalizeAngle(
                orb.angle + (baseSpeed + orb.extraAngleVel) * dt
            )
            orb.extraAngleVel *= extraDecay
            if (kotlin.math.abs(orb.extraAngleVel) < 0.001f) orb.extraAngleVel = 0f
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

    fun pinchZoom(factor: Float) {
        zoomTarget = (zoomTarget * factor).coerceIn(0.55f, 2.4f)
    }

    fun toggleInversion() {
        invertTarget = if (invertTarget < 0.5f) 1f else 0f
    }

    fun spinOrb(orb: Orb, dAngle: Float) {
        orb.angle = normalizeAngle(orb.angle + dAngle)
        orb.extraAngleVel = 0f
    }

    fun holdOrb(orb: Orb) {
        orb.isHeld = true
        orb.extraAngleVel = 0f
    }

    fun releaseAllHeld() {
        for (orb in orbs) {
            orb.isHeld = false
            orb.extraAngleVel = 0f
        }
    }

    fun flingOrb(orb: Orb, extraVel: Float) {
        orb.isHeld = false
        orb.extraAngleVel = extraVel.coerceIn(-6f, 6f)
    }

    /**
     * Орбитальный угол точки на экране (нормализованные sx, sy вниз)
     * обратными поворотами камеры: roll⁻¹ → pitch⁻¹ → yaw⁻¹.
     */
    fun orbitalAngleFromScreen(sx: Float, sy: Float): Float {
        // Луч камеры в её координатах: (sx, -sy, -DIST); обратные повороты
        // roll⁻¹ → pitch⁻¹ → yaw⁻¹ дают направление в сцене, центр камеры в сцене —
        // те же обратные повороты вектора (0, 0, DIST). Точка — пересечение луча с плоскостью y=0.
        var dx = sx
        var dy = -sy
        var dz = -CAMERA_DIST
        val cr = cos(roll); val sr = sin(roll)
        var tx = dx * cr + dy * sr
        var ty = -dx * sr + dy * cr
        dx = tx; dy = ty
        val cp = cos(pitch); val sp = sin(pitch)
        ty = dy * cp + dz * sp
        var tz = -dy * sp + dz * cp
        dy = ty; dz = tz
        val cyw = cos(yaw); val syw = sin(yaw)
        tx = dx * cyw - dz * syw
        tz = dx * syw + dz * cyw
        dx = tx; dz = tz

        val camY = CAMERA_DIST * sp
        val camX = -CAMERA_DIST * cp * syw
        val camZ = CAMERA_DIST * cp * cyw

        if (kotlin.math.abs(dy) < 1e-6f) {
            return normalizeAngle(kotlin.math.atan2(dz, dx))
        }
        val t = -camY / dy
        val px = camX + dx * t
        val pz = camZ + dz * t
        return normalizeAngle(kotlin.math.atan2(pz, px))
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
