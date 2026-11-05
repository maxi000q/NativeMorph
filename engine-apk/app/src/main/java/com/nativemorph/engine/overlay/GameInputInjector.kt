package com.nativemorph.engine.overlay

import android.app.Activity
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup

open class GameInputInjector(private val activity: Activity) {
    protected var target: View? = null
    private val downTimes = HashMap<Int, Long>()
    private val targetLoc = IntArray(2)

    fun attach(): Boolean {
        val found = findGodotView(activity.window.decorView)
        if (found != null) {
            target = found
        }
        return found != null
    }

    fun attachExplicit(view: View) {
        target = view
    }

    val ready: Boolean get() = target != null

    private fun findGodotView(v: View): View? {
        val n = v.javaClass.name
        if (v is SurfaceView && !n.contains("EditText") &&
            (n.contains("godotengine") || n.contains("nativemorph.god3x"))
        ) return v
        if (v is ViewGroup) {
            for (i in 0 until v.childCount) {
                findGodotView(v.getChildAt(i))?.let { return it }
            }
        }
        return null
    }

    open fun key(code: Int, down: Boolean): Boolean {
        val now = SystemClock.uptimeMillis()
        val downTime = if (down) now else (downTimes.remove(code) ?: now)
        val ev = KeyEvent(
            downTime, now,
            if (down) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP,
            code, 0, 0, 0, 0,
            InputDevice.SOURCE_KEYBOARD,
        )
        val t = target
        if (t != null && t.dispatchKeyEvent(ev)) return true
        return activity.dispatchKeyEvent(ev)
    }

    fun forwardToGame(ev: MotionEvent): Boolean {
        val t = target
        return if (t != null) t.dispatchTouchEvent(ev) else false
    }

    private fun touchEvent(
        pointerId: Int,
        action: Int,
        x: Float,
        y: Float,
        downTime: Long,
    ): MotionEvent {
        target?.getLocationInWindow(targetLoc)
        val props = MotionEvent.PointerProperties().apply {
            id = pointerId
            toolType = MotionEvent.TOOL_TYPE_FINGER
        }
        val coords = MotionEvent.PointerCoords().apply {
            this.x = x - targetLoc[0]
            this.y = y - targetLoc[1]
            pressure = 1f
            size = 1f
        }
        return MotionEvent.obtain(
            downTime, SystemClock.uptimeMillis(), action, 1,
            arrayOf(props), arrayOf(coords),
            0, 0, 1f, 1f, 0, 0,
            InputDevice.SOURCE_TOUCHSCREEN, 0,
        )
    }

    private fun dispatchTouch(ev: MotionEvent): Boolean {
        val t = target ?: run {
            ev.recycle()
            return false
        }
        val r = t.dispatchTouchEvent(ev)
        ev.recycle()
        return r
    }

    fun touchDown(pointerId: Int, x: Float, y: Float): Boolean {
        downTimes[pointerId] = SystemClock.uptimeMillis()
        return dispatchTouch(
            touchEvent(pointerId, MotionEvent.ACTION_DOWN, x, y, downTimes[pointerId]!!)
        )
    }

    fun touchMove(pointerId: Int, x: Float, y: Float): Boolean =
        dispatchTouch(
            touchEvent(
                pointerId, MotionEvent.ACTION_MOVE, x, y,
                downTimes[pointerId] ?: SystemClock.uptimeMillis(),
            )
        )

    fun touchUp(pointerId: Int, x: Float, y: Float): Boolean {
        val t = downTimes.remove(pointerId) ?: SystemClock.uptimeMillis()
        return dispatchTouch(touchEvent(pointerId, MotionEvent.ACTION_UP, x, y, t))
    }

    private fun mouseEvent(
        downTime: Long,
        action: Int,
        x: Float,
        y: Float,
        buttons: Int,
    ): MotionEvent {
        target?.getLocationInWindow(targetLoc)
        val props = MotionEvent.PointerProperties().apply {
            id = 0
            toolType = MotionEvent.TOOL_TYPE_MOUSE
        }
        val coords = MotionEvent.PointerCoords().apply {
            this.x = x - targetLoc[0]
            this.y = y - targetLoc[1]
            pressure = if (buttons != 0) 1f else 0f
            size = 1f
        }
        return MotionEvent.obtain(
            downTime, SystemClock.uptimeMillis(), action, 1,
            arrayOf(props), arrayOf(coords),
            0, buttons, 1f, 1f, 0, 0,
            InputDevice.SOURCE_MOUSE, 0,
        )
    }

    private fun dispatchMouse(ev: MotionEvent, generic: Boolean): Boolean {
        val t = target ?: run {
            ev.recycle()
            return false
        }
        val r = if (generic) t.dispatchGenericMotionEvent(ev) else t.dispatchTouchEvent(ev)
        ev.recycle()
        return r
    }

    fun mouseDown(x: Float, y: Float, secondary: Boolean = false) {
        val btn = if (secondary) MotionEvent.BUTTON_SECONDARY else MotionEvent.BUTTON_PRIMARY
        dispatchMouse(
            mouseEvent(SystemClock.uptimeMillis(), MotionEvent.ACTION_DOWN, x, y, btn),
            generic = false,
        )
    }

    fun mouseUp(x: Float, y: Float, secondary: Boolean = false) {
        val btn = if (secondary) MotionEvent.BUTTON_SECONDARY else MotionEvent.BUTTON_PRIMARY
        dispatchMouse(
            mouseEvent(SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, x, y, btn),
            generic = false,
        )
    }

    fun mouseMove(x: Float, y: Float, buttons: Int = 0) {
        if (buttons != 0) {
            dispatchMouse(
                mouseEvent(SystemClock.uptimeMillis(), MotionEvent.ACTION_MOVE, x, y, buttons),
                generic = false,
            )
        } else {
            dispatchMouse(
                mouseEvent(
                    SystemClock.uptimeMillis(), MotionEvent.ACTION_HOVER_MOVE, x, y, 0
                ),
                generic = true,
            )
        }
    }

    fun vibrate(ms: Long) {
        try {
            val v = activity.getSystemService(Activity.VIBRATOR_SERVICE)
                as? android.os.Vibrator ?: return
            if (android.os.Build.VERSION.SDK_INT >= 26) {
                v.vibrate(
                    android.os.VibrationEffect.createOneShot(ms, android.os.VibrationEffect.DEFAULT_AMPLITUDE)
                )
            } else {
                @Suppress("DEPRECATION")
                v.vibrate(ms)
            }
        } catch (e: Exception) {
        }
    }
}
