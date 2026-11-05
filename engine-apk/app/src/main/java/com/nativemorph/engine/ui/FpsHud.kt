package com.nativemorph.engine.ui

import android.app.ActivityManager
import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import java.io.File

object SysStats {
    private var lastCpuTotal = 0L
    private var lastCpuBusy = 0L

    private var kgslBusy = -1L
    private var kgslTotal = -1L

    fun cpuPercent(): Int {
        return try {
            val line = File("/proc/stat").readLines().firstOrNull()
                ?: return cpuFromCache()
            val parts = line.trim().split(Regex("\\s+"))
            if (parts.size < 5) return cpuFromCache()
            val vals = parts.subList(1, parts.size).map { it.toLong() }
            val idle = vals.getOrElse(3) { 0L } + vals.getOrElse(4) { 0L }
            val total = vals.sum()
            val busy = total - idle
            val prevTotal = lastCpuTotal
            val prevBusy = lastCpuBusy
            lastCpuTotal = total
            lastCpuBusy = busy
            if (prevTotal <= 0L || total <= prevTotal) return cpuFromCache()
            val pct = ((busy - prevBusy) * 100L / (total - prevTotal)).toInt()
            pct.coerceIn(0, 100)
        } catch (e: Exception) {
            cpuFromCache()
        }
    }

    private fun cpuFromCache(): Int {
        val t = lastCpuTotal
        val b = lastCpuBusy
        return if (t <= 0L) 0 else ((b * 100L / t).toInt()).coerceIn(0, 100)
    }

    fun ram(ctx: Context): String {
        return try {
            val am = ctx.getSystemService(Context.ACTIVITY_SERVICE)
                as? ActivityManager ?: return "?"
            val mi = ActivityManager.MemoryInfo()
            am.getMemoryInfo(mi)
            val used = (mi.totalMem - mi.availMem) / (1024f * 1024f * 1024f)
            val total = mi.totalMem / (1024f * 1024f * 1024f)
            String.format(java.util.Locale.US, "%.1f/%.1fG", used, total)
        } catch (e: Exception) {
            "?"
        }
    }

    fun gpuPercent(): Int? {
        readKgsl()?.let { (busy, total) ->
            val pb = kgslBusy
            val pt = kgslTotal
            kgslBusy = busy
            kgslTotal = total
            if (pb < 0L || pt < 0L || total <= pt) return null
            val dBusy = (busy - pb).coerceAtLeast(0L)
            val dTotal = total - pt
            if (dTotal <= 0L) return null
            return ((dBusy * 100L) / dTotal).toInt().coerceIn(0, 100)
        }
        for (path in listOf(
            "/sys/class/misc/mali0/device/utilisation",
            "/sys/kernel/gpu/gpu_busy",
            "/sys/class/kgsl/kgsl-3d0/gpu_load",
            "/sys/class/kgsl/kgsl-3d0/load",
            "/sys/devices/platform/gpu/gpu_utilisation",
        )) {
            val raw = readInt(path) ?: continue
            val pct = when {
                raw <= 100 -> raw
                raw <= 1000 -> raw / 10
                raw <= 10000 -> raw / 100
                else -> 100
            }
            return pct.coerceIn(0, 100)
        }
        return null
    }

    fun gpuName(): String = try {
        val i = com.nativemorph.engine.core.Gpu.info
        if (i.model.isNotEmpty()) "${i.family} ${i.model}" else i.family
    } catch (e: Exception) {
        ""
    }

    private fun readKgsl(): Pair<Long, Long>? {
        val txt = readSysfs("/sys/class/kgsl/kgsl-3d0/gpubusy") ?: return null
        val parts = txt.trim().split(Regex("\\s+"))
        if (parts.size < 2) return null
        val a = parts[0].toLongOrNull() ?: return null
        val b = parts[1].toLongOrNull() ?: return null
        if (b <= 0L || a < 0L || a > b) return null
        return a to b
    }

    private fun readInt(path: String): Int? =
        readSysfs(path)?.trim()?.toIntOrNull()

    private fun readSysfs(path: String): String? = try {
        val f = File(path)
        if (f.isFile) f.readText() else null
    } catch (e: Exception) {
        null
    }
}

class FpsHud(context: Context) : LinearLayout(context) {
    private val line1: TextView
    private val line2: TextView

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(Ui.dp(12f), Ui.dp(6f), Ui.dp(12f), Ui.dp(6f))
        background = GradientDrawable().apply {
            setColor(0x66050812.toInt())
            cornerRadius = Ui.dp(12f).toFloat()
            setStroke(1, 0x336C4DFF.toInt())
        }
        line1 = TextView(context).apply {
            setTextColor(0xFF9C86FF.toInt())
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER_HORIZONTAL
        }
        line2 = TextView(context).apply {
            setTextColor(0x99EDF0F7.toInt())
            textSize = 9.5f
            gravity = Gravity.CENTER_HORIZONTAL
        }
        addView(line1)
        addView(line2)
    }

    fun setMode(mode: String) {
        line2.visibility = if (mode == "full") VISIBLE else GONE
    }

    fun update(mode: String, fps: Int, ctx: Context) {
        line1.text = if (fps > 0) "$fps FPS" else "-- FPS"
        if (mode == "full") {
            val gpu = SysStats.gpuPercent()
            val gpuTxt = if (gpu != null) "$gpu%" else "n/a"
            line2.text = "CPU ${SysStats.cpuPercent()}%  RAM ${SysStats.ram(ctx)}  GPU $gpuTxt"
        }
    }
}
