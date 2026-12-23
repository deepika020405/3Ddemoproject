package com.example.a3ddemoproject.wallpaper

import android.content.Context
import android.content.SharedPreferences
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import android.service.wallpaper.WallpaperService
import android.util.Log
import android.view.Surface
import android.view.SurfaceHolder
import com.example.a3ddemoproject.auth.AuthResult
import com.example.a3ddemoproject.auth.AuthStore
import com.example.a3ddemoproject.auth.SupabaseAuthClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * The live wallpaper. Renders the pack selected in the app with the shader shared
 * with the web preview, and picks up pack or slider changes while running.
 */
class DepthWallpaperService : WallpaperService() {

    override fun onCreateEngine(): Engine = DepthEngine()

    private inner class DepthEngine :
        Engine(),
        GlRenderThread.Host,
        SensorEventListener,
        SharedPreferences.OnSharedPreferenceChangeListener {

        private val motion = MotionController()
        private lateinit var store: WallpaperStore
        private lateinit var authStore: AuthStore
        private val authClient = SupabaseAuthClient()
        private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private var lastSessionCheckMs = 0L

        private var packId = WallpaperPacks.FALLBACK_ID

        @Volatile
        private var config = WallpaperConfig()

        private var renderThread: GlRenderThread? = null
        private var renderer: DepthRenderer? = null

        private var sensorManager: SensorManager? = null
        private var gyroscope: Sensor? = null

        /** Absolute orientation. TYPE_GRAVITY where available, else the raw accelerometer. */
        private var gravitySensor: Sensor? = null
        private var gravityNeedsFilter = false

        /** Low-passed accelerometer, used only when there is no dedicated gravity sensor. */
        private val filteredGravity = FloatArray(3)
        private var filteredGravitySeen = false

        /** Gyroscope event timestamps are nanoseconds on their own clock. */
        private var lastGyroNanos = 0L

        /** Rotation of the surface being drawn, for mapping sensor axes to screen axes. */
        private var surfaceRotation = Surface.ROTATION_0

        /** When the wallpaper last became visible, for the unlock zoom. */
        private var visibleSinceMs = 0L
        private var glFailed = false

        override fun onCreate(surfaceHolder: SurfaceHolder) {
            super.onCreate(surfaceHolder)
            store = WallpaperStore(this@DepthWallpaperService)
            authStore = AuthStore(this@DepthWallpaperService)
            loadSelection()
            store.registerListener(this)
            setTouchEventsEnabled(false)
            verifyActiveAuthorization(forceCheck = true)

            sensorManager = getSystemService(Context.SENSOR_SERVICE) as? SensorManager
            gyroscope = sensorManager?.getDefaultSensor(Sensor.TYPE_GYROSCOPE)

            // Gravity drives the effect; the gyroscope only makes it feel immediate.
            gravitySensor = sensorManager?.getDefaultSensor(Sensor.TYPE_GRAVITY)
            if (gravitySensor == null) {
                gravitySensor = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
                gravityNeedsFilter = true
            }
            if (gravitySensor == null) {
                Log.i(TAG, "no gravity or accelerometer on this device: auto-sway only")
            } else if (gyroscope == null) {
                Log.i(TAG, "no gyroscope on this device: tilt follows gravity alone")
            }

            surfaceRotation = ScreenAxes.displayRotation(this@DepthWallpaperService)
        }

        override fun onSurfaceCreated(holder: SurfaceHolder) {
            super.onSurfaceCreated(holder)
            if (glFailed) return
            val created = DepthRenderer(this@DepthWallpaperService).apply { requestPack(packId) }
            renderer = created
            renderThread = GlRenderThread(holder, created, this).also {
                it.start()
                it.setVisible(isVisible)
            }
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height)
            surfaceRotation = ScreenAxes.displayRotation(this@DepthWallpaperService)
            renderThread?.onSizeChanged(width, height)
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            renderThread?.shutdown()
            renderThread = null
            renderer = null
            super.onSurfaceDestroyed(holder)
        }

        /** Registering the sensor and rendering only while visible is the biggest battery saver. */
        override fun onVisibilityChanged(visible: Boolean) {
            super.onVisibilityChanged(visible)
            if (visible) {
                verifyActiveAuthorization(forceCheck = false)
                visibleSinceMs = SystemClock.elapsedRealtime()
                lastGyroNanos = 0L
                filteredGravitySeen = false
                surfaceRotation = ScreenAxes.displayRotation(this@DepthWallpaperService)
                gravitySensor?.let {
                    sensorManager?.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
                }
                gyroscope?.let {
                    sensorManager?.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
                }
            } else {
                sensorManager?.unregisterListener(this)
            }
            renderThread?.setVisible(visible)
        }

        override fun onDestroy() {
            sensorManager?.unregisterListener(this)
            if (this::store.isInitialized) store.unregisterListener(this)
            serviceScope.cancel()
            renderThread?.shutdown()
            renderThread = null
            renderer = null
            super.onDestroy()
        }

