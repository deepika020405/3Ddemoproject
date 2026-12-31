package com.example.a3ddemoproject.wallpaper

import android.app.ActivityManager
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.os.SystemClock
import android.util.Log
import android.view.MotionEvent
import android.view.Surface
import android.view.View
import java.util.Calendar
import java.util.TimeZone
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/**
 * The live preview inside the app: the same [DepthRenderer] and [MotionController] the
 * wallpaper uses, so what you tune here is what you get on the home screen.
 *
 * A plain [GLSurfaceView] is enough in an Activity — the hand-rolled EGL context in
 * [GlRenderThread] is only needed because a wallpaper surface can't host one.
 */
class DepthPreviewView(context: Context) : GLSurfaceView(context) {

    private val depthRenderer = DepthRenderer(context)
    private val motion = MotionController()
    private var lastActivePackId: String? = null
    private val touchEffects = TouchEffects()
    private val cybercityEffects = CybercityEffects()
    private val cybercityState = CybercityEffects.FrameState()
    private val touchQueue = TouchInputQueue()
    private val burstsBuffer = FloatArray(TouchEffects.MAX_BURSTS * 4)
    private val touchBuffer = FloatArray(4)
    private val touchVelBuffer = FloatArray(2)
    private val clockHandsBuffer = FloatArray(3)
    private var activePointerId = MotionEvent.INVALID_POINTER_ID

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val gyroscope = sensorManager?.getDefaultSensor(Sensor.TYPE_GYROSCOPE)

    /** Absolute orientation. TYPE_GRAVITY where available, else the raw accelerometer. */
    private val gravitySensor = sensorManager?.getDefaultSensor(Sensor.TYPE_GRAVITY)
        ?: sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val gravityNeedsFilter =
        sensorManager?.getDefaultSensor(Sensor.TYPE_GRAVITY) == null

    private val filteredGravity = FloatArray(3)
    private var filteredGravitySeen = false

    private var lastGyroNanos = 0L
    private var sensorsRegistered = false

    @Volatile
    private var config = WallpaperConfig()

    /** When the current pack appeared, for the unlock zoom. */
    @Volatile
    private var shownSinceMs = SystemClock.elapsedRealtime()

    private val sensorListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            when (event.sensor.type) {
                Sensor.TYPE_GRAVITY, Sensor.TYPE_ACCELEROMETER -> onGravityEvent(event)
                Sensor.TYPE_GYROSCOPE -> onGyroEvent(event)
            }
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    /** The rotation of this view's display, so the tilt axes follow what's on screen. */
    private val surfaceRotation: Int
        get() = display?.rotation ?: Surface.ROTATION_0

    private fun onGravityEvent(event: SensorEvent) {
        var x = event.values[0]
        var y = event.values[1]
        var z = event.values[2]

        if (gravityNeedsFilter) {
            // The raw accelerometer carries the user's hand movement too; a slow
            // low-pass leaves roughly the gravity component.
            if (!filteredGravitySeen) {
                filteredGravity[0] = x
                filteredGravity[1] = y
                filteredGravity[2] = z
                filteredGravitySeen = true
            } else {
                filteredGravity[0] += (x - filteredGravity[0]) * ACCEL_FILTER
                filteredGravity[1] += (y - filteredGravity[1]) * ACCEL_FILTER
                filteredGravity[2] += (z - filteredGravity[2]) * ACCEL_FILTER
            }
            x = filteredGravity[0]
            y = filteredGravity[1]
            z = filteredGravity[2]
        }

        val rotation = surfaceRotation
        // z is the screen normal, which no display rotation changes.
        motion.onGravity(
            ScreenAxes.screenX(x, y, rotation),
            ScreenAxes.screenY(x, y, rotation),
            z,
        )
    }

    private fun onGyroEvent(event: SensorEvent) {
        if (lastGyroNanos == 0L) {
            lastGyroNanos = event.timestamp
            return
        }
        val dt = ((event.timestamp - lastGyroNanos) / 1_000_000_000.0).toFloat()
        lastGyroNanos = event.timestamp
        if (dt <= 0f || dt > MAX_SENSOR_DT) return

        val deviceX = Math.toDegrees(event.values[0].toDouble()).toFloat()
        val deviceY = Math.toDegrees(event.values[1].toDouble()).toFloat()

        // Rotation about the screen's vertical axis moves the image horizontally,
        // and vice versa, so the two swap on their way to the controller.
        val rotation = surfaceRotation
        val rateX = ScreenAxes.screenY(deviceX, deviceY, rotation) *
            MotionController.AXIS_SIGN_RATE_X
        val rateY = ScreenAxes.screenX(deviceX, deviceY, rotation) *
            MotionController.AXIS_SIGN_RATE_Y

        motion.onRotationRate(rateX, rateY, dt)
    }

