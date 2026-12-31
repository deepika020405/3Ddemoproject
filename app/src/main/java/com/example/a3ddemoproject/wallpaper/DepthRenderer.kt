package com.example.a3ddemoproject.wallpaper

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.opengl.GLES20
import android.opengl.GLUtils
import android.util.Log
import java.io.FileNotFoundException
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
class DepthRenderer(context: Context) {

    private val appContext = context.applicationContext

    private var program = 0
    private var imageTexture = 0
    private var depthTexture = 0

    /** Tiny copy of the image, for the shader's smart-fit fill and star detection. */
    private var blurTexture = 0

    /** Optional background layer (`bg.webp`) painted behind near objects' edges. */
    private var bgTexture = 0
    private var hasBg = false

    /** Wiped frost mask (`uWipe`), 64 x 128 GL_LUMINANCE, row 0 = bottom of the image. */
    private var wipeTexture = 0
    private val wipeBuffer: ByteBuffer = ByteBuffer
        .allocateDirect(TouchEffects.WIPE_W * TouchEffects.WIPE_H)
        .order(ByteOrder.nativeOrder())

    private var supportsMipmaps = false

    private var activeShaderVersion: String = ""

    @Volatile
    private var activeMetadata: ShaderMetadata = ShaderMetadata.bundled()

    @Volatile
    private var shaderReloadRequested = false

    private data class UniformSlot(val location: Int, val type: Int)

    private var activeUniforms: Map<String, UniformSlot> = emptyMap()

    private var loadedPackId: String? = null

    @Volatile
    private var pendingPackId: String? = null

    @Volatile
    private var forceReload = false

    private var imageWidth = 1
    private var imageHeight = 1

    private var surfaceWidth = 0
    private var surfaceHeight = 0

    val currentPackId: String?
        get() = loadedPackId

    val imageAspect: Float
        get() = if (imageHeight > 0) imageWidth.toFloat() / imageHeight.toFloat() else 9f / 16f

    val surfaceAspect: Float
        get() = if (surfaceHeight > 0) surfaceWidth.toFloat() / surfaceHeight.toFloat() else 9f / 16f

    /** Aspect fix so the image covers the screen without stretching. */
    private var coverX = 1f
    private var coverY = 1f

    private var aPosition = 0
    private var uImage = -1
    private var uDepth = -1
    private var uBlur = -1
    private var uBg = -1
    private var uHasBg = -1
    private var uOffset = -1
    private var uUnlock = -1
    private var uCover = -1
    private var uFocus = -1
    private var uFit = -1
    private var uSubject = -1
    private var uTime = -1
    private var uWipe = -1
    private var uFireworks = -1
    private var uBursts = -1
    private var uTouch = -1
    private var uTouchVel = -1
    private var uTimeOfDay = -1
    private var uClockHands = -1
    private var uDrone = -1
    private var uPower = -1
    private var uLantern = -1
    private var uRings = -1
    private var uHover = -1
    private var uCar = -1
    private var uDrive = -1
    private var uPaint = -1
    private var uCarLights = -1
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
    fun requestPack(packId: String, force: Boolean = false) {
        if (force) forceReload = true
        pendingPackId = packId
    }

    /** Request hot-reloading `parallax.frag` from [ShaderSyncManager]. Safe from any thread. */
    fun requestShaderReload() {
        shaderReloadRequested = true
    }

    /** Active shader metadata (used by render hosts to check `animatedKeys`). */
    val shaderMetadata: ShaderMetadata
        get() = activeMetadata

    /** True once a pack's textures are on the GPU and [draw] will show something. */
    val isReady: Boolean get() = loadedPackId != null && program != 0

