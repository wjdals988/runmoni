package com.runmoni.app.sharing

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.SurfaceTexture
import android.media.MediaFormat
import android.opengl.EGL14
import android.opengl.EGLExt
import android.opengl.GLES11Ext.GL_TEXTURE_EXTERNAL_OES
import android.opengl.GLES20
import android.opengl.GLUtils
import android.opengl.Matrix
import android.os.ConditionVariable
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.view.Surface
import java.io.Closeable
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/** One EGL owner on the export worker, with an opaque video layer and a premultiplied Canvas overlay. */
internal class VideoRenderSurface(output: Surface, private val width: Int, private val height: Int) : Closeable {
    private var display = EGL14.EGL_NO_DISPLAY
    private var eglContext = EGL14.EGL_NO_CONTEXT
    private var eglSurface = EGL14.EGL_NO_SURFACE
    private var overlay: Bitmap? = null
    private var canvas: Canvas? = null
    private var overlayTexture = 0
    private var overlayProgram: VideoProgram? = null
    private var clipProgram: VideoProgram? = null
    private val positions = floats(8)
    private val coordinates = floats(8)
    private val clipCoordinates = FloatArray(8)
    private val identity = FloatArray(16).also { Matrix.setIdentityM(it, 0) }

    init {
        try {
            display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            val version = IntArray(2)
            check(display != EGL14.EGL_NO_DISPLAY && EGL14.eglInitialize(display, version, 0, version, 1)) { "영상을 그릴 수 없어요." }
            val attributes = intArrayOf(EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, 0x3142, 1, EGL14.EGL_NONE)
            val configs = arrayOfNulls<android.opengl.EGLConfig>(1)
            val count = IntArray(1)
            check(EGL14.eglChooseConfig(display, attributes, 0, configs, 0, 1, count, 0) && count[0] == 1) {
                "이 기기에서 영상 편집을 시작할 수 없어요."
            }
            val config = requireNotNull(configs[0])
            eglContext = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT,
                intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
            eglSurface = EGL14.eglCreateWindowSurface(display, config, output, intArrayOf(EGL14.EGL_NONE), 0)
            check(eglContext != EGL14.EGL_NO_CONTEXT && eglSurface != EGL14.EGL_NO_SURFACE &&
                EGL14.eglMakeCurrent(display, eglSurface, eglSurface, eglContext)) { "영상 출력 화면을 열 수 없어요." }
            overlayProgram = VideoProgram(external = false)
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { overlay = it }
            canvas = Canvas(bitmap)
            overlayTexture = newVideoTexture(GLES20.GL_TEXTURE_2D)
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
            GLES20.glViewport(0, 0, width, height)
            GLES20.glClearColor(23 / 255f, 40 / 255f, 36 / 255f, 1f)
            GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)
            checkGl()
        } catch (failure: Throwable) {
            close()
            throw failure
        }
    }

    fun openClip(rotation: Int): ClipSurface {
        require(rotation in listOf(0, 90, 180, 270)) { "영상의 방향을 지원하지 않아요." }
        if (clipProgram == null) clipProgram = VideoProgram(external = true)
        val texture = newVideoTexture(GL_TEXTURE_EXTERNAL_OES)
        return try { ClipSurface(texture, rotation) }
        catch (failure: Throwable) {
            deleteTexture(texture)
            throw failure
        }
    }

    fun frame(timeUs: Long, clip: ClipSurface? = null, draw: (Canvas) -> Unit) {
        val bitmap = requireNotNull(overlay)
        val drawing = requireNotNull(canvas)
        bitmap.eraseColor(Color.TRANSPARENT)
        val saved = drawing.save()
        try { draw(drawing) } finally { drawing.restoreToCount(saved) }
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        if (clip != null) {
            drawTexture(requireNotNull(clipProgram), GL_TEXTURE_EXTERNAL_OES, clip.texture, coverCoordinates(clip), clip.transform)
        }
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, overlayTexture)
        GLUtils.texSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, bitmap)
        drawTexture(requireNotNull(overlayProgram), GLES20.GL_TEXTURE_2D, overlayTexture, CanvasUv, identity)
        GLES20.glDisable(GLES20.GL_BLEND)
        checkGl()
        check(EGLExt.eglPresentationTimeANDROID(display, eglSurface, timeUs * 1_000) &&
            EGL14.eglSwapBuffers(display, eglSurface)) { "영상 프레임을 저장할 수 없어요." }
    }

    private fun coverCoordinates(clip: ClipSurface): FloatArray {
        val aspect = width.toFloat() / height
        val insetX = (1f - minOf(1f, aspect / clip.aspect)) / 2f
        val insetY = (1f - minOf(1f, clip.aspect / aspect)) / 2f
        val uv = clip.uv
        // The insets are in displayed space before rotating the source texture.
        for (corner in 0..3) {
            val x = if (corner % 2 == 0) insetX else 1f - insetX
            val y = if (corner < 2) insetY else 1f - insetY
            for (axis in 0..1) {
                val start = uv[axis]
                clipCoordinates[corner * 2 + axis] = start + (uv[2 + axis] - start) * x + (uv[4 + axis] - start) * y
            }
        }
        return clipCoordinates
    }

    private fun drawTexture(program: VideoProgram, target: Int, texture: Int, uv: FloatArray, matrix: FloatArray) {
        positions.clear()
        positions.put(-1f).put(-1f).put(1f).put(-1f).put(-1f).put(1f).put(1f).put(1f).position(0)
        coordinates.clear()
        coordinates.put(uv).position(0)
        GLES20.glUseProgram(program.id)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(target, texture)
        GLES20.glUniform1i(program.sampler, 0)
        GLES20.glUniformMatrix4fv(program.transform, 1, false, matrix, 0)
        GLES20.glEnableVertexAttribArray(program.position)
        GLES20.glEnableVertexAttribArray(program.uv)
        GLES20.glVertexAttribPointer(program.position, 2, GLES20.GL_FLOAT, false, 0, positions)
        GLES20.glVertexAttribPointer(program.uv, 2, GLES20.GL_FLOAT, false, 0, coordinates)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(program.position)
        GLES20.glDisableVertexAttribArray(program.uv)
    }

    override fun close() {
        if (display != EGL14.EGL_NO_DISPLAY) {
            if (overlayTexture != 0) deleteTexture(overlayTexture)
            overlayProgram?.let { GLES20.glDeleteProgram(it.id) }
            clipProgram?.let { GLES20.glDeleteProgram(it.id) }
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            if (eglSurface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, eglSurface)
            if (eglContext != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, eglContext)
            EGL14.eglReleaseThread()
            EGL14.eglTerminate(display)
        }
        overlay?.recycle()
    }

    private companion object {
        val CanvasUv = floatArrayOf(0f, 1f, 1f, 1f, 0f, 0f, 1f, 0f)
    }
}

