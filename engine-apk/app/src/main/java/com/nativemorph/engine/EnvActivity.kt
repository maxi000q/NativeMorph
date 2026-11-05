package com.nativemorph.engine

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.nativemorph.engine.core.EnvPacks
import com.nativemorph.engine.core.EnvRuntime
import com.nativemorph.engine.core.Prefs
import com.nativemorph.engine.overlay.ControlOverlay
import com.nativemorph.engine.overlay.GameInputInjector
import com.nativemorph.engine.ui.IconGlyphs
import com.nativemorph.engine.ui.Icons
import com.nativemorph.engine.ui.Ui
import com.nativemorph.engine.ui.XmbSounds
import java.io.File
import java.io.IOException
import kotlin.concurrent.thread

/**
 * One screen for both machines on the bar: set the files up (first run),
 * boot the machine and then show its screen with the touch overlay on top.
 *
 * The screen itself is a noVNC page served by the machine on localhost, so
 * touches reach the desktop directly and overlay keys are piped into the
 * page through window.__nmKey.
 */
class EnvActivity : ComponentActivity() {
    companion object {
        const val EXTRA_ENV = "env"
        const val DEFAULT_DISK_ASSET = "Windows7Lite-x86.qcow2"

        fun launch(ctx: Context, envId: String) {
            ctx.startActivity(
                Intent(ctx, EnvActivity::class.java)
                    .putExtra(EXTRA_ENV, envId),
            )
        }
    }

    private val envId: String by lazy {
        intent.getStringExtra(EXTRA_ENV) ?: EnvPacks.ENV_LINUX
    }
    private val isWin: Boolean get() = envId == EnvPacks.ENV_WINDOWS

    private lateinit var root: FrameLayout
    private lateinit var web: WebView
    private lateinit var overlay: ControlOverlay

    private var setupUi: ScrollView? = null
    private var statusPill: TextView? = null

    private var fullView: View? = null
    private var fullCallback: WebChromeClient.CustomViewCallback? = null

    @Volatile private var cancelled = false
    private var working = false

