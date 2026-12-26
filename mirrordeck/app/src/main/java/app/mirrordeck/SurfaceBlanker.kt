package app.mirrordeck

import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.GLES20
import android.util.Log
import android.view.Surface

/**
 * Paints a surface black. Uses EGL rather than lockCanvas(): a canvas stays connected to the
 * surface for good, and the next mirror could then no longer draw to it.
 */
object SurfaceBlanker {
    fun blank(surface: Surface) {
        if (!surface.isValid) return
        val dpy = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        var ctx = EGL14.EGL_NO_CONTEXT
        var win = EGL14.EGL_NO_SURFACE
        try {
            val v = IntArray(2)
            check(EGL14.eglInitialize(dpy, v, 0, v, 1))
            val configs = arrayOfNulls<EGLConfig>(1)
            val n = IntArray(1)
            val want = intArrayOf(EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGL14.EGL_NONE)
            check(EGL14.eglChooseConfig(dpy, want, 0, configs, 0, 1, n, 0) && n[0] > 0)
            ctx = EGL14.eglCreateContext(dpy, configs[0], EGL14.EGL_NO_CONTEXT,
                intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
            win = EGL14.eglCreateWindowSurface(dpy, configs[0], surface, intArrayOf(EGL14.EGL_NONE), 0)
            check(EGL14.eglMakeCurrent(dpy, win, win, ctx))
            GLES20.glClearColor(0f, 0f, 0f, 1f)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
            EGL14.eglSwapBuffers(dpy, win)
        } catch (e: RuntimeException) {
            Log.w("MirrorDeck", "Could not blank the car screen", e)
        } finally {
            EGL14.eglMakeCurrent(dpy, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            if (win != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(dpy, win)
            if (ctx != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(dpy, ctx)
        }
    }
}
