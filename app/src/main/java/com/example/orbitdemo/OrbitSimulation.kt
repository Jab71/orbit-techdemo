package com.example.orbitdemo

import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Чистая симуляция технодемки: углы спутников, смещение центра системы,
 * инерция после отпускания пальца и пружина к центру экрана.
 *
 * Все величины — в долях половины меньшей стороны экрана:
 * внешняя орбита 0.82, внутренняя 0.60, центр ограничен ±0.35 (цель драга)
 * и жёстко ±0.45 (предел смещения при флинге).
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

    var centerX: Float = 0f
        private set
    var centerY: Float = 0f
        private set
    var velocityX: Float = 0f
        private set
    var velocityY: Float = 0f
        private set
    var isDragging: Boolean = false
        private set

    private var elapsed: Float = 0f

    /** Наклон кольца планеты: медленно покачивается вокруг -0.30 рад. */
    val ringTilt: Float
        get() = -0.30f + 0.07f * sin(elapsed * 0.8f)

    private var targetX: Float = 0f
    private var targetY: Float = 0f

    fun update(dtSeconds: Float) {
        val dt = dtSeconds.coerceIn(0f, 0.05f)
        if (dt == 0f) return
        elapsed += dt

        val speed = sqrt(velocityX * velocityX + velocityY * velocityY)
        val boost = 1f + minOf(1f, speed * 0.8f)
        for (orb in orbs) {
            orb.angle += orb.angularSpeed * boost * dt
        }

        if (isDragging) {
            val f = 1f - exp(-14f * dt)
            centerX += (targetX - centerX) * f
            centerY += (targetY - centerY) * f
            velocityX = 0f
            velocityY = 0f
        } else {
            val accelX = -SPRING_K * centerX - SPRING_DAMPING * velocityX
            val accelY = -SPRING_K * centerY - SPRING_DAMPING * velocityY
            velocityX += accelX * dt
            velocityY += accelY * dt
            centerX += velocityX * dt
            centerY += velocityY * dt
            targetX = centerX
            targetY = centerY
        }

        centerX = centerX.coerceIn(-MAX_CENTER, MAX_CENTER)
        centerY = centerY.coerceIn(-MAX_CENTER, MAX_CENTER)
    }

    fun dragTo(x: Float, y: Float) {
        targetX = x.coerceIn(-TARGET_LIMIT, TARGET_LIMIT)
        targetY = y.coerceIn(-TARGET_LIMIT, TARGET_LIMIT)
        isDragging = true
    }

    fun endDrag(velocityX: Float, velocityY: Float) {
        isDragging = false
        this.velocityX = velocityX.coerceIn(-MAX_VELOCITY, MAX_VELOCITY)
        this.velocityY = velocityY.coerceIn(-MAX_VELOCITY, MAX_VELOCITY)
    }

    fun orbPosition(orb: Orb): Pair<Float, Float> =
        (centerX + cos(orb.angle) * orb.orbitRadius) to
            (centerY + sin(orb.angle) * orb.orbitRadius)

    companion object {
        private const val TARGET_LIMIT = 0.35f
        private const val MAX_CENTER = 0.45f
        private const val MAX_VELOCITY = 3.0f
        private const val SPRING_K = 7.0f
        private const val SPRING_DAMPING = 3.4f
    }
}
