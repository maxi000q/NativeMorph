package com.nativemorph.engine

import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import com.nativemorph.engine.core.Gpu
import com.nativemorph.engine.core.L10n
import com.nativemorph.engine.core.Layouts
import com.nativemorph.engine.core.Prefs
import com.nativemorph.engine.core.Profiles
import com.nativemorph.engine.core.UpdateChecker
import com.nativemorph.engine.ui.AuroraBackground
import com.nativemorph.engine.ui.Backdrop
import com.nativemorph.engine.ui.IconGlyphs
import com.nativemorph.engine.ui.Icons
import com.nativemorph.engine.ui.NmDialog
import com.nativemorph.engine.ui.Ui

class SettingsActivity : ComponentActivity() {
    private var aurora: AuroraBackground? = null

    private val accent = 0xFF6C4DFF.toInt()
    private val accentSoft = 0xFF9C86FF.toInt()
    private val textPrimary = 0xFFEDF0F7.toInt()
    private val textSecondary = 0xFF9AA3B5.toInt()
    private val cardBg = 0xF0131725.toInt()
    private val cardStroke = 0xFF232B3D.toInt()

    private val bgPresets = listOf(
        0xFF6C4DFF.toInt(), 0xFF3D7BFF.toInt(), 0xFF00B8D9.toInt(),
        0xFF00C2A8.toInt(), 0xFF3DDC97.toInt(), 0xFF9BD32E.toInt(),
        0xFFFFB454.toInt(), 0xFFFF7A45.toInt(), 0xFFFF5C77.toInt(),
        0xFFFF5CA8.toInt(), 0xFFC86DFF.toInt(), 0xFF8FA3FF.toInt(),
    )

    private lateinit var bgCard: LinearLayout

    private val pickWallpaper =
        registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            if (uri != null) showWallpaperConfirm(uri)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Ui.immersive(this)

        val root = android.widget.FrameLayout(this)

