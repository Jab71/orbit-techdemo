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
import kotlin.math.cos
import kotlin.math.sin

/**
 * Рендер технодемки в полном разрешении экрана: без битмапов и растягивания,
 * все формы считаются в пикселях окна, Paint со сглаживанием.
 * Единица координат симуляции — половина меньшей стороны экрана.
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
    }
    private val whitePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }

    private val ringPath = Path()

    private var lastFrameNanos: Long = 0L
    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            val dt = if (lastFrameNanos == 0L) 0f
            else (frameTimeNanos - lastFrameNanos).toFloat() / 1_000_000_000f
            lastFrameNanos = frameTimeNanos
            sim.update(dt)
            invalidate()
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    private var velocityTracker: VelocityTracker? = null
    private var downX: Float = 0f
    private var downY: Float = 0f
    private var startCenterX: Float = 0f
    private var startCenterY: Float = 0f
    private var activePointerId: Int = -1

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
        sim.endDrag(0f, 0f)
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width == 0 || height == 0) return

        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)

        val unit = minOf(width, height) / 2f
        val cx = width / 2f + sim.centerX * unit
        val cy = height / 2f + sim.centerY * unit

        orbitOuterPaint.strokeWidth = unit * 0.030f
        canvas.drawCircle(cx, cy, 0.82f * unit, orbitOuterPaint)
        orbitInnerPaint.strokeWidth = unit * 0.024f
        canvas.drawCircle(cx, cy, 0.60f * unit, orbitInnerPaint)

        // кольцо планеты: задняя дуга целиком до планеты (середину закроет силуэт)
        val tilt = sim.ringTilt
        val a = 0.47f * unit
        val b = 0.14f * unit
        ringPath.reset()
        val segments = 72
        for (i in 0..segments) {
            val t = i.toFloat() / segments * 2f * Math.PI.toFloat()
            val ex = cos(t) * a
            val ey = sin(t) * b
            val x = cx + ex * cos(tilt) - ey * sin(tilt)
            val y = cy + ex * sin(tilt) + ey * cos(tilt)
            if (i == 0) ringPath.moveTo(x, y) else ringPath.lineTo(x, y)
        }
        ringPaint.strokeWidth = unit * 0.025f
        canvas.drawPath(ringPath, ringPaint)

        // планета — сплошной белый силуэт
        canvas.drawCircle(cx, cy, 0.256f * unit, whitePaint)

        // спутники
        for (orb in sim.orbs) {
            val (nx, ny) = sim.orbPosition(orb)
            val x = width / 2f + nx * unit
            val y = height / 2f + ny * unit
            canvas.drawCircle(x, y, orb.size * unit / 2f, whitePaint)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val unit = minOf(width, height) / 2f
        if (unit <= 0f) return false

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                performClick()
                activePointerId = event.getPointerId(0)
                downX = event.getX(0)
                downY = event.getY(0)
                startCenterX = sim.centerX
                startCenterY = sim.centerY
                sim.dragTo(sim.centerX, sim.centerY)
                velocityTracker?.recycle()
                velocityTracker = VelocityTracker.obtain().also { it.addMovement(event) }
                return true
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                velocityTracker?.addMovement(event)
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
                        downX = nextX
                        downY = nextY
                        startCenterX = sim.centerX
                        startCenterY = sim.centerY
                        velocityTracker?.clear()
                    } else {
                        activePointerId = -1
                        sim.endDrag(0f, 0f)
                    }
                }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val idx = if (activePointerId < 0) -1 else event.findPointerIndex(activePointerId)
                if (idx < 0) return true
                velocityTracker?.addMovement(event)
                val dx = (event.getX(idx) - downX) / unit
                val dy = (event.getY(idx) - downY) / unit
                sim.dragTo(startCenterX + dx, startCenterY + dy)
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                velocityTracker?.let { tracker ->
                    tracker.addMovement(event)
                    tracker.computeCurrentVelocity(1000)
                    val vxRaw = if (activePointerId >= 0) tracker.getXVelocity(activePointerId) else 0f
                    val vyRaw = if (activePointerId >= 0) tracker.getYVelocity(activePointerId) else 0f
                    val vx = if (event.actionMasked == MotionEvent.ACTION_UP) vxRaw / unit else 0f
                    val vy = if (event.actionMasked == MotionEvent.ACTION_UP) vyRaw / unit else 0f
                    sim.endDrag(vx, vy)
                    activePointerId = -1
                    tracker.recycle()
                } ?: sim.endDrag(0f, 0f)
                velocityTracker = null
                return true
            }
        }
        return false
    }
}
