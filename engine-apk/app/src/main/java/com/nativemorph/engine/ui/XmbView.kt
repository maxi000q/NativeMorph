package com.nativemorph.engine.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.SystemClock
import android.util.AttributeSet
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sin

class XmbCategory(
    val id: String,
    val label: String,
    val glyph: String,
)

class XmbAction(
    val id: String,
    val glyph: String,
    val label: String = "",

    val filled: Boolean = false,
)

class XmbItem(
    val id: String,
    val label: String,
    val sub: String = "",
    val glyph: String = IconGlyphs.PLAY_ARROW,
    val bitmap: Bitmap? = null,

    val tag: Any? = null,

    val actions: List<XmbAction> = emptyList(),
)

class XmbWaveRenderer {
    private class Ribbon(
        val baseY: Float,
        val thickness: Float,
        val amp1: Float, val amp2: Float,
        val freq1: Float, val freq2: Float,
        val speed1: Float, val speed2: Float,
        val phase: Float,
        val alpha: Int,
    )

    private class Glow(
        val color: Int,
        val rFraction: Float,
        val cx: Float,
        val cy: Float,
        val orbit: Float,
        val speed: Float,
        val phase: Float,
    )

    private var accent = Backdrop.DEFAULT_ACCENT

    private val glowGeom = listOf(
        floatArrayOf(1.05f, 0.16f, 0.20f, 0.10f, 0.050f, 0.0f),
        floatArrayOf(0.90f, 0.86f, 0.28f, 0.12f, -0.038f, 2.1f),
        floatArrayOf(0.70f, 0.60f, 0.92f, 0.09f, 0.060f, 4.2f),
        floatArrayOf(0.80f, 0.42f, 0.60f, 0.14f, 0.032f, 1.3f),
    )

    private fun glowsFor(color: Int): List<Glow> {
        val fam = Backdrop.glowFamily(color)
        return glowGeom.mapIndexed { i, g ->
            Glow(fam[i], g[0], g[1], g[2], g[3], g[4], g[5])
        }
    }

    private var glows = glowsFor(accent)

    private val ribbons = listOf(
        Ribbon(0.44f, 0.30f, 0.050f, 0.028f, 5.5f, 2.3f, 0.30f, -0.22f, 0.0f, 0x12),
        Ribbon(0.50f, 0.20f, 0.038f, 0.020f, 7.2f, 3.1f, -0.24f, 0.30f, 2.2f, 0x14),
        Ribbon(0.40f, 0.10f, 0.026f, 0.014f, 9.5f, 4.2f, 0.38f, -0.35f, 4.5f, 0x1A),
        Ribbon(0.56f, 0.07f, 0.020f, 0.010f, 12.0f, 5.0f, -0.42f, 0.25f, 1.1f, 0x12),
    )