    /** Compiles the shader program (downloaded verified shader, last-good, or bundled). */
    fun setup() {
        supportsMipmaps = supportsEs3Mipmaps()
        val candidate = ShaderSyncManager.loadActiveShader(appContext)
        var chosen = candidate
        var compiled = tryBuildProgram(candidate.source)
        if (compiled == null && candidate.isDownloaded) {
            Log.w(TAG, "downloaded shader ${candidate.version} failed to compile/link; falling back")
            val fallback = ShaderSyncManager.loadFallbackShader(appContext, candidate.version)
            chosen = fallback
            compiled = tryBuildProgram(fallback.source)
            if (compiled == null && fallback.isDownloaded) {
                Log.w(TAG, "fallback shader ${fallback.version} failed to compile/link; using bundled")
                ShaderSyncManager.markVersionBroken(appContext, fallback.version)
                val bundled = ShaderSyncManager.loadBundledShader(appContext)
                chosen = bundled
                compiled = buildProgram(VERTEX_SHADER, bundled.source)
            }
        }
        val finalProgram = compiled ?: error("bundled shader failed to compile/link")
        applyProgram(finalProgram, chosen)
        ShaderSyncManager.markVersionWorking(appContext, chosen)

        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        GLES20.glDisable(GLES20.GL_BLEND)
        GLES20.glDisable(GLES20.GL_CULL_FACE)

        // A fresh context has no textures, so reload whatever pack was showing.
        loadedPackId?.let { pendingPackId = it }
        loadedPackId = null
        imageTexture = 0
        depthTexture = 0
        blurTexture = 0
        bgTexture = 0
        hasBg = false
        wipeTexture = createWipeTexture()
    }

    /**
     * Checks if a newly downloaded shader should replace the current GL program.
     * Safe to call every frame on the GL thread: does no I/O unless [requestShaderReload] was called
     * or the target version changed. On compile/link error, marks the new version broken and keeps
     * the currently running program intact.
     */
    fun applyPendingShader(): Boolean {
        if (!shaderReloadRequested) return false
        shaderReloadRequested = false
        val wantedVersion = ShaderSyncManager.activeVersionToken(appContext)
        if (wantedVersion == activeShaderVersion && program != 0) return false
        val candidate = ShaderSyncManager.loadActiveShader(appContext)
        val compiled = tryBuildProgram(candidate.source)
        if (compiled == null) {
            Log.w(TAG, "hot-reloaded shader ${candidate.version} failed to compile/link; keeping $activeShaderVersion")
            if (candidate.isDownloaded) {
                ShaderSyncManager.markVersionBroken(appContext, candidate.version)
            }
            return false
        }
        val oldProgram = program
        applyProgram(compiled, candidate)
        if (oldProgram != 0) GLES20.glDeleteProgram(oldProgram)
        ShaderSyncManager.markVersionWorking(appContext, candidate)
        return true
    }

    private fun applyProgram(handle: Int, shader: ShaderSyncManager.ActiveShader) {
        program = handle
        activeShaderVersion = shader.version
        activeMetadata = shader.metadata
        aPosition = GLES20.glGetAttribLocation(program, "aPosition")
        uImage = GLES20.glGetUniformLocation(program, "uImage")
        uDepth = GLES20.glGetUniformLocation(program, "uDepth")
        uBlur = GLES20.glGetUniformLocation(program, "uBlur")
        uBg = GLES20.glGetUniformLocation(program, "uBg")
        uHasBg = GLES20.glGetUniformLocation(program, "uHasBg")
        uOffset = GLES20.glGetUniformLocation(program, "uOffset")
        uUnlock = GLES20.glGetUniformLocation(program, "uUnlock")
        uCover = GLES20.glGetUniformLocation(program, "uCover")
        uFocus = GLES20.glGetUniformLocation(program, "uFocus")
        uFit = GLES20.glGetUniformLocation(program, "uFit")
        uSubject = GLES20.glGetUniformLocation(program, "uSubject")
        uTime = GLES20.glGetUniformLocation(program, "uTime")
        uWipe = GLES20.glGetUniformLocation(program, "uWipe")
        uFireworks = GLES20.glGetUniformLocation(program, "uFireworks")
        uBursts = GLES20.glGetUniformLocation(program, "uBursts").let { loc ->
            if (loc >= 0) loc else GLES20.glGetUniformLocation(program, "uBursts[0]")
        }
        uTouch = GLES20.glGetUniformLocation(program, "uTouch")
        uTouchVel = GLES20.glGetUniformLocation(program, "uTouchVel")
        uTimeOfDay = GLES20.glGetUniformLocation(program, "uTimeOfDay")
        uClockHands = GLES20.glGetUniformLocation(program, "uClockHands")
        uDrone = GLES20.glGetUniformLocation(program, "uDrone")
        uPower = GLES20.glGetUniformLocation(program, "uPower")
        uLantern = GLES20.glGetUniformLocation(program, "uLantern")
        uRings = GLES20.glGetUniformLocation(program, "uRings").let { loc ->
            if (loc >= 0) loc else GLES20.glGetUniformLocation(program, "uRings[0]")
        }
        uHover = GLES20.glGetUniformLocation(program, "uHover")
        uCar = GLES20.glGetUniformLocation(program, "uCar")
        uDrive = GLES20.glGetUniformLocation(program, "uDrive")
        uPaint = GLES20.glGetUniformLocation(program, "uPaint")
        uCarLights = GLES20.glGetUniformLocation(program, "uCarLights").let { loc ->
            if (loc >= 0) loc else GLES20.glGetUniformLocation(program, "uCarLights[0]")
        }
        uStress = GLES20.glGetUniformLocation(program, "uStress")
        activeUniforms = discoverUniforms(program)
    }

