package app.mirrordeck

import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.Surface
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit

/**
 * Draws the captured phone picture onto the car's surface with OpenGL, which is what allows
 * cropping, placing and dimming it. Everything GL happens on its own thread.
 */
class Renderer {
    data class Layout(val dest: Area, val crop: Crop, val brightness: Float)

    private val handler = Handler(HandlerThread("mirror-gl").apply { start() }.looper)
    private val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
    private var config: EGLConfig? = null
    private var context = EGL14.EGL_NO_CONTEXT
    private var idle: EGLSurface = EGL14.EGL_NO_SURFACE   // keeps the context usable with no car attached
    private var window: EGLSurface = EGL14.EGL_NO_SURFACE
    private var windowH = 0
    private var program = 0
    private var texture = 0
    private var input: SurfaceTexture? = null
    private var inputSurface: Surface? = null
    private var hasFrame = false
    private var layout: Layout? = null
    private val matrix = FloatArray(16)

    /** Starts a picture source of the given size and returns the surface to capture into. */
    fun openInput(w: Int, h: Int): Surface = sync {
        setup()
        closeInputNow()
        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        texture = ids[0]
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texture)
        for (p in intArrayOf(GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_TEXTURE_MAG_FILTER))
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, p, GLES20.GL_LINEAR)
        for (p in intArrayOf(GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_TEXTURE_WRAP_T))
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, p, GLES20.GL_CLAMP_TO_EDGE)
        val t = SurfaceTexture(texture)
        t.setDefaultBufferSize(w, h)
        t.setOnFrameAvailableListener({ onFrame(it) }, handler)
        input = t
        Surface(t).also { inputSurface = it }
    }

    fun resizeInput(w: Int, h: Int) { handler.post { input?.setDefaultBufferSize(w, h) } }

    /** Drops the picture and paints the car screen black. */
    fun closeInput() = sync { if (context != EGL14.EGL_NO_CONTEXT) { closeInputNow(); draw() } }

    fun setOutput(surface: Surface, h: Int) = sync {
        setup()
        dropWindow()
        if (surface.isValid) {
            window = EGL14.eglCreateWindowSurface(display, config, surface, intArrayOf(EGL14.EGL_NONE), 0)
            check(window != EGL14.EGL_NO_SURFACE) { "no EGL window: ${EGL14.eglGetError()}" }
            windowH = h
            draw()
        }
    }

    /** Returns once nothing can draw to the car surface any more, so its owner may destroy it. */
    fun clearOutput() = sync { if (context != EGL14.EGL_NO_CONTEXT) dropWindow() }

    fun setLayout(l: Layout) { handler.post { layout = l; if (context != EGL14.EGL_NO_CONTEXT) draw() } }

    private fun onFrame(t: SurfaceTexture) {
        if (t !== input) return
        current(if (window != EGL14.EGL_NO_SURFACE) window else idle)
        t.updateTexImage()
        t.getTransformMatrix(matrix)
        hasFrame = true
        draw()
    }

    private fun draw() {
        if (window == EGL14.EGL_NO_SURFACE) return
        current(window)
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        val l = layout
        if (hasFrame && l != null) {
            val d = l.dest
            GLES20.glViewport(d.left.toInt(), (windowH - d.top - d.height).toInt(), d.width.toInt(), d.height.toInt())
            GLES20.glUseProgram(program)
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texture)
            GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(program, "m"), 1, false, matrix, 0)
            val c = l.crop  // texture space has its origin at the bottom
            GLES20.glUniform4f(GLES20.glGetUniformLocation(program, "cut"),
                c.left, c.bottom, 1 - c.left - c.right, 1 - c.top - c.bottom)
            GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "light"), l.brightness)
            val at = GLES20.glGetAttribLocation(program, "p")
            GLES20.glEnableVertexAttribArray(at)
            GLES20.glVertexAttribPointer(at, 2, GLES20.GL_FLOAT, false, 0, QUAD)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        }
        if (!EGL14.eglSwapBuffers(display, window)) {
            Log.w("MirrorDeck", "Car surface went away: ${EGL14.eglGetError()}")
            dropWindow()
        }
    }

    private fun closeInputNow() {
        hasFrame = false
        inputSurface?.release()
        input?.release()
        input = null
        inputSurface = null
        if (texture != 0) GLES20.glDeleteTextures(1, intArrayOf(texture), 0)
        texture = 0
    }

    private fun dropWindow() {
        if (window == EGL14.EGL_NO_SURFACE) return
        current(idle)
        EGL14.eglDestroySurface(display, window)
        window = EGL14.EGL_NO_SURFACE
    }

    private fun current(s: EGLSurface) {
        check(EGL14.eglMakeCurrent(display, s, s, context)) { "eglMakeCurrent: ${EGL14.eglGetError()}" }
        EGL14.eglSwapInterval(display, 0)
    }

    private fun setup() {
        if (context != EGL14.EGL_NO_CONTEXT) return
        val v = IntArray(2)
        check(EGL14.eglInitialize(display, v, 0, v, 1)) { "eglInitialize" }
        val found = arrayOfNulls<EGLConfig>(1)
        val want = intArrayOf(
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT or EGL14.EGL_PBUFFER_BIT,
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_NONE)
        check(EGL14.eglChooseConfig(display, want, 0, found, 0, 1, v, 0) && v[0] > 0) { "no EGL config" }
        config = found[0]
        val made = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT,
            intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
        check(made != EGL14.EGL_NO_CONTEXT) { "no EGL context" }
        context = made
        idle = EGL14.eglCreatePbufferSurface(display, config,
            intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
        current(idle)
        program = GLES20.glCreateProgram()
        for ((type, src) in listOf(GLES20.GL_VERTEX_SHADER to VERTEX, GLES20.GL_FRAGMENT_SHADER to FRAGMENT)) {
            val s = GLES20.glCreateShader(type)
            GLES20.glShaderSource(s, src)
            GLES20.glCompileShader(s)
            GLES20.glAttachShader(program, s)
        }
        GLES20.glLinkProgram(program)
        GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, v, 0)
        check(v[0] != 0) { "shader: " + GLES20.glGetProgramInfoLog(program) }
    }

    private fun <T> sync(block: () -> T): T {
        val task = FutureTask(block)
        handler.post(task)
        return task.get(3, TimeUnit.SECONDS)
    }

    private companion object {
        val QUAD = ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
            put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f))
            position(0)
        }!!
        const val VERTEX = """
            attribute vec2 p; uniform mat4 m; uniform vec4 cut; varying vec2 uv;
            void main() {
                gl_Position = vec4(p, 0.0, 1.0);
                uv = (m * vec4(cut.xy + (p * 0.5 + 0.5) * cut.zw, 0.0, 1.0)).xy;
            }"""
        const val FRAGMENT = """#extension GL_OES_EGL_image_external : require
            precision mediump float;
            varying vec2 uv; uniform samplerExternalOES t; uniform float light;
            void main() { gl_FragColor = vec4(texture2D(t, uv).rgb * light, 1.0); }"""
    }
}