    /** Re-tint the wave: glow colors and the dark base follow the accent. */
    fun setAccent(color: Int) {
        if (color == accent) return
        accent = color
        glows = glowsFor(color)
        bgShader = null
        bgH = -1f
        fullW = -1f
        fullH = -1f
    }

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x59FFFFFF }
    private val bgPaint = Paint()
    private var bgShader: LinearGradient? = null
    private var bgH = -1f
    private val ribbonShaders = arrayOfNulls<LinearGradient>(4)

    private fun makeBgShader(h: Float): LinearGradient {
        val hue = Backdrop.hueOf(accent)
        fun row(satMul: Float, value: Float) = Color.HSVToColor(
            0xFF, floatArrayOf(hue, 0.50f * satMul, value)
        )
        return LinearGradient(
            0f, 0f, 0f, h,
            intArrayOf(row(0.85f, 0.075f), row(1f, 0.135f), row(0.92f, 0.095f), row(0.80f, 0.045f)),
            floatArrayOf(0f, 0.42f, 0.75f, 1f),
            Shader.TileMode.CLAMP,
        )
    }

    private var low: Bitmap? = null
    private var lowCanvas: Canvas? = null
    private var lowW = 0
    private var lowH = 0
    private var fullW = 0f
    private var fullH = 0f
    private var glowPaints = ArrayList<Paint>()
    private val upPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val dstRect = RectF()

    private fun hashf(i: Int, salt: Int): Float {
        var h = (i * 374761393 + salt * 668265263) and 0x7FFFFFFF
        h = ((h xor (h shr 13)) * 1274126177) and 0x7FFFFFFF
        return (h and 0xFFFFFF) / 16777216f
    }

    private fun ensureLow(w: Float, h: Float) {
        if (low != null && fullW == w && fullH == h) return
        low?.recycle()
        lowW = (w / 9f).toInt().coerceAtLeast(2)
        lowH = (h / 9f).toInt().coerceAtLeast(2)
        low = Bitmap.createBitmap(lowW, lowH, Bitmap.Config.RGB_565)
        lowCanvas = Canvas(low!!)
        fullW = w
        fullH = h
        glowPaints.clear()
        for (g in glows) {
            glowPaints.add(
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = RadialGradient(
                        0f, 0f, maxOf(lowW, lowH) * g.rFraction,
                        intArrayOf(g.color, Color.TRANSPARENT),
                        floatArrayOf(0f, 1f),
                        Shader.TileMode.CLAMP,
                    )
                }
            )
        }
    }

    fun draw(c: Canvas, w: Float, h: Float, t: Float, intensity: Float = 1f) {
        if (bgH != h || bgShader == null) {
            bgShader = makeBgShader(h)
            bgH = h
        }

        ensureLow(w, h)
        val bmp = low
        val lc = lowCanvas
        if (bmp != null && lc != null) {
            lc.drawRect(
                0f, 0f, lowW.toFloat(), lowH.toFloat(),
                bgPaint.also { it.shader = makeBgShader(lowH.toFloat()) },
            )

            for ((k, g) in glows.withIndex()) {
                val gx = (g.cx + g.orbit * sin(t * g.speed + g.phase)) * lowW
                val gy = (g.cy + g.orbit * kotlin.math.cos(t * g.speed * 0.8f + g.phase)) * lowH
                lc.save()
                lc.translate(gx, gy)
                lc.drawPaint(glowPaints[k])
                lc.restore()
            }

            for (k in ribbons.indices) {
                val r = ribbons[k]
                if (ribbonShaders[k] == null) {
                    val a = (r.alpha).toInt().coerceAtMost(255)
                    ribbonShaders[k] = LinearGradient(
                        0f, 0f, 0f, 1f,
                        intArrayOf(
                            ((a / 3) shl 24) or 0xFFFFFF,
                            (a shl 24) or 0xFFFFFF,
                            ((a / 2) shl 24) or 0xFFFFFF,
                        ),
                        floatArrayOf(0f, 0.55f, 1f),
                        Shader.TileMode.CLAMP,
                    )
                }
                val path = Path()
                val step = 4f
                var x = -step
                val yFor: (Float) -> Float = { px ->
                    lowH * r.baseY +
                        lowH * r.amp1 * sin(px / lowW * r.freq1 + t * r.speed1 + r.phase) +
                        lowH * r.amp2 * sin(px / lowW * r.freq2 - t * r.speed2 + r.phase * 2f)
                }
                path.moveTo(-step, yFor(-step))
                while (x < lowW + step) {
                    x += step
                    path.lineTo(x, yFor(x))
                }
                val bottomBase = lowH * (r.baseY + r.thickness)
                x = lowW + step
                while (x > -step) {
                    path.lineTo(
                        x,
                        bottomBase +
                            lowH * r.amp1 * 0.7f * sin(x / lowW * r.freq1 + t * r.speed1 + r.phase + 0.7f) +
                            lowH * r.amp2 * sin(x / lowW * r.freq2 - t * r.speed2),
                    )
                    x -= step
                }
                path.close()
                fillPaint.shader = ribbonShaders[k]
                fillPaint.alpha = (255 * intensity).toInt().coerceIn(0, 255)
                lc.drawPath(path, fillPaint)
            }

            dstRect.set(0f, 0f, w, h)
            c.drawBitmap(bmp, null, dstRect, upPaint)
        } else {
            c.drawRect(0f, 0f, w, h, bgPaint.also { it.shader = bgShader })
        }

        val n = 30
        for (i in 0 until n) {
            val sp = 0.010f + hashf(i, 1) * 0.025f
            var x = (hashf(i, 2) + t * sp) % 1f
            if (x < 0f) x += 1f
            val y = h * (0.38f + hashf(i, 3) * 0.30f) +
                h * 0.03f * sin(x * 9f + t * 0.5f + i)
            val tw = 0.5f + 0.5f * sin(t * 2.2f + i * 1.7f)
            dotPaint.alpha = ((0.55f * tw * 255) * intensity).toInt().coerceIn(0, 255)
            c.drawCircle(x * w, y, 1.4f + hashf(i, 4) * 1.8f, dotPaint)
        }
    }
}

object XmbSounds {
    private var track: AudioTrack? = null
    private val sr = 44100

