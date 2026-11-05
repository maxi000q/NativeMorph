package com.nativemorph.engine.ui

import android.app.Activity
import android.content.Context
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

object Ui {
    fun dp(v: Float): Int =
        (v * android.content.res.Resources.getSystem().displayMetrics.density + 0.5f).toInt()

    /**
     * How much the XMB icons, text and spacing should grow with the screen.
     * A phone gets 1.0; a 7-10 inch tablet gets up to 1.8 so the menu
     * fills the bigger glass instead of looking like a shrunken phone UI.
     */
    fun uiScale(ctx: Context): Float {
        val dm = ctx.resources.displayMetrics
        val shortSideDp = minOf(dm.widthPixels, dm.heightPixels) / dm.density
        return (shortSideDp / 400f).coerceIn(1f, 1.8f)
    }

    fun immersive(activity: Activity) {
        try {
            WindowCompat.setDecorFitsSystemWindows(activity.window, false)
            WindowInsetsControllerCompat(activity.window, activity.window.decorView).apply {
                hide(WindowInsetsCompat.Type.systemBars())
                systemBarsBehavior =
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } catch (e: Exception) {
        }
    }

    fun color(ctx: Context, id: Int): Int =
        androidx.core.content.ContextCompat.getColor(ctx, id)

    fun title(ctx: Context, text: String): TextView = TextView(ctx).apply {
        this.text = text
        textSize = 22f
        setTextColor(color(ctx, com.nativemorph.engine.R.color.text_primary))
        typeface = android.graphics.Typeface.DEFAULT_BOLD
    }

    fun body(ctx: Context, text: String, secondary: Boolean = false): TextView = TextView(ctx).apply {
        this.text = text
        textSize = 14f
        setTextColor(
            color(
                ctx,
                if (secondary) com.nativemorph.engine.R.color.text_secondary
                else com.nativemorph.engine.R.color.text_primary
            )
        )
    }

    fun caption(ctx: Context, text: String): TextView = TextView(ctx).apply {
        this.text = text
        textSize = 11f
        letterSpacing = 0.12f
        setTextColor(color(ctx, com.nativemorph.engine.R.color.text_secondary))
    }

    fun vertical(ctx: Context, padDp: Int = 16): LinearLayout = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(padDp.toFloat()), dp(padDp.toFloat()), dp(padDp.toFloat()), dp(padDp.toFloat()))
    }

    fun card(ctx: Context): LinearLayout = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(14f), dp(14f), dp(14f), dp(14f))
        background = gradientDrawable(ctx)
    }

    private fun gradientDrawable(ctx: Context): android.graphics.drawable.GradientDrawable =
        android.graphics.drawable.GradientDrawable().apply {
            setColor(color(ctx, com.nativemorph.engine.R.color.bg_card))
            cornerRadius = dp(12f).toFloat()
            setStroke(1, color(ctx, com.nativemorph.engine.R.color.stroke))
        }
}