        aurora = AuroraBackground(this)
        root.addView(
            aurora,
            android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
            ),
        )

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(Ui.dp(10f), Ui.dp(14f), Ui.dp(18f), Ui.dp(4f))
        }
        header.addView(Icons.icon(this, IconGlyphs.ARROW_BACK, 22f, textPrimary).apply {
            val p = Ui.dp(12f)
            setPadding(p, p, p, p)
            isClickable = true
            background = GradientDrawable().apply {
                setColor(0x22FFFFFF.toInt())
                cornerRadius = Ui.dp(12f).toFloat()
            }
            setOnClickListener { finish() }
        })
        header.addView(
            TextView(this).apply {
                text = getString(R.string.settings)
                setTextColor(textPrimary)
                textSize = 20f
                typeface = Typeface.DEFAULT_BOLD
            },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = Ui.dp(12f)
            },
        )
        col.addView(header)

        val scroll = android.widget.ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
        }
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(Ui.dp(18f), Ui.dp(6f), Ui.dp(18f), Ui.dp(28f))
        }
        scroll.addView(body)
        col.addView(
            scroll,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f,
            ),
        )
        root.addView(
            col,
            android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
            ),
        )

        val t = L10n.strings(this)
        buildGeneral(body, t)
        buildPerformance(body, t)
        buildControls(body, t)
        buildCamera(body, t)
        buildBackground(body, t)
        buildGraphics(body, t)
        buildAbout(body)

        setContentView(root)
    }

    private fun section(body: LinearLayout, glyph: String, title: String) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(Ui.dp(4f), Ui.dp(22f), Ui.dp(4f), Ui.dp(8f))
        }
        row.addView(
            Icons.icon(this, glyph, 15f, accentSoft).apply {
                val p = Ui.dp(7f)
                setPadding(p, p, p, p)
                background = GradientDrawable().apply {
                    setColor(0x2E6C4DFF.toInt())
                    cornerRadius = Ui.dp(9f).toFloat()
                }
            },
        )
        row.addView(
            TextView(this).apply {
                text = title
                setTextColor(accentSoft)
                textSize = 12f
                typeface = Typeface.DEFAULT_BOLD
                letterSpacing = 0.14f
            },
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { marginStart = Ui.dp(10f) },
        )
        body.addView(row)
    }

    private fun card(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(Ui.dp(16f), Ui.dp(6f), Ui.dp(16f), Ui.dp(12f))
        background = GradientDrawable().apply {
            setColor(cardBg)
            cornerRadius = Ui.dp(16f).toFloat()
            setStroke(1, cardStroke)
        }
    }

    private fun rowTitle(text: String, bold: Boolean = false): TextView =
        TextView(this).apply {
            this.text = text
            setTextColor(if (bold) textPrimary else textSecondary)
            textSize = if (bold) 15f else 12.5f
            if (bold) typeface = Typeface.DEFAULT_BOLD
            setLineSpacing(0f, 1.25f)
        }

    private fun rowLabel(text: String): TextView = TextView(this).apply {
        this.text = text
        setTextColor(textPrimary)
        textSize = 14.5f
        typeface = Typeface.DEFAULT_BOLD
    }

    private fun description(text: String): TextView = TextView(this).apply {
        this.text = text
        setTextColor(textSecondary)
        textSize = 12f
        setLineSpacing(0f, 1.3f)
    }

    private fun segmented(
        options: List<Pair<String, String>>,
        selected: String,
        textSizeVal: Float = 12.5f,
        onSelect: (String) -> Unit,
    ): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, Ui.dp(6f), 0, Ui.dp(2f))
        }
        val buttons = HashMap<String, TextView>()
        fun refresh(sel: String) {
            buttons.forEach { (key, btn) ->
                val on = key == sel
                btn.setTextColor(if (on) 0xFFFFFFFF.toInt() else textSecondary)
                (btn.background as? GradientDrawable)?.setColor(
                    if (on) accent else 0x14FFFFFF
                )
            }
        }
        for ((key, label) in options) {
            val btn = TextView(this).apply {
                text = label
                textSize = textSizeVal
                gravity = Gravity.CENTER
                typeface = Typeface.DEFAULT_BOLD
                setPadding(Ui.dp(2f), Ui.dp(13f), Ui.dp(2f), Ui.dp(13f))
                isClickable = true
                background = GradientDrawable().apply {
                    setColor(0x14FFFFFF.toInt())
                    cornerRadius = Ui.dp(12f).toFloat()
                }
                setOnClickListener { onSelect(key); refresh(key) }
                layoutParams = LinearLayout.LayoutParams(0, Ui.dp(44f), 1f).also {
                    it.setMargins(Ui.dp(3f), 0, Ui.dp(3f), 0)
                }
            }
            buttons[key] = btn
            row.addView(btn)
        }
        refresh(selected)
        return row
    }

    private fun selectRow(
        title: String,
        desc: String,
        selected: Boolean,
        onClick: () -> Unit,
    ): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(Ui.dp(2f), Ui.dp(10f), Ui.dp(2f), Ui.dp(10f))
            isClickable = true
            setOnClickListener { onClick() }
        }
        row.addView(
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                addView(rowLabel(title))
                val d = description(desc)
                d.setPadding(0, Ui.dp(2f), 0, 0)
                addView(d)
            },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
        )
        row.addView(
            Icons.icon(this, IconGlyphs.CHECK_CIRCLE, 21f, if (selected) accentSoft else 0x339AA3B5.toInt()),
        )
        row.alpha = if (selected) 1f else 0.92f
        return row
    }

    private fun linkRow(
        title: String,
        desc: String,
        glyph: String = IconGlyphs.TOUCH_APP,
        onClick: () -> Unit,
    ): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(Ui.dp(12f), Ui.dp(12f), Ui.dp(12f), Ui.dp(12f))
            isClickable = true
            background = GradientDrawable().apply {
                setColor(0x14FFFFFF.toInt())
                cornerRadius = Ui.dp(13f).toFloat()
                setStroke(1, 0x2E6C4DFF.toInt())
            }
            setOnClickListener { onClick() }
        }
        row.addView(Icons.icon(this, glyph, 24f, accentSoft))
        row.addView(
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                addView(rowLabel(title))
                addView(description(desc))
            },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = Ui.dp(12f)
            },
        )
        row.addView(Icons.icon(this, IconGlyphs.CHEVRON_RIGHT, 20f, textSecondary))
        return row
    }

    private fun switchRow(
        title: String,
        desc: String,
        checked: Boolean,
        onChange: (Boolean) -> Unit,
    ): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(Ui.dp(2f), Ui.dp(10f), Ui.dp(2f), Ui.dp(10f))
        }
        row.addView(
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                addView(rowLabel(title))
                addView(description(desc))
            },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
        )
        row.addView(
            Switch(this).apply {
                isChecked = checked
                thumbTintList = ColorStateList.valueOf(0xFFFFFFFF.toInt())
                trackTintList = ColorStateList(
                    arrayOf(
                        intArrayOf(android.R.attr.state_checked),
                        intArrayOf(),
                    ),
                    intArrayOf(accent, 0xFF39415A.toInt()),
                )
                setOnCheckedChangeListener { _, c -> onChange(c) }
            },
        )
        return row
    }

    private fun sliderRow(
        title: String,
        min: Int,
        max: Int,
        initial: Int,
        valueText: (Int) -> String,
        onChange: (Int) -> Unit,
    ): LinearLayout {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(Ui.dp(2f), Ui.dp(8f), Ui.dp(2f), Ui.dp(6f))
        }
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val value = TextView(this).apply {
            setTextColor(accentSoft)
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
        }
        top.addView(rowLabel(title))
        top.addView(
            value,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { gravity = Gravity.END },
        )
        box.addView(top)
        val bar = SeekBar(this).apply {
            this.max = max
            if (android.os.Build.VERSION.SDK_INT >= 26) this.min = min
            progress = initial
            progressTintList = ColorStateList.valueOf(accent)
            thumbTintList = ColorStateList.valueOf(accentSoft)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, v: Int, fromUser: Boolean) {
                    if (fromUser) {
                        value.text = valueText(v)
                        onChange(v)
                    }
                }

                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }
        box.addView(bar, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply { topMargin = Ui.dp(2f) })
        value.text = valueText(initial)
        return box
    }

    private fun divider() = View(this).apply {
        setBackgroundColor(0x1FFFFFFF)
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 1,
        ).apply { topMargin = Ui.dp(4f); bottomMargin = Ui.dp(4f) }
    }

    private fun buildGeneral(body: LinearLayout, t: L10n.Strings) {
        section(body, IconGlyphs.LANGUAGE, t.appLanguage.uppercase())

        val current = Prefs.language(this)
        val langCard = card()
        langCard.addView(rowTitle(t.appLanguage, true))
        langCard.addView(description(t.appLanguageDesc))
        langCard.addView(segmented(
            L10n.CODES.map { it to L10n.name(it) },
            current,
            textSizeVal = 10f,
        ) { code ->
            Prefs.setLanguage(this, code)
            recreate()
            Toast.makeText(this, L10n.strings(this).languageChanged, Toast.LENGTH_SHORT).show()
        })
        body.addView(langCard)

        val winCard = card().apply { setPadding(paddingLeft, Ui.dp(14f), paddingRight, paddingBottom) }
        winCard.addView(switchRow(
            t.showWindowsTile,
            t.showWindowsTileDesc,
            Prefs.showWindows(this),
        ) { Prefs.setShowWindows(this, it) })
        body.addView(winCard)
    }

    private fun buildPerformance(body: LinearLayout, t: L10n.Strings) {
        section(body, IconGlyphs.BOLT, t.performance)

        val c1 = card()
        c1.addView(rowTitle(t.fpsCounter, true))
        c1.addView(description(t.fpsCounterDesc))
        c1.addView(segmented(
            listOf("off" to t.off, "compact" to t.compact, "full" to t.full),
            Prefs.fpsHud(this),
        ) { Prefs.setFpsHud(this, it) })
        c1.addView(rowTitle(t.fpsFullNote))
        body.addView(c1)

        val c2 = card().apply { setPadding(paddingLeft, Ui.dp(14f), paddingRight, paddingBottom) }
        c2.addView(rowTitle(t.frameRateLimit, true))
        c2.addView(description(t.frameRateLimitDesc))
        c2.addView(segmented(
            Profiles.FPS_CAPS.map { (if (it <= 0) "unl" else it.toString()) to Profiles.capLabel(it) },
            Prefs.fpsCap(this).let { if (it <= 0) "unl" else it.toString() },
            textSizeVal = 11f,
        ) { key ->
            Prefs.setFpsCap(this, if (key == "unl") 0 else key.toInt())
        })
        body.addView(c2)

        val c3 = card().apply { setPadding(paddingLeft, Ui.dp(14f), paddingRight, paddingBottom) }
        c3.addView(switchRow(
            t.recordInputs,
            t.recordInputsDesc,
            Prefs.recordHud(this),
        ) { Prefs.setRecordHud(this, it) })
        c3.addView(switchRow(
            t.recordAudio,
            t.recordAudioDesc,
            Prefs.recordAudio(this),
        ) { Prefs.setRecordAudio(this, it) })
        c3.addView(switchRow(
            t.recordMic,
            t.recordMicDesc,
            Prefs.recordMic(this),
        ) { Prefs.setRecordMic(this, it) })
        body.addView(c3)
    }

    private fun buildControls(body: LinearLayout, t: L10n.Strings) {
        section(body, IconGlyphs.GAMEPAD, t.controls)

        val c1 = card()
        c1.addView(rowTitle(t.onScreenLayout, true))
        c1.addView(description(t.onScreenLayoutDesc))
        val layoutRows = LinkedHashMap<String, LinearLayout>()
        val current = Prefs.layout(this)
        for (id in Layouts.all) {
            val row = selectRow(Layouts.label(id), Layouts.description(id), id == current) {
                Prefs.setLayout(this, id)
                layoutRows.forEach { (k, v) ->
                    v.alpha = if (k == id) 1f else 0.92f
                    (v.getChildAt(1) as? TextView)?.setTextColor(
                        if (k == id) accentSoft else 0x339AA3B5.toInt()
                    )
                }
            }
            layoutRows[id] = row
            c1.addView(row)
            if (id != Layouts.all.last()) c1.addView(divider())
        }
        body.addView(c1)

        val c0 = card().apply { setPadding(paddingLeft, Ui.dp(14f), paddingRight, paddingBottom) }
        c0.addView(switchRow(
            t.showOnScreenButtons,
            t.showOnScreenButtonsDesc,
            Prefs.overlayVisuals(this),
        ) { Prefs.setOverlayVisuals(this, it) })
        body.addView(c0)

        val c2 = card().apply { setPadding(paddingLeft, Ui.dp(14f), paddingRight, paddingBottom) }
        c2.addView(
            linkRow(t.customControlsEditor, t.customControlsEditorDesc) {
                startActivity(
                    android.content.Intent(this, CustomControlsActivity::class.java)
                )
            },
        )
        c2.addView(sliderRow(t.buttonSize, 70, 140,
            (Prefs.buttonScale(this) * 100).toInt(), { "$it%" }) {
            Prefs.setButtonScale(this, it / 100f)
        })
        c2.addView(divider())
        c2.addView(sliderRow(t.buttonTransparency, 30, 100,
            (Prefs.buttonAlpha(this) * 100).toInt(), { "$it%" }) {
            Prefs.setButtonAlpha(this, it / 100f)
        })
        c2.addView(divider())
        c2.addView(switchRow(t.hapticFeedback, t.hapticFeedbackDesc,
            Prefs.haptics(this)) { Prefs.setHaptics(this, it) })
        body.addView(c2)
    }

    private fun buildCamera(body: LinearLayout, t: L10n.Strings) {
        section(body, IconGlyphs.ZOOM_IN, t.camera)

        val c1 = card()
        c1.addView(switchRow(
            t.cameraStick,
            t.cameraStickDesc,
            Prefs.cameraStick(this),
        ) { Prefs.setCameraStick(this, it) })
        c1.addView(divider())
        c1.addView(sliderRow(
            t.joystickSensitivity, 15, 250,
            (Prefs.cameraSensitivity(this) * 100).toInt(),
            { v ->
                "$v% - " + when {
                    v < 35 -> "very slow"
                    v < 60 -> "slow"
                    v <= 90 -> "balanced"
                    v <= 150 -> "fast"
                    else -> "very fast"
                }
            },
        ) { Prefs.setCameraSensitivity(this, it / 100f) })
        body.addView(c1)
    }

    private fun buildBackground(body: LinearLayout, t: L10n.Strings) {
        section(body, IconGlyphs.PALETTE, t.background)

        bgCard = card()
        body.addView(bgCard)
        rebuildBackgroundCard()
    }

    private fun applyBackgroundChange() {
        aurora?.reload()
    }

    private fun rebuildBackgroundCard() {
        val t = L10n.strings(this)
        val c = bgCard ?: return
        c.removeAllViews()
        val imageMode = Backdrop.mode(this) == Backdrop.MODE_IMAGE

        c.addView(rowTitle(t.backgroundStyle, true))
        c.addView(description(t.backgroundStyleDesc))
        c.addView(segmented(
            listOf("wave" to t.waveDefault, "image" to t.backgroundImage),
            if (imageMode) "image" else "wave",
        ) { key ->
            if (key == "image") {
                if (Backdrop.hasImage(this)) {
                    Prefs.setBgMode(this, Backdrop.MODE_IMAGE)
                    rebuildBackgroundCard()
                    applyBackgroundChange()
                } else {
                    pickWallpaper.launch("image/*")
                }
            } else {
                Prefs.setBgMode(this, Backdrop.MODE_WAVE)
                rebuildBackgroundCard()
                applyBackgroundChange()
            }
        })

        if (imageMode) {
            c.addView(divider())
            c.addView(
                linkRow(
                    t.chooseAnotherImage,
                    t.chooseAnotherImageDesc,
                    IconGlyphs.IMAGE,
                ) { pickWallpaper.launch("image/*") },
            )
            c.addView(divider())
            c.addView(
                linkRow(
                    t.backToWave,
                    t.backToWaveDesc,
                    IconGlyphs.CLOSE,
                ) {
                    Backdrop.clearImage(this)
                    Prefs.setBgMode(this, Backdrop.MODE_WAVE)
                    rebuildBackgroundCard()
                    applyBackgroundChange()
                },
            )
            return
        }

        c.addView(divider())
        c.addView(rowTitle(t.backgroundColor, true))
        c.addView(description(t.backgroundColorDesc))
        c.addView(swatchGrid())
        c.addView(
            linkRow(
                t.customColor,
                t.customColorDesc,
                IconGlyphs.PALETTE,
            ) { showColorPicker() },
        )

        c.addView(divider())
        c.addView(switchRow(
            t.animateBackground,
            t.animateBackgroundDesc,
            Prefs.bgAnimate(this),
        ) {
            Prefs.setBgAnimate(this, it)
            applyBackgroundChange()
        })
    }

    private fun swatchGrid(): LinearLayout {
        val grid = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, Ui.dp(8f), 0, Ui.dp(2f))
        }
        val current = Prefs.bgColor(this)
        var row: LinearLayout? = null
        for ((i, color) in bgPresets.withIndex()) {
            if (i % 6 == 0) {
                row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    )
                }
                grid.addView(row)
            }
            val cell = LinearLayout(this).apply {
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(
                    0, Ui.dp(44f), 1f,
                )
            }
            cell.addView(
                View(this).apply {
                    val size = Ui.dp(36f)
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(color)
                        setStroke(
                            if (color == current) Ui.dp(3f) else Ui.dp(1f),
                            if (color == current) 0xFFFFFFFF.toInt() else 0x40FFFFFF.toInt(),
                        )
                    }
                    isClickable = true
                    foreground = RippleDrawable(
                        ColorStateList.valueOf(0x33FFFFFF), null, null
                    )
                    setOnClickListener {
                        Prefs.setBgColor(this@SettingsActivity, color)
                        rebuildBackgroundCard()
                        applyBackgroundChange()
                    }
                    layoutParams = LinearLayout.LayoutParams(size, size)
                }
            )
            row?.addView(cell)
        }
        return grid
    }

    private fun showColorPicker() {
        val initial = Prefs.bgColor(this)
        val hsv = FloatArray(3)
        Color.colorToHSV(initial, hsv)

        val preview = View(this).apply {
            background = GradientDrawable().apply {
                cornerRadius = Ui.dp(14f).toFloat()
                setColor(initial)
            }
        }

        fun sliderLabel(text: String, value: TextView): LinearLayout =
            LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(TextView(this@SettingsActivity).apply {
                    this.text = text
                    setTextColor(textPrimary)
                    textSize = 13f
                    typeface = Typeface.DEFAULT_BOLD
                    layoutParams = LinearLayout.LayoutParams(
                        0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
                    )
                })
                addView(
                    value,
                    LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    ),
                )
            }

        fun gradientBar(colors: IntArray): View = View(this).apply {
            background = GradientDrawable().apply {
                orientation = GradientDrawable.Orientation.LEFT_RIGHT
                this.colors = colors
                cornerRadius = Ui.dp(5f).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(10f),
            ).apply { topMargin = Ui.dp(6f); bottomMargin = Ui.dp(2f) }
        }

        fun slider(max: Int, progress: Int, onChange: (Int) -> Unit): SeekBar =
            SeekBar(this).apply {
                this.max = max
                this.progress = progress
                progressTintList = ColorStateList.valueOf(accent)
                thumbTintList = ColorStateList.valueOf(accentSoft)
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(sb: SeekBar?, v: Int, fromUser: Boolean) {
                        if (fromUser) onChange(v)
                    }

                    override fun onStartTrackingTouch(sb: SeekBar?) {}
                    override fun onStopTrackingTouch(sb: SeekBar?) {}
                })
            }

        val hueValue = TextView(this)
        val satValue = TextView(this)
        val valValue = TextView(this)
        val hexLabel = TextView(this)
        for (t in listOf(hueValue, satValue, valValue)) {
            t.setTextColor(accentSoft)
            t.textSize = 13f
            t.typeface = Typeface.DEFAULT_BOLD
        }
        hexLabel.setTextColor(textSecondary)
        hexLabel.textSize = 12f
        hexLabel.gravity = Gravity.CENTER

        val satBar = gradientBar(intArrayOf(Color.GRAY, Color.WHITE))
        val valBar = gradientBar(intArrayOf(Color.BLACK, Color.WHITE))

        fun currentColor(): Int = Color.HSVToColor(floatArrayOf(hsv[0], hsv[1], hsv[2]))

        fun refresh() {
            (preview.background as? GradientDrawable)?.setColor(currentColor())
            hueValue.text = "${hsv[0].toInt()}°"
            satValue.text = "${(hsv[1] * 100).toInt()}%"
            valValue.text = "${(hsv[2] * 100).toInt()}%"
            hexLabel.text = "#%06X".format(0xFFFFFF and currentColor())
            (satBar.background as? GradientDrawable)?.colors = intArrayOf(
                Color.HSVToColor(floatArrayOf(hsv[0], 0f, hsv[2])),
                Color.HSVToColor(floatArrayOf(hsv[0], 1f, hsv[2])),
            )
            (valBar.background as? GradientDrawable)?.colors = intArrayOf(
                Color.HSVToColor(floatArrayOf(hsv[0], hsv[1], 0.08f)),
                Color.HSVToColor(floatArrayOf(hsv[0], hsv[1], 1f)),
            )
        }

        val hueSeek = slider(360, hsv[0].toInt()) { v -> hsv[0] = v.toFloat(); refresh() }
        val satSeek = slider(100, (hsv[1] * 100).toInt()) { v -> hsv[1] = v / 100f; refresh() }
        val valSeek = slider(100, (hsv[2] * 100).toInt()) { v -> hsv[2] = v / 100f; refresh() }

        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        box.addView(
            preview,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(56f),
            ),
        )
        box.addView(
            gradientBar(
                intArrayOf(
                    0xFFFF0000.toInt(), 0xFFFFFF00.toInt(), 0xFF00FF00.toInt(),
                    0xFF00FFFF.toInt(), 0xFF0000FF.toInt(), 0xFFFF00FF.toInt(),
                    0xFFFF0000.toInt(),
                )
            )
        )
        box.addView(hueSeek)
        val tt = L10n.strings(this)
        box.addView(sliderLabel(tt.hue, hueValue))
        box.addView(satBar)
        box.addView(satSeek)
        box.addView(sliderLabel(tt.saturation, satValue))
        box.addView(valBar)
        box.addView(valSeek)
        box.addView(sliderLabel(tt.brightness, valValue))
        hexLabel.setPadding(0, Ui.dp(10f), 0, 0)
        box.addView(hexLabel)

        NmDialog(this)
            .title("Custom background color")
            .view(box)
            .positive("Confirm") {
                Prefs.setBgColor(this, currentColor())
                rebuildBackgroundCard()
                applyBackgroundChange()
            }
            .negative("Cancel")
            .show()
        refresh()
    }

    private fun showWallpaperConfirm(uri: Uri) {
        val preview = try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, bounds)
            }
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 1400) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, opts)
            }
        } catch (e: Exception) {
            null
        }

        if (preview == null) {
            Toast.makeText(this, "Could not read that image", Toast.LENGTH_SHORT).show()
            rebuildBackgroundCard()
            return
        }

        val shot = ImageView(this).apply {
            setImageBitmap(preview)
            scaleType = ImageView.ScaleType.CENTER_CROP
            clipToOutline = true
            background = GradientDrawable().apply {
                cornerRadius = Ui.dp(14f).toFloat()
                setColor(0xFF171221.toInt())
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(190f),
            )
        }
        NmDialog(this)
            .title("Set this as your background?")
            .view(shot)
            .message(
                "The picture is copied into NativeMorph and becomes the menu " +
                    "background after you confirm."
            )
            .positive("Confirm") {
                if (Backdrop.importImage(this, uri)) {
                    Prefs.setBgMode(this, Backdrop.MODE_IMAGE)
                    rebuildBackgroundCard()
                    applyBackgroundChange()
                    Toast.makeText(this, "Background updated", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this, "Could not use that image", Toast.LENGTH_SHORT).show()
                    rebuildBackgroundCard()
                }
            }
            .negative("Cancel") {
                rebuildBackgroundCard()
            }
            .show()
    }

    private fun buildGraphics(body: LinearLayout, t: L10n.Strings) {
        section(body, IconGlyphs.MEMORY, t.graphics)

        val gpu = Gpu.info
        val c1 = card()
        val gpuHead = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(Ui.dp(2f), Ui.dp(10f), Ui.dp(2f), Ui.dp(4f))
        }
        gpuHead.addView(
            Icons.icon(this, IconGlyphs.MEMORY, 24f, accentSoft).apply {
                val p = Ui.dp(8f)
                setPadding(p, p, p, p)
                background = GradientDrawable().apply {
                    setColor(0x2E6C4DFF.toInt())
                    cornerRadius = Ui.dp(11f).toFloat()
                }
            },
        )
        gpuHead.addView(
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                addView(rowLabel(Gpu.summary()))
                addView(description(
                    listOfNotNull(
                        "ASTC ${if (gpu.astc) "supported" else "not supported"}",
                        "Vulkan ${if (gpu.vulkan) "supported" else "not supported"}",
                        "Profile ${Profiles.label(Gpu.recommendedProfile())}",
                    ).joinToString("  ·  ")
                ))
            },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = Ui.dp(12f)
            },
        )
        c1.addView(gpuHead)
        c1.addView(divider())
        c1.addView(rowTitle(t.optimizationProfile, true))
        c1.addView(description(t.optimizationProfileDesc))
        for (id in Profiles.all()) {
            c1.addView(selectRow(
                Profiles.label(id), Profiles.description(id), id == Prefs.profile(this),
            ) { Prefs.setProfile(this, id) })
            if (id != Profiles.all().last()) c1.addView(divider())
        }
        body.addView(c1)
    }

    private fun buildAbout(body: LinearLayout) {
        section(body, IconGlyphs.INFO, L10n.strings(this).aboutSection)

        val c1 = card()
        c1.addView(rowLabel("NativeMorph Engine ${UpdateChecker.currentVersion(this)}"))
        c1.addView(description(
            "Embedded engines: Godot 4.7.2 and Godot 3.6.2 - official prebuilt runtimes, MIT."
        ))
        c1.addView(description(
            "Native core: ${com.nativemorph.engine.NativeBridge.coreVersion()}"
        ))
        c1.addView(description(
            "You supply the game files; you keep the rights. Nothing is uploaded - " +
                "imports and optimization run entirely on this device."
        ))
        body.addView(c1)
    }

    override fun onResume() {
        super.onResume()
        aurora?.reload()
        aurora?.setRunning(true)
    }

    override fun onPause() {
        super.onPause()
        aurora?.setRunning(false)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) Ui.immersive(this)
    }
}