        private fun verifyActiveAuthorization(forceCheck: Boolean) {
            if (isPreview) return
            val session = authStore.loadSession()
            if (session == null) {
                serviceScope.launch {
                    WallpaperClearHelper.clearIfAuradepth(this@DepthWallpaperService)
                }
                return
            }

            val nowMs = SystemClock.elapsedRealtime()
            if (!forceCheck && nowMs - lastSessionCheckMs < SESSION_CHECK_INTERVAL_MS) return
            lastSessionCheckMs = nowMs

            serviceScope.launch {
                val result = authClient.verifyStoredSession(
                    session = session,
                    deviceId = authStore.deviceId(),
                    deviceName = authStore.deviceName(),
                )
                when (result) {
                    is AuthResult.Success -> {
                        if (result.session != session) {
                            authStore.saveSession(result.session)
                        }
                    }
                    is AuthResult.DeviceLimitBlocked, is AuthResult.Error -> {
                        authStore.clearSession()
                        WallpaperClearHelper.clearIfAuradepth(this@DepthWallpaperService)
                    }
                    else -> Unit
                }
            }
        }

        // ---- Selection ----

        private fun loadSelection() {
            packId = store.selectedPackId
            config = store.configFor(packId)
            if (!config.edgeSafe) {
                Log.w(
                    TAG,
                    "$packId: movement ${config.movement} needs zoom >= ${config.minZoom}, " +
                        "but zoom is ${config.zoom} — the image edges will stretch at full tilt",
                )
            }
        }

        override fun onSharedPreferenceChanged(prefs: SharedPreferences?, key: String?) {
            if (!WallpaperStore.affectsWallpaper(key)) return
            val previousPack = packId
            loadSelection()
            if (packId != previousPack) {
                renderer?.requestPack(packId)
                // Replay the unlock zoom so the new wallpaper eases in.
                visibleSinceMs = SystemClock.elapsedRealtime()
            } else if (key == WallpaperStore.KEY_ACTIVE_PACK_REVISION) {
                renderer?.requestPack(packId, force = true)
            }
            renderThread?.requestRender()
        }

        // ---- Sensor ----

        override fun onSensorChanged(event: SensorEvent) {
            val wake = when (event.sensor.type) {
                Sensor.TYPE_GRAVITY, Sensor.TYPE_ACCELEROMETER -> onGravityEvent(event)
                Sensor.TYPE_GYROSCOPE -> onGyroEvent(event)
                else -> return
            }
            if (wake) renderThread?.requestRender()
        }

        private fun onGravityEvent(event: SensorEvent): Boolean {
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

            // z is the screen normal, which no display rotation changes.
            return motion.onGravity(
                ScreenAxes.screenX(x, y, surfaceRotation),
                ScreenAxes.screenY(x, y, surfaceRotation),
                z,
            )
        }

        private fun onGyroEvent(event: SensorEvent): Boolean {
            // The first event has no previous timestamp to measure against.
            if (lastGyroNanos == 0L) {
                lastGyroNanos = event.timestamp
                return false
            }
            val dt = ((event.timestamp - lastGyroNanos) / 1_000_000_000.0).toFloat()
            lastGyroNanos = event.timestamp
            if (dt <= 0f || dt > MAX_SENSOR_DT) return false

            // The sensor reports rad/s about the device's own axes.
            val deviceX = Math.toDegrees(event.values[0].toDouble()).toFloat()
            val deviceY = Math.toDegrees(event.values[1].toDouble()).toFloat()

            // Rotation about the screen's vertical axis moves the image horizontally,
            // and vice versa, so the two swap on their way to the controller.
            val rateX = ScreenAxes.screenY(deviceX, deviceY, surfaceRotation) *
                MotionController.AXIS_SIGN_RATE_X
            val rateY = ScreenAxes.screenX(deviceX, deviceY, surfaceRotation) *
                MotionController.AXIS_SIGN_RATE_Y

            return motion.onRotationRate(rateX, rateY, dt)
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

        // ---- Render loop callbacks (GL thread) ----

        override fun onDrawFrame(dt: Float): Boolean {
            val activeRenderer = renderer ?: return false
            val packChanged = activeRenderer.applyPendingPack()
            val activeConfig = config
            val nowMs = SystemClock.elapsedRealtime()

            motion.update(dt, nowMs, activeConfig)

            val visibleForMs = (nowMs - visibleSinceMs).toFloat()
            val unlock = WallpaperConfig.unlockZoomFactor(activeConfig.unlockZoom, visibleForMs)

            // Wrapped so the float stays precise enough for the effects' phases.
            val timeSec = ((nowMs / 1000.0) % 1000.0).toFloat()

            activeRenderer.draw(activeConfig, motion.offsetX, motion.offsetY, unlock, timeSec)

            val unlockRunning = visibleForMs < WallpaperConfig.UNLOCK_ZOOM_MS
            return packChanged ||
                activeConfig.hasAnimatedEffect ||
                activeConfig.autoSway ||
                motion.isMoving ||
                unlockRunning
        }

        override fun onGlError(message: String) {
            Log.e(TAG, "giving up on GL: $message")
            glFailed = true
        }
    }

    private companion object {
        const val TAG = "DepthWallpaper"

        /** Gaps longer than this mean the sensor stalled; integrating them would jump. */
        const val MAX_SENSOR_DT = 0.2f

        /** Per-event weight of the accelerometer low-pass, when there is no gravity sensor. */
        const val ACCEL_FILTER = 0.08f

        /** Minimum gap between background Supabase checks while viewing the home screen. */
        const val SESSION_CHECK_INTERVAL_MS = 30_000L
    }
}
