package com.nativemorph.engine.overlay

import android.content.Context
import android.view.KeyEvent
import com.nativemorph.engine.core.Prefs
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class ControlDef(
    val kind: String,
    val x: Float,
    val y: Float,
    val scale: Float,
    val label: String,
    val code: Int,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("kind", kind)
        .put("x", x.toDouble())
        .put("y", y.toDouble())
        .put("scale", scale.toDouble())
        .put("label", label)
        .put("code", code)

    companion object {
        fun fromJson(j: JSONObject): ControlDef = ControlDef(
            kind = j.optString("kind", "button"),
            x = j.optDouble("x", 0.5).toFloat().coerceIn(0.02f, 0.98f),
            y = j.optDouble("y", 0.5).toFloat().coerceIn(0.02f, 0.98f),
            scale = j.optDouble("scale", 1.0).toFloat().coerceIn(0.5f, 2.0f),
            label = j.optString("label", "?").take(4),
            code = j.optInt("code", KeyEvent.KEYCODE_E),
        )
    }
}

object CustomLayoutStore {
    private const val FILE = "custom_layout.json"

    private fun file(ctx: Context): File = File(ctx.filesDir, FILE)

    fun defaultPreset(): MutableList<ControlDef> = mutableListOf(
        ControlDef("dpad", 0.16f, 0.66f, 1.0f, "D", 0),
        ControlDef("button", 0.84f, 0.78f, 1.0f, "A", KeyEvent.KEYCODE_SPACE),
        ControlDef("button", 0.92f, 0.66f, 1.0f, "B", KeyEvent.KEYCODE_E),
        ControlDef("button", 0.76f, 0.66f, 1.0f, "X", KeyEvent.KEYCODE_Q),
        ControlDef("button", 0.84f, 0.54f, 1.0f, "Y", KeyEvent.KEYCODE_F),
        ControlDef("trigger", 0.10f, 0.10f, 1.0f, "L", KeyEvent.KEYCODE_SHIFT_LEFT),
        ControlDef("trigger", 0.90f, 0.10f, 1.0f, "R", KeyEvent.KEYCODE_TAB),
        ControlDef("button", 0.58f, 0.08f, 0.8f, "ST", KeyEvent.KEYCODE_ENTER),
        ControlDef("button", 0.42f, 0.08f, 0.8f, "SL", KeyEvent.KEYCODE_ESCAPE),
        ControlDef("stick_move", 0.16f, 0.36f, 1.0f, "M", 0),
        ControlDef("stick_cam", 0.87f, 0.36f, 1.0f, "C", 0),
    )

    fun load(ctx: Context): MutableList<ControlDef> {
        val f = file(ctx)
        if (!f.isFile) return defaultPreset()
        return try {
            val arr = JSONArray(f.readText())
            if (arr.length() == 0) defaultPreset()
            else {
                val out = mutableListOf<ControlDef>()
                for (i in 0 until arr.length())
                    out.add(ControlDef.fromJson(arr.getJSONObject(i)))
                out
            }
        } catch (e: Exception) {
            defaultPreset()
        }
    }

    fun save(ctx: Context, defs: List<ControlDef>) {
        val arr = JSONArray()
        defs.forEach { arr.put(it.toJson()) }
        file(ctx).writeText(arr.toString())
    }
}

class CustomLayout(
    context: Context,
    injector: GameInputInjector,
    private val defs: List<ControlDef> = CustomLayoutStore.load(context),
) : TouchLayoutView(context, injector) {
    private val cam = CameraDrag(injector, context)

    private val wasd = BooleanArray(4)
    private val wasdKeys = intArrayOf(
        KeyEvent.KEYCODE_W, KeyEvent.KEYCODE_S,
        KeyEvent.KEYCODE_A, KeyEvent.KEYCODE_D,
    )

    override fun onLayoutChanged(w: Int, h: Int) {
        controls.clear()
        cam.bind(w.toFloat(), h.toFloat())
        for (d in defs) {
            val cx = d.x * w
            val cy = d.y * h
            when (d.kind) {
                "button" -> addControl(KeyButton(cx, cy, dp(34f) * d.scale, d.label, d.code))
                "trigger" -> addControl(
                    Trigger(cx, cy, dp(26f) * d.scale, dp(13f) * d.scale, d.label, d.code)
                )
                "dpad" -> addControl(
                    DPad(
                        cx, cy, dp(62f) * d.scale,
                        intArrayOf(
                            KeyEvent.KEYCODE_DPAD_UP,
                            KeyEvent.KEYCODE_DPAD_DOWN,
                            KeyEvent.KEYCODE_DPAD_LEFT,
                            KeyEvent.KEYCODE_DPAD_RIGHT,
                        ),
                    )
                )
                "stick_move" -> {
                    val s = Stick(cx, cy, dp(56f) * d.scale)
                    s.onVector { dx, dy ->
                        val t = 0.35f
                        setWasd(0, dy < -t)
                        setWasd(1, dy > t)
                        setWasd(2, dx < -t)
                        setWasd(3, dx > t)
                    }
                    s.onRelease { for (i in 0..3) setWasd(i, false) }
                    addControl(s)
                }
                "stick_cam" -> {
                    val s = Stick(cx, cy, dp(56f) * d.scale)
                    s.onVector { dx, dy -> cam.vector(dx, dy) }
                    s.onRelease { cam.release() }
                    addControl(s)
                }
            }
        }
    }

    private fun setWasd(i: Int, on: Boolean) {
        if (wasd[i] != on) {
            wasd[i] = on
            injector.key(wasdKeys[i], on)
        }
    }
}