    // ---------------------------------------------------------------- setup

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }

        root = FrameLayout(this).apply { setBackgroundColor(0xFF05070D.toInt()) }
        setContentView(root)

        web = WebView(this).apply {
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                mediaPlaybackRequiresUserGesture = false
                cacheMode = WebSettings.LOAD_DEFAULT
            }
            setBackgroundColor(0xFF05070D.toInt())
            webChromeClient = object : WebChromeClient() {
                override fun onShowCustomView(
                    view: View,
                    callback: CustomViewCallback,
                ) {
                    if (fullView != null) {
                        callback.onCustomViewHidden()
                        return
                    }
                    fullView = view
                    fullCallback = callback
                    root.addView(
                        view,
                        FrameLayout.LayoutParams(
                            FrameLayout.LayoutParams.MATCH_PARENT,
                            FrameLayout.LayoutParams.MATCH_PARENT,
                        ),
                    )
                    root.bringChildToFront(this@EnvActivity.overlay)
                    this@EnvActivity.overlay.retarget(view)
                    statusPill?.let { root.bringChildToFront(it) }
                }

                override fun onHideCustomView() {
                    val v = fullView ?: return
                    fullView = null
                    fullCallback = null
                    root.removeView(v)
                    this@EnvActivity.overlay.retarget(web)
                }
            }
            addJavascriptInterface(NmBridge(), "__nmBridge")
        }

        overlay = ControlOverlay(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            )
        }

        refreshPhase()
    }

    /** Shows setup, booting or the machine screen depending on the state. */
    private fun refreshPhase() {
        val installed = EnvPacks.isInstalled(this, envId)
        val diskOk = !isWin || EnvPacks.windowsDisk(this) != null
        if (EnvRuntime.isRunning(envId) && installed && diskOk) {
            showMachine()
        } else {
            showSetup()
        }
    }

    override fun onResume() {
        super.onResume()
        if (EnvRuntime.isRunning(envId) && setupUi != null) refreshPhase()
    }

    // ------------------------------------------------------------ setup UI

    private fun showSetup() {
        stopMachineUi()
        cancelled = false
        val ctx = this
        val installed = EnvPacks.isInstalled(ctx, envId)
        val disk = if (isWin) EnvPacks.windowsDisk(ctx) else null

        val scroll = ScrollView(ctx).apply {
            isFillViewport = true
            setBackgroundColor(0xFF05070D.toInt())
        }
        val pad = Ui.dp(26f)
        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }

        val glyph = if (isWin) IconGlyphs.DESKTOP_WINDOWS else IconGlyphs.TERMINAL
        val title = if (isWin) "Windows 7" else "Linux Desktop"
        val blurb = if (isWin) {
            "A real Windows 7 machine running emulated inside the engine " +
                "(not native). Your files show up as a shared drive, and " +
                "any Windows game you own can be opened from there."
        } else {
            "A full Debian desktop with XFCE, running on your phone. " +
                "Your storage shows up as the My Files folder on the " +
                "desktop, with the whole apt catalog one tap away."
        }

        box.addView(Icons.icon(ctx, glyph, 46f, 0xFF9C86FF.toInt()).apply {
            gravity = Gravity.CENTER_HORIZONTAL
        })
        box.addView(TextView(ctx).apply {
            text = title
            textSize = 24f
            setTextColor(0xFFEDF0F7.toInt())
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(0, Ui.dp(12f), 0, Ui.dp(2f))
        })
        box.addView(TextView(ctx).apply {
            text = blurb
            textSize = 13f
            setTextColor(0xFF9AA3B5.toInt())
            gravity = Gravity.CENTER
            setLineSpacing(0f, 1.35f)
            setPadding(0, Ui.dp(4f), 0, Ui.dp(16f))
        })

        val card = Ui.card(ctx).apply {
            background = GradientDrawable().apply {
                setColor(0xF20B0714.toInt())
                cornerRadius = Ui.dp(16f).toFloat()
                setStroke(1, 0xFF2A3244.toInt())
            }
        }

        val stepMachine = stepView(
            ctx,
            "Machine files",
            if (installed) "Installed"
            else "Download once (${if (isWin) "~200 MB" else "~365 MB"})",
            installed,
        )
        card.addView(stepMachine)

        var stepDisk: LinearLayout? = null
        var diskRow: LinearLayout? = null
        if (isWin) {
            stepDisk = stepView(
                ctx,
                "Windows 7 disk",
                if (disk != null)
                    "${disk.name} (${EnvPacks.human(disk.length())})"
                else "Not set up yet",
                disk != null,
            )
            card.addView(stepDisk)
            diskRow = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, Ui.dp(8f), 0, 0)
            }
            diskRow.addView(smallBtn(ctx, "Download image", true) { pickDiskSource("default") })
            diskRow.addView(smallBtn(ctx, "Link", false) { pickDiskSource("url") })
            diskRow.addView(smallBtn(ctx, "My file", false) { pickDiskSource("file") })
            card.addView(diskRow)
        }

        // RAM chooser
        val ramRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, Ui.dp(14f), 0, 0)
        }
        ramRow.addView(TextView(ctx).apply {
            text = "Memory"
            textSize = 13f
            setTextColor(0xFFEDF0F7.toInt())
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        val ramOpts = if (isWin) intArrayOf(512, 1024, 1536, 2048) else intArrayOf(256, 512, 1024)
        val ramBtns = ArrayList<Button>()
        for (mb in ramOpts) {
            val b = Button(ctx).apply {
                text = if (mb >= 1024) "${mb / 1024} GB" else "$mb MB"
                textSize = 11f
                setPadding(Ui.dp(10f), 0, Ui.dp(10f), 0)
                setOnClickListener {
                    Prefs.setEnvRamMb(ctx, envId, mb)
                    XmbSounds.move()
                    ramBtns.forEach { styleRamBtn(it, ramOpts, mb) }
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, Ui.dp(36f),
                ).also { it.marginStart = Ui.dp(6f) }
            }
            ramBtns.add(b)
            styleRamBtn(b, ramOpts, Prefs.envRamMb(ctx, envId))
            ramRow.addView(b)
        }
        card.addView(ramRow)

        if (!EnvRuntime.hasStorageAccess()) {
            card.addView(TextView(ctx).apply {
                text = "Allow storage access so the machine can show your " +
                    "files (My Files on the desktop)."
                textSize = 11.5f
                setTextColor(0xFF9AA3B5.toInt())
                setLineSpacing(0f, 1.3f)
                setPadding(0, Ui.dp(12f), 0, 0)
            })
        }
        box.addView(card)

        // status line + progress
        val status = TextView(ctx).apply {
            text = ""
            textSize = 12.5f
            setTextColor(0xFF9C86FF.toInt())
            setPadding(0, Ui.dp(16f), 0, Ui.dp(4f))
        }
        val progress = ProgressBar(ctx).apply {
            isIndeterminate = false
            max = 1000
            progress = 0
            visibility = View.GONE
        }
        val detail = TextView(ctx).apply {
            text = ""
            textSize = 11.5f
            setTextColor(0xFF9AA3B5.toInt())
            setLineSpacing(0f, 1.3f)
        }
        box.addView(status)
        box.addView(progress)
        box.addView(detail)

        val startBtn = Button(ctx).apply {
            text = if (installed && (!isWin || disk != null)) "Start"
            else if (isWin && installed && disk == null) "Get the disk, then start"
            else "Download & start"
            setTextColor(0xFFFFFFFF.toInt())
            background = GradientDrawable().apply {
                setColor(0xFF6C4DFF.toInt())
                cornerRadius = Ui.dp(14f).toFloat()
            }
            setOnClickListener { begin(status, progress, detail, stepMachine, stepDisk) }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(52f),
            ).also { it.topMargin = Ui.dp(18f) }
        }
        box.addView(startBtn)

        box.addView(Button(ctx).apply {
            text = "Back"
            setTextColor(0xFF9AA3B5.toInt())
            background = GradientDrawable().apply {
                setColor(0xFF171221.toInt())
                cornerRadius = Ui.dp(14f).toFloat()
                setStroke(1, 0xFF2A3244.toInt())
            }
            setOnClickListener { finish() }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(46f),
            ).also { it.topMargin = Ui.dp(10f) }
        })

        if (installed) {
            box.addView(Button(ctx).apply {
                text = "Delete the ${if (isWin) "Windows" else "Linux"} files"
                setTextColor(0xFFFF8A80.toInt())
                textSize = 12f
                background = GradientDrawable().apply {
                    setColor(0x00000000)
                    cornerRadius = Ui.dp(14f).toFloat()
                    setStroke(1, 0x66FF8A80.toInt())
                }
                setOnClickListener { confirmDelete() }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(40f),
                ).also { it.topMargin = Ui.dp(14f) }
            })
        }

        box.addView(TextView(ctx).apply {
            text = "Everything runs on this phone - nothing is streamed or " +
                "uploaded. First boot can take a few minutes."
            textSize = 10.5f
            setTextColor(0x669AA3B5.toInt())
            gravity = Gravity.CENTER
            setLineSpacing(0f, 1.3f)
            setPadding(0, Ui.dp(16f), 0, 0)
        })

        scroll.addView(
            box,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
            ).also { it.gravity = Gravity.CENTER },
        )
        root.removeAllViews()
        root.addView(scroll)
        setupUi = scroll
    }

    private fun styleRamBtn(b: Button, opts: IntArray, chosen: Int) {
        val on = b.text.contains(
            if (chosen >= 1024) "${chosen / 1024} GB" else "$chosen MB",
        )
        b.setTextColor(if (on) 0xFFFFFFFF.toInt() else 0xFF9AA3B5.toInt())
        (b.background as? GradientDrawable)?.setColor(
            if (on) 0xFF6C4DFF.toInt() else 0xFF171221.toInt(),
        )
    }

    private fun stepView(
        ctx: Context,
        title: String,
        sub: String,
        done: Boolean,
    ): LinearLayout = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, Ui.dp(10f), 0, Ui.dp(10f))
        val head = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        head.addView(
            Icons.icon(
                ctx,
                if (done) IconGlyphs.CHECK_CIRCLE else IconGlyphs.DOWNLOAD,
                20f,
                if (done) 0xFF7CDD9A.toInt() else 0xFF9C86FF.toInt(),
            ),
        )
        head.addView(TextView(ctx).apply {
            text = title
            textSize = 14.5f
            setTextColor(0xFFEDF0F7.toInt())
            typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f,
            ).also { it.marginStart = Ui.dp(10f) }
        })
        addView(head)
        addView(TextView(ctx).apply {
            text = sub
            textSize = 12f
            setTextColor(0xFF9AA3B5.toInt())
            setPadding(Ui.dp(30f), Ui.dp(3f), 0, 0)
        })
    }

    private fun smallBtn(
        ctx: Context,
        label: String,
        primary: Boolean,
        onClick: () -> Unit,
    ): Button = Button(ctx).apply {
        text = label
        textSize = 11f
        setTextColor(if (primary) 0xFFFFFFFF.toInt() else 0xFFC9D2E3.toInt())
        setPadding(Ui.dp(8f), 0, Ui.dp(8f), 0)
        background = GradientDrawable().apply {
            setColor(if (primary) 0xFF6C4DFF.toInt() else 0xFF2A3244.toInt())
            cornerRadius = Ui.dp(10f).toFloat()
        }
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(
            0, Ui.dp(36f), 1f,
        ).also { it.marginStart = Ui.dp(6f) }
    }

    // --------------------------------------------------------- disk source

    private fun pickDiskSource(which: String) {
        XmbSounds.confirm()
        when (which) {
            "default" -> Prefs.setEnvDiskSource(this, "")
            "url" -> askDiskUrl()
            "file" -> pickDiskFile()
        }
        if (which == "default") showSetup()
    }

    private fun askDiskUrl() {
        val input = EditText(this).apply {
            hint = "https://... (vhd / vdi / qcow2 / img)"
            setHintTextColor(0x809AA3B5.toInt())
            setTextColor(0xFFEDF0F7.toInt())
            textSize = 13f
            setSingleLine()
            Prefs.envDiskUrl(this@EnvActivity).takeIf { it.isNotEmpty() }?.let { setText(it) }
            background = GradientDrawable().apply {
                setColor(0x1AFFFFFF.toInt())
                cornerRadius = Ui.dp(10f).toFloat()
                setStroke(1, 0x33FFFFFF.toInt())
            }
            setPadding(Ui.dp(12f), Ui.dp(10f), Ui.dp(12f), Ui.dp(10f))
        }
        val box = Ui.vertical(this, 18).apply {
            addView(Ui.body(this@EnvActivity, "Direct link to a Windows disk image"))
            addView(input)
        }
        val dlg = com.nativemorph.engine.ui.NmDialog(this).view(box)
        dlg.positive("Use this link") {
            val url = input.text.toString().trim()
            if (url.startsWith("http")) {
                Prefs.setEnvDiskUrl(this, url)
                Prefs.setEnvDiskSource(this, "url")
                showSetup()
            } else {
                Toast.makeText(this, "That does not look like a link", Toast.LENGTH_SHORT).show()
            }
        }
        dlg.negative("Cancel") {}
        dlg.show()
    }

    private val pickDisk =
        registerForActivityResult(
            androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
        ) { uri: Uri? ->
            if (uri == null) return@registerForActivityResult
            Toast.makeText(
                this, "Copying the disk image - keep the app open",
                Toast.LENGTH_LONG,
            ).show()
            thread {
                val out = File(EnvPacks.diskDir(this), "windows7.qcow2")
                val tmp = File(EnvPacks.diskDir(this), "windows7.qcow2.part")
                try {
                    contentResolver.openInputStream(uri)?.use { ins ->
                        java.io.FileOutputStream(tmp).use { fos ->
                            val buf = ByteArray(1 shl 16)
                            while (true) {
                                val n = ins.read(buf)
                                if (n < 0) break
                                fos.write(buf, 0, n)
                            }
                        }
                    } ?: throw IOException("could not open the picked file")
                    if (tmp.length() == 0L) throw IOException("the file is empty")
                    if (out.exists()) out.delete()
                    if (!tmp.renameTo(out)) {
                        java.io.FileInputStream(tmp).use { ins ->
                            java.io.FileOutputStream(out).use { ins.copyTo(it) }
                        }
                        tmp.delete()
                    }
                    Prefs.setEnvDiskSource(this, "file")
                    runOnUiThread { showSetup() }
                } catch (e: Exception) {
                    tmp.delete()
                    runOnUiThread {
                        Toast.makeText(
                            this,
                            "Could not copy the file: ${e.message}",
                            Toast.LENGTH_LONG,
                        ).show()
                    }
                }
            }
        }

    private fun pickDiskFile() {
        try {
            pickDisk.launch(arrayOf("*/*"))
        } catch (e: Exception) {
            Toast.makeText(this, "No file picker on this device", Toast.LENGTH_SHORT).show()
        }
    }

    // ----------------------------------------------------------- the run

    private fun begin(
        status: TextView,
        progress: ProgressBar,
        detail: TextView,
        stepMachine: LinearLayout?,
        stepDisk: LinearLayout?,
    ) {
        if (working) return
        XmbSounds.confirm()

        // storage permission: without it the player cannot see his files
        if (!EnvRuntime.hasStorageAccess()) {
            requestPermissions(
                arrayOf(
                    Manifest.permission.WRITE_EXTERNAL_STORAGE,
                    Manifest.permission.READ_EXTERNAL_STORAGE,
                ),
                7,
            )
            return
        }
        startPipeline(status, progress, detail)
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != 7) return
        val granted = permissions.isNotEmpty() &&
            grantResults.isNotEmpty() &&
            grantResults.all { it == PackageManager.PERMISSION_GRANTED }
        if (granted || EnvRuntime.hasStorageAccess()) {
            setupUi?.let { sv ->
                val box = (sv.getChildAt(0) as? LinearLayout) ?: return@let
                val status = box.getChildAt(4) as? TextView
                val progress = box.getChildAt(5) as? ProgressBar
                val detail = box.getChildAt(6) as? TextView
                if (status != null && progress != null && detail != null) {
                    startPipeline(status, progress, detail)
                }
            }
        } else {
            Toast.makeText(
                this,
                "Without storage access the machine cannot see your files",
                Toast.LENGTH_LONG,
            ).show()
        }
    }

    private fun startPipeline(
        status: TextView,
        progress: ProgressBar,
        detail: TextView,
    ) {
        working = true
        cancelled = false
        status.text = "Preparing..."
        progress.visibility = View.VISIBLE
        progress.isIndeterminate = true
        detail.text = ""

        val ctx = this
        thread {
            try {
                // 1. the machine files
                val haveVer = EnvPacks.installedVersion(ctx, envId)
                val wantVer = EnvPacks.latestPackVersion(envId)
                if (haveVer <= 0) {
                    if (wantVer <= 0) throw IOException(
                        "the pack is not published yet - check back soon",
                    )
                    runOnUiThread {
                        status.text = "Downloading the machine files..."
                        progress.isIndeterminate = false
                    }
                    EnvPacks.install(ctx, envId, wantVer, object : EnvPacks.Progress {
                        override fun onStep(step: String, done: Long, total: Long) {
                            runOnUiThread {
                                detail.text = if (total > 0)
                                    "$step - ${EnvPacks.human(done)} / ${EnvPacks.human(total)}"
                                else "$step - ${EnvPacks.human(done)}"
                                if (total > 0) {
                                    progress.isIndeterminate = false
                                    progress.progress =
                                        (1000 * done / total).toInt().coerceIn(0, 1000)
                                }
                            }
                        }
                    }, { cancelled })
                } else if (wantVer > haveVer) {
                    runOnUiThread {
                        status.text = "Updating the machine files..."
                        detail.text = "a newer version of the machine is out"
                        progress.isIndeterminate = false
                    }
                    try {
                        EnvPacks.install(ctx, envId, wantVer, object : EnvPacks.Progress {
                            override fun onStep(step: String, done: Long, total: Long) {
                                runOnUiThread {
                                    detail.text = if (total > 0)
                                        "$step - ${EnvPacks.human(done)} / ${EnvPacks.human(total)}"
                                    else "$step - ${EnvPacks.human(done)}"
                                    if (total > 0) {
                                        progress.isIndeterminate = false
                                        progress.progress =
                                            (1000 * done / total).toInt().coerceIn(0, 1000)
                                    }
                                }
                            }
                        }, { cancelled })
                    } catch (e: EnvPacks.Cancelled) {
                        throw e
                    } catch (e: Exception) {
                        runOnUiThread {
                            detail.text = "update failed - starting the current files"
                        }
                    }
                }

                // 2. the Windows disk
                if (isWin && EnvPacks.windowsDisk(ctx) == null) {
                    runOnUiThread {
                        status.text = "Downloading the Windows 7 disk..."
                        detail.text = "this is the big one - keep the app open"
                    }
                    val target = File(EnvPacks.diskDir(ctx), "windows7.qcow2")
                    val url: String?
                    val expected: Long
                    when (Prefs.envDiskSource(ctx)) {
                        "url" -> {
                            url = Prefs.envDiskUrl(ctx)
                            expected = 0L
                        }
                        "file" -> {
                            url = null
                            expected = 0L
                        }
                        else -> {
                            val info = EnvPacks.findAssetByName(DEFAULT_DISK_ASSET)
                                ?: throw IOException(
                                    "the default Windows disk is not published yet",
                                )
                            url = info.url
                            expected = info.size
                        }
                    }
                    if (url != null) {
                        EnvPacks.downloadAsset(
                            url, expected, target,
                            object : EnvPacks.Progress {
                                override fun onStep(step: String, done: Long, total: Long) {
                                    runOnUiThread {
                                        detail.text =
                                            if (total > 0)
                                                "${EnvPacks.human(done)} / ${EnvPacks.human(total)}"
                                            else EnvPacks.human(done)
                                        if (total > 0) {
                                            progress.isIndeterminate = false
                                            progress.progress =
                                                (1000 * done / total).toInt().coerceIn(0, 1000)
                                        }
                                    }
                                }
                            },
                            { cancelled },
                        )
                    }
                }

                // 3. boot
                runOnUiThread {
                    status.text = "Booting the machine..."
                    progress.isIndeterminate = true
                    detail.text = "first boot takes a few minutes"
                }
                EnvRuntime.start(ctx, envId, log = { line ->
                    runOnUiThread { detail.text = line }
                })

                runOnUiThread { showMachine() }
            } catch (e: EnvPacks.Cancelled) {
                runOnUiThread {
                    status.text = ""
                    progress.visibility = View.GONE
                    detail.text = ""
                }
            } catch (e: Exception) {
                runOnUiThread {
                    status.text = "Something went wrong"
                    progress.visibility = View.GONE
                    detail.text = e.message ?: e.javaClass.simpleName
                }
            } finally {
                working = false
            }
        }
    }

    // ------------------------------------------------------- machine view

    @SuppressLint("SetJavaScriptEnabled")
    private fun showMachine() {
        cancelled = false
        exitFullScreen()
        setupUi = null
        root.removeAllViews()

        root.addView(
            web,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            ),
        )

        // keys from the overlay ride into the page through __nmKey
        val keyInjector = object : GameInputInjector(this) {
            override fun key(code: Int, down: Boolean): Boolean {
                web.post {
                    web.evaluateJavascript(
                        "window.__nmKey && window.__nmKey($code, ${if (down) "true" else "false"});",
                        null,
                    )
                }
                return true
            }
        }
        overlay.attachToView(this, web, webKeys = false, injector = keyInjector)
        root.addView(overlay)

        statusPill = TextView(this).apply {
            text = "starting the machine..."
            textSize = 12f
            setTextColor(0xFFEDF0F7.toInt())
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                setColor(0xD9050812.toInt())
                cornerRadius = Ui.dp(20f).toFloat()
                setStroke(1, 0x336C4DFF.toInt())
            }
            val ph = Ui.dp(16f)
            setPadding(ph, Ui.dp(9f), ph, Ui.dp(9f))
            visibility = View.VISIBLE
        }
        root.addView(
            statusPill,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.CENTER_HORIZONTAL,
            ).also { it.topMargin = Ui.dp(14f) },
        )

        // small help line for the first seconds
        val hint = TextView(this).apply {
            text = if (isWin)
                "your files: open \\\\10.0.2.2\\My Files inside Windows"
            else
                "your files: the My Files folder on the desktop"
            textSize = 11f
            setTextColor(0xCCEDF0F7.toInt())
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                setColor(0xB3050812.toInt())
                cornerRadius = Ui.dp(12f).toFloat()
            }
            val ph = Ui.dp(12f)
            setPadding(ph, Ui.dp(7f), ph, Ui.dp(7f))
        }
        root.addView(
            hint,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL,
            ).also { it.bottomMargin = Ui.dp(14f) },
        )
        web.postDelayed({ hint.animate().alpha(0f).setDuration(600).start() }, 9000)

        web.loadUrl("http://127.0.0.1:${EnvRuntime.webPort(envId)}/nm-desktop.html")
    }

    private fun stopMachineUi() {
        fullView = null
        fullCallback = null
        root.removeAllViews()
    }

    private fun exitFullScreen() {
        val v = fullView ?: return
        val cb = fullCallback
        fullView = null
        fullCallback = null
        root.removeView(v)
        overlay.retarget(web)
        cb?.onCustomViewHidden()
    }

    /** JS bridge: the page reports its connection state and boot stage. */
    inner class NmBridge {
        @JavascriptInterface
        fun onConnected() {
            runOnUiThread { statusPill?.visibility = View.GONE }
        }

        @JavascriptInterface
        fun onDisconnected() {
            runOnUiThread {
                statusPill?.visibility = View.VISIBLE
                statusPill?.text = "connection lost, reconnecting..."
            }
        }

        @JavascriptInterface
        fun onStage(text: String) {
            runOnUiThread {
                if (statusPill?.visibility != View.GONE) statusPill?.text = text
            }
        }
    }

    // hardware keyboard straight into the machine
    override fun dispatchKeyEvent(ev: KeyEvent): Boolean {
        if (setupUi == null &&
            ev.keyCode != KeyEvent.KEYCODE_BACK &&
            ev.keyCode != KeyEvent.KEYCODE_VOLUME_UP &&
            ev.keyCode != KeyEvent.KEYCODE_VOLUME_DOWN
        ) {
            web.evaluateJavascript(
                "window.__nmKey && window.__nmKey(${ev.keyCode}, " +
                    "${ev.action == KeyEvent.ACTION_DOWN});",
                null,
            )
            return true
        }
        return super.dispatchKeyEvent(ev)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK && setupUi == null) {
            if (fullView != null) {
                exitFullScreen()
                return true
            }
            confirmExit()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun confirmExit() {
        val box = Ui.vertical(this, 20).apply {
            addView(Ui.title(this@EnvActivity, "Shut the machine down?"))
            addView(
                Ui.body(
                    this@EnvActivity,
                    "The ${if (isWin) "Windows" else "Linux"} machine will stop. " +
                        "Your files stay on the phone.",
                    secondary = true,
                ),
            )
        }
        val dlg = com.nativemorph.engine.ui.NmDialog(this).view(box)
        dlg.positive("Shut down") {
            EnvRuntime.stop(this, envId)
            finish()
        }
        dlg.negative("Keep running") {}
        dlg.show()
    }

    private fun confirmDelete() {
        val box = Ui.vertical(this, 20).apply {
            addView(Ui.title(this@EnvActivity, "Delete the machine files?"))
            addView(
                Ui.body(
                    this@EnvActivity,
                    "Removes the downloaded system and the Windows disk " +
                        "from this phone. Games and your own files are not touched.",
                    secondary = true,
                ),
            )
        }
        val dlg = com.nativemorph.engine.ui.NmDialog(this).view(box)
        dlg.positive("Delete") {
            EnvPacks.deleteEnv(this, envId)
            showSetup()
        }
        dlg.negative("Cancel") {}
        dlg.show()
    }

    override fun onDestroy() {
        // leaving the screen stops the machine; it is a full desktop, not a
        // background service
        EnvRuntime.stop(this, envId)
        super.onDestroy()
    }
}