    private fun ensureTrack(): AudioTrack? {
        if (track != null) return track
        return try {
            val buf = AudioTrack.getMinBufferSize(
                sr, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT
            )
            AudioTrack(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build(),
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sr)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
                buf.coerceAtLeast(sr / 2),
                AudioTrack.MODE_STREAM,
                0,
            ).also {
                it.play()
                track = it
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun play(pcm: ShortArray) {
        val t = ensureTrack() ?: return
        try {
            t.write(pcm, 0, pcm.size)
        } catch (e: Exception) {
        }
    }

    fun move() {
        val ms = 42
        val n = sr * ms / 1000
        val out = ShortArray(n)
        for (i in 0 until n) {
            val p = i.toFloat() / n
            val env = Math.exp(-5.5 * p).toFloat()
            val sweep = 1500f + 500f * p
            val v = (sin(2.0 * Math.PI * sweep * i / sr) * env * 0.22)
            out[i] = (v * Short.MAX_VALUE).toInt().toShort()
        }
        play(out)
    }

    fun confirm() {
        val ms = 130
        val n = sr * ms / 1000
        val out = ShortArray(n)
        for (i in 0 until n) {
            val p = i.toFloat() / n
            val env = Math.exp(-3.2 * p).toFloat()
            val f = if (p < 0.45f) 880f else 1320f
            val v = (sin(2.0 * Math.PI * f * i / sr) * env * 0.26)
            out[i] = (v * Short.MAX_VALUE).toInt().toShort()
        }
        play(out)
    }

    fun deny() {
        val ms = 120
        val n = sr * ms / 1000
        val out = ShortArray(n)
        for (i in 0 until n) {
            val p = i.toFloat() / n
            val env = Math.exp(-4.0 * p).toFloat()
            val v = (sin(2.0 * Math.PI * 220.0 * i / sr) * env * 0.22)
            out[i] = (v * Short.MAX_VALUE).toInt().toShort()
        }
        play(out)
    }
}

class XmbView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {
    var onCategorySelected: ((XmbCategory) -> Unit)? = null
    var onItemSelected: ((XmbCategory, XmbItem) -> Unit)? = null
    var onItemActivated: ((XmbCategory, XmbItem) -> Unit)? = null

    var onItemAction: ((XmbCategory, XmbItem, String) -> Unit)? = null

    private val wave = XmbWaveRenderer()
    private var running = true

    // Background customization. Icons and spacing also scale up on big
    // screens (tablets) so the menu does not look tiny there.
    private var bgMode = Backdrop.MODE_WAVE
    private var bgAnim = true
    private var bgBitmap: Bitmap? = null
    private var waveT = 0f
    private val uiK: Float = Ui.uiScale(context)

    private fun sd(v: Float): Int = Ui.dp(v * uiK)

    private val wallPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val wallRect = RectF()
    private var scrimH = -1f
    private val scrimPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var accentWash: RadialGradient? = null
    private val washPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    fun applyBackdrop() {
        bgMode = Backdrop.mode(context)
        bgAnim = Backdrop.animate(context)
        wave.setAccent(Backdrop.accent(context))
        bgBitmap = if (bgMode == Backdrop.MODE_IMAGE) Backdrop.wallpaper(context) else null
        scrimH = -1f
        accentWash = null
        invalidate()
    }

    private fun ensureWallShade(w: Float, h: Float) {
        if (scrimH == h && accentWash != null) return
        scrimH = h
        accentWash = null
        scrimPaint.shader = LinearGradient(
            0f, 0f, 0f, h,
            intArrayOf(0x9904060C.toInt(), 0x6604060C.toInt(), 0x4204060C.toInt(), 0x8C04060C.toInt()),
            floatArrayOf(0f, 0.35f, 0.65f, 1f),
            Shader.TileMode.CLAMP,
        )
        accentWash = RadialGradient(
            w * 0.30f, h * 0.45f, Math.max(w, h) * 0.85f,
            intArrayOf(
                (Backdrop.accent(context) and 0x00FFFFFF) or 0x33000000,
                0x00000000,
            ),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP,
        )
        washPaint.shader = accentWash
    }

    private fun drawWallpaper(canvas: Canvas, w: Float, h: Float) {
        val bmp = bgBitmap ?: return
        canvas.drawColor(0xFF04060C.toInt())
        val scale = Math.max(w / bmp.width, h / bmp.height)
        val dw = bmp.width * scale
        val dh = bmp.height * scale
        wallRect.set((w - dw) / 2f, (h - dh) / 2f, (w + dw) / 2f, (h + dh) / 2f)
        canvas.drawBitmap(bmp, null, wallRect, wallPaint)
        ensureWallShade(w, h)
        canvas.drawRect(0f, 0f, w, h, scrimPaint)
        canvas.drawRect(0f, 0f, w, h, washPaint)
    }

    private val colText = 0xFFF2F5FA.toInt()
    private val colDim = 0xFF9AA6C2.toInt()
    private val colAccent = 0xFF6C4DFF.toInt()

    private val catPaintOn = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFEDF1F8.toInt()
        textAlign = Paint.Align.CENTER
        isFakeBoldText = false
    }
    private val catPaintOff = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF7A83A0.toInt()
        textAlign = Paint.Align.CENTER
    }
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFF2F5FA.toInt()
        textAlign = Paint.Align.CENTER
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = colText
        textAlign = Paint.Align.LEFT
        isFakeBoldText = true
        letterSpacing = 0.02f
    }
    private val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = colDim
        textAlign = Paint.Align.LEFT
    }
    private val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val bmpBack = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF0A0F1E.toInt() }
    private val selGlow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = RadialGradient(
            0f, 0f, 1f,
            intArrayOf(0x33FFFFFF.toInt(), 0x00FFFFFF.toInt()),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP,
        )
    }
    private val glowRim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f
        color = 0xB3FFFFFF.toInt()
    }
    private val beamPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeWidth = 2f
    }
    private val beamSoft = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeWidth = 6f
        color = 0x143C4E80.toInt()
    }
    private val horizonPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colAccent }
    private val pillStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f
        color = 0x59FFFFFF.toInt()
    }
    private val pillText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.LEFT
        isFakeBoldText = true
    }

    private var lightTf: Typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
    private var catTf: Typeface = Typeface.create("sans-serif", Typeface.NORMAL)

    private var categories: List<XmbCategory> = emptyList()
    private var itemsByCategory = HashMap<String, List<XmbItem>>()
    private val selByCategory = HashMap<String, Int>()
    private var catIndex = 0

    private var catAnim = 0f
    private val selAnimByCat = HashMap<String, Float>()
    private var pulse = 0f

    private val anchorX = 0.24f

    private val barYf = 0.30f

    private var lastFrame = 0L

    fun setCategories(list: List<XmbCategory>) {
        categories = list
        itemsByCategory.clear()
        selByCategory.clear()
        selAnimByCat.clear()
        catIndex = 0
        catAnim = 0f
        requestLayout()
        invalidate()
    }

    fun setItems(catId: String, items: List<XmbItem>) {
        val prev = selByCategory[catId] ?: 0
        itemsByCategory[catId] = items
        selByCategory[catId] = prev.coerceIn(0, (items.size - 1).coerceAtLeast(0))
        if (!selAnimByCat.containsKey(catId)) {
            selAnimByCat[catId] = (selByCategory[catId] ?: 0).toFloat()
        }
        invalidate()
    }

    fun selectCategory(id: String) {
        val i = categories.indexOfFirst { it.id == id }
        if (i >= 0 && i != catIndex) {
            catIndex = i
            fireSelection(false)
            invalidate()
        }
    }

    fun selectItem(catId: String, itemId: String) {
        val idx = itemsByCategory[catId]?.indexOfFirst { it.id == itemId } ?: return
        selByCategory[catId] = idx
        fireSelection(false)
        invalidate()
    }

    fun selectedCategory(): XmbCategory? = categories.getOrNull(catIndex)
    fun selectedItem(): XmbItem? {
        val c = selectedCategory() ?: return null
        val items = itemsByCategory[c.id] ?: return null
        return items.getOrNull(selByCategory[c.id] ?: 0)
    }

    fun setRunning(on: Boolean) {
        running = on
        if (on) postInvalidateOnAnimation()
    }

    fun moveLeft() = stepCategory(-1)
    fun moveRight() = stepCategory(+1)
    fun moveUp() = stepItem(-1)
    fun moveDown() = stepItem(+1)

    fun activate() {
        val c = selectedCategory() ?: return
        val it = selectedItem() ?: return
        pulse = 1f
        XmbSounds.confirm()
        onItemActivated?.invoke(c, it)
    }

    private fun stepCategory(d: Int) {
        if (categories.isEmpty()) return
        val n = catIndex + d
        if (n < 0 || n >= categories.size) {
            XmbSounds.deny()
            return
        }
        catIndex = n
        XmbSounds.move()
        fireSelection(true)
        invalidate()
    }

    private fun stepItem(d: Int) {
        val c = selectedCategory() ?: return
        val items = itemsByCategory[c.id] ?: return
        if (items.isEmpty()) return
        val cur = selByCategory[c.id] ?: 0
        val n = cur + d
        if (n < 0 || n >= items.size) {
            XmbSounds.deny()
            return
        }
        selByCategory[c.id] = n
        XmbSounds.move()
        fireSelection(true)
        invalidate()
    }

    private fun fireSelection(categoryMoved: Boolean) {
        val c = selectedCategory() ?: return
        if (categoryMoved) onCategorySelected?.invoke(c)
        val it = itemsByCategory[c.id]?.getOrNull(selByCategory[c.id] ?: 0) ?: return
        onItemSelected?.invoke(c, it)
    }

    private fun selCatX(w: Float): Float = w * anchorX
    private fun barY(h: Float): Float = h * barYf
    private fun catSpacing(): Float = sd(88f).toFloat()

    private fun catCenters(w: Float): FloatArray {
        val n = categories.size
        val out = FloatArray(n)
        val sp = catSpacing()
        for (i in 0 until n) out[i] = selCatX(w) + (i - catAnim) * sp
        return out
    }

    private fun itemStep(): Float = sd(62f).toFloat()

    private fun item0Off(): Float = sd(88f).toFloat()

    private fun actionRowOff(): Float = sd(47f).toFloat()

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val now = SystemClock.elapsedRealtime()
        var dt = if (lastFrame != 0L) (now - lastFrame) / 1000f else 0f
        if (dt <= 0f) dt = 0.016f
        if (dt > 0.05f) dt = 0.05f
        lastFrame = now

        val k = 1f - Math.exp(-dt * 14.0).toFloat()
        catAnim += (catIndex - catAnim) * k
        if (abs(catIndex - catAnim) < 0.001f) catAnim = catIndex.toFloat()
        val cat = selectedCategory()
        if (cat != null) {
            val sel = (selByCategory[cat.id] ?: 0).toFloat()
            val sa = selAnimByCat[cat.id]
            if (sa == null) selAnimByCat[cat.id] = sel
            else {
                val v = sa + (sel - sa) * k
                selAnimByCat[cat.id] = if (abs(sel - v) < 0.001f) sel else v
            }
        }
        pulse *= Math.exp(-dt * 5.0).toFloat()
        if (pulse < 0.01f) pulse = 0f

        if (bgMode == Backdrop.MODE_IMAGE && bgBitmap != null) {
            drawWallpaper(canvas, w, h)
        } else {
            if (bgAnim) waveT += dt
            wave.draw(canvas, w, h, waveT)
        }

        val cy = barY(h)

        if (cat != null) drawColumn(canvas, cat, w, h, cy)

        drawHorizon(canvas, w, h, cy)

        drawCategories(canvas, w, h, cy)

        val uiSettled = pulse <= 0f &&
            abs(catIndex - catAnim) < 0.001f &&
            (cat == null || abs(
                (selByCategory[cat.id] ?: 0) - (selAnimByCat[cat.id] ?: 0f)
            ) < 0.002f)
        val backgroundMoves = bgAnim && bgMode == Backdrop.MODE_WAVE
        if (running && (backgroundMoves || !uiSettled)) postInvalidateOnAnimation()
    }

    private fun drawColumn(canvas: Canvas, cat: XmbCategory, w: Float, h: Float, cy: Float) {
        val items = itemsByCategory[cat.id] ?: return
        if (items.isEmpty()) return
        val sel = selByCategory[cat.id] ?: 0
        val sa = selAnimByCat[cat.id] ?: sel.toFloat()
        val colX = selCatX(w)
        val step = itemStep()

        val slide = catAnim - catIndex
        val slideDx = slide * catSpacing() * 0.5f
        val slideAlpha = 1f - minOf(1f, abs(slide)) * 0.65f

        val selHasActions = items.getOrNull(sel)?.actions?.isNotEmpty() == true
        val actionPad = if (selHasActions) actionRowOff() else 0f

        val baseY = cy + item0Off()
        for (idx in items.indices) {
            val off = idx - sa
            if (off < -1.75f || off > 5.4f) continue
            val push = if (actionPad > 0f && off > 0.5f)
                ((off - 0.5f).coerceAtMost(0.5f) / 0.5f) * actionPad else 0f
            val y = baseY + off * step + push
            if (y > h + sd(48f)) continue
            val dist = abs(off)
            val isSel = dist < 0.5f
            val scale =
                if (isSel) 1f + pulse * 0.15f
                else maxOf(0.52f, 1f - dist * 0.115f)
            var alpha =
                if (isSel) 1f
                else maxOf(0.14f, 1f - dist * 0.33f)
            alpha *= slideAlpha
            drawItem(canvas, items[idx], colX + slideDx, y, scale, alpha, isSel, w)
        }
    }

    private fun drawItem(
        canvas: Canvas, item: XmbItem,
        cx: Float, cy: Float, scale: Float, alpha: Float, selected: Boolean,
        w: Float,
    ) {
        val baseR = sd(20f).toFloat()
        val r = baseR * scale

        canvas.save()
        canvas.translate(cx, cy)

        if (selected) {
            selGlow.shader = RadialGradient(
                0f, 0f, r * 3.4f,
                intArrayOf(0x40FFFFFF.toInt(), 0x00FFFFFF.toInt()),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP,
            )
            selGlow.alpha = (255 * alpha).toInt()
            canvas.drawCircle(0f, 0f, r * (3.4f + pulse * 0.5f), selGlow)
        }

        val bmp = item.bitmap
        if (bmp != null) {
            val sw = bmp.width
            val sh = bmp.height
            val side = min(sw, sh).toFloat()
            val src = RectF(
                (sw - side) / 2f, (sh - side) / 2f,
                (sw + side) / 2f, (sh + side) / 2f,
            )
            val dst = RectF(-r * 1.35f, -r * 1.35f, r * 1.35f, r * 1.35f)
            bmpBack.alpha = (255 * alpha).toInt()
            canvas.drawRoundRect(dst, sd(10f).toFloat(), sd(10f).toFloat(), bmpBack)
            bmpPaint.alpha = (255 * alpha).toInt()
            canvas.drawBitmap(bmp, null, dst, bmpPaint)
            if (selected) canvas.drawRoundRect(
                dst, sd(10f).toFloat(), sd(10f).toFloat(),
                glowRim.also { it.alpha = (255 * alpha).toInt() },
            )
        } else {
            iconPaint.textSize = r * 1.5f
            iconPaint.alpha = (255 * alpha).toInt()
            if (Icons.tf(context) != null) iconPaint.typeface = Icons.tf(context)
            val fm = iconPaint.fontMetrics
            canvas.drawText(
                item.glyph, 0f,
                -(fm.ascent + fm.descent) / 2f, iconPaint,
            )
            if (selected) {
                glowRim.alpha = (255 * alpha).toInt()
                canvas.drawCircle(0f, 0f, r * 1.35f, glowRim)
            }
        }

        if (selected) {
            val lx = r * 1.35f + sd(16f)
            val avail = (w * 0.94f - (cx + lx)).coerceAtLeast(sd(60f).toFloat())

            labelPaint.textSize = sd(17.5f).toFloat()
            labelPaint.typeface = Typeface.DEFAULT_BOLD
            labelPaint.color = colText
            labelPaint.alpha = (255 * alpha).toInt()
            canvas.drawText(ellipsize(labelPaint, item.label, avail), lx, -sd(3f).toFloat(), labelPaint)

            if (item.sub.isNotEmpty()) {
                subPaint.textSize = sd(11.5f).toFloat()
                subPaint.typeface = lightTf
                subPaint.color = colDim
                subPaint.alpha = (255 * alpha).toInt()
                canvas.drawText(ellipsize(subPaint, item.sub, avail), lx, sd(14f).toFloat(), subPaint)
            }

            if (item.actions.isNotEmpty()) {
                val rects = layoutActions(item, 0f, 0f)
                for ((i, a) in item.actions.withIndex()) {
                    drawAction(canvas, a, rects[i], alpha)
                }
            }
        }

        canvas.restore()
    }

    private fun drawAction(canvas: Canvas, a: XmbAction, rc: RectF, alpha: Float) {
        if (a.filled) {
            pillPaint.alpha = (255 * alpha).toInt()
            val radius = rc.height() / 2f
            canvas.drawRoundRect(rc, radius, radius, pillPaint)

            iconPaint.textSize = sd(15f).toFloat()
            iconPaint.alpha = (255 * alpha).toInt()
            if (Icons.tf(context) != null) iconPaint.typeface = Icons.tf(context)
            val fm = iconPaint.fontMetrics
            canvas.drawText(
                a.glyph,
                rc.left + sd(12f),
                rc.centerY() - (fm.ascent + fm.descent) / 2f,
                iconPaint,
            )

            pillText.textSize = sd(12.5f).toFloat()
            pillText.alpha = (255 * alpha).toInt()
            pillText.typeface = Typeface.DEFAULT_BOLD
            val tfm = pillText.fontMetrics
            canvas.drawText(
                a.label,
                rc.left + sd(12f) + sd(16f) + sd(6f),
                rc.centerY() - (tfm.ascent + tfm.descent) / 2f,
                pillText,
            )
        } else {
            pillStroke.alpha = (255 * alpha).toInt()
            canvas.drawCircle(rc.centerX(), rc.centerY(), rc.height() / 2f, pillStroke)
            iconPaint.textSize = sd(15f).toFloat()
            iconPaint.alpha = (255 * alpha).toInt()
            if (Icons.tf(context) != null) iconPaint.typeface = Icons.tf(context)
            val fm = iconPaint.fontMetrics
            canvas.drawText(
                a.glyph,
                rc.centerX(),
                rc.centerY() - (fm.ascent + fm.descent) / 2f,
                iconPaint,
            )
        }
    }

    private fun layoutActions(item: XmbItem, colX: Float, iy: Float): List<RectF> {
        val out = mutableListOf<RectF>()
        val r = sd(20f).toFloat()
        var ax = colX + r * 1.35f + sd(16f)
        val ay = iy + actionRowOff()
        for (a in item.actions) {
            val rc: RectF = if (a.filled) {
                pillText.textSize = sd(12.5f).toFloat()
                pillText.typeface = Typeface.DEFAULT_BOLD
                val width = sd(12f) + sd(16f) + sd(6f) +
                    pillText.measureText(a.label) + sd(14f)
                val hh = sd(17f).toFloat()
                RectF(ax, ay - hh, ax + width, ay + hh)
            } else {
                val half = sd(16f).toFloat()
                RectF(ax, ay - half, ax + half * 2f, ay + half)
            }
            out.add(rc)
            ax = rc.right + sd(12f)
        }
        return out
    }

    private fun drawHorizon(canvas: Canvas, w: Float, h: Float, cy: Float) {
        val bandTop = cy + sd(6f)
        val bandBot = cy + sd(64f)
        horizonPaint.shader = LinearGradient(
            0f, bandTop, 0f, bandBot,
            intArrayOf(0x96050A18.toInt(), 0x47050A18.toInt(), 0x00050A18.toInt()),
            floatArrayOf(0f, 0.45f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, bandTop, w, bandBot, horizonPaint)

        beamPaint.shader = LinearGradient(
            0f, 0f, w, 0f,
            intArrayOf(
                0x10FFFFFF.toInt(), 0x33FFFFFF.toInt(), 0x66FFFFFF.toInt(),
                0x33FFFFFF.toInt(), 0x10FFFFFF.toInt(),
            ),
            floatArrayOf(0f, anchorX * 0.55f, anchorX, 0.97f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawLine(0f, cy, w, cy, beamSoft)
        canvas.drawLine(0f, cy, w, cy, beamPaint)
    }

    private fun drawCategories(canvas: Canvas, w: Float, h: Float, cy: Float) {
        val centers = catCenters(w)
        for (i in categories.indices) {
            val c = categories[i]
            val x = centers[i]
            val isSel = i == catIndex
            val dist = abs(i - catIndex)
            val iconSize = if (isSel) sd(46f).toFloat()
            else maxOf(sd(26f).toFloat(), sd(40f).toFloat() - dist * sd(4.5f))
            val alpha = if (isSel) 1f else maxOf(0.34f, 0.68f - dist * 0.13f)

            val save = canvas.save()
            canvas.translate(x, cy)

            if (isSel) {
                selGlow.shader = RadialGradient(
                    0f, 0f, iconSize * 2.4f,
                    intArrayOf(0x2EFFFFFF.toInt(), 0x00FFFFFF.toInt()),
                    floatArrayOf(0f, 1f),
                    Shader.TileMode.CLAMP,
                )
                selGlow.alpha = (255 * (alpha + pulse * 0.5f)).toInt().coerceAtMost(255)
                canvas.drawCircle(0f, 0f, iconSize * (2.4f + pulse * 0.4f), selGlow)
            }

            iconPaint.textSize = iconSize
            iconPaint.alpha = (255 * alpha).toInt()
            if (Icons.tf(context) != null) iconPaint.typeface = Icons.tf(context)
            val fm = iconPaint.fontMetrics
            canvas.drawText(
                c.glyph, 0f,
                -(fm.ascent + fm.descent) / 2f, iconPaint,
            )

            val lp = if (isSel) catPaintOn else catPaintOff
            lp.textSize = if (isSel) sd(13f).toFloat() else sd(11f).toFloat()
            lp.alpha = (255 * alpha).toInt()
            lp.typeface = if (isSel) catTf else lightTf
            canvas.drawText(c.label, 0f, iconSize / 2f + sd(19f), lp)

            canvas.restoreToCount(save)
        }
    }

    private fun ellipsize(p: Paint, s: String, maxW: Float): String {
        if (maxW <= 0f) return ""
        if (p.measureText(s) <= maxW) return s
        var end = s.length
        while (end > 1 && p.measureText(s.substring(0, end) + "\u2026") > maxW) end--
        return s.substring(0, end) + "\u2026"
    }

    private var tapX = 0f
    private var tapY = 0f
    private var tapT = 0L

    private var dragX = 0f
    private var dragY = 0f
    private var lastStepT = 0L

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                tapX = ev.x
                tapY = ev.y
                tapT = SystemClock.uptimeMillis()
                dragX = ev.x
                dragY = ev.y
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val now = SystemClock.uptimeMillis()
                if (now - lastStepT < 110) return true
                val dx = ev.x - dragX
                val dy = ev.y - dragY
                val th = sd(48f)
                if (abs(dx) > abs(dy) && abs(dx) > th) {
                    if (dx < 0) moveRight() else moveLeft()
                    dragX = ev.x; dragY = ev.y; lastStepT = now
                } else if (abs(dy) > th) {
                    if (dy < 0) moveUp() else moveDown()
                    dragX = ev.x; dragY = ev.y; lastStepT = now
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                val dt = SystemClock.uptimeMillis() - tapT
                val dist = abs(ev.x - tapX) + abs(ev.y - tapY)
                if (dt < 400 && dist < Ui.dp(18f)) {
                    handleTap(ev.x, ev.y)
                }
                return true
            }
        }
        return super.onTouchEvent(ev)
    }

    private fun handleTap(x: Float, y: Float) {
        val w = width.toFloat()
        val h = height.toFloat()
        val cy = barY(h)
        val colX = selCatX(w)

        val cat = selectedCategory() ?: return
        val items = itemsByCategory[cat.id] ?: return
        val sel = selByCategory[cat.id] ?: 0
        val iy0 = cy + item0Off()
        val step = itemStep()

        val selItem = items.getOrNull(sel)
        if (selItem != null && selItem.actions.isNotEmpty()) {
            val rects = layoutActions(selItem, colX, iy0)
            for ((i, rc) in rects.withIndex()) {
                if (rc.contains(x, y)) {
                    val a = selItem.actions[i]
                    if (a.id == "play") {
                        activate()
                    } else {
                        pulse = 0.6f
                        XmbSounds.confirm()
                        onItemAction?.invoke(cat, selItem, a.id)
                    }
                    return
                }
            }
        }

        val actionPad = if (selItem?.actions?.isNotEmpty() == true) actionRowOff() else 0f
        for (off in -2..5) {
            val idx = sel + off
            val item = items.getOrNull(idx) ?: continue
            var iy = iy0 + off * step
            if (off >= 1 && actionPad > 0f) iy += actionPad
            val inIcon = abs(x - colX) < sd(44f) && abs(y - iy) < sd(36f)
            val inLabel = off == 0 && x > colX + sd(22f) && x < w * 0.96f &&
                abs(y - iy) < sd(36f)
            if (inIcon || inLabel) {
                if (off == 0) {
                    activate()
                } else {
                    selByCategory[cat.id] = idx
                    XmbSounds.move()
                    fireSelection(false)
                }
                return
            }
        }

        val sp = catSpacing()
        for (i in categories.indices) {
            val cx = colX + (i - catIndex) * sp
            if (abs(x - cx) < sd(46f) && abs(y - cy) < sd(54f)) {
                if (i != catIndex) {
                    catIndex = i
                    XmbSounds.move()
                    fireSelection(true)
                }
                return
            }
        }
    }

    fun handleKey(keyCode: Int): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> { moveLeft(); return true }
            KeyEvent.KEYCODE_DPAD_RIGHT -> { moveRight(); return true }
            KeyEvent.KEYCODE_DPAD_UP -> { moveUp(); return true }
            KeyEvent.KEYCODE_DPAD_DOWN -> { moveDown(); return true }
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_SPACE,
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_BUTTON_A -> {
                activate(); return true
            }
        }
        return false
    }

    override fun onDetachedFromWindow() {
        running = false
        super.onDetachedFromWindow()
    }
}
