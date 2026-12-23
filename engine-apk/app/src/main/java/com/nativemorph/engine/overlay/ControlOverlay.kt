package com.nativemorph.engine.overlay

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.view.inputmethod.EditorInfo
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.widget.EditText
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import com.nativemorph.engine.BrowserGameActivity
import com.nativemorph.engine.Game3Activity
import com.nativemorph.engine.GameActivity
import com.nativemorph.engine.R
import com.nativemorph.engine.core.GameLibrary
import com.nativemorph.engine.core.Layouts
import com.nativemorph.engine.core.Prefs
import com.nativemorph.engine.fps.GameFrameTicker
import com.nativemorph.engine.ui.FpsHud
import com.nativemorph.engine.ui.Icons
import com.nativemorph.engine.ui.IconGlyphs
import com.nativemorph.engine.ui.Ui

class ControlOverlay @JvmOverloads constructor(
    context: Context,
    attrs: android.util.AttributeSet? = null,
) : android.widget.FrameLayout(context, attrs) {
    private var hostActivity: Activity? = null
    private var gameId = ""
    private var engineFlavor = 4
    private lateinit var inj: GameInputInjector

    private var layoutId = Layouts.CLASSIC
    private var layoutView: TouchLayoutView? = null

    private var gearX = 0f
    private var gearY = 0f
    private val gearR = Ui.dp(20f).toFloat()
    private val stripGap: Float get() = gearR * 2.75f
    private fun mouseY(): Float = gearY + stripGap
    private fun rmbY(): Float = gearY + stripGap * 2f
    private fun lmbY(): Float = gearY + stripGap * 3f

    private class HandlePress(val code: Int, val offX: Float, val offY: Float) {
        var moved = false
    }

    private val handlePtrs = HashMap<Int, HandlePress>()

    private var mouseMode = false
    private var cursorX = 0f
    private var cursorY = 0f
    private var lmbHeld = false
    private var rmbHeld = false

    private var padId = -1
    private var padLastX = 0f
    private var padLastY = 0f
    private var padDist = 0f
    private val padConsumed = HashSet<Int>()

    private val gamePointers = HashSet<Int>()

    private var quickPanel: LinearLayout? = null
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())

    private var imeField: EditText? = null
    private var imeButton: TextView? = null
    private var imeGuard = false

    private var recorder: com.nativemorph.engine.core.GameRecorder? = null
    private var recBadge: TextView? = null
    private var recPulse = false
    private val recordingActive: Boolean get() = recorder?.running?.get() == true
    private val imeButtonOn: Boolean get() = imeButton?.visibility == VISIBLE
    private val recTick = object : Runnable {
        override fun run() {
            recPulse = !recPulse
            val b = recBadge ?: return
            b.setTextColor(if (recPulse) 0xFFFF5252.toInt() else 0xFFB71C1C.toInt())
            if (recorder?.running?.get() == true) {
                handler.postDelayed(this, 600)
            }
        }
    }

    private var fpsPill: FpsHud? = null
    private var frameCount = 0L
    private var frameWindowStart = 0L
    private var liveFps = 0
    private val fpsUiTick = object : Runnable {
        override fun run() {
            refreshFpsPill()
            handler.postDelayed(this, 500)
        }
    }
    private val frameListener =
        android.view.Window.OnFrameMetricsAvailableListener { _, _, _ ->
            val now = android.os.SystemClock.elapsedRealtime()
            if (frameWindowStart == 0L) {
                frameWindowStart = now
                frameCount = 0
            }
            frameCount++
            val span = now - frameWindowStart
            if (span >= 500L) {
                liveFps = (frameCount * 1000L / span).toInt()
                frameCount = 0
                frameWindowStart = now
            }
        }

    private val gearBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xCC141926.toInt() }
    private val gearRim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f
        color = 0xFF6C4DFF.toInt()
    }
    private val handleBgOn = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xCC241A4D.toInt() }
    private val handleRimOn = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.5f
        color = 0xFF9C86FF.toInt()
    }
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFEDF0F7.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 2.2f
        strokeCap = Paint.Cap.ROUND
    }
    private val iconFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFEDF0F7.toInt()
        style = Paint.Style.FILL
    }
    private val sideActivePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF9C86FF.toInt()
        style = Paint.Style.FILL
    }
    private val sideIdlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x66FFFFFF.toInt()
        style = Paint.Style.FILL
    }
    private val sideLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF141926.toInt()
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }
    private val cursorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val cursorRim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f
        color = 0xFF6C4DFF.toInt()
    }
    private val cursorShadow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x66000000.toInt() }
    private val cursorPath = Path()

    private val gearIcon = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFEDF0F7.toInt()
        textAlign = Paint.Align.CENTER
    }

    init {
        setWillNotDraw(false)

        val s = Ui.dp(1.55f).toFloat()
        val pts = floatArrayOf(
            0f, 0f, 0f, 16.5f, 3.8f, 12.9f,
            6.2f, 18.3f, 8.7f, 17.2f, 6.3f, 11.9f, 11.5f, 11.9f,
        )
        cursorPath.moveTo(pts[0] * s, pts[1] * s)
        var i = 2
        while (i < pts.size) {
            cursorPath.lineTo(pts[i] * s, pts[i + 1] * s)
            i += 2
        }
        cursorPath.close()
    }

    @SuppressLint("ClickableViewAccessibility")
    fun attach(activity: Activity, id: String, flavor: Int = 4) {
        hostActivity = activity
        gameId = id
        engineFlavor = if (flavor == 3) 3 else if (flavor == 2) 2 else 4
        inj = GameInputInjector(activity)

        val meta = if (engineFlavor == 2) null else GameLibrary.get(context, id)
        layoutId = meta?.layoutOverride ?: Prefs.layout(context)
        applyPrefsFromStore()
        rebuildLayout()
        setupFpsOverlay()

        if (engineFlavor != 2) retryFindEngineView(0)
    }

    @SuppressLint("ClickableViewAccessibility")
    fun attachToView(
        activity: Activity,
        target: android.view.View,
        webKeys: Boolean = true,
        injector: GameInputInjector? = null,
    ) {
        hostActivity = activity
        gameId = ""
        engineFlavor = 2
        inj = injector ?: GameInputInjector(activity)
        inj.attachExplicit(target)
        layoutId = Prefs.layout(context)
        webKeyMode = webKeys
        applyPrefsFromStore()
        rebuildLayout()
        setupFpsOverlay()
    }

    // true -> the target is a web page (browser games want WASD);
    // false -> the target is a desktop machine view (arrows move around)
    private var webKeyMode = true

    fun retarget(target: android.view.View) {
        if (this::inj.isInitialized) inj.attachExplicit(target)
    }

    private fun retryFindEngineView(attempt: Int) {
        handler.postDelayed({
            if (!inj.attach() && attempt < 20) retryFindEngineView(attempt + 1)
        }, 500)
    }

    private fun applyPrefsFromStore() {
        layoutView?.let {
            it.buttonScale = Prefs.buttonScale(context)
            it.buttonAlpha = Prefs.buttonAlpha(context)
            it.haptics = Prefs.haptics(context)
        }
    }

    private fun rebuildLayout() {
        layoutView?.let { removeView(it) }
        layoutView = null
        if (!Prefs.overlayVisuals(context)) {
            invalidate()
            return
        }
        val camStick = Prefs.cameraStick(context)
        layoutView = when (layoutId) {
            Layouts.TWIN -> TwinStickLayout(context, inj)
            Layouts.GESTURE -> GestureLayout(context, inj, camStick, webKeyMode)
            Layouts.CUSTOM -> CustomLayout(context, inj)
            else -> ClassicPadLayout(context, inj, camStick, webKeyMode)
        }
        layoutView?.let { lv ->
            lv.buttonScale = Prefs.buttonScale(context)
            lv.buttonAlpha = Prefs.buttonAlpha(context)
            lv.haptics = Prefs.haptics(context)
            addView(
                lv,
                LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT),
            )
        }
        invalidate()
    }

    private fun setupFpsOverlay() {
        if (fpsPill == null) {
            fpsPill = FpsHud(context).apply {
                visibility = GONE
            }
            addView(
                fpsPill,
                LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                    gravity = Gravity.TOP or Gravity.START
                    leftMargin = Ui.dp(12f)
                    topMargin = Ui.dp(12f)
                },
            )
        }
        frameWindowStart = 0L
        frameCount = 0L
        liveFps = 0
        GameFrameTicker.reset()
        if (engineFlavor == 2) {
            try {
                hostActivity?.window?.addOnFrameMetricsAvailableListener(
                    frameListener, handler,
                )
            } catch (e: Exception) {
            }
        }
        handler.removeCallbacks(fpsUiTick)
        handler.postDelayed(fpsUiTick, 500)
        refreshFpsPill()
    }

    private fun refreshFpsPill() {
        val pill = fpsPill ?: return
        val mode = Prefs.fpsHud(context)
        if (mode == "off" || hostActivity == null || hostActivity!!.isFinishing) {
            pill.visibility = GONE
            return
        }
        pill.visibility = VISIBLE
        pill.setMode(mode)
        val fps = if (engineFlavor == 2) liveFps else GameFrameTicker.sampleFps()
        pill.update(mode, fps, context)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (hostActivity != null && fpsPill != null && engineFlavor == 2) {
            try {
                hostActivity?.window?.addOnFrameMetricsAvailableListener(
                    frameListener, handler,
                )
            } catch (e: Exception) {
            }
        }
    }

    override fun onDetachedFromWindow() {
        stopRecording()
        handler.removeCallbacks(fpsUiTick)
        handler.removeCallbacksAndMessages(null)
        try {
            hostActivity?.window?.removeOnFrameMetricsAvailableListener(frameListener)
        } catch (e: Exception) {
        }
        super.onDetachedFromWindow()
    }

    fun setKeyboardButton(on: Boolean) {
        if (on) {
            ensureImeViews()
            imeButton?.visibility = VISIBLE
        } else {
            imeButton?.visibility = GONE
            closeIme()
        }
    }

    private fun ensureImeViews() {
        if (imeButton != null && imeField != null) return
        val ctx = context
        if (imeField == null) {
            imeField = EditText(ctx).apply {
                alpha = 0.02f
                setBackgroundColor(0x00000000)
                textSize = 10f
                setSingleLine()
                isFocusableInTouchMode = true
                imeOptions = EditorInfo.IME_ACTION_DONE
                addTextChangedListener(object : TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                    override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                    override fun afterTextChanged(s: Editable?) {
                        if (imeGuard) return
                        val text = s?.toString().orEmpty()
                        if (text.isEmpty()) return
                        imeGuard = true
                        inj.commitText(text)
                        setText("")
                        imeGuard = false
                    }
                })
                setOnEditorActionListener { _, actionId, _ ->
                    if (actionId == EditorInfo.IME_ACTION_DONE) {
                        val typed = text.toString()
                        if (typed.isNotEmpty()) {
                            imeGuard = true
                            inj.commitText(typed)
                            setText("")
                            imeGuard = false
                        }
                        inj.key(66, true)
                        inj.key(66, false)
                        closeIme()
                        true
                    } else false
                }
            }
            addView(
                imeField,
                LayoutParams(Ui.dp(1f), Ui.dp(1f)).apply {
                    gravity = Gravity.BOTTOM or Gravity.START
                },
            )
        }
        if (imeButton == null) {
            imeButton = Icons.icon(
                ctx, IconGlyphs.KEYBOARD, 18f, 0xFFFFFFFF.toInt(),
            ).apply {
                val pad = Ui.dp(9f)
                setPadding(pad, pad, pad, pad)
                background = GradientDrawable().apply {
                    setColor(0xCC141926.toInt())
                    shape = GradientDrawable.OVAL
                    setStroke(1, 0x666C4DFF.toInt())
                }
                setOnClickListener { openIme() }
            }
            addView(
                imeButton,
                LayoutParams(Ui.dp(38f), Ui.dp(38f)).apply {
                    gravity = Gravity.BOTTOM or Gravity.END
                    rightMargin = Ui.dp(14f)
                    bottomMargin = Ui.dp(46f)
                },
            )
            imeButton?.visibility = GONE
        }
    }

    private fun openIme() {
        ensureImeViews()
        inj.showSoftwareKeyboard(imeField ?: return)
    }

    private fun closeIme() {
        val field = imeField ?: return
        inj.hideSoftwareKeyboard(field)
    }

    private fun setLayoutLive(id: String) {
        layoutId = id
        Prefs.setLayout(context, id)
        GameLibrary.get(context, gameId)?.let {
            GameLibrary.setLayoutOverride(context, it, null)
        }
        rebuildLayout()
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        val qp = quickPanel
        if (qp != null && qp.visibility == VISIBLE) {
            qp.getLocationInWindow(tmpLoc)
            val l = tmpLoc[0] - Ui.dp(12f)
            val t = tmpLoc[1] - Ui.dp(12f)
            val r = tmpLoc[0] + qp.width + Ui.dp(12f)
            val b = tmpLoc[1] + qp.height + Ui.dp(12f)
            if (ev.rawX >= l && ev.rawX <= r && ev.rawY >= t && ev.rawY <= b) {
                return super.dispatchTouchEvent(ev)
            }
            if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
                hideQuickPanel()
                return true
            }
        }

        // the keyboard button lives above the game surface and would never
        // receive its click: the dispatcher below eats every touch before
        // the button sees one, so a press over the button is handed to the
        // normal view dispatch instead of the game stream
        val kb = imeButton
        if (kb != null && kb.visibility == VISIBLE) {
            kb.getLocationInWindow(tmpLoc)
            val l = tmpLoc[0] - Ui.dp(10f)
            val t = tmpLoc[1] - Ui.dp(10f)
            val r = tmpLoc[0] + kb.width + Ui.dp(10f)
            val b = tmpLoc[1] + kb.height + Ui.dp(10f)
            if (ev.rawX >= l && ev.rawX <= r && ev.rawY >= t && ev.rawY <= b) {
                return super.dispatchTouchEvent(ev)
            }
        }

        handleTouches(ev)
        val stripClaimed = HashSet<Int>(handlePtrs.keys)
        val lv = layoutView
        if (lv != null) lv.feed(ev, stripClaimed)

        val claimed = HashSet<Int>(stripClaimed)
        lv?.boundPointerIds()?.let { claimed.addAll(it) }

        if (mouseMode) {
            touchpad(ev, claimed)
            claimed.addAll(padConsumed)
        } else if (lv is GestureLayout) {
            lv.observe(ev, claimed)
        }

        routeGameStream(ev, claimed)
        return true
    }

    private fun routeGameStream(ev: MotionEvent, claimed: Set<Int>) {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val pid = ev.getPointerId(ev.actionIndex)
                if (pid !in claimed) gamePointers.add(pid)
            }
            MotionEvent.ACTION_CANCEL -> {
                if (gamePointers.isNotEmpty()) {
                    val cancel = TouchSplit.subset(ev, gamePointers)
                    if (cancel != null) {
                        inj.forwardToGame(cancel)
                        if (cancel !== ev) cancel.recycle()
                    }
                }
                gamePointers.clear()
                return
            }
        }
        if (gamePointers.isEmpty()) return

        val split = TouchSplit.subset(ev, gamePointers) ?: return
        inj.forwardToGame(split)
        if (split !== ev) split.recycle()

        if (ev.actionMasked == MotionEvent.ACTION_UP ||
            ev.actionMasked == MotionEvent.ACTION_POINTER_UP
        ) {
            gamePointers.remove(ev.getPointerId(ev.actionIndex))
            if (ev.actionMasked == MotionEvent.ACTION_UP) gamePointers.clear()
        }
    }

    private val tmpLoc = IntArray(2)

    private fun handleAt(x: Float, y: Float): Int {
        val hit = gearR * 2.2f
        if (mouseMode) {
            var dx = x - gearX
            var dy = y - lmbY()
            if (dx * dx + dy * dy <= hit * hit) return HANDLE_LMB
            dx = x - gearX
            dy = y - rmbY()
            if (dx * dx + dy * dy <= hit * hit) return HANDLE_RMB
        }
        var dx = x - gearX
        var dy = y - mouseY()
        if (dx * dx + dy * dy <= hit * hit) return HANDLE_MOUSE
        dx = x - gearX
        dy = y - gearY
        if (dx * dx + dy * dy <= hit * hit) return HANDLE_GEAR
        return -1
    }

    private fun handleTouches(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val i = ev.actionIndex
                val h = handleAt(ev.getX(i), ev.getY(i))
                if (h >= 0) {
                    handlePtrs[ev.getPointerId(i)] =
                        HandlePress(h, gearX - ev.getX(i), gearY - ev.getY(i))
                    when (h) {
                        HANDLE_LMB -> {
                            lmbHeld = true
                            inj.hudTouch("LMB", true, cursorX, cursorY)
                            inj.touchDown(MOUSE_POINTER, cursorX, cursorY)
                            buzz()
                        }
                        HANDLE_RMB -> {
                            rmbHeld = true
                            inj.mouseDown(cursorX, cursorY, secondary = true)
                            buzz()
                        }
                    }
                }
                return h >= 0
            }
            MotionEvent.ACTION_MOVE -> {
                var any = false
                for (i in 0 until ev.pointerCount) {
                    val p = handlePtrs[ev.getPointerId(i)] ?: continue
                    any = true

                    if (p.code == HANDLE_GEAR || p.code == HANDLE_MOUSE) {
                        val nx = ev.getX(i) + p.offX
                        val ny = ev.getY(i) + p.offY
                        if (Math.abs(nx - gearX) > Ui.dp(6f) || Math.abs(ny - gearY) > Ui.dp(6f)) {
                            p.moved = true
                        }
                        clampStrip(nx, ny)
                    }
                }
                if (any) invalidate()
                return any
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_CANCEL -> {
                val i = ev.actionIndex
                val p = handlePtrs.remove(ev.getPointerId(i))
                if (p == null) return handlePtrs.isNotEmpty()
                if (ev.actionMasked == MotionEvent.ACTION_CANCEL) {
                    releaseClicksIfHeld()
                    return true
                }
                when (p.code) {
                    HANDLE_GEAR -> if (!p.moved) toggleQuickPanel()
                    HANDLE_MOUSE -> if (!p.moved) setMouseMode(!mouseMode)
                    HANDLE_LMB -> releaseLeftIfHeld()
                    HANDLE_RMB -> releaseRightIfHeld()
                }
                return true
            }
        }
        return handlePtrs.isNotEmpty()
    }

    private fun releaseLeftIfHeld() {
        if (lmbHeld) {
            lmbHeld = false
            inj.hudTouch("LMB", false)
            inj.touchUp(MOUSE_POINTER, cursorX, cursorY)
            buzz()
        }
    }

    private fun releaseRightIfHeld() {
        if (rmbHeld) {
            rmbHeld = false
            inj.mouseUp(cursorX, cursorY, secondary = true)
            buzz()
        }
    }

    private fun releaseClicksIfHeld() {
        releaseLeftIfHeld()
        releaseRightIfHeld()
    }

    private fun clampStrip(nx: Float, ny: Float) {
        val bottomExtra = if (mouseMode) stripGap * 3f else stripGap
        gearX = nx.coerceIn(gearR, width - gearR)
        gearY = ny.coerceIn(
            gearR + Ui.dp(24f),
            (height - gearR - bottomExtra).coerceAtLeast(gearR * 2f),
        )
    }

    private fun setMouseMode(on: Boolean) {
        if (mouseMode == on) return
        mouseMode = on
        buzz()
        if (on) {
            cursorX = width * 0.5f
            cursorY = height * 0.42f
            inj.mouseMove(cursorX, cursorY)
        } else {
            releaseClicksIfHeld()
        }
        clampStrip(gearX, gearY)
        invalidate()
    }

    private fun moveCursor(dx: Float, dy: Float) {
        cursorX = (cursorX + dx).coerceIn(2f, (width - 2f).coerceAtLeast(4f))
        cursorY = (cursorY + dy).coerceIn(2f, (height - 2f).coerceAtLeast(4f))

        if (lmbHeld) {
            inj.touchMove(MOUSE_POINTER, cursorX, cursorY)
        } else if (rmbHeld) {
            inj.mouseMove(cursorX, cursorY, MotionEvent.BUTTON_SECONDARY)
        } else {
            inj.mouseMove(cursorX, cursorY)
        }
        invalidate()
    }

    private fun touchpad(ev: MotionEvent, skip: Set<Int>) {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val i = ev.actionIndex
                val pid = ev.getPointerId(i)
                if (pid in skip) return
                padConsumed.add(pid)
                if (padId == -1) {
                    padId = pid
                    padLastX = ev.getX(i)
                    padLastY = ev.getY(i)
                    padDist = 0f
                }
            }
            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until ev.pointerCount) {
                    if (ev.getPointerId(i) != padId) continue
                    val dx = ev.getX(i) - padLastX
                    val dy = ev.getY(i) - padLastY
                    padLastX = ev.getX(i)
                    padLastY = ev.getY(i)
                    padDist += Math.abs(dx) + Math.abs(dy)

                    moveCursor(dx * 1.5f, dy * 1.5f)
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val i = ev.actionIndex
                val id = ev.getPointerId(i)
                if (id == padId) {
                    if (padDist < Ui.dp(10f) && !lmbHeld && !rmbHeld) {
                        inj.touchDown(MOUSE_POINTER, cursorX, cursorY)
                        inj.touchUp(MOUSE_POINTER, cursorX, cursorY)
                        buzz()
                    }
                    padId = -1
                }
                padConsumed.remove(id)
                if (ev.actionMasked == MotionEvent.ACTION_UP) {
                    padConsumed.clear()
                    padId = -1
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                padConsumed.clear()
                padId = -1
            }
        }
    }

    private fun buzz() {
        if (Prefs.haptics(context)) inj.vibrate(12)
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        if (gearX == 0f && gearY == 0f && w > 0) {
            gearX = w - gearR * 1.9f
            gearY = gearR * 1.9f + Ui.dp(24f)
        }
        if (cursorX == 0f && cursorY == 0f && w > 0) {
            cursorX = w * 0.5f
            cursorY = h * 0.42f
        }
        clampStrip(gearX, gearY)
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)

        canvas.drawCircle(gearX, gearY, gearR, gearBg)
        canvas.drawCircle(gearX, gearY, gearR, gearRim)
        if (gearIcon.typeface == null)
            gearIcon.typeface = Icons.tf(context)
        gearIcon.textSize = gearR * 1.15f
        val fm = gearIcon.fontMetrics
        val ty = gearY - (fm.ascent + fm.descent) / 2f
        canvas.drawText(IconGlyphs.SETTINGS, gearX, ty, gearIcon)

        drawMouseHandle(canvas, gearX, mouseY())
        if (mouseMode) {
            drawMouseButton(canvas, gearX, rmbY(), right = true)
            drawMouseButton(canvas, gearX, lmbY(), right = false)

            drawCursor(canvas)
        }
    }

    private fun drawMouseHandle(c: Canvas, cx: Float, cy: Float) {
        val r = gearR * 0.92f
        c.drawCircle(cx, cy, r, if (mouseMode) handleBgOn else gearBg)
        c.drawCircle(cx, cy, r, if (mouseMode) handleRimOn else gearRim)

        val bw = r * 0.62f
        val bh = r * 0.95f
        val rect = RectF(cx - bw, cy - bh, cx + bw, cy + bh)
        c.drawRoundRect(rect, bw, bw, iconPaint)
        c.drawLine(cx, cy - bh, cx, cy - bh * 0.15f, iconPaint)
        c.drawLine(cx - bw, cy - bh * 0.15f, cx + bw, cy - bh * 0.15f, iconPaint)
        c.drawCircle(cx, cy - bh * 0.58f, r * 0.10f, iconFillPaint)
    }

    private fun drawMouseButton(c: Canvas, cx: Float, cy: Float, right: Boolean) {
        val pressed = if (right) rmbHeld else lmbHeld
        val r = if (right) gearR * 0.92f else gearR * 1.02f
        c.drawCircle(cx, cy, r, if (pressed) handleBgOn else gearBg)
        c.drawCircle(cx, cy, r, if (pressed) handleRimOn else gearRim)

        val bw = r * 0.66f
        val bh = r * 0.92f
        val top = cy - bh
        val body = RectF(cx - bw, top, cx + bw, cy + bh)
        c.drawRoundRect(body, bw * 0.9f, bw * 0.9f, iconPaint)
        c.drawLine(cx, top, cx, top + bh * 1.9f, iconPaint)
        c.drawLine(cx - bw, top, cx + bw, top, iconPaint)

        val half = RectF(
            if (right) cx else cx - bw,
            top,
            if (right) cx + bw else cx,
            top + bh * 1.9f,
        )
        c.save()
        c.clipPath(Path().apply {
            addRoundRect(body, bw * 0.9f, bw * 0.9f, Path.Direction.CW)
        })
        c.drawRect(half, if (pressed) sideActivePaint else sideIdlePaint)
        c.restore()

        sideLabelPaint.textSize = r * 0.42f
        sideLabelPaint.color =
            if (pressed) 0xFF141926.toInt() else 0xFFEDF0F7.toInt()
        val lx = if (right) cx + bw * 0.5f else cx - bw * 0.5f
        val lfm = sideLabelPaint.fontMetrics
        c.drawText(
            if (right) "R" else "L", lx,
            top + bh * 0.95f - (lfm.ascent + lfm.descent) / 2f,
            sideLabelPaint,
        )
    }

    private fun drawCursor(c: Canvas) {
        val ox = Ui.dp(1.2f).toFloat()
        c.save()
        c.translate(cursorX, cursorY)

        c.save()
        c.translate(ox, ox)
        c.drawPath(cursorPath, cursorShadow)
        c.restore()
        c.drawPath(cursorPath, cursorPaint)
        c.drawPath(cursorPath, cursorRim)
        c.restore()
    }

    private fun toggleQuickPanel() {
        if (quickPanel?.visibility == VISIBLE) hideQuickPanel() else showQuickPanel()
    }

    fun isRecording(): Boolean = recorder?.running?.get() == true

    private val REC_PERMISSION_REQUEST = 9101
    private val REC_PROJECTION_REQUEST = 9102
    private var recStarting = false

    fun startRecording() {
        if (recorder?.running?.get() == true) return
        if (recStarting) return
        val act = hostActivity ?: return
        if (!com.nativemorph.engine.core.GameRecorder.supported()) {
            toastRecordingUnsupported()
            return
        }
        recStarting = true
        val wantAudio = Prefs.recordAudio(context) &&
            android.os.Build.VERSION.SDK_INT >= 29
        if (wantAudio &&
            androidx.core.content.ContextCompat.checkSelfPermission(
                context, android.Manifest.permission.RECORD_AUDIO,
            ) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            if (act is androidx.core.app.ActivityCompat.OnRequestPermissionsResultCallback) {
            }
            androidx.core.app.ActivityCompat.requestPermissions(
                act, arrayOf(android.Manifest.permission.RECORD_AUDIO), REC_PERMISSION_REQUEST,
            )
            return
        }
        if (wantAudio) {
            askProjection(act)
        } else {
            recStarting = false
            beginRecording(null)
        }
    }

    private fun askProjection(act: Activity) {
        val mpm = act.getSystemService(Context.MEDIA_PROJECTION_SERVICE)
            as android.media.projection.MediaProjectionManager
        androidx.core.app.ActivityCompat.startActivityForResult(
            act, mpm.createScreenCaptureIntent(), REC_PROJECTION_REQUEST, null,
        )
    }

    fun onRecordPermissionResult(requestCode: Int, grantResults: IntArray) {
        if (requestCode != REC_PERMISSION_REQUEST) return
        val granted = grantResults.isNotEmpty() &&
            grantResults[0] == android.content.pm.PackageManager.PERMISSION_GRANTED
        val act = hostActivity
        recStarting = false
        if (!granted || act == null) {
            beginRecording(null)
        } else {
            askProjection(act)
        }
    }

    fun onRecordProjectionResult(resultCode: Int, data: Intent?) {
        recStarting = false
        if (data == null || resultCode != Activity.RESULT_OK) {
            beginRecording(null)
            return
        }
        val act = hostActivity ?: return
        com.nativemorph.engine.core.RecordingService.launch(act, resultCode, data)
        Thread {
            val proj = com.nativemorph.engine.core.RecordingService.awaitProjection(
                com.nativemorph.engine.core.RecordingService.START_TIMEOUT_MS,
            )
            post { beginRecording(proj) }
        }.start()
    }

    private fun toastRecordingUnsupported() {
        android.widget.Toast.makeText(
            context,
            "Screen recording is not supported on this device",
            android.widget.Toast.LENGTH_SHORT,
        ).show()
    }

    private fun beginRecording(proj: android.media.projection.MediaProjection?) {
        if (recorder?.running?.get() == true) return
        if (hostActivity == null) return
        val rec = recorder ?: com.nativemorph.engine.core.GameRecorder(hostActivity!!).also {
            recorder = it
        }
        rec.hudEnabled = Prefs.recordHud(context)
        rec.audioEnabled = Prefs.recordAudio(context) &&
            android.os.Build.VERSION.SDK_INT >= 29
        rec.projection = proj
        if (rec.audioEnabled && proj == null) rec.audioEnabled = false
        rec.onSaved = { f ->
            post {
                android.widget.Toast.makeText(
                    context,
                    "Recording saved: ${f.name}",
                    android.widget.Toast.LENGTH_LONG,
                ).show()
            }
        }
        rec.onFailed = {
            post {
                if (rec.audioEnabled) {
                    toastRecordingUnsupported()
                } else {
                    toastRecordingUnsupported()
                }
            }
        }
        rec.hidePlayerHud = {
            if (quickPanel?.visibility == VISIBLE) quickPanel?.visibility = INVISIBLE
            recBadge?.visibility = INVISIBLE
            fpsPill?.visibility = INVISIBLE
            imeButton?.visibility = INVISIBLE
            imeField?.visibility = INVISIBLE
            visibility = GONE
        }
        rec.showPlayerHud = {
            visibility = VISIBLE
            if (quickPanel?.visibility == INVISIBLE) quickPanel?.visibility = VISIBLE
            if (recordingActive) recBadge?.visibility = VISIBLE
            if (imeButtonOn) imeButton?.visibility = VISIBLE
            imeField?.visibility = VISIBLE
            refreshFpsPill()
        }
        if (rec.start()) {
            inj.hud = if (rec.hudEnabled) rec.hud else null
            ensureRecBadge()
            recBadge?.visibility = VISIBLE
            recPulse = false
            handler.removeCallbacks(recTick)
            handler.postDelayed(recTick, 600)
            hideQuickPanel()
        } else {
            if (proj != null) {
                com.nativemorph.engine.core.RecordingService.stopProjection()
                val act = hostActivity
                if (act != null) {
                    act.startService(
                        Intent(act, com.nativemorph.engine.core.RecordingService::class.java)
                            .setAction(com.nativemorph.engine.core.RecordingService.ACTION_STOP),
                    )
                }
            }
        }
    }

    fun stopRecording() {
        val rec = recorder ?: return
        if (!rec.running.get()) return
        inj.hud = null
        recBadge?.visibility = GONE
        handler.removeCallbacks(recTick)
        rec.stop()
        val act = hostActivity
        if (act != null) {
            com.nativemorph.engine.core.RecordingService.stopProjection()
            try {
                act.startService(
                    Intent(
                        act,
                        com.nativemorph.engine.core.RecordingService::class.java,
                    ).setAction(com.nativemorph.engine.core.RecordingService.ACTION_STOP),
                )
            } catch (e: Exception) {
            }
        }
    }

    private fun ensureRecBadge() {
        if (recBadge != null) return
        recBadge = TextView(context).apply {
            text = "REC"
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setTextColor(0xFFFF5252.toInt())
            setPadding(Ui.dp(10f), Ui.dp(4f), Ui.dp(10f), Ui.dp(4f))
            background = GradientDrawable().apply {
                setColor(0x99111418.toInt())
                cornerRadius = Ui.dp(12f).toFloat()
                setStroke(1, 0x55FF5252.toInt())
            }
        }
        addView(
            recBadge,
            LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                gravity = Gravity.TOP or Gravity.START
                leftMargin = Ui.dp(14f)
                topMargin = Ui.dp(44f)
            },
        )
        recBadge?.visibility = GONE
    }

    private fun hideQuickPanel() {
        quickPanel?.visibility = GONE
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun showQuickPanel() {
        val qp = quickPanel ?: buildQuickPanel().also { quickPanel = it }
        qp.visibility = VISIBLE
        qp.requestLayout()
    }

    private fun buildQuickPanel(): LinearLayout {
        val ctx = context
        val panel = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(Ui.dp(16f), Ui.dp(14f), Ui.dp(16f), Ui.dp(14f))
            background = GradientDrawable().apply {
                setColor(0xF2141926.toInt())
                cornerRadius = Ui.dp(16f).toFloat()
                setStroke(1, Ui.color(ctx, R.color.stroke))
            }
        }

        val title = TextView(ctx).apply {
            text = "Overlay Controls"
            textSize = 16f
            setTextColor(Ui.color(ctx, R.color.text_primary))
            typeface = Typeface.DEFAULT_BOLD
        }
        panel.addView(title)
        panel.addView(
            TextView(ctx).apply {
                text = "Applies instantly, above any game"
                textSize = 11f
                setTextColor(Ui.color(ctx, R.color.text_secondary))
                setPadding(0, Ui.dp(2f), 0, Ui.dp(8f))
            }
        )

        val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        for (id in Layouts.all) {
            val b = Button(ctx).apply {
                text = Layouts.label(id)
                textSize = 11f
                setTextColor(
                    if (id == layoutId) 0xFFFFFFFF.toInt() else Ui.color(ctx, R.color.text_secondary)
                )
                background = GradientDrawable().apply {
                    setColor(
                        if (id == layoutId) Ui.color(ctx, R.color.accent)
                        else Ui.color(ctx, R.color.bg_card)
                    )
                    cornerRadius = Ui.dp(10f).toFloat()
                }
                setOnClickListener { setLayoutLive(id); refreshPanelSelection(); }
                tag = id
            }
            row.addView(
                b,
                LinearLayout.LayoutParams(0, Ui.dp(40f), 1f).also { m ->
                    m.setMargins(Ui.dp(3f), 0, Ui.dp(3f), 0)
                },
            )
        }
        panel.addView(row)

        fun label(text: String): TextView = TextView(ctx).apply {
            this.text = text
            textSize = 12f
            setTextColor(Ui.color(ctx, R.color.text_secondary))
            setPadding(0, Ui.dp(12f), 0, Ui.dp(2f))
        }

        panel.addView(label("Button size"))
        panel.addView(SeekBar(ctx).apply {
            max = 140
            min = 70
            progress = (Prefs.buttonScale(ctx) * 100).toInt()
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, v: Int, fromUser: Boolean) {
                    if (!fromUser) return
                    Prefs.setButtonScale(ctx, v / 100f)
                    layoutView?.buttonScale = v / 100f
                    layoutView?.requestLayout()
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        })

        panel.addView(label("Button visibility"))
        panel.addView(SeekBar(ctx).apply {
            max = 100
            min = 30
            progress = (Prefs.buttonAlpha(ctx) * 100).toInt()
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, v: Int, fromUser: Boolean) {
                    if (!fromUser) return
                    Prefs.setButtonAlpha(ctx, v / 100f)
                    layoutView?.buttonAlpha = v / 100f
                    layoutView?.invalidate()
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        })

        panel.addView(switchRow("Camera stick", Prefs.cameraStick(ctx)) { on ->
            Prefs.setCameraStick(ctx, on)
            rebuildLayout()
        })

        panel.addView(switchRow("Show buttons", Prefs.overlayVisuals(ctx)) { on ->
            Prefs.setOverlayVisuals(ctx, on)
            rebuildLayout()
        })

        panel.addView(switchRow("Mouse cursor", mouseMode) { on ->
            setMouseMode(on)
        })

        panel.addView(switchRow("Keyboard button", imeButton?.visibility == VISIBLE) { on ->
            setKeyboardButton(on)
        })

        panel.addView(switchRow("Record screen", recorder?.running?.get() == true) { on ->
            if (on) startRecording() else stopRecording()
        })

        panel.addView(switchRow(
            "Show pressed buttons in recordings",
            Prefs.recordHud(context),
        ) { on ->
            Prefs.setRecordHud(context, on)
            recorder?.hudEnabled = on
        })

        if (engineFlavor == 2 && webKeyMode) {
            panel.addView(
                Button(ctx).apply {
                    text = "Address bar"
                    setTextColor(0xFFFFFFFF.toInt())
                    background = GradientDrawable().apply {
                        setColor(0xFF2A3244.toInt())
                        cornerRadius = Ui.dp(10f).toFloat()
                    }
                    setOnClickListener {
                        hideQuickPanel()
                        (context as? BrowserGameActivity)?.openUrlBar()
                    }
                },
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(42f)
                ).also { it.topMargin = Ui.dp(8f) },
            )
        }

        val actions = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        if (engineFlavor == 2 && webKeyMode) {
            actions.addView(
                Button(ctx).apply {
                    text = "Reload"
                    setTextColor(0xFFFFFFFF.toInt())
                    background = GradientDrawable().apply {
                        setColor(Ui.color(ctx, R.color.accent))
                        cornerRadius = Ui.dp(10f).toFloat()
                    }
                    setOnClickListener { (context as? BrowserGameActivity)?.reloadPage() }
                },
                LinearLayout.LayoutParams(0, Ui.dp(42f), 1f).also { it.setMargins(0, 0, Ui.dp(4f), 0) },
            )
            actions.addView(
                Button(ctx).apply {
                    text = "Back"
                    setTextColor(0xFFFFFFFF.toInt())
                    background = GradientDrawable().apply {
                        setColor(0xFF2A3244.toInt())
                        cornerRadius = Ui.dp(10f).toFloat()
                    }
                    setOnClickListener { (context as? BrowserGameActivity)?.goBackPage() }
                },
                LinearLayout.LayoutParams(0, Ui.dp(42f), 1f).also { it.setMargins(Ui.dp(4f), 0, 0, Ui.dp(4f)) },
            )
        } else {
            actions.addView(
                Button(ctx).apply {
                    text = "Restart"
                    setTextColor(0xFFFFFFFF.toInt())
                    background = GradientDrawable().apply {
                        setColor(Ui.color(ctx, R.color.accent))
                        cornerRadius = Ui.dp(10f).toFloat()
                    }
                    setOnClickListener {
                        val act = hostActivity ?: return@setOnClickListener
                        GameActivity.restartGame(act, gameId, engineFlavor == 3)
                    }
                },
                LinearLayout.LayoutParams(0, Ui.dp(42f), 1f).also { it.setMargins(0, 0, Ui.dp(4f), 0) },
            )
        }
        actions.addView(
            Button(ctx).apply {
                text = if (engineFlavor == 2) "Exit" else "Exit game"
                setTextColor(0xFFFFFFFF.toInt())
                background = GradientDrawable().apply {
                    setColor(0xFF2A3244.toInt())
                    cornerRadius = Ui.dp(10f).toFloat()
                }
                setOnClickListener {
                    val act = hostActivity ?: return@setOnClickListener
                    if (engineFlavor == 2) {
                        act.finish()
                    } else {
                        GameActivity.killGameProcess(act, gameId)
                    }
                }
            },
            LinearLayout.LayoutParams(0, Ui.dp(42f), 1f).also { it.setMargins(Ui.dp(4f), 0, 0, 0) },
        )
        panel.addView(
            actions,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).also {
                it.topMargin = Ui.dp(14f)
            },
        )

        val lp = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
        lp.gravity = Gravity.END or Gravity.CENTER_VERTICAL
        lp.rightMargin = Ui.dp(16f)
        addView(panel, lp)
        return panel
    }

    private fun switchRow(text: String, checked: Boolean, onChange: (Boolean) -> Unit): View {
        val ctx = context
        return LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, Ui.dp(10f), 0, 0)
            addView(
                TextView(ctx).apply {
                    this.text = text
                    textSize = 13f
                    setTextColor(Ui.color(ctx, R.color.text_primary))
                    layoutParams = LinearLayout.LayoutParams(
                        0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }
            )
            addView(
                Switch(ctx).apply {
                    isChecked = checked
                    setOnCheckedChangeListener { _, c -> onChange(c) }
                }
            )
        }
    }

    private fun refreshPanelSelection() {
        val qp = quickPanel ?: return
        val row = qp.getChildAt(2)
        if (row is LinearLayout) {
            for (b in (0 until row.childCount).map { row.getChildAt(it) }) {
                if (b is Button) {
                    val id = b.tag as? String ?: continue
                    b.setTextColor(
                        if (id == layoutId) 0xFFFFFFFF.toInt()
                        else Ui.color(context, R.color.text_secondary)
                    )
                    (b.background as? GradientDrawable)?.setColor(
                        if (id == layoutId) Ui.color(context, R.color.accent)
                        else Ui.color(context, R.color.bg_card)
                    )
                }
            }
        }
    }

    companion object {
        private const val HANDLE_GEAR = 0
        private const val HANDLE_MOUSE = 1
        private const val HANDLE_RMB = 2
        private const val HANDLE_LMB = 3

        private const val MOUSE_POINTER = 0
    }
}