    init {
        setSecure(true)
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val glEsVersion = activityManager?.deviceConfigurationInfo?.reqGlEsVersion ?: 0
        setEGLContextClientVersion(if (glEsVersion >= 0x30000) 3 else 2)
        setRenderer(PreviewRenderer())
        renderMode = RENDERMODE_CONTINUOUSLY
    }

    /** Switch packs, replaying the unlock zoom so the new image eases in. */
    fun setPack(packId: String) {
        depthRenderer.requestPack(packId)
        shownSinceMs = SystemClock.elapsedRealtime()
    }

    /** Live slider values. Safe to call on every drag. */
    fun setConfig(value: WallpaperConfig) {
        config = value
    }

    /** Restart the unlock zoom, to show off what it looks like. */
    fun replayUnlockZoom() {
        shownSinceMs = SystemClock.elapsedRealtime()
    }

    /** Check if a newer shader was downloaded via `/api/shader` and reload it on the GL thread. */
    fun requestShaderReload() {
        depthRenderer.requestShaderReload()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!config.hasInteractiveTouch(depthRenderer.shaderMetadata) &&
            activePointerId == MotionEvent.INVALID_POINTER_ID
        ) {
            return super.onTouchEvent(event)
        }
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return super.onTouchEvent(event)

        val nowMs = SystemClock.elapsedRealtime()
        return when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                activePointerId = event.getPointerId(0)
                val sx = (event.getX(0) / w).coerceIn(0f, 1f)
                val sy = (event.getY(0) / h).coerceIn(0f, 1f)
                touchQueue.enqueue(TouchInputQueue.Event.Down(sx, sy, nowMs))
                true
            }
            MotionEvent.ACTION_MOVE -> {
                val idx = event.findPointerIndex(activePointerId)
                if (idx >= 0) {
                    val sx = (event.getX(idx) / w).coerceIn(0f, 1f)
                    val sy = (event.getY(idx) / h).coerceIn(0f, 1f)
                    touchQueue.enqueue(TouchInputQueue.Event.Move(sx, sy, nowMs))
                }
                true
            }
            MotionEvent.ACTION_POINTER_UP -> {
                if (event.getPointerId(event.actionIndex) == activePointerId) {
                    activePointerId = MotionEvent.INVALID_POINTER_ID
                    touchQueue.enqueue(TouchInputQueue.Event.Up(nowMs))
                }
                true
            }
            MotionEvent.ACTION_UP -> {
                activePointerId = MotionEvent.INVALID_POINTER_ID
                touchQueue.enqueue(TouchInputQueue.Event.Up(nowMs))
                performClick()
                true
            }
            MotionEvent.ACTION_CANCEL -> {
                activePointerId = MotionEvent.INVALID_POINTER_ID
                touchQueue.enqueue(TouchInputQueue.Event.Cancel)
                true
            }
            else -> super.onTouchEvent(event)
        }
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        registerSensors()
    }

    override fun onDetachedFromWindow() {
        unregisterSensors()
        super.onDetachedFromWindow()
    }

    /** Keeps the GL thread and the sensor off while the screen isn't showing. */
    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == View.VISIBLE) {
            onResume()
            registerSensors()
            depthRenderer.requestShaderReload()
            shownSinceMs = SystemClock.elapsedRealtime()
        } else {
            unregisterSensors()
            onPause()
        }
    }

    private fun registerSensors() {
        if (sensorsRegistered) return
        val manager = sensorManager ?: return
        if (gravitySensor == null && gyroscope == null) return
        lastGyroNanos = 0L
        filteredGravitySeen = false
        gravitySensor?.let {
            manager.registerListener(sensorListener, it, SensorManager.SENSOR_DELAY_GAME)
        }
        gyroscope?.let {
            manager.registerListener(sensorListener, it, SensorManager.SENSOR_DELAY_GAME)
        }
        sensorsRegistered = true
    }

    private fun unregisterSensors() {
        if (!sensorsRegistered) return
        sensorManager?.unregisterListener(sensorListener)
        sensorsRegistered = false
    }

    private inner class PreviewRenderer : Renderer {

        private var lastFrameNanos = 0L

        override fun onSurfaceCreated(gl: GL10?, eglConfig: EGLConfig?) {
            lastFrameNanos = 0L
            try {
                depthRenderer.setup()
            } catch (e: Exception) {
                Log.e(TAG, "preview setup failed", e)
            }
        }

        override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
            GLES20.glViewport(0, 0, width, height)
            depthRenderer.resize(width, height)
        }

        override fun onDrawFrame(gl: GL10?) {
            depthRenderer.applyPendingShader()
            val packChanged = depthRenderer.applyPendingPack()
            if (packChanged) {
                val loadedId = depthRenderer.currentPackId
                if (loadedId != lastActivePackId) {
                    touchQueue.clear()
                    touchEffects.reset()
                    cybercityEffects.reset()
                    lastActivePackId = loadedId
                }
            }
            val activeConfig = config
            val nowNanos = System.nanoTime()
            val dt = if (lastFrameNanos == 0L) {
                1f / 60f
            } else {
                ((nowNanos - lastFrameNanos) / 1_000_000_000.0).toFloat().coerceIn(0f, 0.1f)
            }
            lastFrameNanos = nowNanos

            val nowMs = SystemClock.elapsedRealtime()
            motion.update(dt, nowMs, activeConfig)

            val activeMeta = depthRenderer.shaderMetadata
            val timeSec = ((nowMs / 1000.0) % 1000.0).toFloat()
            val touchParams = TouchEffects.paramsFrom(activeConfig, activeMeta)
            val touchBatch = touchQueue.drainBatch()
            val wipeEnabled = activeConfig.hasWipeTouch(activeMeta) || activeConfig.mist > 0f
            val wipeDepth = if (activeConfig.mist > 0f && !activeConfig.hasWipeTouch(activeMeta)) {
                CybercityEffects.MIST_DEPTH
            } else {
                activeConfig.floatValue("wipeDepth", activeMeta, TouchEffects.FROST_DEPTH)
            }
            touchQueue.drainTo(
                effects = touchEffects,
                config = activeConfig,
                offsetX = motion.offsetX,
                offsetY = motion.offsetY,
                screenAspect = depthRenderer.surfaceAspect,
                imageAspect = depthRenderer.imageAspect,
                wipeEnabled = wipeEnabled,
                burstEnabled = activeConfig.hasBurstTouch(activeMeta),
                pointerEnabled = activeConfig.hasPointerTouch(activeMeta),
                wipeDepth = wipeDepth,
                burstDepth = activeConfig.floatValue("burstDepth", activeMeta, TouchEffects.FIREWORK_DEPTH),
                pointerDepth = activeConfig.floatValue("touchDepth", activeMeta, TouchEffects.DEFAULT_TOUCH_DEPTH),
                params = touchParams,
                dayNightEnabled = activeConfig.hasDayNight,
                preDrained = touchBatch,
            )
            if (touchEffects.update(dt, nowMs, touchParams)) {
                depthRenderer.uploadWipe(touchEffects.wipe)
            }
            touchEffects.copyBurstsTo(burstsBuffer)
            touchEffects.copyTouchTo(touchBuffer, touchVelBuffer)

            cybercityEffects.onTouchBatch(
                batch = touchBatch,
                config = activeConfig,
                offsetX = motion.offsetX,
                offsetY = motion.offsetY,
                screenAspect = depthRenderer.surfaceAspect,
                imageAspect = depthRenderer.imageAspect,
            )
            cybercityEffects.update(dt, nowMs, timeSec, activeConfig)
            cybercityEffects.copyTo(cybercityState, activeConfig)

            val cal = Calendar.getInstance(TimeZone.getDefault())
            val fireworksStrength = TouchEffects.fireworksNow(activeConfig, cal)
            val clockHands = if (activeConfig.hasClockInput(activeMeta)) {
                val h = TouchEffects.clockHands(cal)
                clockHandsBuffer[0] = h[0]
                clockHandsBuffer[1] = h[1]
                clockHandsBuffer[2] = h[2]
                clockHandsBuffer
            } else {
                clockHandsBuffer[0] = 0f
                clockHandsBuffer[1] = 0f
                clockHandsBuffer[2] = 0f
                clockHandsBuffer
            }

            val shownForMs = (nowMs - shownSinceMs).toFloat()
            val unlock = WallpaperConfig.unlockZoomFactor(activeConfig.unlockZoom, shownForMs)

            depthRenderer.draw(
                config = activeConfig,
                offsetX = motion.offsetX,
                offsetY = motion.offsetY,
                unlock = unlock,
                timeSec = timeSec,
                fireworksStrength = fireworksStrength,
                bursts = burstsBuffer,
                clockHands = clockHands,
                touch = touchBuffer,
                touchVel = touchVelBuffer,
                timeOfDay = touchEffects.timeOfDay,
                cybercity = cybercityState,
            )
        }
    }

    private companion object {
        const val TAG = "DepthPreview"
        const val MAX_SENSOR_DT = 0.2f

        /** Per-event weight of the accelerometer low-pass, when there is no gravity sensor. */
        const val ACCEL_FILTER = 0.08f
    }
}
