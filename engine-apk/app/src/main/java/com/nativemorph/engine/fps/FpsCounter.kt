package com.nativemorph.engine.fps

import android.os.SystemClock
import java.util.concurrent.atomic.AtomicLong
import org.nativemorph.god3x.plugin.GodotPlugin as G3Plugin
import org.godotengine.godot.plugin.GodotPlugin as G4Plugin
import javax.microedition.khronos.opengles.GL10

object GameFrameTicker {
    private val counter = AtomicLong(0)

    @Volatile
    private var windowStart = 0L

    @Volatile
    private var lastFps = -1

    fun tick() {
        counter.incrementAndGet()
    }

    fun reset() {
        counter.set(0)
        windowStart = 0L
        lastFps = -1
    }

    fun sampleFps(): Int {
        val now = SystemClock.elapsedRealtime()
        val ws = windowStart
        if (ws == 0L) {
            windowStart = now
            counter.set(0)
            return -1
        }
        val span = now - ws
        if (span < 200L) return lastFps
        val frames = counter.getAndSet(0)
        windowStart = now
        lastFps = (frames * 1000L / span).toInt()
        return lastFps
    }
}

class FpsPluginG3(godot: org.nativemorph.god3x.Godot) : G3Plugin(godot) {
    override fun getPluginName(): String = "NativeMorphFps"

    override fun onGLDrawFrame(gl: GL10?) {
        GameFrameTicker.tick()
    }
}

class FpsPluginG4(godot: org.godotengine.godot.Godot) : G4Plugin(godot) {
    override fun getPluginName(): String = "NativeMorphFps"

    override fun onVkDrawFrame() {
        GameFrameTicker.tick()
    }

    override fun onGLDrawFrame(gl: GL10?) {
        GameFrameTicker.tick()
    }
}
