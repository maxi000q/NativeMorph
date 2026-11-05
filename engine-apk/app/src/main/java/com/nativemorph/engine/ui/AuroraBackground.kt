package com.nativemorph.engine.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.os.SystemClock
import android.util.AttributeSet
import android.view.View

/**
 * Animated backdrop for the settings screens. It follows whatever the user
 * picked for the app background in Settings: the wave with their chosen
 * color, a still frame when the animation is off, or their own picture.
 */
class AuroraBackground @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    private class Blob(
        val color: Int,
        val rFraction: Float,
        val speed: Float,
        val cx: Float,
        val cy: Float,
        val orbit: Float,
        val phase: Float,
    )

    private val blobGeom = listOf(
        floatArrayOf(0.95f, 0.045f, 0.20f, 0.16f, 0.13f, 0.0f),
        floatArrayOf(0.80f, -0.036f, 0.84f, 0.24f, 0.16f, 2.1f),
        floatArrayOf(0.62f, 0.058f, 0.62f, 0.88f, 0.11f, 4.2f),
        floatArrayOf(0.70f, 0.031f, 0.45f, 0.55f, 0.18f, 1.3f),
    )

    private fun blobsFor(accent: Int): List<Blob> {
        val fam = Backdrop.glowFamily(accent)
        return blobGeom.mapIndexed { i, g ->
            Blob(fam[i], g[0], g[1], g[2], g[3], g[4], g[5])
        }
    }

    private var accent = Backdrop.DEFAULT_ACCENT
    private var base = Color.parseColor("#0A0712")
    private var blobs = blobsFor(accent)
    private var animate = true
    private var wallpaper: Bitmap? = null
    private var appliedVersion = -1

    private var low: Bitmap? = null
    private var lowCanvas: Canvas? = null
    private val lowPaint = ArrayList<Paint>()
    private val upscalePaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)

    private var shadePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var vignette = Paint(Paint.ANTI_ALIAS_FLAG)
    private var wallRect = android.graphics.RectF()
    private val wallPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val wallScrim = Paint(Paint.ANTI_ALIAS_FLAG)

    private var running = true
    private var t0 = SystemClock.elapsedRealtime()

    init {
        accent = Backdrop.accent(context)
        base = Backdrop.baseColor(accent)
        blobs = blobsFor(accent)
        animate = Backdrop.animate(context)
        wallpaper = if (Backdrop.mode(context) == Backdrop.MODE_IMAGE) {
            Backdrop.wallpaper(context)
        } else null
        appliedVersion = Backdrop.version
    }

    /** Re-reads the background preferences; call after the user changes them. */
    fun reload() {
        val newAccent = Backdrop.accent(context)
        val newAnimate = Backdrop.animate(context)
        val wantWall = Backdrop.mode(context) == Backdrop.MODE_IMAGE
        if (newAccent == accent && newAnimate == animate &&
            wantWall == (wallpaper != null) && Backdrop.version == appliedVersion
        ) {
            invalidate()
            return
        }
        accent = newAccent
        base = Backdrop.baseColor(accent)
        blobs = blobsFor(accent)
        animate = newAnimate
        appliedVersion = Backdrop.version
        wallpaper = if (wantWall) Backdrop.wallpaper(context) else null
        low?.recycle()
        low = null
        lowCanvas = null
        lowPaint.clear()
        if (width > 0 && height > 0) onSizeChanged(width, height, width, height)
        invalidate()
    }

    fun setRunning(on: Boolean) {
        running = on
        if (on) postInvalidateOnAnimation()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return
        val lw = (w / 10).coerceAtLeast(2)
        val lh = (h / 10).coerceAtLeast(2)
        low?.recycle()
        low = Bitmap.createBitmap(lw, lh, Bitmap.Config.RGB_565)
        lowCanvas = Canvas(low!!)
        lowPaint.clear()
        for (b in blobs) {
            lowPaint.add(
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = RadialGradient(
                        0f, 0f, Math.max(lw, lh) * b.rFraction,
                        intArrayOf(b.color, Color.TRANSPARENT),
                        floatArrayOf(0f, 1f),
                        Shader.TileMode.CLAMP,
                    )
                }
            )
        }
        shadePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, 0f, h.toFloat(),
                intArrayOf(
                    0x59050308.toInt(), Color.TRANSPARENT,
                    Color.TRANSPARENT, 0x8C050308.toInt(),
                ),
                floatArrayOf(0f, 0.30f, 0.62f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        vignette = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                w * 0.5f, h * 0.5f, Math.max(w, h) * 1.25f,
                intArrayOf(Color.TRANSPARENT, Color.TRANSPARENT, 0xA6000004.toInt()),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        wallScrim.shader = LinearGradient(
            0f, 0f, 0f, h.toFloat(),
            intArrayOf(0x9904060C.toInt(), 0x5904060C.toInt(), 0x8C04060C.toInt()),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP,
        )
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()

        val wall = wallpaper
        if (wall != null) {
            canvas.drawColor(0xFF04060C.toInt())
            val scale = Math.max(w / wall.width, h / wall.height)
            val dw = wall.width * scale
            val dh = wall.height * scale
            wallRect.set((w - dw) / 2f, (h - dh) / 2f, (w + dw) / 2f, (h + dh) / 2f)
            canvas.drawBitmap(wall, null, wallRect, wallPaint)
            canvas.drawRect(0f, 0f, w, h, wallScrim)
            canvas.drawRect(0f, 0f, w, h, vignette)
            return
        }

        val t = (SystemClock.elapsedRealtime() - t0) / 1000f
        val bmp = low
        val lc = lowCanvas
        if (bmp != null && lc != null) {
            bmp.eraseColor(base)
            for ((i, b) in blobs.withIndex()) {
                val x = (b.cx + b.orbit * kotlin.math.sin(t * b.speed + b.phase)) * bmp.width
                val y = (b.cy + b.orbit * kotlin.math.cos(t * b.speed * 0.8f + b.phase)) * bmp.height
                lc.save()
                lc.translate(x, y)
                lc.drawPaint(lowPaint[i])
                lc.restore()
            }
            canvas.drawBitmap(
                bmp, null,
                android.graphics.RectF(0f, 0f, w, h),
                upscalePaint,
            )
        } else {
            canvas.drawColor(base)
        }
        canvas.drawRect(0f, 0f, w, h, shadePaint)
        canvas.drawRect(0f, 0f, w, h, vignette)
        if (running && animate) postInvalidateOnAnimation()
    }

    override fun onDetachedFromWindow() {
        low?.recycle()
        low = null
        lowCanvas = null
        super.onDetachedFromWindow()
    }
}