    private fun discoverUniforms(handle: Int): Map<String, UniformSlot> {
        val countArr = IntArray(1)
        GLES20.glGetProgramiv(handle, GLES20.GL_ACTIVE_UNIFORMS, countArr, 0)
        val count = countArr[0].coerceAtLeast(0)
        val map = HashMap<String, UniformSlot>(count)
        val maxLenArr = IntArray(1)
        GLES20.glGetProgramiv(handle, GLES20.GL_ACTIVE_UNIFORM_MAX_LENGTH, maxLenArr, 0)
        val maxLen = maxLenArr[0].coerceAtLeast(64)
        val nameBuf = ByteArray(maxLen)
        val lenArr = IntArray(1)
        val sizeArr = IntArray(1)
        val typeArr = IntArray(1)
        for (i in 0 until count) {
            GLES20.glGetActiveUniform(handle, i, maxLen, lenArr, 0, sizeArr, 0, typeArr, 0, nameBuf, 0)
            val rawName = String(nameBuf, 0, lenArr[0], Charsets.UTF_8)
            val name = rawName.substringBefore('[')
            if (name in ShaderUniformMath.RESERVED_UNIFORMS) continue
            val loc = GLES20.glGetUniformLocation(handle, name)
            if (loc >= 0) {
                map[name] = UniformSlot(location = loc, type = typeArr[0])
            }
        }
        return map
    }

    /**
     * Uploads a queued pack. Returns true if the textures changed, so the caller knows
     * the frame is worth drawing even when nothing is animating.
     */
    fun applyPendingPack(): Boolean {
        val wanted = pendingPackId ?: return false
        val force = forceReload
        if (wanted == loadedPackId && !force) {
            pendingPackId = null
            return false
        }
        forceReload = false

        val previousImage = imageTexture
        val previousDepth = depthTexture
        val previousBlur = blurTexture
        val previousBg = bgTexture
        val previousHasBg = hasBg
        try {
            val flipped = decodeFlipped(WallpaperPacks.imagePath(wanted))
            try {
                imageWidth = flipped.width
                imageHeight = flipped.height
                imageTexture = uploadBitmap(flipped, generateMipmaps = supportsMipmaps)
                // The blur copy comes off the already-flipped bitmap, so it lines up with uv.
                val small = shrinkForBlur(flipped)
                blurTexture = uploadBitmap(small, generateMipmaps = false)
                if (small !== flipped) small.recycle()
            } finally {
                flipped.recycle()
            }

            val depth = decodeFlipped(WallpaperPacks.depthPath(wanted))
            try {
                depthTexture = uploadBitmap(depth, generateMipmaps = false)
            } finally {
                depth.recycle()
            }

            val bg = if (WallpaperPacks.shouldLoadBg(appContext, wanted)) {
                try {
                    decodeFlipped(WallpaperPacks.bgPath(wanted))
                } catch (_: FileNotFoundException) {
                    null
                }
            } else {
                null
            }
            if (bg != null) {
                try {
                    bgTexture = uploadBitmap(bg, generateMipmaps = supportsMipmaps)
                    hasBg = true
                } finally {
                    bg.recycle()
                }
            } else {
                bgTexture = 0
                hasBg = false
            }
        } catch (e: Exception) {
            Log.e(TAG, "could not load pack $wanted", e)
            // Drop anything that did upload before the failure, then put the old pack back.
            if (imageTexture != previousImage) deleteTexture(imageTexture)
            if (blurTexture != previousBlur) deleteTexture(blurTexture)
            if (depthTexture != previousDepth) deleteTexture(depthTexture)
            if (bgTexture != previousBg) deleteTexture(bgTexture)
            imageTexture = previousImage
            depthTexture = previousDepth
            blurTexture = previousBlur
            bgTexture = previousBg
            hasBg = previousHasBg
            pendingPackId = null
            return false
        }

        deleteTexture(previousImage)
        deleteTexture(previousDepth)
        deleteTexture(previousBlur)
        deleteTexture(previousBg)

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

    /** Uploads the 64 x 128 frost wipe mask (`uWipe`). Call on the GL thread. */
    fun uploadWipe(bytes: ByteArray) {
        if (wipeTexture == 0 || bytes.size != TouchEffects.WIPE_W * TouchEffects.WIPE_H) return
        wipeBuffer.clear()
        wipeBuffer.put(bytes)
        wipeBuffer.position(0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, wipeTexture)
        GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 1)
        GLES20.glTexSubImage2D(
            GLES20.GL_TEXTURE_2D,
            0,
            0,
            0,
            TouchEffects.WIPE_W,
            TouchEffects.WIPE_H,
            GLES20.GL_LUMINANCE,
            GLES20.GL_UNSIGNED_BYTE,
            wipeBuffer,
        )
        GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 4)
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
        fireworksStrength: Float = config.fireworks,
        bursts: FloatArray = EMPTY_BURSTS,
        clockHands: FloatArray = EMPTY_CLOCK_HANDS,
        touch: FloatArray = EMPTY_TOUCH,
        touchVel: FloatArray = EMPTY_TOUCH_VEL,
        timeOfDay: Float = 0f,
        cybercity: CybercityEffects.FrameState? = null,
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