private object TouchSplit {
    fun subset(ev: MotionEvent, include: Set<Int>): MotionEvent? {
        val n = ev.pointerCount
        var includedCount = 0
        for (i in 0 until n) if (ev.getPointerId(i) in include) includedCount++
        if (includedCount == 0) return null
        if (includedCount == n) return ev

        val props = ArrayList<MotionEvent.PointerProperties>(includedCount)
        val coords = ArrayList<MotionEvent.PointerCoords>(includedCount)
        for (i in 0 until n) {
            if (ev.getPointerId(i) !in include) continue
            props.add(MotionEvent.PointerProperties().apply {
                id = ev.getPointerId(i)
                toolType = ev.getToolType(i)
            })
            coords.add(MotionEvent.PointerCoords().apply { ev.getPointerCoords(i, this) })
        }

        val actionPid = ev.getPointerId(ev.actionIndex)
        var apos = -1
        for (k in props.indices) if (props[k].id == actionPid) { apos = k; break }

        val newAction = when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP,
            MotionEvent.ACTION_CANCEL -> ev.actionMasked
            MotionEvent.ACTION_POINTER_DOWN ->
                if (apos >= 0) {
                    if (props.size == 1) MotionEvent.ACTION_DOWN
                    else MotionEvent.ACTION_POINTER_DOWN or
                        (apos shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
                } else MotionEvent.ACTION_MOVE
            MotionEvent.ACTION_POINTER_UP ->
                if (apos >= 0) {
                    if (props.size == 1) MotionEvent.ACTION_UP
                    else MotionEvent.ACTION_POINTER_UP or
                        (apos shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
                } else MotionEvent.ACTION_MOVE
            else -> return null
        }

        return MotionEvent.obtain(
            ev.downTime, ev.eventTime, newAction,
            props.size, props.toTypedArray(), coords.toTypedArray(),
            ev.metaState, ev.buttonState, ev.xPrecision, ev.yPrecision,
            ev.deviceId, ev.edgeFlags, ev.source, ev.flags,
        )
    }
}
