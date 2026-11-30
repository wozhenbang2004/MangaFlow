package dev.mangaflow.galgame

import android.content.Context
import android.content.pm.PackageManager
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.GLES20
import android.os.Build

internal data class GalHostGraphics(val renderer: String?, val gl: String?, val vulkan: String?)

private fun probeGalGles(): Pair<String?, String?> {
    val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
    if (display == EGL14.EGL_NO_DISPLAY) return null to null
    val major = IntArray(1)
    val minor = IntArray(1)
    if (!EGL14.eglInitialize(display, major, 0, minor, 0)) return null to null
    val previous = EGL14.eglGetCurrentDisplay()
    val oldContext = EGL14.eglGetCurrentContext()
    val oldDraw = EGL14.eglGetCurrentSurface(EGL14.EGL_DRAW)
    val oldRead = EGL14.eglGetCurrentSurface(EGL14.EGL_READ)
    var context = EGL14.EGL_NO_CONTEXT
    var surface = EGL14.EGL_NO_SURFACE
    try {
        val configs = arrayOfNulls<EGLConfig>(1)
        val count = IntArray(1)
        val attrs = intArrayOf(EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGL14.EGL_SURFACE_TYPE,
            EGL14.EGL_PBUFFER_BIT, EGL14.EGL_NONE)
        if (!EGL14.eglChooseConfig(display, attrs, 0, configs, 0, 1, count, 0) || count[0] == 0) return null to null
        val config = configs[0] ?: return null to null
        context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT,
            intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
        if (context == EGL14.EGL_NO_CONTEXT) return null to null
        surface = EGL14.eglCreatePbufferSurface(display, config,
            intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
        if (surface == EGL14.EGL_NO_SURFACE || !EGL14.eglMakeCurrent(display, surface, surface, context)) return null to null
        return GLES20.glGetString(GLES20.GL_RENDERER) to GLES20.glGetString(GLES20.GL_VERSION)
    } finally {
        if (previous != EGL14.EGL_NO_DISPLAY && oldContext != EGL14.EGL_NO_CONTEXT)
            EGL14.eglMakeCurrent(previous, oldDraw, oldRead, oldContext)
        else EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        if (surface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, surface)
        if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context)
        EGL14.eglTerminate(display)
    }
}

private val galGles by lazy { runCatching(::probeGalGles).getOrDefault(null to null) }

@Suppress("DEPRECATION")
internal fun galHostGraphics(context: Context): GalHostGraphics {
    val (renderer, version) = galGles
    val api = context.packageManager.systemAvailableFeatures
        .firstOrNull { it.name == PackageManager.FEATURE_VULKAN_HARDWARE_VERSION }?.version?.takeIf { it > 0 }
    val vulkan = api?.let { "${(it ushr 22) and 127}.${(it ushr 12) and 1023}.${it and 4095}" }
    return GalHostGraphics(renderer, version, vulkan)
}
