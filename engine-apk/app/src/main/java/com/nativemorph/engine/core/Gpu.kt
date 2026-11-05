package com.nativemorph.engine.core

import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES20
import android.os.Build

object Gpu {
    data class Info(
        val renderer: String,
        val family: String,
        val model: String,
        val tier: Int,
        val astc: Boolean,
        val vulkan: Boolean,
        val soc: String,
    )

    val info: Info by lazy { detect() }

    private fun queryGl(): String {
        var dpy: EGLDisplay = EGL14.EGL_NO_DISPLAY
        var ctx: EGLContext = EGL14.EGL_NO_CONTEXT
        var srf: EGLSurface = EGL14.EGL_NO_SURFACE
        try {
            dpy = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            if (dpy == null || dpy == EGL14.EGL_NO_DISPLAY) return ""
            if (!EGL14.eglInitialize(dpy, IntArray(2), 0, IntArray(2), 0)) return ""
            val cfgAttr = intArrayOf(
                EGL14.EGL_RENDERABLE_TYPE, 4,
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
                EGL14.EGL_NONE
            )
            val cfgs = arrayOfNulls<EGLConfig>(1)
            if (!EGL14.eglChooseConfig(dpy, cfgAttr, 0, cfgs, 0, 1, IntArray(1), 0)) return ""
            val pbufAttr = intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE)
            srf = EGL14.eglCreatePbufferSurface(dpy, cfgs[0], pbufAttr, 0)
            val ctxAttr = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE)
            ctx = EGL14.eglCreateContext(dpy, cfgs[0], EGL14.EGL_NO_CONTEXT, ctxAttr, 0)
            if (srf == null || srf == EGL14.EGL_NO_SURFACE) return ""
            if (ctx == null || ctx == EGL14.EGL_NO_CONTEXT) return ""
            if (!EGL14.eglMakeCurrent(dpy, srf, srf, ctx)) return ""
            return GLES20.glGetString(GLES20.GL_RENDERER) ?: ""
        } catch (e: Exception) {
            return ""
        } finally {
            try {
                EGL14.eglMakeCurrent(
                    dpy, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT
                )
                if (srf != null && srf != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(dpy, srf)
                if (ctx != null && ctx != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(dpy, ctx)
            } catch (e: Exception) {
            }
        }
    }

    private fun socName(): String {
        if (Build.VERSION.SDK_INT >= 31) {
            val mfr = Build.SOC_MANUFACTURER.trim()
            val model = Build.SOC_MODEL.trim()
            if (mfr.isNotEmpty() || model.isNotEmpty()) {
                return listOf(mfr, model).filter { it.isNotEmpty() }.joinToString(" ")
            }
        }
        val hw = Build.HARDWARE.trim()
        if (hw.isNotEmpty() && !hw.equals("unknown", true)) return hw
        val board = Build.BOARD.trim()
        return if (board.isNotEmpty()) board else "unknown"
    }

    private fun adrenoOf(r: String): Info? {
        val m = Regex("adreno[^0-9]*([0-9]{3,4})", RegexOption.IGNORE_CASE).find(r) ?: return null
        val n = m.groupValues[1].toInt()
        val tier = when {
            n >= 700 -> 3
            n >= 600 -> 2
            n >= 500 -> 2
            n >= 400 -> 1
            n >= 300 -> 1
            else -> 0
        }
        val astc = n >= 400
        val vulkan = n >= 500
        return Info(r, "Adreno", m.groupValues[1], tier, astc, vulkan, socName())
    }

    private fun maliOf(r: String): Info? {
        val low = r.lowercase()
        if ("immortalis" in low) {
            val mm = Regex("immortalis[^0-9a-z]*([a-z0-9-]+)", RegexOption.IGNORE_CASE).find(r)
            return Info(
                r, "Mali", mm?.groupValues?.get(1)?.uppercase() ?: "Immortalis",
                3, true, true, socName()
            )
        }
        val m = Regex("mali[^a-z0-9]*-?([tg]?)[ -]?([a-z0-9]+)", RegexOption.IGNORE_CASE).find(r)
            ?: return null
        val kind = m.groupValues[1].lowercase()
        val model = m.groupValues[2].uppercase()
        val num = model.filter { it.isDigit() }.take(3).toIntOrNull() ?: 0
        return when (kind) {
            "t" -> {
                val tier = if (num >= 860) 2 else 1
                Info(r, "Mali", "T$model", tier, num >= 800, false, socName())
            }
            "g" -> {
                val tier = when {
                    num >= 700 -> 3
                    num >= 600 -> 2
                    num >= 60 -> 2
                    num >= 50 -> 1
                    else -> 1
                }
                Info(r, "Mali", "G$model", tier, true, true, socName())
            }
            else -> Info(r, "Mali", model, 0, false, false, socName())
        }
    }

    private fun powerVrOf(r: String): Info? {
        val m = Regex("powervr[^a-z0-9]*([a-z0-9-]+[a-z0-9]*)", RegexOption.IGNORE_CASE).find(r)
            ?: return null
        val model = m.groupValues[1].uppercase()
        val low = model.lowercase()
        val tier = when {
            low.startsWith("b") -> 2
            low.startsWith("gm") -> 2
            low.startsWith("ge") -> 1
            low.startsWith("gt") -> 2
            low.startsWith("gx") -> 2
            low.startsWith("sgx") -> 0
            else -> 1
        }
        return Info(r, "PowerVR", model, tier, tier >= 2, tier >= 2, socName())
    }

    private fun detect(): Info {
        val r = queryGl().trim()
        if (r.isNotEmpty()) {
            adrenoOf(r)?.let { return it }
            maliOf(r)?.let { return it }
            powerVrOf(r)?.let { return it }
            val low = r.lowercase()
            if ("xclipse" in low)
                return Info(r, "Xclipse", "940", 3, true, true, socName())
            if ("videocore" in low)
                return Info(r, "VideoCore", r.substringAfterLast(' ').trim(), 1, false, false, socName())
            if ("vivante" in low)
                return Info(r, "Vivante", r.substringAfterLast(' ').trim(), 1, false, false, socName())
            if ("swiftshader" in low || "emulator" in low || "vmware" in low)
                return Info(r, "Emulator", r, 1, true, false, socName())
            if (r.isNotEmpty())
                return Info(r, "Unknown", r, 2, true, true, socName())
        }
        return Info("unknown", "Unknown", "", 2, true, true, socName())
    }

    fun tierName(tier: Int): String = when (tier) {
        3 -> "High-end"
        2 -> "Mid-range"
        1 -> "Entry-level"
        else -> "Legacy"
    }

    fun summary(): String {
        val i = info
        val name = if (i.model.isNotEmpty()) "${i.family} ${i.model}" else i.family
        return "$name (${tierName(i.tier)}${if (i.soc != "unknown") ", ${i.soc}" else ""})"
    }

    fun recommendedProfile(): String =
        if (info.tier >= 2) Profiles.FIDELITY else Profiles.COMPAT

    fun launchRenderer(profile: String): String? = when (profile) {
        Profiles.COMPAT -> "gl_compatibility"
        Profiles.BATTERY -> if (info.vulkan) "mobile" else "gl_compatibility"
        else -> if (info.tier >= 2) null else "gl_compatibility"
    }
}
