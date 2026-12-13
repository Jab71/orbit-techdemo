package com.example.orbitdemo

import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Чистая симуляция технодемки: орбиты с собственными плоскостями
 * (автоповорот в разные стороны, захват пальцем), камера XYZ с инерцией,
 * pinch-зум, инверсия, интро-вылет камеры, перспективная проекция.
 *
 * Единицы сцены — доли половины меньшей стороны экрана.
 */
class OrbitSimulation {

    class Orb(
        val orbitRadius: Float,
        var angle: Float,
        val angularSpeed: Float,
        val size: Float,
        val planeIndex: Int,
        var extraAngleVel: Float = 0f,
        var isHeld: Boolean = false
    )

    class OrbitPlane(
        var yaw: Float = 0f,
        var pitch: Float,
        val autoSpeed: Float
    ) {
        var velYaw: Float = 0f
        var velPitch: Float = 0f
        var held: Boolean = false
    }

    val orbs: List<Orb> = listOf(
        Orb(0.82f, 0.8f, 0.55f, 0.115f, 0),
        Orb(0.82f, 3.4f, 0.55f, 0.095f, 0),
        Orb(0.82f, 5.0f, 0.55f, 0.080f, 0),
        Orb(0.60f, 2.2f, 1.1f, 0.105f, 1),
        Orb(0.60f, 5.3f, 1.1f, 0.085f, 1)
    )

