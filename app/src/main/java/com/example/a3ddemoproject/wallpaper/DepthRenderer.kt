package com.example.a3ddemoproject.wallpaper

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.opengl.GLES20
import android.opengl.GLUtils
import android.util.Log
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/**
 * Draws one wallpaper pack with `assets/shaders/parallax.frag` — the same shader file
 * the web preview runs, unmodified.
 *
 * The pack can be swapped while running: [requestPack] can be called from any thread and
 * the textures are replaced on the next [applyPendingPack], which must run on the GL thread.
 * Every other method also needs the GL thread with the context current.
 */
class DepthRenderer(private val assets: AssetManager) {

    private var program = 0
    private var imageTexture = 0
    private var depthTexture = 0

    /** Tiny copy of the image, for the shader's smart-fit fill and star detection. */
    private var blurTexture = 0

    private var loadedPackId: String? = null

    @Volatile
    private var pendingPackId: String? = null

    private var imageWidth = 1
    private var imageHeight = 1

    private var surfaceWidth = 0
    private var surfaceHeight = 0

    /** Aspect fix so the image covers the screen without stretching. */
    private var coverX = 1f
    private var coverY = 1f

    private var aPosition = 0
    private var uImage = -1
    private var uDepth = -1
    private var uBlur = -1
    private var uOffset = -1
    private var uMovement = -1
    private var uZoom = -1
    private var uUnlock = -1
    private var uCover = -1
    private var uFocus = -1
    private var uFit = -1
    private var uSubject = -1
    private var uTime = -1
    private var uSheen = -1
    private var uGlow = -1
    private var uFog = -1
    private var uRain = -1
    private var uSurf = -1
    private var uSparkle = -1
    private var uLeaves = -1
    private var uFireflies = -1
    private var uStars = -1
    private var uStress = -1