        // Bind imageTexture as fallback when there is no bg.webp so the sampler stays valid.
        val activeBg = hasBg && bgTexture != 0
        GLES20.glActiveTexture(GLES20.GL_TEXTURE3)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, if (activeBg) bgTexture else imageTexture)
        GLES20.glUniform1i(uBg, 3)
        GLES20.glUniform1f(uHasBg, if (activeBg) 1f else 0f)

        GLES20.glActiveTexture(GLES20.GL_TEXTURE4)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, wipeTexture)
        GLES20.glUniform1i(uWipe, 4)

        val subject = config.subjectUniform
        GLES20.glUniform2f(uOffset, offsetX, offsetY)
        GLES20.glUniform1f(uUnlock, unlock)
        GLES20.glUniform2f(uCover, coverX, coverY)
        GLES20.glUniform2f(uFocus, config.focusUniformX, config.focusUniformY)
        GLES20.glUniform1f(uFit, config.fitUniform)
        GLES20.glUniform4f(uSubject, subject[0], subject[1], subject[2], subject[3])
        GLES20.glUniform1f(uTime, timeSec)
        // Always set uFireworks from fireworksNow(config, localTime) so the midnight show plays.
        GLES20.glUniform1f(uFireworks, fireworksStrength)
        if (uBursts >= 0) {
            GLES20.glUniform4fv(uBursts, TouchEffects.MAX_BURSTS, bursts, 0)
        }
        if (uTouch >= 0) {
            GLES20.glUniform4f(uTouch, touch[0], touch[1], touch[2], touch[3])
        }
        if (uTouchVel >= 0) {
            GLES20.glUniform2f(uTouchVel, touchVel[0], touchVel[1])
        }
        if (uTimeOfDay >= 0) {
            GLES20.glUniform1f(uTimeOfDay, timeOfDay.coerceIn(-1f, 1f))
        }
        GLES20.glUniform3f(uClockHands, clockHands[0], clockHands[1], clockHands[2])
        val cc = cybercity ?: EMPTY_CYBERCITY
        if (uDrone >= 0) {
            GLES20.glUniform4f(uDrone, cc.drone[0], cc.drone[1], cc.drone[2], cc.drone[3])
        }
        if (uPower >= 0) {
            GLES20.glUniform2f(uPower, cc.power[0], cc.power[1])
        }
        if (uLantern >= 0) {
            GLES20.glUniform2f(uLantern, cc.lantern[0], cc.lantern[1])
        }
        if (uRings >= 0) {
            GLES20.glUniform4fv(uRings, CybercityEffects.MAX_RINGS, cc.rings, 0)
        }
        if (uHover >= 0) {
            // uHover must be 0 when the pack has no bg.webp (CLAUDE.md 28 Dec update).
            GLES20.glUniform1f(uHover, if (activeBg) config.hover else 0f)
        }
        if (uCar >= 0) {
            GLES20.glUniform4f(uCar, cc.car[0], cc.car[1], cc.car[2], cc.car[3])
        }
        if (uDrive >= 0) {
            GLES20.glUniform4f(uDrive, cc.drive[0], cc.drive[1], cc.drive[2], cc.drive[3])
        }
        if (uPaint >= 0) {
            GLES20.glUniform4f(uPaint, cc.paint[0], cc.paint[1], cc.paint[2], cc.paint[3])
        }
        if (uCarLights >= 0 && activeBg && config.hover > 0f) {
            GLES20.glUniform2fv(uCarLights, 5, config.carLightsUniform(), 0)
        }
        // Preview-only debug view in the web app; always off here (CLAUDE.md section 4).
        GLES20.glUniform1f(uStress, 0f)

        bindDynamicUniforms(config, activeMetadata)

        GLES20.glEnableVertexAttribArray(aPosition)
        GLES20.glVertexAttribPointer(aPosition, 2, GLES20.GL_FLOAT, false, 0, quad)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(aPosition)
    }

    private fun bindDynamicUniforms(config: WallpaperConfig, metadata: ShaderMetadata) {
        val keys = config.dynamicUniformKeys() + metadata.defaults.keys
        for (key in keys) {
            if (key in ShaderUniformMath.NON_DYNAMIC_CONFIG_KEYS) continue
            val uniformName = ShaderUniformMath.uniformNameForKey(key)
            val slot = activeUniforms[uniformName] ?: continue
            when {
                key in metadata.areaBoundsKeys -> {
                    val arr = config.arrayValue(key) ?: continue
                    if (arr.size == 4 && slot.type == GLES20.GL_FLOAT_VEC4) {
                        val uv = ShaderUniformMath.areaBoundsToUv(arr)
                        GLES20.glUniform4f(slot.location, uv[0], uv[1], uv[2], uv[3])
                    }
                }
                key in metadata.areaCenterKeys -> {
                    val arr = config.arrayValue(key) ?: continue
                    if (arr.size == 4 && slot.type == GLES20.GL_FLOAT_VEC4) {
                        val uv = ShaderUniformMath.areaCenterToUv(arr)
                        GLES20.glUniform4f(slot.location, uv[0], uv[1], uv[2], uv[3])
                    }
                }
                key in metadata.pointKeys -> {
                    val arr = config.arrayValue(key) ?: continue
                    if (arr.size == 2 && slot.type == GLES20.GL_FLOAT_VEC2) {
                        val uv = ShaderUniformMath.pointToUv(arr)
                        GLES20.glUniform2f(slot.location, uv[0], uv[1])
                    }
                }
                key in metadata.angleDegKeys -> {
                    val deg = config.numericValue(key) ?: metadata.defaults[key] ?: 0f
                    if (slot.type == GLES20.GL_FLOAT) {
                        GLES20.glUniform1f(slot.location, ShaderUniformMath.angleDegToRad(deg))
                    }
                }
                slot.type == GLES20.GL_FLOAT -> {
                    val v = config.numericValue(key) ?: metadata.defaults[key] ?: 0f
                    GLES20.glUniform1f(slot.location, v)
                }
                slot.type == GLES20.GL_FLOAT_VEC2 -> {
                    val arr = config.arrayValue(key) ?: continue
                    if (arr.size == 2) GLES20.glUniform2f(slot.location, arr[0], arr[1])
                }
                slot.type == GLES20.GL_FLOAT_VEC3 -> {
                    val arr = config.arrayValue(key) ?: continue
                    if (arr.size == 3) GLES20.glUniform3f(slot.location, arr[0], arr[1], arr[2])
                }
                slot.type == GLES20.GL_FLOAT_VEC4 -> {
                    val arr = config.arrayValue(key) ?: continue
                    if (arr.size == 4) GLES20.glUniform4f(slot.location, arr[0], arr[1], arr[2], arr[3])
                }
            }
        }
    }

    fun release() {
        deleteTexture(imageTexture)
        deleteTexture(depthTexture)
        deleteTexture(blurTexture)
        deleteTexture(bgTexture)
        deleteTexture(wipeTexture)
        if (program != 0) GLES20.glDeleteProgram(program)
        imageTexture = 0
        depthTexture = 0
        blurTexture = 0
        bgTexture = 0
        wipeTexture = 0
        hasBg = false
        program = 0
        loadedPackId = null
    }

    private fun createWipeTexture(): Int {
        val handle = IntArray(1)
        GLES20.glGenTextures(1, handle, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, handle[0])
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        wipeBuffer.clear()
        for (i in 0 until TouchEffects.WIPE_W * TouchEffects.WIPE_H) {
            wipeBuffer.put(0)
        }
        wipeBuffer.position(0)
        GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 1)
        GLES20.glTexImage2D(
            GLES20.GL_TEXTURE_2D,
            0,
            GLES20.GL_LUMINANCE,
            TouchEffects.WIPE_W,
            TouchEffects.WIPE_H,
            0,
            GLES20.GL_LUMINANCE,
            GLES20.GL_UNSIGNED_BYTE,
            wipeBuffer,
        )
        GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 4)
        return handle[0]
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
        val decoded = WallpaperPacks.openPackStream(appContext, path)
            .use { BitmapFactory.decodeStream(it, null, options) }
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
     * be no mipmaps and no GL_REPEAT, or the texture is incomplete and draws black. On ES 3.0+
     * `uImage` and `uBg` enable mipmaps so `uDof` matches the web preview blur.
     */
    private fun uploadBitmap(bitmap: Bitmap, generateMipmaps: Boolean = false): Int {
        val handle = IntArray(1)
        GLES20.glGenTextures(1, handle, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, handle[0])
        GLES20.glTexParameteri(
            GLES20.GL_TEXTURE_2D,
            GLES20.GL_TEXTURE_MIN_FILTER,
            if (generateMipmaps) GLES20.GL_LINEAR_MIPMAP_LINEAR else GLES20.GL_LINEAR,
        )
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
        if (generateMipmaps) {
            GLES20.glGenerateMipmap(GLES20.GL_TEXTURE_2D)
        }
        return handle[0]
    }

    private fun supportsEs3Mipmaps(): Boolean {
        val version = GLES20.glGetString(GLES20.GL_VERSION) ?: return false
        val prefix = "OpenGL ES "
        val idx = version.indexOf(prefix)
        if (idx < 0) return false
        val major = version.substring(idx + prefix.length).takeWhile { it.isDigit() }.toIntOrNull()
        return (major ?: 0) >= 3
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

    private fun tryBuildProgram(fragmentSource: String): Int? = try {
        buildProgram(VERTEX_SHADER, fragmentSource)
    } catch (e: Exception) {
        Log.e(TAG, "shader build failed", e)
        null
    }

    private fun buildProgram(vertexSource: String, fragmentSource: String): Int {
        val vertex = compile(GLES20.GL_VERTEX_SHADER, vertexSource)
        val fragment = try {
            compile(GLES20.GL_FRAGMENT_SHADER, fragmentSource)
        } catch (e: Exception) {
            GLES20.glDeleteShader(vertex)
            throw e
        }
        val handle = GLES20.glCreateProgram()
        GLES20.glAttachShader(handle, vertex)
        GLES20.glAttachShader(handle, fragment)
        GLES20.glLinkProgram(handle)

        val status = IntArray(1)
        GLES20.glGetProgramiv(handle, GLES20.GL_LINK_STATUS, status, 0)
        if (status[0] == 0) {
            val log = GLES20.glGetProgramInfoLog(handle)
            GLES20.glDeleteProgram(handle)
            GLES20.glDeleteShader(vertex)
            GLES20.glDeleteShader(fragment)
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

        val EMPTY_BURSTS = FloatArray(TouchEffects.MAX_BURSTS * 4)
        val EMPTY_TOUCH = FloatArray(4)
        val EMPTY_TOUCH_VEL = FloatArray(2)
        val EMPTY_CLOCK_HANDS = FloatArray(3)
        val EMPTY_CYBERCITY = CybercityEffects.FrameState()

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
