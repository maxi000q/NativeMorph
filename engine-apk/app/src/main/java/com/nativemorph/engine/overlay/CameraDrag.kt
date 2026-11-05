package com.nativemorph.engine.overlay

import android.content.Context
import android.os.SystemClock
import com.nativemorph.engine.core.Prefs

class CameraDrag(
    private val injector: GameInputInjector,
    context: Context,
) {
    private var down = false
    private var x = 0f
    private var y = 0f
    private var w = 1f
    private var h = 1f
    private var userSens = 1f
    private var lastMove = 0L

    init {
        userSens = Prefs.cameraSensitivity(context).coerceIn(0.15f, 3f)
    }

    private fun pxPerSec(): Float = w * 0.14f * userSens

    private fun curve(v: Float): Float =
        Math.signum(v) * Math.pow(Math.abs(v).toDouble(), 2.1).toFloat()

    fun bind(width: Float, height: Float) {
        w = width.coerceAtLeast(1f)
        h = height.coerceAtLeast(1f)
        if (!down) {
            x = w * 0.72f
            y = h * 0.5f
        }
    }

    fun vector(dx: Float, dy: Float) {
        if (!down) {
            down = true
            x = w * 0.72f
            y = h * 0.5f
            lastMove = SystemClock.elapsedRealtime()
            injector.touchDown(POINTER_ID, x, y)
        }
        val now = SystemClock.elapsedRealtime()
        var dt = if (lastMove == 0L) 16f else (now - lastMove) / 1000f
        lastMove = now
        if (dt <= 0f) dt = 0.016f
        if (dt > 0.06f) dt = 0.06f

        val speed = pxPerSec()
        x = (x + curve(dx) * speed * dt).coerceIn(8f, w - 8f)
        y = (y + curve(dy) * speed * dt).coerceIn(8f, h - 8f)
        injector.touchMove(POINTER_ID, x, y)
    }

    fun release() {
        if (down) {
            injector.touchUp(POINTER_ID, x, y)
            down = false
        }
        lastMove = 0L
    }

    companion object {
        const val POINTER_ID = 1
    }
}