    private val quad: FloatBuffer = ByteBuffer
        .allocateDirect(QUAD.size * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
        .apply {
            put(QUAD)
            position(0)
        }

    /** Queue a pack to load. Safe from any thread; takes effect on the next frame. */
    fun requestPack(packId: String) {
        pendingPackId = packId
    }

    /** True once a pack's textures are on the GPU and [draw] will show something. */
    val isReady: Boolean get() = loadedPackId != null && program != 0

    /** Compiles the shader program. Textures come later, with the pack. */
    fun setup() {
        val fragmentSource = assets.open("shaders/parallax.frag")
            .use { it.readBytes().decodeToString() }
        program = buildProgram(VERTEX_SHADER, fragmentSource)

        aPosition = GLES20.glGetAttribLocation(program, "aPosition")
        uImage = GLES20.glGetUniformLocation(program, "uImage")
        uDepth = GLES20.glGetUniformLocation(program, "uDepth")
        uBlur = GLES20.glGetUniformLocation(program, "uBlur")
        uOffset = GLES20.glGetUniformLocation(program, "uOffset")
        uMovement = GLES20.glGetUniformLocation(program, "uMovement")
        uZoom = GLES20.glGetUniformLocation(program, "uZoom")
        uUnlock = GLES20.glGetUniformLocation(program, "uUnlock")
        uCover = GLES20.glGetUniformLocation(program, "uCover")
        uFocus = GLES20.glGetUniformLocation(program, "uFocus")
        uFit = GLES20.glGetUniformLocation(program, "uFit")
        uSubject = GLES20.glGetUniformLocation(program, "uSubject")
        uTime = GLES20.glGetUniformLocation(program, "uTime")
        uSheen = GLES20.glGetUniformLocation(program, "uSheen")
        uGlow = GLES20.glGetUniformLocation(program, "uGlow")
        uFog = GLES20.glGetUniformLocation(program, "uFog")
        uRain = GLES20.glGetUniformLocation(program, "uRain")
        uSurf = GLES20.glGetUniformLocation(program, "uSurf")
        uSparkle = GLES20.glGetUniformLocation(program, "uSparkle")
        uLeaves = GLES20.glGetUniformLocation(program, "uLeaves")
        uFireflies = GLES20.glGetUniformLocation(program, "uFireflies")
        uStars = GLES20.glGetUniformLocation(program, "uStars")
        uStress = GLES20.glGetUniformLocation(program, "uStress")

        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        GLES20.glDisable(GLES20.GL_BLEND)
        GLES20.glDisable(GLES20.GL_CULL_FACE)

        // A fresh context has no textures, so reload whatever pack was showing.
        loadedPackId?.let { pendingPackId = it }
        loadedPackId = null
        imageTexture = 0
        depthTexture = 0
        blurTexture = 0
    }

    /**
     * Uploads a queued pack. Returns true if the textures changed, so the caller knows
     * the frame is worth drawing even when nothing is animating.
     */
    fun applyPendingPack(): Boolean {
        val wanted = pendingPackId ?: return false
        if (wanted == loadedPackId) {
            pendingPackId = null
            return false
        }

        val previousImage = imageTexture
        val previousDepth = depthTexture
        val previousBlur = blurTexture
        try {
            val flipped = decodeFlipped(WallpaperPacks.imagePath(wanted))
            try {
                imageWidth = flipped.width
                imageHeight = flipped.height
                imageTexture = uploadBitmap(flipped)
                // The blur copy comes off the already-flipped bitmap, so it lines up with uv.
                val small = shrinkForBlur(flipped)
                blurTexture = uploadBitmap(small)
                if (small !== flipped) small.recycle()
            } finally {
                flipped.recycle()
            }

            val depth = decodeFlipped(WallpaperPacks.depthPath(wanted))
            try {
                depthTexture = uploadBitmap(depth)
            } finally {
                depth.recycle()
            }
        } catch (e: Exception) {
            Log.e(TAG, "could not load pack $wanted", e)
            // Drop anything that did upload before the failure, then put the old pack back.
            if (imageTexture != previousImage) deleteTexture(imageTexture)
            if (blurTexture != previousBlur) deleteTexture(blurTexture)
            if (depthTexture != previousDepth) deleteTexture(depthTexture)
            imageTexture = previousImage
            depthTexture = previousDepth
            blurTexture = previousBlur
            pendingPackId = null
            return false
        }

        deleteTexture(previousImage)
        deleteTexture(previousDepth)
        deleteTexture(previousBlur)

        loadedPackId = wanted
        pendingPackId = null
        // Packs differ by a pixel in height, so the cover fix has to be recomputed.
        resize(surfaceWidth, surfaceHeight)
        return true
    }

    /** Recomputes `uCover` for a new surface size. Call after glViewport. */
    fun resize(width: Int, height: Int) {
        if (width <= 0 || height <= 0) return
        surfaceWidth = width
        surfaceHeight = height
        val screenAspect = width.toFloat() / height.toFloat()
        val imageAspect = imageWidth.toFloat() / imageHeight.toFloat()
        if (screenAspect > imageAspect) {
            // Screen wider than the image: crop top and bottom.
            coverX = 1f
            coverY = imageAspect / screenAspect
        } else {
            coverX = screenAspect / imageAspect
            coverY = 1f
        }
    }

    /**
     * @param unlock the unlock-zoom factor (>= 1) from [WallpaperConfig.unlockZoomFactor].
     *   The shader applies it, so it must not be folded into `config.zoom`.
     */
    fun draw(
        config: WallpaperConfig,
        offsetX: Float,
        offsetY: Float,
        unlock: Float,
        timeSec: Float,
    ) {
        if (!isReady) {
            GLES20.glClearColor(0f, 0f, 0f, 1f)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
            return
        }

        GLES20.glUseProgram(program)

        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, imageTexture)
        GLES20.glUniform1i(uImage, 0)

        GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, depthTexture)
        GLES20.glUniform1i(uDepth, 1)