internal class ClipSurface(val texture: Int, private val rotation: Int) : Closeable {
    val uv = when (rotation) {
        90 -> floatArrayOf(1f, 0f, 1f, 1f, 0f, 0f, 0f, 1f)
        180 -> floatArrayOf(1f, 1f, 0f, 1f, 1f, 0f, 0f, 0f)
        270 -> floatArrayOf(0f, 1f, 0f, 0f, 1f, 1f, 1f, 0f)
        else -> floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f)
    }
    val transform = FloatArray(16)
    private val ready = ConditionVariable(false)
    private val surfaceTexture = SurfaceTexture(texture)
    val surface = Surface(surfaceTexture)
    private val callbackThread = HandlerThread("runmoni-video-frame").apply { start() }
    private var sampleAspect = 1.0
    var aspect = 1f
        private set

    init {
        try { surfaceTexture.setOnFrameAvailableListener({ ready.open() }, Handler(callbackThread.looper)) }
        catch (failure: Throwable) { close(); throw failure }
    }

    fun configure(format: MediaFormat) {
        sampleAspect = videoSampleAspect(format) ?: sampleAspect
        aspect = videoDisplayAspect(format, rotation, sampleAspect)
    }

    fun acquire(checkActive: () -> Unit) {
        val started = SystemClock.elapsedRealtime()
        while (!ready.block(25)) {
            checkActive()
            check(SystemClock.elapsedRealtime() - started < 5_000) { "선택한 영상의 화면을 불러오지 못했어요." }
        }
        checkActive()
        ready.close()
        surfaceTexture.updateTexImage()
        surfaceTexture.getTransformMatrix(transform)
    }

    override fun close() {
        surfaceTexture.setOnFrameAvailableListener(null)
        surface.release()
        surfaceTexture.release()
        callbackThread.quitSafely()
        deleteTexture(texture)
    }
}

