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
 * Псевдо-3D рендер технодемки в полном разрешении экрана.
 * Жесты: 1 палец — yaw/pitch камеры, 2 пальца — pinch-зум и twist-roll,
 * захват спутника пальцем — его вращение по орбите, тап по планете — инверсия.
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
    }
    private val orbitInnerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val whitePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val blurAlphas = intArrayOf(80, 55, 32, 16)
    private val blurPaints: List<Paint> = blurAlphas.map {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
    }

    private val orbitPath = Path()

    private val sampleCount = 72
    private val outerXY = FloatArray(sampleCount * 2)
    private val innerXY = FloatArray(sampleCount * 2)
    private val ringXY = FloatArray(sampleCount * 2)
    private val ringPersp = FloatArray(sampleCount)

    private var fitScaleCurrent: Float = 0f
    private var lastDt: Float = 0f
    private val prevSatXY = FloatArray(10) { Float.NaN }
    private val lastSatXY = FloatArray(10) { Float.NaN }
    private val lastSatDiameter = FloatArray(5)
    private val lastSatFar = BooleanArray(5)
    private val lastOrbitXY = FloatArray(2 * 72 * 2) { Float.NaN }
    private val flashPaint = Paint()
    private var introStartNanos: Long = 0L
    private var grabbedPlaneIndex: Int = -1
    private var lastPlanetRadiusPx: Float = 0f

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
    private var pinchPrevSpan: Float = 0f

    private var grabbedOrbIndex: Int = -1
    private var grabPrevAngle: Float = 0f
    private var grabVel: Float = 0f
    private var lastGrabTime: Long = 0L
    private var tapPlanetCandidate: Boolean = false
    private var downTime: Long = 0L
    private var tapDownX: Float = 0f
    private var tapDownY: Float = 0f

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        lastFrameNanos = 0L
        introStartNanos = System.nanoTime()
        sim.restartIntro()
        Choreographer.getInstance().postFrameCallback(frameCallback)
    }

    override fun onDetachedFromWindow() {
        Choreographer.getInstance().removeFrameCallback(frameCallback)
        lastFrameNanos = 0L
        velocityTracker?.recycle()
        velocityTracker = null
        activePointerId = -1
        twistPrevAngle = Float.NaN
        pinchPrevSpan = 0f
        grabbedOrbIndex = -1
        grabbedPlaneIndex = -1
        tapPlanetCandidate = false
        prevSatXY.fill(Float.NaN)
        lastSatXY.fill(Float.NaN)
        sim.endCameraDrag(0f, 0f, 0f)
        sim.releaseAllHeld()
        sim.releaseAllPlanes()
        super.onDetachedFromWindow()
    }

    private fun grayLerp(from: Int, to: Int, t: Float): Int =
        (from + (to - from) * t).toInt().coerceIn(0, 255)

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width == 0 || height == 0) return

        val inv = sim.invertT
        val bgGray = grayLerp(4, 255, inv)
        val elemGray = grayLerp(255, 4, inv)
        bgPaint.color = Color.rgb(bgGray, bgGray, bgGray)
        whitePaint.color = Color.rgb(elemGray, elemGray, elemGray)
        ringPaint.color = Color.rgb(elemGray, elemGray, elemGray)
        orbitOuterPaint.color = Color.argb(190, grayLerp(255, 65, inv), grayLerp(255, 65, inv), grayLerp(255, 65, inv))
        orbitInnerPaint.color = Color.argb(150, grayLerp(255, 105, inv), grayLerp(255, 105, inv), grayLerp(255, 105, inv))
        blurPaints.forEachIndexed { i, paint ->
            val g = grayLerp(255, 4, inv)
            paint.color = Color.argb(blurAlphas[i], g, g, g)
        }

        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)

        val cx = width / 2f
        val cy = height / 2f

        var maxX = 0.256f
        var maxY = 0.256f
        fun fillSamples(planeIndex: Int, out: FloatArray) {
            for (i in 0 until sampleCount) {
                val a = i.toFloat() / sampleCount * 2f * PI.toFloat()
                val sp = sim.orbitScenePoint(planeIndex, a)
                val p = sim.projectPoint(sp.first, sp.second, sp.third)
                out[i * 2] = p.first
                out[i * 2 + 1] = p.second
                if (kotlin.math.abs(p.first) > maxX) maxX = kotlin.math.abs(p.first)
                if (kotlin.math.abs(p.second) > maxY) maxY = kotlin.math.abs(p.second)
            }
        }
        fillSamples(0, outerXY)
        fillSamples(1, innerXY)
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
        val scale = fitScaleCurrent * sim.zoom

        fun screenX(nx: Float) = cx + nx * scale
        fun screenY(ny: Float) = cy + ny * scale

        for (plane in 0..1) {
            val arr = if (plane == 0) outerXY else innerXY
            for (i in 0 until sampleCount) {
                val idx = (plane * sampleCount + i) * 2
                lastOrbitXY[idx] = screenX(arr[i * 2])
                lastOrbitXY[idx + 1] = screenY(arr[i * 2 + 1])
            }
        }

        drawLoop(canvas, outerXY, orbitOuterPaint, scale * 0.030f, ::screenX, ::screenY)
        drawLoop(canvas, innerXY, orbitInnerPaint, scale * 0.024f, ::screenX, ::screenY)

        ringPaint.strokeWidth = scale * 0.025f
        drawRingSegments(canvas, front = false, ::screenX, ::screenY)

        drawSatellites(canvas, far = true, ::screenX, ::screenY, scale)

        lastPlanetRadiusPx = 0.256f * scale
        canvas.drawCircle(cx, cy, lastPlanetRadiusPx, whitePaint)

        drawRingSegments(canvas, front = true, ::screenX, ::screenY)

        drawSatellites(canvas, far = false, ::screenX, ::screenY, scale)

        // мягкая белая вспышка интро
        val flashElapsed = (System.nanoTime() - introStartNanos) / 1_000_000_000f
        if (flashElapsed in 0f..0.35f) {
            val alpha = ((0.35f - flashElapsed) / 0.35f * 255).toInt().coerceIn(0, 255)
            flashPaint.color = Color.argb(alpha, 255, 255, 255)
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), flashPaint)
        }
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
            val isFront = ringPersp[i] > 1f && ringPersp[j] > 1f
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
            lastSatFar[index] = isFar
            if (isFar != far) return@forEachIndexed

            val x = sx(p.first)
            val y = sy(p.second)
            var diameter = orb.size * scale * p.third
            if (index == grabbedOrbIndex) diameter *= 1.25f
            lastSatXY[index * 2] = x
            lastSatXY[index * 2 + 1] = y
            lastSatDiameter[index] = diameter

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

    private fun normalizeDelta(a: Float): Float {
        var d = a
        while (d > PI.toFloat()) d -= 2 * PI.toFloat()
        while (d < -PI.toFloat()) d += 2 * PI.toFloat()
        return d
    }

    private fun effectiveScale(): Float = fitScaleCurrent * sim.zoom

    private fun effectiveGrabVel(now: Long): Float =
        if (now - lastGrabTime > 100) 0f else grabVel

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val scaleEff = effectiveScale()
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                performClick()
                activePointerId = event.getPointerId(0)
                lastX = event.getX(0)
                lastY = event.getY(0)
                tapDownX = lastX
                tapDownY = lastY
                downTime = event.eventTime
                twistPrevAngle = Float.NaN
                pinchPrevSpan = 0f
                grabbedOrbIndex = -1
                grabbedPlaneIndex = -1
                tapPlanetCandidate = false

                val cx = width / 2f
                val cy = height / 2f
                var hitOrb = -1
                var hitDist = Float.MAX_VALUE
                val distCenterPx = hypot(event.x - cx, event.y - cy)
                if (scaleEff > 0f) {
                    for (i in sim.orbs.indices) {
                        val sx = lastSatXY[i * 2]
                        if (sx.isNaN()) continue
                        // невидимый спутник за планетой не перехватывает тап по планете
                        if (lastSatFar[i] && distCenterPx <= lastPlanetRadiusPx) continue
                        val sy = lastSatXY[i * 2 + 1]
                        val d = hypot(event.x - sx, event.y - sy)
                        val threshold = maxOf(lastSatDiameter[i] * 0.9f, 40f)
                        if (d <= threshold && d < hitDist) {
                            hitDist = d
                            hitOrb = i
                        }
                    }
                }

                if (hitOrb >= 0) {
                    grabbedOrbIndex = hitOrb
                    val nx = (event.x - cx) / scaleEff
                    val ny = (event.y - cy) / scaleEff
                    grabPrevAngle = sim.orbitalAngleFromScreen(nx, ny, sim.orbs[hitOrb].planeIndex)
                    grabVel = 0f
                    lastGrabTime = event.eventTime
                    sim.endCameraDrag(0f, 0f, 0f)
                    sim.holdOrb(sim.orbs[hitOrb])
                } else {
                    tapPlanetCandidate = lastPlanetRadiusPx > 0f && distCenterPx <= lastPlanetRadiusPx
                    if (tapPlanetCandidate) {
                        sim.rotateBy(0f, 0f)
                    } else {
                        var bestPlane = -1
                        var bestDist = Float.MAX_VALUE
                        val threshold = maxOf(scaleEff * 0.05f, 48f)
                        for (plane in 0..1) {
                            for (i in 0 until sampleCount step 2) {
                                val idx = (plane * sampleCount + i) * 2
                                val sx = lastOrbitXY[idx]
                                if (sx.isNaN()) continue
                                val d = hypot(event.x - sx, event.y - lastOrbitXY[idx + 1])
                                if (d <= threshold && d < bestDist) {
                                    bestDist = d
                                    bestPlane = plane
                                }
                            }
                        }
                        if (bestPlane >= 0) {
                            grabbedPlaneIndex = bestPlane
                            sim.endCameraDrag(0f, 0f, 0f)
                            sim.rotatePlane(bestPlane, 0f, 0f)
                        } else {
                            sim.rotateBy(0f, 0f)
                        }
                    }
                }

                velocityTracker?.recycle()
                velocityTracker = VelocityTracker.obtain().also { it.addMovement(event) }
                prevSatXY.fill(Float.NaN)
                return true
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                tapPlanetCandidate = false
                if (grabbedPlaneIndex >= 0) {
                    val tracker = velocityTracker
                    tracker?.addMovement(event)
                    tracker?.computeCurrentVelocity(1000)
                    val pvYaw = if (tracker != null && activePointerId >= 0) {
                        tracker.getXVelocity(activePointerId) / maxOf(1, width) * PI.toFloat() * 1.2f
                    } else 0f
                    val pvPitch = if (tracker != null && activePointerId >= 0) {
                        tracker.getYVelocity(activePointerId) / maxOf(1, height) * PI.toFloat() * 1.2f
                    } else 0f
                    sim.endPlaneDrag(grabbedPlaneIndex, pvYaw, pvPitch)
                    grabbedPlaneIndex = -1
                }
                if (grabbedOrbIndex >= 0) {
                    sim.flingOrb(sim.orbs[grabbedOrbIndex], effectiveGrabVel(event.eventTime))
                    grabbedOrbIndex = -1
                }
                velocityTracker?.addMovement(event)
                if (event.pointerCount >= 2) {
                    pinchPrevSpan = pointerSpan(event)
                    twistPrevAngle = twistAngle(event)
                }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                velocityTracker?.addMovement(event)
                if (event.pointerCount >= 2) {
                    val span = pointerSpan(event)
                    if (pinchPrevSpan > 0f && span > 0f) {
                        sim.pinchZoom(span / pinchPrevSpan)
                    }
                    pinchPrevSpan = span
                    val current = twistAngle(event)
                    if (!twistPrevAngle.isNaN()) {
                        sim.rollBy(-normalizeDelta(current - twistPrevAngle))
                    }
                    twistPrevAngle = current
                    if (activePointerId >= 0) {
                        val idx = event.findPointerIndex(activePointerId)
                        if (idx >= 0) {
                            lastX = event.getX(idx)
                            lastY = event.getY(idx)
                        }
                    }
                } else if (grabbedPlaneIndex >= 0) {
                    if (activePointerId >= 0) {
                        val idx = event.findPointerIndex(activePointerId)
                        if (idx >= 0) {
                            val curX = event.getX(idx)
                            val curY = event.getY(idx)
                            val dYaw = (curX - lastX) / maxOf(1, width) * PI.toFloat() * 1.2f
                            val dPitch = (curY - lastY) / maxOf(1, height) * PI.toFloat() * 1.2f
                            sim.rotatePlane(grabbedPlaneIndex, dYaw, dPitch)
                            lastX = curX
                            lastY = curY
                        }
                    }
                } else if (grabbedOrbIndex >= 0) {
                    if (scaleEff > 0f && activePointerId >= 0) {
                        val idx = event.findPointerIndex(activePointerId)
                        if (idx >= 0) {
                            val nx = (event.getX(idx) - width / 2f) / scaleEff
                            val ny = (event.getY(idx) - height / 2f) / scaleEff
                            val ang = sim.orbitalAngleFromScreen(nx, ny, sim.orbs[grabbedOrbIndex].planeIndex)
                            val delta = normalizeDelta(ang - grabPrevAngle)
                            sim.spinOrb(sim.orbs[grabbedOrbIndex], delta)
                            val now = event.eventTime
                            val dtSec = (now - lastGrabTime) / 1000f
                            if (dtSec > 0.25f) {
                                grabVel = delta / dtSec
                            } else if (dtSec > 0.001f) {
                                grabVel = grabVel * 0.6f + (delta / dtSec) * 0.4f
                            }
                            grabPrevAngle = ang
                            lastGrabTime = now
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
                        pinchPrevSpan = 0f
                        velocityTracker?.clear()
                    } else {
                        activePointerId = -1
                        sim.endCameraDrag(0f, 0f, 0f)
                    }
                } else if (event.pointerCount == 2) {
                    val idx = if (activePointerId >= 0) event.findPointerIndex(activePointerId) else -1
                    if (idx >= 0) {
                        lastX = event.getX(idx)
                        lastY = event.getY(idx)
                    }
                    velocityTracker?.clear()
                }
                if (event.pointerCount <= 2) {
                    twistPrevAngle = Float.NaN
                    pinchPrevSpan = 0f
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val isTap = tapPlanetCandidate &&
                    event.eventTime - downTime < 250 &&
                    hypot(event.x - tapDownX, event.y - tapDownY) < 16f
                val wasGrabbedPlane = grabbedPlaneIndex >= 0
                if (wasGrabbedPlane && event.actionMasked == MotionEvent.ACTION_UP) {
                    velocityTracker?.addMovement(event)
                    velocityTracker?.computeCurrentVelocity(1000)
                    val pvYaw = if (activePointerId >= 0) {
                        velocityTracker?.getXVelocity(activePointerId)?.div(maxOf(1, width))?.times(PI.toFloat() * 1.2f) ?: 0f
                    } else 0f
                    val pvPitch = if (activePointerId >= 0) {
                        velocityTracker?.getYVelocity(activePointerId)?.div(maxOf(1, height))?.times(PI.toFloat() * 1.2f) ?: 0f
                    } else 0f
                    sim.endPlaneDrag(grabbedPlaneIndex, pvYaw, pvPitch)
                    grabbedPlaneIndex = -1
                } else if (wasGrabbedPlane) {
                    sim.endPlaneDrag(grabbedPlaneIndex, 0f, 0f)
                    grabbedPlaneIndex = -1
                }
                val wasGrabbed = grabbedOrbIndex >= 0
                if (wasGrabbed) {
                    val vel = if (event.actionMasked == MotionEvent.ACTION_UP) effectiveGrabVel(event.eventTime) else 0f
                    sim.flingOrb(sim.orbs[grabbedOrbIndex], vel)
                    grabbedOrbIndex = -1
                }
                velocityTracker?.let { tracker ->
                    tracker.addMovement(event)
                    if (event.actionMasked == MotionEvent.ACTION_UP && activePointerId >= 0 && !wasGrabbed && !wasGrabbedPlane) {
                        if (isTap) {
                            sim.toggleInversion()
                            sim.endCameraDrag(0f, 0f, 0f)
                        } else {
                            tracker.computeCurrentVelocity(1000)
                            val vYaw = tracker.getXVelocity(activePointerId) / maxOf(1, width) * PI.toFloat() * 1.2f
                            val vPitch = tracker.getYVelocity(activePointerId) / maxOf(1, height) * PI.toFloat() * 1.2f
                            sim.endCameraDrag(vYaw, vPitch, 0f)
                        }
                    } else if (event.actionMasked == MotionEvent.ACTION_CANCEL) {
                        sim.endCameraDrag(0f, 0f, 0f)
                    }
                    tracker.recycle()
                } ?: sim.endCameraDrag(0f, 0f, 0f)
                velocityTracker = null
                activePointerId = -1
                twistPrevAngle = Float.NaN
                pinchPrevSpan = 0f
                tapPlanetCandidate = false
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

    private fun pointerSpan(event: MotionEvent): Float {
        if (event.pointerCount < 2) return 0f
        val dx = event.getX(1) - event.getX(0)
        val dy = event.getY(1) - event.getY(0)
        return hypot(dx, dy)
    }
}