        GLES20.glActiveTexture(GLES20.GL_TEXTURE2)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, blurTexture)
        GLES20.glUniform1i(uBlur, 2)

        val subject = config.subjectUniform
        GLES20.glUniform2f(uOffset, offsetX, offsetY)
        GLES20.glUniform1f(uMovement, config.movement)
        GLES20.glUniform1f(uZoom, config.zoom)
        GLES20.glUniform1f(uUnlock, unlock)
        GLES20.glUniform2f(uCover, coverX, coverY)
        GLES20.glUniform2f(uFocus, config.focusUniformX, config.focusUniformY)
        GLES20.glUniform1f(uFit, config.fitUniform)
        GLES20.glUniform4f(uSubject, subject[0], subject[1], subject[2], subject[3])
        GLES20.glUniform1f(uTime, timeSec)
        GLES20.glUniform1f(uSheen, config.sheen)
        GLES20.glUniform1f(uGlow, config.glow)
        GLES20.glUniform1f(uFog, config.fog)
        GLES20.glUniform1f(uRain, config.rain)
        GLES20.glUniform1f(uSurf, config.surf)
        GLES20.glUniform1f(uSparkle, config.sparkle)
        GLES20.glUniform1f(uLeaves, config.leaves)
        GLES20.glUniform1f(uFireflies, config.fireflies)
        GLES20.glUniform1f(uStars, config.stars)
        // Preview-only debug view in the web app; always off here (CLAUDE.md section 4).
        GLES20.glUniform1f(uStress, 0f)

        GLES20.glEnableVertexAttribArray(aPosition)
        GLES20.glVertexAttribPointer(aPosition, 2, GLES20.GL_FLOAT, false, 0, quad)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(aPosition)
    }

    fun release() {
        deleteTexture(imageTexture)
        deleteTexture(depthTexture)
        deleteTexture(blurTexture)
        if (program != 0) GLES20.glDeleteProgram(program)
        imageTexture = 0
        depthTexture = 0
        blurTexture = 0
        program = 0
        loadedPackId = null
    }

    private fun deleteTexture(handle: Int) {
        if (handle != 0) GLES20.glDeleteTextures(1, intArrayOf(handle), 0)
    }

    /**
     * Decodes an asset bitmap, flipped vertically.
     *
     * Android bitmaps are top-down but the shader's `vUv` has (0,0) at the bottom-left,
     * so the rows are flipped here rather than in the shader — `vUv` is also used for the
     * sheen's diagonal and `uFocus`, and flipping it there would mirror both against the web.
     *
     * ARGB_8888 is forced for the depth map too, so a grey PNG isn't decoded as ALPHA_8.
     */
    private fun decodeFlipped(path: String): Bitmap {
        val options = BitmapFactory.Options().apply {
            inScaled = false
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = assets.open(path).use { BitmapFactory.decodeStream(it, null, options) }
            ?: error("could not decode $path")

        val flip = Matrix().apply { postScale(1f, -1f) }
        val flipped = try {
            Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, flip, false)
        } catch (e: Exception) {
            decoded.recycle()
            throw e
        }
        if (flipped !== decoded) decoded.recycle()
        return flipped
    }

    /**
     * Uploads a bitmap as a texture. The caller keeps ownership of the bitmap.
     *
     * The images are not power-of-two (887x1774, 941x1672), so on OpenGL ES 2.0 there must
     * be no mipmaps and no GL_REPEAT, or the texture is incomplete and draws black.
     */
    private fun uploadBitmap(bitmap: Bitmap): Int {
        val handle = IntArray(1)
        GLES20.glGenTextures(1, handle, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, handle[0])
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
        return handle[0]
    }

    /**
     * The `uBlur` source: halve the image repeatedly until it is at most 32 px wide, which
     * leaves a soft average of the picture. The web preview does exactly this.
     *
     * Returns `source` itself if it is already small enough, so the caller must check
     * identity before recycling the result.
     */
    private fun shrinkForBlur(source: Bitmap): Bitmap {
        var current = source
        while (current.width > BLUR_MAX_WIDTH) {
            val next = Bitmap.createScaledBitmap(
                current,
                (current.width / 2).coerceAtLeast(1),
                (current.height / 2).coerceAtLeast(1),
                true,
            )
            if (current !== source) current.recycle()
            current = next
        }
        return current
    }

    private fun buildProgram(vertexSource: String, fragmentSource: String): Int {
        val vertex = compile(GLES20.GL_VERTEX_SHADER, vertexSource)
        val fragment = compile(GLES20.GL_FRAGMENT_SHADER, fragmentSource)
        val handle = GLES20.glCreateProgram()
        GLES20.glAttachShader(handle, vertex)
        GLES20.glAttachShader(handle, fragment)
        GLES20.glLinkProgram(handle)

        val status = IntArray(1)
        GLES20.glGetProgramiv(handle, GLES20.GL_LINK_STATUS, status, 0)
        if (status[0] == 0) {
            val log = GLES20.glGetProgramInfoLog(handle)
            GLES20.glDeleteProgram(handle)
            error("program link failed: $log")
        }
        // The program keeps its own copies once linked.
        GLES20.glDeleteShader(vertex)
        GLES20.glDeleteShader(fragment)
        return handle
    }

    private fun compile(type: Int, source: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, source)
        GLES20.glCompileShader(shader)
        val status = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            val log = GLES20.glGetShaderInfoLog(shader)
            GLES20.glDeleteShader(shader)
            Log.e(TAG, "shader compile failed: $log")
            error("shader compile failed: $log")
        }
        return shader
    }

    private companion object {
        const val TAG = "DepthRenderer"

        /** `uBlur` is halved down to at most this width (CLAUDE.md section 4). */
        const val BLUR_MAX_WIDTH = 32

        /** Full-screen quad as a triangle strip. */
        val QUAD = floatArrayOf(
            -1f, -1f,
            1f, -1f,
            -1f, 1f,
            1f, 1f,
        )

        /** vUv runs 0..1 with (0,0) at the bottom-left, as parallax.frag expects. */
        const val VERTEX_SHADER = """
            attribute vec2 aPosition;
            varying vec2 vUv;
            void main() {
              vUv = aPosition * 0.5 + 0.5;
              gl_Position = vec4(aPosition, 0.0, 1.0);
            }
        """
    }
}