internal fun videoDisplayAspect(format: MediaFormat, rotation: Int, sampleAspect: Double = videoSampleAspect(format) ?: 1.0): Float {
    val width = croppedLength(format, MediaFormat.KEY_WIDTH, "crop-left", "crop-right")
    val height = croppedLength(format, MediaFormat.KEY_HEIGHT, "crop-top", "crop-bottom")
    val aspect = width.toDouble() / height * sampleAspect
    return (if (rotation == 90 || rotation == 270) 1.0 / aspect else aspect).toFloat()
}

private fun videoSampleAspect(format: MediaFormat): Double? {
    val width = format.getInteger("sar-width", 0)
    val height = format.getInteger("sar-height", 0)
    return if (width > 0 && height > 0) width.toDouble() / height else null
}

private fun croppedLength(format: MediaFormat, key: String, firstKey: String, lastKey: String): Int {
    val length = format.getInteger(key, 0)
    require(length > 0) { "영상 크기를 확인할 수 없어요." }
    val first = format.getInteger(firstKey, 0)
    val last = format.getInteger(lastKey, length - 1)
    return if (first in 0 until length && last in first until length) last - first + 1 else length
}

private class VideoProgram(external: Boolean) {
    val id: Int
    val position: Int
    val uv: Int
    val transform: Int
    val sampler: Int

    init {
        val vertex = shader(GLES20.GL_VERTEX_SHADER, """
            attribute vec2 aPosition;
            attribute vec2 aUv;
            uniform mat4 uTransform;
            varying vec2 vUv;
            void main() {
                gl_Position = vec4(aPosition, 0.0, 1.0);
                vUv = (uTransform * vec4(aUv, 0.0, 1.0)).xy;
            }
        """.trimIndent())
        val type = if (external) "samplerExternalOES" else "sampler2D"
        val extension = if (external) "#extension GL_OES_EGL_image_external : require\n" else ""
        val fragment = try { shader(GLES20.GL_FRAGMENT_SHADER, extension + """
            precision mediump float;
            varying vec2 vUv;
            uniform $type uTexture;
            void main() { gl_FragColor = texture2D(uTexture, vUv); }
        """.trimIndent()) } catch (failure: Throwable) { GLES20.glDeleteShader(vertex); throw failure }
        id = GLES20.glCreateProgram()
        GLES20.glAttachShader(id, vertex)
        GLES20.glAttachShader(id, fragment)
        GLES20.glLinkProgram(id)
        GLES20.glDeleteShader(vertex)
        GLES20.glDeleteShader(fragment)
        val result = IntArray(1)
        GLES20.glGetProgramiv(id, GLES20.GL_LINK_STATUS, result, 0)
        if (result[0] == 0) {
            GLES20.glDeleteProgram(id)
            error("영상 합성을 준비하지 못했어요.")
        }
        position = GLES20.glGetAttribLocation(id, "aPosition")
        uv = GLES20.glGetAttribLocation(id, "aUv")
        transform = GLES20.glGetUniformLocation(id, "uTransform")
        sampler = GLES20.glGetUniformLocation(id, "uTexture")
    }

    private fun shader(type: Int, code: String): Int {
        val id = GLES20.glCreateShader(type)
        GLES20.glShaderSource(id, code)
        GLES20.glCompileShader(id)
        val result = IntArray(1)
        GLES20.glGetShaderiv(id, GLES20.GL_COMPILE_STATUS, result, 0)
        if (result[0] == 0) {
            GLES20.glDeleteShader(id)
            error("영상에 그림을 합칠 수 없어요.")
        }
        return id
    }
}

private fun floats(count: Int): FloatBuffer = ByteBuffer.allocateDirect(count * Float.SIZE_BYTES)
    .order(ByteOrder.nativeOrder()).asFloatBuffer()

private fun newVideoTexture(target: Int): Int {
    val textures = IntArray(1)
    GLES20.glGenTextures(1, textures, 0)
    GLES20.glBindTexture(target, textures[0])
    GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
    GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
    GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
    GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
    checkGl()
    return textures[0]
}

private fun deleteTexture(texture: Int) = GLES20.glDeleteTextures(1, intArrayOf(texture), 0)

private fun checkGl() = check(GLES20.glGetError() == GLES20.GL_NO_ERROR) { "영상에 화면을 합치지 못했어요." }
