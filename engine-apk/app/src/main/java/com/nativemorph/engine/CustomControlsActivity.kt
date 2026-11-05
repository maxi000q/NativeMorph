package com.nativemorph.engine

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import com.nativemorph.engine.core.Layouts
import com.nativemorph.engine.core.Prefs
import com.nativemorph.engine.overlay.ControlDef
import com.nativemorph.engine.overlay.CustomLayoutStore
import com.nativemorph.engine.ui.IconGlyphs
import com.nativemorph.engine.ui.Icons
import com.nativemorph.engine.ui.NmDialog
import com.nativemorph.engine.ui.Ui
import com.nativemorph.engine.ui.XmbSounds
import android.view.KeyEvent

class CustomControlsActivity : ComponentActivity() {
    private lateinit var editor: ControlEditorView
    private lateinit var selPanel: LinearLayout
    private lateinit var selTitle: TextView
    private lateinit var selSub: TextView
    private lateinit var sizeSlider: SeekBar

    private var defs: MutableList<ControlDef> = mutableListOf()
    private var selected = -1
    private var dirty = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Ui.immersive(this)
        defs = CustomLayoutStore.load(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#05070F"))
        }

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(Ui.dp(16f), Ui.dp(14f), Ui.dp(16f), Ui.dp(8f))
        }
        val titleCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        titleCol.addView(TextView(this).apply {
            text = "Custom Controls"
            setTextColor(0xFFEDF0F7.toInt())
            textSize = 18f
            typeface = Typeface.DEFAULT_BOLD
        })
        titleCol.addView(TextView(this).apply {
            text = "Drag to move - tap to edit - the layout saves exactly as shown"
            setTextColor(0x809AA3B5.toInt())
            textSize = 11f
        })
        bar.addView(titleCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        bar.addView(topBtn(IconGlyphs.ADD) { showAddDialog() })
        bar.addView(topBtn(IconGlyphs.REFRESH) { confirmReset() })
        bar.addView(topBtn(IconGlyphs.SAVE) { saveLayout() })
        root.addView(bar)

        editor = ControlEditorView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
            onSelect = { idx -> runOnUiThread { showSelection(idx) } }
            onMove = { dirty = true }
        }
        editor.setDefs(defs)
        root.addView(editor)

        selPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(Ui.dp(16f), Ui.dp(12f), Ui.dp(16f), Ui.dp(16f))
            background = GradientDrawable().apply {
                setColor(0xF20B0E14.toInt())
                cornerRadius = Ui.dp(14f).toFloat()
                setStroke(1, 0x33FFFFFF.toInt())
            }
            visibility = View.GONE
        }
        selTitle = TextView(this).apply {
            setTextColor(0xFFEDF0F7.toInt())
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
        }
        selPanel.addView(selTitle)
        selSub = TextView(this).apply {
            setTextColor(0xFF9AA3B5.toInt())
            textSize = 11f
            setPadding(0, Ui.dp(2f), 0, Ui.dp(8f))
        }
        selPanel.addView(selSub)

        val sizeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        sizeRow.addView(TextView(this).apply {
            text = "Size"
            setTextColor(0xFF9AA3B5.toInt())
            textSize = 12f
        })
        sizeSlider = SeekBar(this).apply {
            max = 200
            min = 50
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                .also { it.setMargins(Ui.dp(12f), 0, Ui.dp(12f), 0) }
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, v: Int, fromUser: Boolean) {
                    if (fromUser && selected in defs.indices) {
                        defs[selected] = defs[selected].copy(scale = v / 100f)
                        editor.refresh()
                        dirty = true
                    }
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }
        sizeRow.addView(sizeSlider)
        selPanel.addView(sizeRow)

        val actionRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, Ui.dp(10f), 0, 0)
        }
        actionRow.addView(pillBtn("Change key") {
            if (selected in defs.indices) showKeyPicker(selected)
        }, LinearLayout.LayoutParams(0, Ui.dp(42f), 1f).also { it.marginEnd = Ui.dp(6f) })
        actionRow.addView(pillBtn("Delete", danger = true) {
            if (selected in defs.indices) {
                defs.removeAt(selected)
                selected = -1
                editor.setDefs(defs)
                showSelection(-1)
                dirty = true
            }
        }, LinearLayout.LayoutParams(0, Ui.dp(42f), 1f))
        selPanel.addView(actionRow)

        val wrap = FrameLayout(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
        }
        val scroll = ScrollView(this)
        scroll.addView(selPanel)
        wrap.addView(scroll)
        root.addView(wrap, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT))

        setContentView(root)
    }

    private fun topBtn(glyph: String, onClick: () -> Unit): TextView =
        Icons.icon(this, glyph, 20f, 0xFFEDF0F7.toInt()).apply {
            val pad = Ui.dp(11f)
            setPadding(pad, pad, pad, pad)
            isClickable = true
            background = GradientDrawable().apply {
                setColor(0x26FFFFFF.toInt())
                cornerRadius = Ui.dp(12f).toFloat()
            }
            setOnClickListener { onClick() }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginStart = Ui.dp(6f) }
        }

    private fun pillBtn(text: String, danger: Boolean = false, onClick: () -> Unit): Button =
        Button(this).apply {
            this.text = text
            setTextColor(Color.WHITE)
            textSize = 13f
            background = GradientDrawable().apply {
                setColor(
                    if (danger) 0xFFB3364D.toInt()
                    else Ui.color(this@CustomControlsActivity, R.color.accent)
                )
                cornerRadius = Ui.dp(11f).toFloat()
            }
            setOnClickListener { onClick() }
        }

    private fun showSelection(idx: Int) {
        selected = idx
        if (idx in defs.indices) {
            val d = defs[idx]
            selPanel.visibility = View.VISIBLE
            selTitle.text = when (d.kind) {
                "dpad" -> "D-Pad"
                "stick_move" -> "Stick - WASD movement"
                "stick_cam" -> "Stick - camera drag"
                "trigger" -> "Trigger - ${d.label}"
                else -> "Button - ${d.label}"
            }
            selSub.text = when (d.kind) {
                "dpad" -> "8-way arrow keys"
                "stick_move" -> "analog WASD (8-way thresholds)"
                "stick_cam" -> "drives drag-to-look cameras"
                else -> "sends the ${keyName(d.code)} key while pressed"
            }
            sizeSlider.progress = (d.scale * 100).toInt()
        } else {
            selPanel.visibility = View.GONE
        }
    }

    private fun showAddDialog() {
        val options = listOf(
            "Button (single key)" to "button",
            "Trigger (pill key)" to "trigger",
            "D-Pad (arrow keys)" to "dpad",
            "Stick - WASD movement" to "stick_move",
            "Stick - camera drag" to "stick_cam",
        )
        NmDialog(this)
            .title("Add a control")
            .list(options.map { it.first }) { which ->
                val kind = options[which].second
                if (kind == "button" || kind == "trigger") {
                    pendingAddKind = kind
                    showKeyPicker(-1)
                } else {
                    addDef(ControlDef(kind, 0.5f, 0.5f, 1.0f, "", 0))
                }
            }
            .negative("Cancel") { pendingAddKind = null }
            .show()
    }

    private var pendingAddKind: String? = null

    private fun showKeyPicker(defIndex: Int) {
        val ctx = this
        val keys = mutableListOf<Pair<String, Int>>()
        for (c in 'A'..'Z') keys.add("$c" to KeyEvent.keyCodeFromString("KEYCODE_$c"))
        for (c in '0'..'9') keys.add("$c" to KeyEvent.keyCodeFromString("KEYCODE_$c"))
        keys.add("Space" to KeyEvent.KEYCODE_SPACE)
        keys.add("Enter" to KeyEvent.KEYCODE_ENTER)
        keys.add("Esc" to KeyEvent.KEYCODE_ESCAPE)
        keys.add("Tab" to KeyEvent.KEYCODE_TAB)
        keys.add("Backspace" to KeyEvent.KEYCODE_DEL)
        keys.add("Shift L" to KeyEvent.KEYCODE_SHIFT_LEFT)
        keys.add("Shift R" to KeyEvent.KEYCODE_SHIFT_RIGHT)
        keys.add("Ctrl L" to KeyEvent.KEYCODE_CTRL_LEFT)
        keys.add("Ctrl R" to KeyEvent.KEYCODE_CTRL_RIGHT)
        keys.add("Alt L" to KeyEvent.KEYCODE_ALT_LEFT)
        keys.add("Up" to KeyEvent.KEYCODE_DPAD_UP)
        keys.add("Down" to KeyEvent.KEYCODE_DPAD_DOWN)
        keys.add("Left" to KeyEvent.KEYCODE_DPAD_LEFT)
        keys.add("Right" to KeyEvent.KEYCODE_DPAD_RIGHT)
        for (i in 1..12) keys.add("F$i" to KeyEvent.keyCodeFromString("KEYCODE_F$i"))

        val grid = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(Ui.dp(4f), Ui.dp(8f), Ui.dp(4f), Ui.dp(4f))
        }
        var row: LinearLayout? = null
        var count = 0
        val picked = fun(code: Int) {
            if (defIndex in defs.indices) {
                defs[defIndex] = defs[defIndex].copy(
                    code = code,
                    label = keyLabel(code),
                )
                editor.refresh()
                showSelection(defIndex)
                dirty = true
            } else if (pendingAddKind != null) {
                addDef(
                    ControlDef(pendingAddKind!!, 0.5f, 0.5f, 1.0f, keyLabel(code), code)
                )
                pendingAddKind = null
            }
        }
        for ((label, code) in keys) {
            if (count % 5 == 0) {
                row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
                grid.addView(row)
            }
            row?.addView(
                Button(ctx).apply {
                    text = label
                    setTextColor(0xFFEDF0F7.toInt())
                    textSize = 12f
                    minHeight = Ui.dp(38f)
                    setPadding(0, 0, 0, 0)
                    background = GradientDrawable().apply {
                        setColor(0x26FFFFFF.toInt())
                        cornerRadius = Ui.dp(9f).toFloat()
                    }
                    setOnClickListener { picked(code); keyDialog?.dismiss() }
                    layoutParams = LinearLayout.LayoutParams(0, Ui.dp(40f), 1f).also {
                        it.setMargins(Ui.dp(3f), Ui.dp(3f), Ui.dp(3f), Ui.dp(3f))
                    }
                }
            )
            count++
        }

        val scroll = ScrollView(ctx)
        scroll.addView(grid)
        val d = NmDialog(ctx)
            .title("Pick the key")
            .view(scroll)
            .negative("Cancel") { pendingAddKind = null }
        d.show()
        keyDialog = d
    }

    private var keyDialog: NmDialog? = null

    private fun addDef(def: ControlDef) {
        defs.add(def)
        editor.setDefs(defs)
        editor.select(defs.size - 1)
        showSelection(defs.size - 1)
        dirty = true
        XmbSounds.confirm()
    }

    private fun confirmReset() {
        NmDialog(this)
            .title("Reset to the preset layout?")
            .message("Your custom layout is replaced with the default preset. " +
                "Save afterwards to keep it.")
            .positive("Reset") {
                defs = CustomLayoutStore.defaultPreset()
                selected = -1
                editor.setDefs(defs)
                showSelection(-1)
                dirty = true
            }
            .negative("Cancel")
            .show()
    }

    private fun saveLayout() {
        CustomLayoutStore.save(this, defs)
        dirty = false
        XmbSounds.confirm()
        Toast.makeText(
            this,
            "Saved. Select the \"${Layouts.label(Layouts.CUSTOM)}\" layout to use it.",
            Toast.LENGTH_LONG
        ).show()
    }

    private fun keyName(code: Int): String = keyLabel(code)

    companion object {
        fun keyLabel(code: Int): String = when (code) {
            KeyEvent.KEYCODE_SPACE -> "Space"
            KeyEvent.KEYCODE_ENTER -> "Enter"
            KeyEvent.KEYCODE_ESCAPE -> "Esc"
            KeyEvent.KEYCODE_TAB -> "Tab"
            KeyEvent.KEYCODE_DEL -> "BkSp"
            KeyEvent.KEYCODE_SHIFT_LEFT -> "ShL"
            KeyEvent.KEYCODE_SHIFT_RIGHT -> "ShR"
            KeyEvent.KEYCODE_CTRL_LEFT -> "CtL"
            KeyEvent.KEYCODE_CTRL_RIGHT -> "CtR"
            KeyEvent.KEYCODE_ALT_LEFT -> "AlL"
            KeyEvent.KEYCODE_DPAD_UP -> "Up"
            KeyEvent.KEYCODE_DPAD_DOWN -> "Dn"
            KeyEvent.KEYCODE_DPAD_LEFT -> "Lf"
            KeyEvent.KEYCODE_DPAD_RIGHT -> "Rt"
            else -> KeyEvent.keyCodeToString(code).removePrefix("KEYCODE_")
        }
    }

    override fun onBackPressed() {
        if (dirty) {
            NmDialog(this)
                .title("Discard changes?")
                .message("Your custom layout was changed but not saved.")
                .positive("Discard") { super.onBackPressed() }
                .negative("Stay")
                .show()
        } else super.onBackPressed()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) Ui.immersive(this)
    }

    class ControlEditorView(
        context: Context,
    ) : View(context) {
        var onSelect: ((Int) -> Unit)? = null
        var onMove: (() -> Unit)? = null

        private var defs: MutableList<ControlDef> = mutableListOf()
        private var selectedIdx = -1
        private var dragIdx = -1
        private var dragOffX = 0f
        private var dragOffY = 0f

        private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.5f
            color = 0xB3FFFFFF.toInt()
        }
        private val idle = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = 0x2EFFFFFF.toInt()
        }
        private val active = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = 0x996C4DFF.toInt()
        }
        private val labelP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            color = Color.WHITE
            isFakeBoldText = true
        }
        private val kindP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            color = 0xB39AA3B5.toInt()
        }
        private val selRing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3.5f
            color = 0xFF9C86FF.toInt()
        }
        private val gridP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x14FFFFFF.toInt()
        }

        fun setDefs(list: MutableList<ControlDef>) {
            defs = list
            selectedIdx = -1
            invalidate()
        }

        fun refresh() = invalidate()

        fun select(idx: Int) {
            selectedIdx = idx
            invalidate()
        }

        private fun dp(v: Float) = Ui.dp(v).toFloat()

        private fun hit(x: Float, y: Float): Int {
            var best = -1
            var bestD = Float.MAX_VALUE
            for (i in defs.indices) {
                val d = defs[i]
                val cx = d.x * width
                val cy = d.y * height
                val r = baseR(d) * 1.5f
                val dist = (x - cx) * (x - cx) + (y - cy) * (y - cy)
                if (dist <= r * r && dist < bestD) {
                    best = i
                    bestD = dist
                }
            }
            return best
        }

        private fun baseR(d: ControlDef): Float = when (d.kind) {
            "dpad" -> dp(62f)
            "stick_move", "stick_cam" -> dp(56f)
            "trigger" -> dp(26f)
            else -> dp(34f)
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(ev: MotionEvent): Boolean {
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    val idx = hit(ev.x, ev.y)
                    if (idx != selectedIdx) {
                        selectedIdx = idx
                        onSelect?.invoke(idx)
                    }
                    if (idx >= 0) {
                        dragIdx = idx
                        dragOffX = ev.x - defs[idx].x * width
                        dragOffY = ev.y - defs[idx].y * height
                    } else {
                        dragIdx = -1
                    }
                    invalidate()
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (dragIdx in defs.indices) {
                        val nx = ((ev.x - dragOffX) / width).coerceIn(0.02f, 0.98f)
                        val ny = ((ev.y - dragOffY) / height).coerceIn(0.02f, 0.98f)
                        defs[dragIdx] = defs[dragIdx].copy(x = nx, y = ny)
                        onMove?.invoke()
                        invalidate()
                    }
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    dragIdx = -1
                    return true
                }
            }
            return super.onTouchEvent(ev)
        }

        override fun onDraw(c: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            c.drawColor(Color.TRANSPARENT)

            val step = dp(40f)
            var gx = step
            while (gx < w) {
                c.drawLine(gx, 0f, gx, h, gridP)
                gx += step
            }
            var gy = step
            while (gy < h) {
                c.drawLine(0f, gy, w, gy, gridP)
                gy += step
            }

            for (i in defs.indices) {
                val d = defs[i]
                val cx = d.x * w
                val cy = d.y * h
                val r = baseR(d) * d.scale
                val sel = i == selectedIdx

                when (d.kind) {
                    "dpad" -> {
                        c.drawCircle(cx, cy, r, idle)
                        c.drawCircle(cx, cy, r, rim)
                        val dr = r * 0.62f
                        val br = r * 0.34f
                        listOf(0f to -1f, 0f to 1f, -1f to 0f, 1f to 0f)
                            .forEach { (dx, dy) ->
                                c.drawCircle(cx + dx * dr, cy + dy * dr, br, idle)
                                c.drawCircle(cx + dx * dr, cy + dy * dr, br, rim)
                            }
                    }
                    "stick_move", "stick_cam" -> {
                        c.drawCircle(cx, cy, r, idle)
                        c.drawCircle(cx, cy, r, rim)
                        c.drawCircle(cx, cy, r * 0.38f, idle)
                        c.drawCircle(cx, cy, r * 0.38f, rim)
                    }
                    "trigger" -> {
                        val rect = RectF(cx - r, cy - r * 0.5f, cx + r, cy + r * 0.5f)
                        c.drawRoundRect(rect, r * 0.5f, r * 0.5f, idle)
                        c.drawRoundRect(rect, r * 0.5f, r * 0.5f, rim)
                        labelP.textSize = r * 0.45f
                        c.drawText(
                            d.label, cx,
                            cy - (labelP.descent() + labelP.ascent()) / 2, labelP
                        )
                    }
                    else -> {
                        c.drawCircle(cx, cy, r, idle)
                        c.drawCircle(cx, cy, r, rim)
                        labelP.textSize = r * 0.85f
                        c.drawText(
                            d.label, cx,
                            cy - (labelP.descent() + labelP.ascent()) / 2, labelP
                        )
                    }
                }

                if (sel) {
                    c.drawCircle(cx, cy, baseR(d) * d.scale * 1.45f, selRing)
                    when (d.kind) {
                        "dpad" -> kindP.textSize = dp(10f)
                        "stick_move" -> {
                            kindP.textSize = dp(10f)
                            c.drawText("WASD", cx, cy + r + dp(16f), kindP)
                        }
                        "stick_cam" -> {
                            kindP.textSize = dp(10f)
                            c.drawText("CAMERA", cx, cy + r + dp(16f), kindP)
                        }
                        else -> {}
                    }
                }
            }

            if (defs.isEmpty()) {
                kindP.textSize = dp(14f)
                c.drawText("Tap + to add your first control", w / 2f, h / 2f, kindP)
            }
        }
    }
}