    val orbitPlanes: List<OrbitPlane> = listOf(
        OrbitPlane(pitch = 0.30f, autoSpeed = -0.31f),
        OrbitPlane(pitch = -0.22f, autoSpeed = 0.42f)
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

    var zoom: Float = 2.3f
        private set
    var zoomTarget: Float = 0.55f
        private set
    var invertT: Float = 1f
        private set
    var invertTarget: Float = 1f
        private set
    var introActive: Boolean = true
        private set
    var introElapsed: Float = 0f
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

        if (introActive) {
            introElapsed += dt
            val p = (introElapsed / INTRO_DURATION).coerceIn(0f, 1f)
            val q = 1f - p
            val eased = 1f - q * q * q
            zoom = INTRO_ZOOM_FROM + (DEFAULT_ZOOM - INTRO_ZOOM_FROM) * eased
            if (p >= 1f) {
                introActive = false
                zoom = DEFAULT_ZOOM
                zoomTarget = DEFAULT_ZOOM
            }
        } else {
            val smoothF = 1f - exp(-10f * dt)
            zoom += (zoomTarget - zoom) * smoothF
            if (kotlin.math.abs(zoomTarget - zoom) < 0.0005f) zoom = zoomTarget
        }
        val invertF = 1f - exp(-10f * dt)
        invertT += (invertTarget - invertT) * invertF
        if (kotlin.math.abs(invertTarget - invertT) < 0.0005f) invertT = invertTarget

        val velMag = sqrt(velYaw * velYaw + velPitch * velPitch + velRoll * velRoll)
        val boost = 1f + minOf(1f, velMag * 0.25f)
        val extraDecay = exp(-1.4f * dt)
        for (orb in orbs) {
            val baseSpeed = if (orb.isHeld) 0f else orb.angularSpeed * boost
            orb.angle = normalizeAngle(orb.angle + (baseSpeed + orb.extraAngleVel) * dt)
            orb.extraAngleVel *= extraDecay
            if (kotlin.math.abs(orb.extraAngleVel) < 0.001f) orb.extraAngleVel = 0f
        }

        val planeDecay = exp(-1.4f * dt)
        for (plane in orbitPlanes) {
            if (!plane.held) {
                plane.yaw = normalizeAngle(plane.yaw + (plane.autoSpeed + plane.velYaw) * dt)
                plane.pitch += plane.velPitch * dt
                if (plane.pitch > PLANE_PITCH_LIMIT) {
                    plane.pitch = PLANE_PITCH_LIMIT
                    plane.velPitch = 0f
                } else if (plane.pitch < -PLANE_PITCH_LIMIT) {
                    plane.pitch = -PLANE_PITCH_LIMIT
                    plane.velPitch = 0f
                }
                plane.velYaw *= planeDecay
                plane.velPitch *= planeDecay
                if (kotlin.math.abs(plane.velYaw) < 0.001f) plane.velYaw = 0f
                if (kotlin.math.abs(plane.velPitch) < 0.001f) plane.velPitch = 0f
            }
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

    fun restartIntro() {
        introElapsed = 0f
        introActive = true
        zoom = INTRO_ZOOM_FROM
    }

    fun pinchZoom(factor: Float) {
        if (introActive) {
            introActive = false
            zoomTarget = zoom
        }
        zoomTarget = (zoomTarget * factor).coerceIn(0.35f, 2.4f)
    }

    fun toggleInversion() {
        invertTarget = if (invertTarget < 0.5f) 1f else 0f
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

    fun rotatePlane(index: Int, dYaw: Float, dPitch: Float) {
        val plane = orbitPlanes[index]
        plane.yaw = normalizeAngle(plane.yaw + dYaw)
        plane.pitch = (plane.pitch + dPitch).coerceIn(-PLANE_PITCH_LIMIT, PLANE_PITCH_LIMIT)
        plane.velYaw = 0f
        plane.velPitch = 0f
        plane.held = true
    }

    fun endPlaneDrag(index: Int, vYaw: Float, vPitch: Float) {
        val plane = orbitPlanes[index]
        plane.held = false
        plane.velYaw = vYaw.coerceIn(-MAX_VELOCITY, MAX_VELOCITY)
        plane.velPitch = vPitch.coerceIn(-MAX_VELOCITY, MAX_VELOCITY)
    }

    fun releaseAllPlanes() {
        for (plane in orbitPlanes) {
            plane.held = false
            plane.velYaw = 0f
            plane.velPitch = 0f
        }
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

    fun spinOrb(orb: Orb, dAngle: Float) {
        orb.angle = normalizeAngle(orb.angle + dAngle)
        orb.extraAngleVel = 0f
    }

    fun flingOrb(orb: Orb, extraVel: Float) {
        orb.isHeld = false
        orb.extraAngleVel = extraVel.coerceIn(-6f, 6f)
    }

    fun orbitScenePoint(planeIndex: Int, angleRad: Float): Triple<Float, Float, Float> {
        val plane = orbitPlanes[planeIndex]
        val radius = if (planeIndex == 0) 0.82f else 0.60f
        var x = cos(angleRad) * radius
        var y = 0f
        var z = sin(angleRad) * radius
        // yaw плоскости вокруг Y
        val cyw = cos(plane.yaw); val syw = sin(plane.yaw)
        var tx = x * cyw + z * syw
        var tz = -x * syw + z * cyw
        x = tx; z = tz
        // pitch плоскости вокруг X
        val cp = cos(plane.pitch); val sp = sin(plane.pitch)
        val ty = y * cp - z * sp
        tz = y * sp + z * cp
        y = ty; z = tz
        return Triple(x, y, z)
    }

    fun orbScenePoint(orb: Orb): Triple<Float, Float, Float> =
        orbitScenePoint(orb.planeIndex, orb.angle)

    fun ringPoint(angleRad: Float): Triple<Float, Float, Float> {
        val tilt = ringTilt
        return Triple(
            cos(angleRad) * RING_A,
            sin(angleRad) * RING_A * sin(tilt),
            sin(angleRad) * RING_A * cos(tilt)
        )
    }

    /**
     * Орбитальный угол экранной точки sx, sy (вниз положительно):
     * луч камеры (sx, −sy, −DIST) и её центр обращаются в сцену,
     * затем в локальные координаты плоскости орбиты, пересечение с y=0.
     */
    fun orbitalAngleFromScreen(sx: Float, sy: Float, planeIndex: Int = 0): Float {
        val plane = orbitPlanes[planeIndex]
        fun invRot(x0: Float, y0: Float, z0: Float): Triple<Float, Float, Float> {
            var x = x0; var y = y0; var z = z0
            val cr = cos(roll); val sr = sin(roll)
            var tx = x * cr + y * sr
            var ty = -x * sr + y * cr
            x = tx; y = ty
            val cp = cos(pitch); val sp = sin(pitch)
            ty = y * cp + z * sp
            var tz = -y * sp + z * cp
            y = ty; z = tz
            val cyw = cos(yaw); val syw = sin(yaw)
            tx = x * cyw - z * syw
            tz = x * syw + z * cyw
            x = tx; z = tz
            // обратные повороты плоскости: pitch⁻¹ вокруг X, затем yaw⁻¹ вокруг Y
            val cpp = cos(plane.pitch); val spp = sin(plane.pitch)
            ty = y * cpp + z * spp
            tz = -y * spp + z * cpp
            y = ty; z = tz
            val cyp = cos(plane.yaw); val syp = sin(plane.yaw)
            tx = x * cyp - z * syp
            tz = x * syp + z * cyp
            x = tx; z = tz
            return Triple(x, y, z)
        }

        val dir = invRot(sx, -sy, -CAMERA_DIST)
        val center = invRot(0f, 0f, CAMERA_DIST)
        if (kotlin.math.abs(dir.second) < 1e-6f) {
            return normalizeAngle(kotlin.math.atan2(dir.third, dir.first))
        }
        val t = -center.second / dir.second
        if (t < 0f) {
            // пересечение за камерой (точка за горизонтом плоскости):
            // предельный угол луча, без переворота на π
            return normalizeAngle(kotlin.math.atan2(dir.third, dir.first))
        }
        val px = center.first + dir.first * t
        val pz = center.third + dir.third * t
        return normalizeAngle(kotlin.math.atan2(pz, px))
    }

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
        const val PLANE_PITCH_LIMIT = 1.2f
        const val RING_A = 0.47f

        private const val MAX_VELOCITY = 4.0f
        private const val TAU = 6.2831855f
        private const val INTRO_DURATION = 0.95f
        private const val INTRO_ZOOM_FROM = 2.3f
        private const val DEFAULT_ZOOM = 0.55f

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
