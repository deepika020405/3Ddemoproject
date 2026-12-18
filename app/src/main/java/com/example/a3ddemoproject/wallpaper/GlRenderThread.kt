package com.example.a3ddemoproject.wallpaper

import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES20
import android.util.Log
import android.view.SurfaceHolder

/**
 * Owns an OpenGL ES 2.0 context on a wallpaper engine's surface and runs the draw loop.
 *
 * `GLSurfaceView` doesn't attach to a wallpaper surface, so the EGL context is created
 * here directly. The loop paces itself to 30 fps while frames are needed and then sleeps
 * until something wakes it — that idle path is the main battery saver.
 */
class GlRenderThread(
    private val holder: SurfaceHolder,
    private val renderer: DepthRenderer,
    private val host: Host,
) : Thread("depth-wallpaper-gl") {

    interface Host {
        /** Update motion and draw one frame. Returns true if another frame is needed. */
        fun onDrawFrame(dt: Float): Boolean

        /** Setting up GL failed; the engine should give up rather than spin. */
        fun onGlError(message: String)
    }

    private val lock = Object()

    private var visible = false
    private var quit = false
    private var width = 0
    private var height = 0
    private var sizeDirty = false
    private var renderRequested = false

    private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
    private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var eglConfig: EGLConfig? = null
    private var setupDone = false
    private var lastFrameNanos = 0L

    fun setVisible(value: Boolean) = synchronized(lock) {
        visible = value
        if (value) lastFrameNanos = 0L
        lock.notifyAll()
    }

    fun onSizeChanged(w: Int, h: Int) = synchronized(lock) {
        width = w
        height = h
        sizeDirty = true
        lock.notifyAll()
    }

    /** Wake the loop for one frame — called from sensor events while idle. */
    fun requestRender() = synchronized(lock) {
        renderRequested = true
        lock.notifyAll()
    }

    fun shutdown() {
        synchronized(lock) {
            quit = true
            lock.notifyAll()
        }
        try {
            join(SHUTDOWN_TIMEOUT_MS)
        } catch (e: InterruptedException) {
            currentThread().interrupt()
        }
    }

    override fun run() {
        try {
            while (true) {
                var frameWidth = 0
                var frameHeight = 0
                var resize = false

                synchronized(lock) {
                    while (!quit && (!visible || width == 0 || height == 0)) lock.wait()
                    if (quit) return
                    frameWidth = width
                    frameHeight = height
                    resize = sizeDirty
                    sizeDirty = false
                    renderRequested = false
                }

                if (!ensureEgl()) {
                    host.onGlError("could not create an OpenGL ES 2.0 context")
                    return
                }

                if (!setupDone) {
                    try {
                        renderer.setup()
                    } catch (e: Exception) {
                        Log.e(TAG, "renderer setup failed", e)
                        host.onGlError(e.message ?: "renderer setup failed")
                        return
                    }
                    setupDone = true
                    resize = true
                }

                if (resize) {
                    GLES20.glViewport(0, 0, frameWidth, frameHeight)
                    renderer.resize(frameWidth, frameHeight)
                }

                val startNanos = System.nanoTime()
                val dt = if (lastFrameNanos == 0L) {
                    1f / 60f
                } else {
                    ((startNanos - lastFrameNanos) / 1_000_000_000.0).toFloat().coerceIn(0f, 0.1f)
                }
                lastFrameNanos = startNanos

                val needsMoreFrames = host.onDrawFrame(dt)

                if (!EGL14.eglSwapBuffers(eglDisplay, eglSurface)) {
                    // The surface went away under us; drop the context and wait for a new one.
                    Log.w(TAG, "eglSwapBuffers failed (0x${Integer.toHexString(EGL14.eglGetError())})")
                    releaseEgl()
                    synchronized(lock) { if (!quit) lock.wait(SURFACE_RETRY_MS) }
                    continue
                }

                if (needsMoreFrames) {
                    val elapsed = System.nanoTime() - startNanos
                    val sleepMs = (TARGET_FRAME_NANOS - elapsed) / 1_000_000L
                    if (sleepMs > 0) {
                        try {
                            sleep(sleepMs)
                        } catch (e: InterruptedException) {
                            currentThread().interrupt()
                            return
                        }
                    }
                } else {
                    // Nothing is animating: sleep until a sensor event, a resize or a shutdown.
                    synchronized(lock) {
                        lastFrameNanos = 0L
                        while (!quit && visible && !renderRequested && !sizeDirty) lock.wait()
                    }
                }
            }
        } catch (e: InterruptedException) {
            currentThread().interrupt()
        } finally {
            releaseEgl()
        }
    }

    private fun ensureEgl(): Boolean {
        if (eglSurface != EGL14.EGL_NO_SURFACE) return true

        if (eglDisplay == EGL14.EGL_NO_DISPLAY) {
            eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            if (eglDisplay == EGL14.EGL_NO_DISPLAY) return false
            val version = IntArray(2)
            if (!EGL14.eglInitialize(eglDisplay, version, 0, version, 1)) {
                eglDisplay = EGL14.EGL_NO_DISPLAY
                return false
            }
        }

        if (eglConfig == null) {
            val attribs = intArrayOf(
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_ALPHA_SIZE, 0,
                EGL14.EGL_DEPTH_SIZE, 0,
                EGL14.EGL_STENCIL_SIZE, 0,
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_NONE,
            )
            val configs = arrayOfNulls<EGLConfig>(1)
            val count = IntArray(1)
            val chosen = EGL14.eglChooseConfig(eglDisplay, attribs, 0, configs, 0, 1, count, 0)
            if (!chosen || count[0] == 0) return false
            eglConfig = configs[0]
        }

        if (eglContext == EGL14.EGL_NO_CONTEXT) {
            // Prefer ES 3.0 so uImage/uBg can use mipmaps (uDof blur), falling back to ES 2.0.
            val es3Attribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE)
            eglContext = EGL14.eglCreateContext(
                eglDisplay, eglConfig, EGL14.EGL_NO_CONTEXT, es3Attribs, 0,
            )
            if (eglContext == EGL14.EGL_NO_CONTEXT) {
                val es2Attribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE)
                eglContext = EGL14.eglCreateContext(
                    eglDisplay, eglConfig, EGL14.EGL_NO_CONTEXT, es2Attribs, 0,
                )
            }
            if (eglContext == EGL14.EGL_NO_CONTEXT) return false
        }

        eglSurface = EGL14.eglCreateWindowSurface(
            eglDisplay, eglConfig, holder.surface, intArrayOf(EGL14.EGL_NONE), 0,
        )
        if (eglSurface == EGL14.EGL_NO_SURFACE) return false

        return EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)
    }

    private fun releaseEgl() {
        if (eglDisplay == EGL14.EGL_NO_DISPLAY) return

        // The textures and program must go while the context is still current.
        if (setupDone && eglContext != EGL14.EGL_NO_CONTEXT) {
            try {
                renderer.release()
            } catch (e: Exception) {
                Log.w(TAG, "renderer release failed", e)
            }
            setupDone = false
        }

        EGL14.eglMakeCurrent(
            eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT,
        )
        if (eglSurface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(eglDisplay, eglSurface)
        if (eglContext != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(eglDisplay, eglContext)
        EGL14.eglTerminate(eglDisplay)

        eglSurface = EGL14.EGL_NO_SURFACE
        eglContext = EGL14.EGL_NO_CONTEXT
        eglDisplay = EGL14.EGL_NO_DISPLAY
        eglConfig = null
    }

    private companion object {
        const val TAG = "GlRenderThread"

        /** 30 fps is plenty for the shader's effects and halves the GPU cost of 60. */
        const val TARGET_FRAME_NANOS = 33_333_333L
        const val SURFACE_RETRY_MS = 200L
        const val SHUTDOWN_TIMEOUT_MS = 1_000L
    }
}
