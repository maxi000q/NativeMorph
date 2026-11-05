package com.nativemorph.engine.overlay

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import com.nativemorph.engine.ui.Ui

/**
 * The built-in keyboard for the Windows / Linux machine screens. Keys go to
 * the machine through the same bridge the touch overlay uses; the player can
 * swap it for his phone keyboard any time.
 */
class EnvKeyboardView(
    context: Context,
    private val sink: Sink,
) : LinearLayout(context) {

    interface Sink {
        fun tap(code: Int, meta: Int)
        fun hold(code: Int, down: Boolean, meta: Int)
        fun cad()
        fun phoneKeyboard()
        fun close()
    }

    private var shift = false
    private var ctrl = false
    private var alt = false
    private var symbols = false

    private val modifierButtons = HashMap<String, Button>()
    private val repeatHandler = android.os.Handler(android.os.Looper.getMainLooper())

    companion object {
        const val META_SHIFT = 1
        const val META_CTRL = 2
        const val META_ALT = 4
    }

    private class Key(
        val label: String,
        val code: Int,
        val weight: Float = 1f,
        val repeat: Boolean = false,
        val kind: Int = KIND_KEY,
    ) {
        companion object {
            const val KIND_KEY = 0
            const val KIND_SHIFT = 1
            const val KIND_CTRL = 2
            const val KIND_ALT = 3
            const val KIND_LAYER = 4
            const val KIND_PHONE = 5
            const val KIND_CLOSE = 6
            const val KIND_CAD = 7
        }
    }

    init {
        orientation = VERTICAL
        background = GradientDrawable().apply {
            setColor(0xF20B0714.toInt())
            cornerRadii = floatArrayOf(
                Ui.dp(16f).toFloat(), Ui.dp(16f).toFloat(),
                Ui.dp(16f).toFloat(), Ui.dp(16f).toFloat(),
                0f, 0f, 0f, 0f,
            )
            setStroke(1, 0xFF2A3244.toInt())
        }
        val h = Ui.dp(3f)
        setPadding(h, h, h, h)
        rebuild()
    }

    private fun letters(start: Char, count: Int): List<Key> =
        (0 until count).map { Key((start + it).toString(), 29 + (start - 'a') + it) }

    private fun mainRows(): List<List<Key>> = listOf(
        listOf(
            Key("Esc", 111), Key("Tab", 61),
            Key("Ctrl", Key.KIND_CTRL), Key("Alt", Key.KIND_ALT),
            Key("⌫", 67, repeat = true),
            Key("←", 21, repeat = true), Key("↑", 19, repeat = true),
            Key("↓", 20, repeat = true), Key("→", 22, repeat = true),
        ),
        letters('q', 10),
        letters('a', 9),
        listOf(
            Key("z", 29 + 25), Key("x", 29 + 23), Key("c", 29 + 2), Key("v", 29 + 21),
            Key("b", 29 + 1), Key("n", 29 + 13), Key("m", 29 + 12),
            Key(",", 55), Key(".", 56), Key("/", 76),
        ),
        listOf(
            Key("Shift", Key.KIND_SHIFT),
            Key("123", Key.KIND_LAYER),
            Key("Space", 62, weight = 3.4f),
            Key("Enter", 66, weight = 1.6f),
            Key("📱", Key.KIND_PHONE),
            Key("✕", Key.KIND_CLOSE),
        ),
    )

    private fun symbolRows(): List<List<Key>> = listOf(
        listOf(
            Key("Esc", 111), Key("Tab", 61),
            Key("Ctrl", Key.KIND_CTRL), Key("Alt", Key.KIND_ALT),
            Key("⌫", 67, repeat = true),
            Key("←", 21, repeat = true), Key("↑", 19, repeat = true),
            Key("↓", 20, repeat = true), Key("→", 22, repeat = true),
        ),
        listOf(
            Key("1", 8), Key("2", 9), Key("3", 10), Key("4", 11), Key("5", 12),
            Key("6", 13), Key("7", 14), Key("8", 15), Key("9", 16), Key("0", 7),
            Key("-", 69), Key("=", 70),
        ),
        (0 until 12).map { Key("F${it + 1}", 131 + it) },
        listOf(
            Key("[", 71), Key("]", 72), Key("\\", 73), Key(";", 74),
            Key("'", 75), Key("`", 68),
            Key("Home", 122), Key("End", 123), Key("PgUp", 92), Key("PgDn", 93),
            Key("Del", 112), Key("CAD", Key.KIND_CAD),
        ),
        listOf(
            Key("Shift", Key.KIND_SHIFT),
            Key("ABC", Key.KIND_LAYER),
            Key("Space", 62, weight = 3.4f),
            Key("Enter", 66, weight = 1.6f),
            Key("📱", Key.KIND_PHONE),
            Key("✕", Key.KIND_CLOSE),
        ),
    )

    private fun rebuild() {
        modifierButtons.clear()
        removeAllViews()
        val rows = if (symbols) symbolRows() else mainRows()
        for (row in rows) {
            val box = LinearLayout(context).apply { orientation = HORIZONTAL }
            for (k in row) box.addView(makeKey(k), weightParams(k.weight))
            addView(box, LayoutParams(LayoutParams.MATCH_PARENT, Ui.dp(37f)))
        }
        refreshModifierLooks()
    }

    private fun weightParams(w: Float): LayoutParams =
        LayoutParams(0, LayoutParams.MATCH_PARENT, w).also {
            val g = Ui.dp(2f)
            it.setMargins(g, g, g, g)
        }

    private fun makeKey(k: Key): View {
        val ctx = context
        return when (k.kind) {
            Key.KIND_SHIFT, Key.KIND_CTRL, Key.KIND_ALT -> {
                Button(ctx).apply {
                    text = k.label
                    textSize = 10.5f
                    isAllCaps = false
                    modifierButtons[k.kind.toString()] = this
                    setOnClickListener {
                        when (k.kind) {
                            Key.KIND_SHIFT -> shift = !shift
                            Key.KIND_CTRL -> ctrl = !ctrl
                            else -> alt = !alt
                        }
                        refreshModifierLooks()
                    }
                }
            }
            Key.KIND_LAYER -> Button(ctx).apply {
                text = k.label
                textSize = 10.5f
                setOnClickListener {
                    symbols = !symbols
                    rebuild()
                }
            }
            Key.KIND_PHONE -> Button(ctx).apply {
                text = "phone"
                textSize = 10.5f
                setOnClickListener { sink.phoneKeyboard() }
            }
            Key.KIND_CLOSE -> Button(ctx).apply {
                text = "✕"
                textSize = 12f
                setOnClickListener { sink.close() }
            }
            Key.KIND_CAD -> Button(ctx).apply {
                text = "CAD"
                textSize = 10.5f
                setOnClickListener { sink.cad() }
            }
            else -> if (k.repeat) repeatKey(k) else Button(ctx).apply {
                text = k.label
                textSize = if (k.label.length > 2) 10.5f else 14f
                typeface = if (k.label.length <= 2) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                setOnClickListener { tap(k) }
            }
        }.apply {
            setPadding(0, 0, 0, 0)
            if (this is Button) setTextColor(0xFFEDF0F7.toInt())
            background = GradientDrawable().apply {
                setColor(0xFF1A2233.toInt())
                cornerRadius = Ui.dp(7f).toFloat()
                setStroke(1, 0xFF2A3244.toInt())
            }
        }
    }

    private fun repeatKey(k: Key): View {
        val btn = Button(context)
        btn.text = k.label
        btn.textSize = 14f
        btn.typeface = Typeface.DEFAULT_BOLD
        var runner: Runnable? = null
        btn.setOnTouchListener(object : OnTouchListener {
            override fun onTouch(v: View, ev: MotionEvent): Boolean {
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        sink.hold(k.code, true, meta())
                        runner = object : Runnable {
                            override fun run() {
                                sink.hold(k.code, true, meta())
                                repeatHandler.postDelayed(this, 70)
                            }
                        }
                        repeatHandler.postDelayed(runner!!, 350)
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        repeatHandler.removeCallbacks(runner ?: return false)
                        sink.hold(k.code, false, meta())
                    }
                    else -> return false
                }
                return true
            }
        })
        return btn
    }

    private fun tap(k: Key) {
        sink.tap(k.code, meta())
        if (ctrl || alt || shift) {
            ctrl = false
            alt = false
            shift = false
            refreshModifierLooks()
        }
    }

    private fun meta(): Int =
        (if (shift) META_SHIFT else 0) or
            (if (ctrl) META_CTRL else 0) or
            (if (alt) META_ALT else 0)

    private fun refreshModifierLooks() {
        for ((tag, b) in modifierButtons) {
            val on = when (tag) {
                Key.KIND_SHIFT.toString() -> shift
                Key.KIND_CTRL.toString() -> ctrl
                else -> alt
            }
            (b.background as? GradientDrawable)?.setColor(
                if (on) 0xFF6C4DFF.toInt() else 0xFF1A2233.toInt(),
            )
        }
    }

    fun resetModifiers() {
        shift = false
        ctrl = false
        alt = false
        refreshModifierLooks()
    }
}
