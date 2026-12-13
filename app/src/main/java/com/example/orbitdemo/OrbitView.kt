package com.example.orbitdemo

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.Choreographer
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Псевдо-3D рендер технодемки в полном разрешении экрана: без битмапов,
 * проекция и масштаб считаются каждый кадр по размеру окна.
 * Жесты: 1 палец — yaw/pitch камеры, 2 пальца twist — roll, флинг — инерция.
 */
class OrbitView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val sim = OrbitSimulation()

    private val bgPaint = Paint().apply { color = Color.rgb(4, 4, 8) }
    private val orbitOuterPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.argb(190, 255, 255, 255)
    }
    private val orbitInnerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.argb(150, 255, 255, 255)
    }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.WHITE
        strokeCap = Paint.Cap.ROUND
    }
    private val whitePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val blurPaints: List<Paint> = listOf(80, 55, 32, 16).map { alpha ->
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = Color.argb(alpha, 255, 255, 255)
            strokeCap = Paint.Cap.ROUND
        }
    }

    private val orbitPath = Path()

    // сэмплы окружностей (72 точки), пересчитываются каждый кадр в проекции
    private val sampleCount = 72
    private val outerXY = FloatArray(sampleCount * 2)
    private val innerXY = FloatArray(sampleCount * 2)
    private val ringXY = FloatArray(sampleCount * 2)
    private val ringPersp = FloatArray(sampleCount)

    private var fitScaleCurrent: Float = 0f
    private var lastDt: Float = 0f
    private val prevSatXY = FloatArray(10) { Float.NaN }

    private var lastFrameNanos: Long = 0L
    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            val dt = if (lastFrameNanos == 0L) 0f
            else (frameTimeNanos - lastFrameNanos).toFloat() / 1_000_000_000f
            lastFrameNanos = frameTimeNanos
            lastDt = dt.coerceIn(0f, 0.05f)
            sim.update(dt)
            invalidate()
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    private var velocityTracker: VelocityTracker? = null
    private var activePointerId: Int = -1
    private var lastX: Float = 0f
    private var lastY: Float = 0f
    private var twistPrevAngle: Float = Float.NaN

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        lastFrameNanos = 0L
        Choreographer.getInstance().postFrameCallback(frameCallback)
    }

    override fun onDetachedFromWindow() {
        Choreographer.getInstance().removeFrameCallback(frameCallback)
        lastFrameNanos = 0L
        velocityTracker?.recycle()
        velocityTracker = null
        activePointerId = -1
        twistPrevAngle = Float.NaN
        prevSatXY.fill(Float.NaN)
        sim.endCameraDrag(0f, 0f, 0f)
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width == 0 || height == 0) return

        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)

        val cx = width / 2f
        val cy = height / 2f

        // проекции сэмплов в нормализованные координаты + границы для fit
        var maxX = 0.256f
        var maxY = 0.256f
        fun fillSamples(radius: Float, out: FloatArray) {
            for (i in 0 until sampleCount) {
                val a = i.toFloat() / sampleCount * 2f * PI.toFloat()
                val p = sim.projectPoint(cos(a) * radius, 0f, sin(a) * radius)
                out[i * 2] = p.first
                out[i * 2 + 1] = p.second
                if (kotlin.math.abs(p.first) > maxX) maxX = kotlin.math.abs(p.first)
                if (kotlin.math.abs(p.second) > maxY) maxY = kotlin.math.abs(p.second)
            }
        }
        fillSamples(0.82f, outerXY)
        fillSamples(0.60f, innerXY)
        for (i in 0 until sampleCount) {
            val a = i.toFloat() / sampleCount * 2f * PI.toFloat()
            val rp = sim.ringPoint(a)
            val p = sim.projectPoint(rp.first, rp.second, rp.third)
            ringXY[i * 2] = p.first
            ringXY[i * 2 + 1] = p.second
            ringPersp[i] = p.third
            if (kotlin.math.abs(p.first) > maxX) maxX = kotlin.math.abs(p.first)
            if (kotlin.math.abs(p.second) > maxY) maxY = kotlin.math.abs(p.second)
        }

        val targetScale = OrbitSimulation.fitScale(maxX, maxY, width.toFloat(), height.toFloat())
        if (fitScaleCurrent <= 0f) {
            fitScaleCurrent = targetScale
        } else if (lastDt > 0f) {
            val f = 1f - exp(-8f * lastDt)
            fitScaleCurrent += (targetScale - fitScaleCurrent) * f
        }
        val scale = fitScaleCurrent

        fun screenX(nx: Float) = cx + nx * scale
        fun screenY(ny: Float) = cy + ny * scale

        // орбиты
        drawLoop(canvas, outerXY, orbitOuterPaint, scale * 0.030f, ::screenX, ::screenY)
        drawLoop(canvas, innerXY, orbitInnerPaint, scale * 0.024f, ::screenX, ::screenY)

        // дальняя часть кольца (persp < 1 — дальше центра)
        ringPaint.strokeWidth = scale * 0.025f
        drawRingSegments(canvas, front = false, ::screenX, ::screenY)

        // дальние спутники
        drawSatellites(canvas, far = true, ::screenX, ::screenY, scale)

        // планета
        canvas.drawCircle(cx, cy, 0.256f * scale, whitePaint)

        // ближняя часть кольца
        drawRingSegments(canvas, front = true, ::screenX, ::screenY)

        // ближние спутники (и запись предыдущих позиций для размытия)
        drawSatellites(canvas, far = false, ::screenX, ::screenY, scale)
    }

    private fun drawLoop(
        canvas: Canvas, pts: FloatArray, paint: Paint, strokeWidth: Float,
        sx: (Float) -> Float, sy: (Float) -> Float
    ) {
        orbitPath.reset()
        for (i in 0 until sampleCount) {
            val x = sx(pts[i * 2])
            val y = sy(pts[i * 2 + 1])
            if (i == 0) orbitPath.moveTo(x, y) else orbitPath.lineTo(x, y)
        }
        orbitPath.close()
        paint.strokeWidth = strokeWidth
        canvas.drawPath(orbitPath, paint)
    }

    private fun drawRingSegments(
        canvas: Canvas, front: Boolean,
        sx: (Float) -> Float, sy: (Float) -> Float
    ) {
        for (i in 0 until sampleCount) {
            val j = (i + 1) % sampleCount
            val zA = ringPersp[i]
            val zB = ringPersp[j]
            val isFront = zA > 1f && zB > 1f
            if (isFront == front) {
                canvas.drawLine(
                    sx(ringXY[i * 2]), sy(ringXY[i * 2 + 1]),
                    sx(ringXY[j * 2]), sy(ringXY[j * 2 + 1]),
                    ringPaint
                )
            }
        }
    }

    private fun drawSatellites(
        canvas: Canvas, far: Boolean,
        sx: (Float) -> Float, sy: (Float) -> Float, scale: Float
    ) {
        sim.orbs.forEachIndexed { index, orb ->
            val scene = sim.orbScenePoint(orb)
            val p = sim.projectPoint(scene.first, scene.second, scene.third)
            val isFar = p.third < 1f
            if (isFar != far) return@forEachIndexed

            val x = sx(p.first)
            val y = sy(p.second)
            val diameter = orb.size * scale * p.third

            // размытие в движении: затухающие штрихи назад по экранной скорости
            val prevX = prevSatXY[index * 2]
            val prevY = prevSatXY[index * 2 + 1]
            if (!prevX.isNaN() && lastDt > 0f) {
                val dx = x - prevX
                val dy = y - prevY
                val dist = hypot(dx, dy)
                val blurLen = OrbitSimulation.motionBlurLength(dist / lastDt, diameter)
                if (blurLen > 2f && dist > 0.01f) {
                    val ux = dx / dist
                    val uy = dy / dist
                    for (s in 0 until 4) {
                        val f0 = s / 4f
                        val f1 = (s + 1) / 4f
                        val paint = blurPaints[s]
                        paint.strokeWidth = diameter * (0.85f - s * 0.15f)
                        canvas.drawLine(
                            x - ux * blurLen * f1, y - uy * blurLen * f1,
                            x - ux * blurLen * f0, y - uy * blurLen * f0,
                            paint
                        )
                    }
                }
            }
            canvas.drawCircle(x, y, diameter / 2f, whitePaint)
            prevSatXY[index * 2] = x
            prevSatXY[index * 2 + 1] = y
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                performClick()
                activePointerId = event.getPointerId(0)
                lastX = event.getX(0)
                lastY = event.getY(0)
                twistPrevAngle = Float.NaN
                sim.rotateBy(0f, 0f)
                velocityTracker?.recycle()
                velocityTracker = VelocityTracker.obtain().also { it.addMovement(event) }
                prevSatXY.fill(Float.NaN)
                return true
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                velocityTracker?.addMovement(event)
                if (event.pointerCount >= 2) {
                    twistPrevAngle = twistAngle(event)
                }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                velocityTracker?.addMovement(event)
                if (event.pointerCount >= 2) {
                    val current = twistAngle(event)
                    if (!twistPrevAngle.isNaN()) {
                        var delta = current - twistPrevAngle
                        while (delta > PI.toFloat()) delta -= 2 * PI.toFloat()
                        while (delta < -PI.toFloat()) delta += 2 * PI.toFloat()
                        sim.rollBy(-delta)
                    }
                    twistPrevAngle = current
                    if (activePointerId >= 0) {
                        val idx = event.findPointerIndex(activePointerId)
                        if (idx >= 0) {
                            lastX = event.getX(idx)
                            lastY = event.getY(idx)
                        }
                    }
                } else if (activePointerId >= 0) {
                    val idx = event.findPointerIndex(activePointerId)
                    if (idx >= 0) {
                        val curX = event.getX(idx)
                        val curY = event.getY(idx)
                        val dYaw = (curX - lastX) / maxOf(1, width) * PI.toFloat() * 1.2f
                        val dPitch = (curY - lastY) / maxOf(1, height) * PI.toFloat() * 1.2f
                        sim.rotateBy(dYaw, dPitch)
                        lastX = curX
                        lastY = curY
                    }
                }
                return true
            }
            MotionEvent.ACTION_POINTER_UP -> {
                velocityTracker?.addMovement(event)
                val upId = event.getPointerId(event.actionIndex)
                if (upId == activePointerId) {
                    var nextId = -1
                    var nextX = 0f
                    var nextY = 0f
                    for (i in 0 until event.pointerCount) {
                        val pid = event.getPointerId(i)
                        if (pid != upId) {
                            nextId = pid
                            nextX = event.getX(i)
                            nextY = event.getY(i)
                            break
                        }
                    }
                    if (nextId >= 0) {
                        activePointerId = nextId
                        lastX = nextX
                        lastY = nextY
                        twistPrevAngle = Float.NaN
                        velocityTracker?.clear()
                    } else {
                        activePointerId = -1
                        sim.endCameraDrag(0f, 0f, 0f)
                    }
                } else if (event.pointerCount == 2) {
                    // поднялся неактивный палец после twist: переякорить last на активный,
                    // иначе следующий одно-пальцевый MOVE даст скачок от устаревшей точки
                    val idx = if (activePointerId >= 0) event.findPointerIndex(activePointerId) else -1
                    if (idx >= 0) {
                        lastX = event.getX(idx)
                        lastY = event.getY(idx)
                    }
                    velocityTracker?.clear()
                }
                if (event.pointerCount <= 2) twistPrevAngle = Float.NaN
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                velocityTracker?.let { tracker ->
                    tracker.addMovement(event)
                    if (event.actionMasked == MotionEvent.ACTION_UP && activePointerId >= 0) {
                        tracker.computeCurrentVelocity(1000)
                        val vYaw = tracker.getXVelocity(activePointerId) / maxOf(1, width) * PI.toFloat() * 1.2f
                        val vPitch = tracker.getYVelocity(activePointerId) / maxOf(1, height) * PI.toFloat() * 1.2f
                        sim.endCameraDrag(vYaw, vPitch, 0f)
                    } else {
                        sim.endCameraDrag(0f, 0f, 0f)
                    }
                    tracker.recycle()
                } ?: sim.endCameraDrag(0f, 0f, 0f)
                velocityTracker = null
                activePointerId = -1
                twistPrevAngle = Float.NaN
                return true
            }
        }
        return false
    }

    private fun twistAngle(event: MotionEvent): Float {
        val dx = event.getX(1) - event.getX(0)
        val dy = event.getY(1) - event.getY(0)
        return atan2(dy, dx)
    }
}
