package com.nativemorph.engine.ui

import android.app.Dialog
import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class NmDialog(context: Context) : Dialog(context, android.R.style.Theme_Translucent_NoTitleBar) {
    private val panel = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(Ui.dp(22f), Ui.dp(20f), Ui.dp(22f), Ui.dp(16f))
        background = GradientDrawable().apply {
            setColor(0xF20B0714.toInt())
            cornerRadius = Ui.dp(18f).toFloat()
            setStroke(1, 0x3D6C4DFF.toInt())
        }
    }
    private var titleView: TextView? = null
    private var messageView: TextView? = null
    private var customSlot: LinearLayout? = null
    private var buttonRow: LinearLayout? = null
    private var onDismissAction: (() -> Unit)? = null

    init {
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        setContentView(panel)
        window?.apply {
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(0x99000000.toInt()))
            setLayout(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            setGravity(Gravity.CENTER)
        }
    }

    fun title(text: String): NmDialog {
        if (titleView == null) {
            titleView = TextView(context).apply {
                setTextColor(0xFFEDF0F7.toInt())
                textSize = 18f
                typeface = Typeface.DEFAULT_BOLD
                setPadding(0, 0, 0, Ui.dp(8f))
            }
            panel.addView(titleView, 0)
        }
        titleView?.text = text
        return this
    }

    fun message(text: String): NmDialog {
        if (messageView == null) {
            messageView = TextView(context).apply {
                setTextColor(0xFF9AA3B5.toInt())
                textSize = 14f
                setLineSpacing(0f, 1.35f)
            }
            panel.addView(
                messageView,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )
        }
        messageView?.text = text
        return this
    }

    fun view(v: View): NmDialog {
        if (customSlot == null) {
            customSlot = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
            }
            panel.addView(
                customSlot,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )
        }
        customSlot?.addView(v)
        return this
    }

    fun scrollable(v: View, maxDp: Int = 340): NmDialog {
        val scroll = ScrollView(context)
        scroll.addView(v)
        view(scroll)
        customSlot?.let { slot ->
            val lp = v.layoutParams
            lp.height = ViewGroup.LayoutParams.WRAP_CONTENT
            v.layoutParams = lp
        }
        return this
    }

    private fun ensureButtonRow(): LinearLayout {
        if (buttonRow == null) {
            buttonRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.END
                setPadding(0, Ui.dp(16f), 0, 0)
            }
            panel.addView(
                buttonRow,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )
        }
        return buttonRow!!
    }

    fun positive(label: String, onClick: (() -> Unit)? = null): NmDialog {
        ensureButtonRow().addView(button(label, primary = true) {
            dismiss()
            onClick?.invoke()
        })
        return this
    }

    fun negative(label: String, onClick: (() -> Unit)? = null): NmDialog {
        ensureButtonRow().addView(button(label, primary = false) {
            dismiss()
            onClick?.invoke()
        })
        return this
    }

    fun onDismiss(action: () -> Unit): NmDialog {
        onDismissAction = action
        return this
    }

    private fun button(
        label: String,
        primary: Boolean,
        onClick: () -> Unit,
    ): TextView = TextView(context).apply {
        text = label
        textSize = 14f
        typeface = if (primary) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        setTextColor(if (primary) 0xFFFFFFFF.toInt() else 0xFFC7CEDC.toInt())
        gravity = Gravity.CENTER
        val hpad = Ui.dp(22f)
        setPadding(hpad, Ui.dp(12f), hpad, Ui.dp(12f))
        isClickable = true
        isFocusable = true
        background = GradientDrawable().apply {
            setColor(
                if (primary) 0xFF6C4DFF.toInt() else 0xFF171221.toInt()
            )
            cornerRadius = Ui.dp(12f).toFloat()
            setStroke(1, if (primary) 0xFF6C4DFF.toInt() else 0xFF2A3244.toInt())
        }
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Ui.dp(46f)
        ).apply { marginStart = Ui.dp(10f) }
    }

    fun list(items: List<String>, onPick: (Int) -> Unit): NmDialog {
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, Ui.dp(4f), 0, 0)
        }
        items.forEachIndexed { idx, label ->
            val row = TextView(context).apply {
                text = label
                setTextColor(0xFFEDF0F7.toInt())
                textSize = 15f
                setPadding(Ui.dp(14f), Ui.dp(14f), Ui.dp(14f), Ui.dp(14f))
                gravity = Gravity.CENTER_VERTICAL
                isClickable = true
                background = GradientDrawable().apply {
                    setColor(0x26FFFFFF.toInt())
                    cornerRadius = Ui.dp(11f).toFloat()
                }
                setOnClickListener {
                    dismiss()
                    onPick(idx)
                }
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = Ui.dp(6f) }
            }
            box.addView(row)
        }
        return view(box)
    }

    override fun dismiss() {
        onDismissAction?.invoke()
        super.dismiss()
    }
}
