package com.nativemorph.engine

import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import com.nativemorph.engine.core.CrashSentinel
import com.nativemorph.engine.core.EnvPacks
import com.nativemorph.engine.core.L10n
import com.nativemorph.engine.core.EnvRuntime
import com.nativemorph.engine.core.FolderScan
import com.nativemorph.engine.core.GameLibrary
import com.nativemorph.engine.core.GameMeta
import com.nativemorph.engine.core.Layouts
import com.nativemorph.engine.core.MediaItem
import com.nativemorph.engine.core.MediaLibrary
import com.nativemorph.engine.core.Names
import com.nativemorph.engine.core.Prefs
import com.nativemorph.engine.core.Profiles
import com.nativemorph.engine.core.UpdateChecker
import com.nativemorph.engine.ui.IconGlyphs
import com.nativemorph.engine.ui.Icons
import com.nativemorph.engine.ui.NmDialog
import com.nativemorph.engine.ui.Ui
import com.nativemorph.engine.ui.XmbAction
import com.nativemorph.engine.ui.XmbCategory
import com.nativemorph.engine.ui.XmbItem
import com.nativemorph.engine.ui.XmbSounds
import com.nativemorph.engine.ui.XmbView
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

class MainActivity : ComponentActivity() {
    companion object {
        const val CAT_SETTINGS = "settings"
        const val CAT_MUSIC = "music"
        const val CAT_VIDEO = "video"
        const val CAT_GAME = "game"
        const val CAT_BROWSER = "browser"
        const val CAT_WINDOWS = "windows"
        const val CAT_LINUX = "linux"
    }

    private lateinit var xmb: XmbView
    private lateinit var clock: TextView
    private lateinit var dateView: TextView

    private lateinit var musicBar: LinearLayout
    private lateinit var musicTitle: TextView
    private lateinit var musicPlayBtn: TextView

    private var games: List<GameMeta> = emptyList()
    private var music: List<MediaItem> = emptyList()
    private var videos: List<MediaItem> = emptyList()

    private var player: MediaPlayer? = null
    private var musicIndex = -1
    private val uiHandler = Handler(Looper.getMainLooper())
    private val clockTick = object : Runnable {
        override fun run() {
            tickClock()
            uiHandler.postDelayed(this, 20000)
        }
    }
    private val musicHandler = Handler(Looper.getMainLooper())
    private val musicTick = object : Runnable {
        override fun run() {
            updateMusicBar()
            musicHandler.postDelayed(this, 500)
        }
    }

    private var importDialog: NmDialog? = null
    private var updateCheckedThisSession = false
    private var firstRefresh = true

    private val pickFolder =
        registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            uri?.let { importFolder(it) }
        }

    private val pickMusic =
        registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
            importMedia(uris, "music")
        }

    private val pickVideo =
        registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
            importMedia(uris, "video")
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Ui.immersive(this)
        buildChrome()
    }

    private fun applyLocale() {
        val t = L10n.strings(this)
        val cats = mutableListOf(
            XmbCategory(CAT_SETTINGS, t.settingsCategory, IconGlyphs.SETTINGS),
            XmbCategory(CAT_MUSIC, t.musicCategory, IconGlyphs.LIBRARY_MUSIC),
            XmbCategory(CAT_VIDEO, t.videoCategory, IconGlyphs.VIDEO_LIBRARY),
            XmbCategory(CAT_GAME, t.gameCategory, IconGlyphs.SPORTS_ESPORTS),
            XmbCategory(CAT_BROWSER, t.browserCategory, IconGlyphs.GLOBE),
        )
        if (Prefs.showWindows(this))
            cats.add(XmbCategory(CAT_WINDOWS, t.windowsCategory, IconGlyphs.DESKTOP_WINDOWS))
        cats.add(XmbCategory(CAT_LINUX, t.linuxCategory, IconGlyphs.TERMINAL))
        val keepWindows = xmb.selectedCategory()?.id
        xmb.setCategories(cats)
        if (keepWindows == CAT_WINDOWS && !Prefs.showWindows(this)) {
            xmb.selectCategory(CAT_GAME)
        }
        if (!Prefs.showWindows(this)) xmb.setItems(CAT_WINDOWS, emptyList())
    }

    override fun onResume() {
        super.onResume()
        Ui.immersive(this)
        applyLocale()
        xmb.setRunning(true)
        xmb.applyBackdrop()
        tickClock()
        uiHandler.removeCallbacks(clockTick)
        uiHandler.postDelayed(clockTick, 20000)
        refreshLibrary()
        if (!updateCheckedThisSession) {
            updateCheckedThisSession = true
            checkForCrashedGames()
            checkForUpdates(manual = false)
        }
    }

    override fun onPause() {
        super.onPause()
        xmb.setRunning(false)
        uiHandler.removeCallbacks(clockTick)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) Ui.immersive(this)
    }

    override fun onDestroy() {
        stopMusic()
        super.onDestroy()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (xmb.handleKey(keyCode)) return true
        return super.onKeyDown(keyCode, event)
    }

    private fun buildChrome() {
        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
        }

        xmb = XmbView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT)
            onItemActivated = { cat, item -> runOnUiThread { activate(cat, item) } }
            onItemAction = { cat, item, actionId ->
                runOnUiThread {
                    val g = item.tag as? GameMeta ?: return@runOnUiThread
                    when (actionId) {
                        "layout" -> showGameSheet(g)
                        "report" -> showReport(g)
                        "delete" -> confirmDelete(g)
                    }
                }
            }
        }
        applyLocale()
        root.addView(xmb)
        xmb.applyBackdrop()

        val uiK = Ui.uiScale(this)
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(Ui.dp(34f * uiK), Ui.dp(22f * uiK), Ui.dp(34f * uiK), 0)
        }
        bar.addView(TextView(this).apply {
            text = "NATIVEMORPH"
            setTextColor(0xB3EDF0F7.toInt())
            textSize = 13f * uiK
            letterSpacing = 0.30f
            typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        val timeCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.END
        }
        clock = TextView(this).apply {
            setTextColor(0xFFEDF0F7.toInt())
            textSize = 19f * uiK
            typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
        }
        dateView = TextView(this).apply {
            setTextColor(0x99EDF0F7.toInt())
            textSize = 11f * uiK
            letterSpacing = 0.08f
        }
        timeCol.addView(clock)
        timeCol.addView(dateView)

        bar.addView(timeCol)
        root.addView(bar)

        musicBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(Ui.dp(12f), Ui.dp(8f), Ui.dp(8f), Ui.dp(8f))
            background = GradientDrawable().apply {
                setColor(0x66050812.toInt())
                cornerRadius = Ui.dp(22f).toFloat()
                setStroke(1, 0x33FFFFFF.toInt())
            }
            visibility = View.GONE
        }
        musicBar.addView(
            Icons.icon(this, IconGlyphs.MUSIC_NOTE, 16f, 0xFF9C86FF.toInt()),
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                marginEnd = Ui.dp(8f)
            })
        musicTitle = TextView(this).apply {
            setTextColor(0xFFEDF0F7.toInt())
            textSize = 12f
            maxLines = 1
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        musicBar.addView(musicTitle)
        musicBar.addView(miniIcon(IconGlyphs.SKIP_PREVIOUS) { playMusicAt(musicIndex - 1) })
        musicPlayBtn = miniIcon(IconGlyphs.PAUSE) { toggleMusic() }
        musicBar.addView(musicPlayBtn)
        musicBar.addView(miniIcon(IconGlyphs.SKIP_NEXT) { playMusicAt(musicIndex + 1) })
        musicBar.addView(miniIcon(IconGlyphs.CLOSE) { stopMusic() })
        root.addView(musicBar, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.END).apply {
            marginEnd = Ui.dp(20f)
            bottomMargin = Ui.dp(24f)
        })

        setContentView(root)
    }

    private fun miniIcon(glyph: String, onClick: () -> Unit): TextView =
        Icons.icon(this, glyph, 16f, 0xFFEDF0F7.toInt()).apply {
            val pad = Ui.dp(10f)
            setPadding(pad, pad, pad, pad)
            isClickable = true
            setOnClickListener { onClick() }
        }

    private fun tickClock() {
        clock.text = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
        dateView.text = SimpleDateFormat("EEEE  d/MM/yyyy", Locale.getDefault()).format(Date())
    }

    private fun selectedGame(): GameMeta? {
        val item = xmb.selectedItem() ?: return null
        return item.tag as? GameMeta
    }

    private fun refreshLibrary() {
        val t = L10n.strings(this)
        games = GameLibrary.list(this)
        music = MediaLibrary.list(this, "music")
        videos = MediaLibrary.list(this, "video")

        val gameActions = listOf(
            XmbAction("play", IconGlyphs.PLAY_ARROW, "Play", filled = true),
            XmbAction("layout", IconGlyphs.TUNE),
            XmbAction("report", IconGlyphs.DESCRIPTION),
            XmbAction("delete", IconGlyphs.DELETE),
        )
        val gameItems = mutableListOf<XmbItem>()
        gameItems.add(
            XmbItem("game.import", t.importGameFolder,
                t.importGameSub,
                IconGlyphs.FOLDER_OPEN)
        )
        for (g in games) {
            val bmp = g.iconPath?.let { p ->
                try {
                    BitmapFactory.decodeFile(p)
                } catch (e: Exception) {
                    null
                }
            }
            gameItems.add(
                XmbItem("game/${g.id}", g.name,
                    "Godot ${g.engineVersion}  -  ${g.sizeHuman}  -  ${g.files} files",
                    IconGlyphs.VIDEOGAME_ASSET, bmp, g, gameActions)
            )
        }
        xmb.setItems(CAT_GAME, gameItems)

        val musicItems = mutableListOf<XmbItem>()
        musicItems.add(
            XmbItem("music.add", t.addMusic,
                t.addMusicSub,
                IconGlyphs.ADD)
        )
        for (m in music) {
            musicItems.add(
                XmbItem("music/${m.id}", m.name,
                    m.durationHuman.ifEmpty { m.sizeHuman },
                    IconGlyphs.MUSIC_NOTE, null, m)
            )
        }
        xmb.setItems(CAT_MUSIC, musicItems)

        val videoItems = mutableListOf<XmbItem>()
        videoItems.add(
            XmbItem("video.add", t.addVideo,
                t.addVideoSub,
                IconGlyphs.ADD)
        )
        for (v in videos) {
            videoItems.add(
                XmbItem("video/${v.id}", v.name, v.sizeHuman,
                    IconGlyphs.MOVIE, null, v)
            )
        }
        xmb.setItems(CAT_VIDEO, videoItems)

        xmb.setItems(
            CAT_SETTINGS,
            listOf(
                XmbItem("settings.engine", t.engineSettings,
                    t.engineSettingsSub,
                    IconGlyphs.SETTINGS),
                XmbItem("settings.controls", t.customControls,
                    t.customControlsSub,
                    IconGlyphs.TOUCH_APP),
                XmbItem("settings.update", t.checkUpdates,
                    UpdateChecker.currentVersion(this).let { t.runningVersion.format(it) },
                    IconGlyphs.UPDATE),
                XmbItem("settings.about", t.about,
                    t.aboutSub,
                    IconGlyphs.INFO),
            )
        )

        val browserItems = mutableListOf<XmbItem>()
        browserItems.add(
            XmbItem("browser.play", t.playBrowserGame,
                t.playBrowserGameSub,
                IconGlyphs.GLOBE)
        )
        val home = Prefs.browserHome(this)
        if (home.isNotEmpty()) {
            browserItems.add(
                XmbItem("browser.home", t.lastSite, home.take(48),
                    IconGlyphs.SCHEDULE)
            )
        }
        xmb.setItems(CAT_BROWSER, browserItems)

        val winInstalled = EnvPacks.isInstalled(this, EnvPacks.ENV_WINDOWS)
        val winDisk = EnvPacks.windowsDisk(this)
        if (Prefs.showWindows(this)) {
            val winItems = mutableListOf(
                XmbItem(
                    "windows.start", t.windows7,
                    when {
                        EnvRuntime.isRunning(EnvPacks.ENV_WINDOWS) -> t.windowsRunning
                        !winInstalled -> t.windowsNotSetUp
                        winDisk == null -> t.windowsReadyDisk
                        else -> t.windowsReady.format(Prefs.envRamMb(this, EnvPacks.ENV_WINDOWS))
                    },
                    IconGlyphs.DESKTOP_WINDOWS,
                )
            )
            if (winInstalled) {
                winItems.add(
                    XmbItem(
                        "windows.files", t.machineFiles,
                        EnvPacks.human(EnvPacks.installedSize(this, EnvPacks.ENV_WINDOWS)) +
                            " " + t.onThisPhone,
                        IconGlyphs.FOLDER_OPEN,
                    )
                )
            }
            xmb.setItems(CAT_WINDOWS, winItems)
        }

        val linuxInstalled = EnvPacks.isInstalled(this, EnvPacks.ENV_LINUX)
        val linuxItems = mutableListOf(
            XmbItem(
                "linux.start", t.linuxDesktop,
                when {
                    EnvRuntime.isRunning(EnvPacks.ENV_LINUX) -> t.linuxRunning
                    !linuxInstalled -> t.linuxNotSetUp
                    else -> t.linuxReady
                },
                IconGlyphs.TERMINAL,
            )
        )
        if (linuxInstalled) {
            linuxItems.add(
                XmbItem(
                    "linux.files", t.machineFiles,
                    EnvPacks.human(EnvPacks.installedSize(this, EnvPacks.ENV_LINUX)) +
                        " " + t.onThisPhone,
                    IconGlyphs.FOLDER_OPEN,
                )
            )
        }
        xmb.setItems(CAT_LINUX, linuxItems)

        if (firstRefresh) {
            firstRefresh = false
            xmb.selectCategory(CAT_GAME)
        }
    }

    private fun activate(cat: XmbCategory, item: XmbItem) {
        when (cat.id) {
            CAT_GAME -> when {
                item.id == "game.import" -> pickFolder.launch(null)
                else -> selectedGame()?.let { launchGame(it) }
            }
            CAT_MUSIC -> when {
                item.id == "music.add" -> pickMusic.launch(arrayOf("audio/*"))
                else -> {
                    val m = item.tag as? MediaItem ?: return
                    val idx = music.indexOfFirst { it.id == m.id }
                    if (idx >= 0) {
                        if (idx == musicIndex && player != null) toggleMusic()
                        else playMusicAt(idx)
                    }
                }
            }
            CAT_VIDEO -> when {
                item.id == "video.add" -> pickVideo.launch(arrayOf("video/*"))
                else -> {
                    val v = item.tag as? MediaItem ?: return
                    pauseMusic()
                    VideoPlayerActivity.launch(this, v)
                }
            }
            CAT_SETTINGS -> when (item.id) {
                "settings.engine" ->
                    startActivity(Intent(this, SettingsActivity::class.java))
                "settings.controls" ->
                    startActivity(Intent(this, CustomControlsActivity::class.java))
                "settings.update" -> checkForUpdates(manual = true)
                "settings.about" -> showAbout()
            }
            CAT_BROWSER -> {
                pauseMusic()
                BrowserGameActivity.launch(this)
            }
            CAT_WINDOWS -> {
                pauseMusic()
                EnvActivity.launch(this, EnvPacks.ENV_WINDOWS)
            }
            CAT_LINUX -> {
                pauseMusic()
                EnvActivity.launch(this, EnvPacks.ENV_LINUX)
            }
        }
    }

    private fun launchGame(g: GameMeta) {
        pauseMusic()
        val cap = Prefs.fpsCap(this)
        if (g.fpsCap != cap) {
            applyFpsCap(g, cap)
            return
        }
        if (g.engineMajor == 3) Game3Activity.launch(this, g.id)
        else if ("arm64-v8a" in Build.SUPPORTED_ABIS) GameActivity.launch(this, g.id)
        else {
            NmDialog(this)
                .title("Godot 4 games need a 64-bit phone")
                .message(
                    "This build runs Godot 4.7 games only on arm64 devices. " +
                    "Godot 3 games, the browser and the machines work on 32-bit.")
                .positive("OK")
                .show()
        }
    }

    private fun applyFpsCap(g: GameMeta, cap: Int) {
        val label = if (cap <= 0) "unlimited" else "$cap fps"
        val progTitle = Ui.body(this, "Applying the FPS limit...")
        val progStage =
            Ui.body(this, "Re-packing ${g.name} for $label...", true)
        val bar = ProgressBar(this).apply { isIndeterminate = true }
        val box = Ui.vertical(this, 22).apply { addView(progTitle); addView(progStage); addView(bar) }
        importDialog?.dismiss()
        importDialog = NmDialog(this).view(box)
        importDialog?.setCancelable(false)
        importDialog?.show()

        val progress = object : NativeBridge.Progress {
            override fun onProgress(stage: String, pct: Int, msg: String) {
                runOnUiThread { progStage.text = "[$stage] $msg" }
            }
        }

        thread {
            val reportJson = try {
                NativeBridge.repairGame(
                    g.pckAbsPath,
                    File(g.pckAbsPath).parent ?: "",
                    Profiles.optsJson(Profiles.FIDELITY, cap),
                    progress,
                )
            } catch (e: Exception) {
                null
            }
            runOnUiThread {
                finishImportDialog()
                val j = try {
                    JSONObject(reportJson ?: "")
                } catch (e: Exception) {
                    null
                }
                val patched = j != null && j.optBoolean("ok")
                val updated = g.copy(fpsCap = if (patched) cap else -1)
                GameLibrary.save(this, updated)
                if (patched) {
                    refreshLibrary()
                } else {
                    Toast.makeText(
                        this,
                        "Could not apply the FPS limit - launching without it",
                        Toast.LENGTH_SHORT
                    ).show()
                }
                if (updated.engineMajor == 3) Game3Activity.launch(this, updated.id)
                else GameActivity.launch(this, updated.id)
            }
        }
    }

    private fun playMusicAt(index: Int) {
        if (music.isEmpty()) return
        val idx = ((index % music.size) + music.size) % music.size
        try {
            stopMusicPlayerOnly()
            player = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                setDataSource(music[idx].path)
                setOnCompletionListener {
                    playMusicAt(musicIndex + 1)
                }
                prepare()
                start()
            }
            musicIndex = idx
            musicBar.visibility = View.VISIBLE
            musicHandler.removeCallbacks(musicTick)
            musicHandler.post(musicTick)
        } catch (e: Exception) {
            Toast.makeText(this, "Could not play ${music[idx].name}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun toggleMusic() {
        val p = player ?: return
        try {
            if (p.isPlaying) p.pause() else p.start()
        } catch (e: Exception) {
            if (musicIndex in music.indices) playMusicAt(musicIndex)
        }
        updateMusicBar()
    }

    private fun pauseMusic() {
        player?.let {
            try {
                if (it.isPlaying) it.pause()
            } catch (e: Exception) {
            }
        }
        updateMusicBar()
    }

    private fun stopMusic() {
        stopMusicPlayerOnly()
        musicIndex = -1
        musicBar.visibility = View.GONE
        musicHandler.removeCallbacks(musicTick)
    }

    private fun stopMusicPlayerOnly() {
        player?.let {
            try {
                if (it.isPlaying) it.stop()
            } catch (e: Exception) {
            }
            it.release()
        }
        player = null
    }

    private fun updateMusicBar() {
        val p = player ?: return
        if (musicIndex in music.indices) {
            musicTitle.text = music[musicIndex].name
        }
        val playing = try {
            p.isPlaying
        } catch (e: Exception) {
            false
        }
        musicPlayBtn.text =
            if (playing) IconGlyphs.PAUSE else IconGlyphs.PLAY_ARROW
    }

    private fun importMedia(uris: List<Uri>, kind: String) {
        if (uris.isEmpty()) return
        val label = if (kind == "music") "music" else "video"
        val progTitle = Ui.body(this, "Importing $label...")
        val progStage = Ui.body(this, "Copying files into the app...", true)
        val bar = ProgressBar(this).apply { isIndeterminate = true }
        val box = Ui.vertical(this, 22).apply { addView(progTitle); addView(progStage); addView(bar) }
        importDialog?.dismiss()
        importDialog = NmDialog(this).view(box)
        importDialog?.setCancelable(false)
        importDialog?.show()

        thread {
            val ok = mutableListOf<String>()
            val failed = mutableListOf<String>()
            for (uri in uris) {
                val name = queryName(uri) ?: "file"
                runOnUiThread { progStage.text = name }
                val item = MediaLibrary.import(this, uri, name, kind)
                if (item != null) ok.add(item.name) else failed.add(name)
            }
            runOnUiThread {
                finishImportDialog()
                refreshLibrary()
                NmDialog(this)
                    .title("Import complete")
                    .message(
                        buildString {
                            if (ok.isNotEmpty())
                                append("Added ${ok.size} $label file(s):\n")
                                    .append(ok.joinToString("\n") { "  - $it" })
                            if (failed.isNotEmpty()) {
                                if (isNotEmpty()) append("\n\n")
                                append("Could not import:\n")
                                    .append(failed.joinToString("\n") { "  - $it" })
                            }
                        }
                    )
                    .positive("OK")
                    .show()
            }
        }
    }

    private fun queryName(uri: Uri): String? = try {
        contentResolver.query(uri, null, null, null, null)?.use { c ->
            val idx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && c.moveToFirst()) c.getString(idx) else uri.lastPathSegment
        }
    } catch (e: Exception) {
        uri.lastPathSegment
    }

    private fun importFolder(tree: Uri) {
        try {
            contentResolver.takePersistableUriPermission(
                tree,
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        } catch (e: Exception) {
        }

        val progTitle = Ui.body(this, "Scanning folder...")
        val progStage = Ui.body(this, "Looking for game data...", true)
        val bar = ProgressBar(this).apply { isIndeterminate = true }
        val box = Ui.vertical(this, 22).apply { addView(progTitle); addView(progStage); addView(bar) }
        importDialog?.dismiss()
        importDialog = NmDialog(this).view(box)
        importDialog?.setCancelable(false)
        importDialog?.show()

        val progress = object : NativeBridge.Progress {
            override fun onProgress(stage: String, pct: Int, msg: String) {
                runOnUiThread { progStage.text = "[$stage] $msg" }
            }
        }

        thread {
            val (candidates, scanNotes) = try {
                FolderScan.scan(contentResolver, tree)
            } catch (e: Exception) {
                runOnUiThread {
                    finishImportDialog()
                    Toast.makeText(this, "Scan failed: ${e.message}", Toast.LENGTH_LONG).show()
                }
                return@thread
            }

            if (candidates.isEmpty()) {
                runOnUiThread {
                    finishImportDialog()
                    NmDialog(this)
                        .title("No game found in this folder")
                        .message(
                            "NativeMorph looks for Godot game data: a .pck (with or " +
                                "without a side-by-side .exe launcher), a self-contained " +
                                ".exe, a .zip, a Godot .apk or an .obb.\n\n" +
                                (if (scanNotes.isEmpty()) "" else scanNotes.joinToString("\n")))
                        .positive("OK")
                        .show()
                }
                return@thread
            }

            val imported = mutableListOf<String>()
            val failures = mutableListOf<String>()
            val compileLines = mutableListOf<String>()

            for ((i, cand) in candidates.withIndex()) {
                runOnUiThread {
                    progTitle.text = "Importing ${i + 1}/${candidates.size}: ${cand.name}"
                    progStage.text = "Copying game data..."
                }
                val work = GameLibrary.createWork(this)
                val safe = Names.safeFile(cand.name, "game_${i}")
                val src = File(work, "source.${cand.ext}")

                try {
                    contentResolver.openInputStream(cand.uri)?.use { input ->
                        src.outputStream().use { output ->
                            input.copyTo(output, 1 shl 16)
                        }
                    } ?: throw IllegalStateException("cannot open ${cand.name}")
                } catch (e: Exception) {
                    failures.add("${cand.name}: copy failed (${e.message})")
                    work.deleteRecursively()
                    continue
                }

                val reportJson = try {
                    NativeBridge.importGame(
                        src.absolutePath,
                        work.absolutePath,
                        Profiles.optsJson(Prefs.profile(this), Prefs.fpsCap(this)),
                        progress,
                    )
                } catch (e: Exception) {
                    work.deleteRecursively()
                    failures.add("${cand.name}: ${e.message}")
                    continue
                }
                src.delete()
                File(work, "import.pck").delete()

                val j = try {
                    JSONObject(reportJson)
                } catch (e: Exception) {
                    work.deleteRecursively()
                    failures.add("${cand.name}: import crashed")
                    continue
                }
                if (!j.optBoolean("ok")) {
                    work.deleteRecursively()
                    failures.add("${cand.name}: ${j.optString("error", "import failed")}")
                    continue
                }

                val name = Names.clean(
                    j.optString("name").ifEmpty { cand.name },
                    cand.name,
                )
                val iconRel = j.optString("icon").orNullIfEmpty()

                val verify = j.optJSONObject("verify")
                if (verify != null) {
                    val fixed = mutableListOf<String>()
                    val remaining = mutableListOf<String>()
                    val issues = verify.optJSONArray("issues") ?: JSONArray()
                    for (k in 0 until issues.length()) {
                        val iss = issues.optJSONObject(k) ?: continue
                        if (iss.optBoolean("fixed"))
                            fixed.add(iss.optString("message"))
                        else
                            remaining.add(iss.optString("message"))
                    }
                    compileLines.add(
                        "$name: compile check ${if (verify.optBoolean("clean")) "clean" else "finished"} - " +
                            "${verify.optInt("scripts")} scripts, ${verify.optInt("resources")} resources"
                    )
                    fixed.forEach { compileLines.add("  [fixed] $it") }
                    remaining.forEach { compileLines.add("  [note ] $it") }
                }
                when (j.optString("camera")) {
                    "patched" -> compileLines.add(
                        "$name: camera compat layer injected (drag-to-look works with the on-screen sticks)")
                    "ok" -> compileLines.add(
                        "$name: camera controls already work with touch - nothing to patch")
                    "skipped" -> compileLines.add(
                        "$name: camera patch skipped (compiled project settings kept)")
                }

                GameLibrary.save(
                    this,
                    GameMeta(
                        id = work.name,
                        name = name,
                        engineVersion = j.optString("engine_version", "?"),
                        pckAbsPath = File(work, "game.pck").absolutePath,
                        sizeBytes = j.optLong("size_out", 0),
                        sizeHuman = j.optString("size_out_h", "?"),
                        importedAt = System.currentTimeMillis(),
                        profile = Prefs.profile(this),
                        layoutOverride = null,
                        notesJson = j.optJSONArray("notes")?.toString() ?: "[]",
                        files = j.optInt("files", 0),
                        iconPath = iconRel?.let { File(work, it).absolutePath },
                        fpsCap = Prefs.fpsCap(this),
                    ),
                )
                imported.add("$name (${j.optString("size_in_h")} -> ${j.optString("size_out_h")})")
            }

            runOnUiThread {
                finishImportDialog()
                refreshLibrary()
                val sb = StringBuilder()
                if (imported.isNotEmpty())
                    sb.append("Imported ${imported.size} game(s):\n")
                        .append(imported.joinToString("\n") { "  - $it" })
                if (compileLines.isNotEmpty()) {
                    if (sb.isNotEmpty()) sb.append("\n\n")
                    sb.append("Compile check & auto-repair:\n")
                        .append(compileLines.joinToString("\n"))
                }
                if (failures.isNotEmpty()) {
                    if (sb.isNotEmpty()) sb.append("\n\n")
                    sb.append("Could not import ${failures.size} file(s):\n")
                        .append(failures.joinToString("\n") { "  - $it" })
                }
                if (scanNotes.isNotEmpty()) sb.append("\n\n").append(scanNotes.joinToString("\n"))
                NmDialog(this)
                    .title(
                        if (failures.isEmpty() && imported.isNotEmpty())
                            "Import complete"
                        else "Import finished"
                    )
                    .message(sb.toString().ifEmpty { "Nothing was imported." })
                    .positive("OK")
                    .show()
            }
        }
    }

    private fun String.orNullIfEmpty(): String? = if (isEmpty()) null else this

    private fun finishImportDialog() {
        importDialog?.dismiss()
        importDialog = null
    }

    private fun checkForCrashedGames() {
        val crashed = CrashSentinel.crashedGames(this)
        if (crashed.isEmpty()) return
        val (gameId, _) = crashed.first()
        val meta = GameLibrary.get(this, gameId) ?: run {
            CrashSentinel.clearMarker(this, gameId)
            return
        }
        CrashSentinel.clearMarker(this, gameId)

        NmDialog(this)
            .title("${meta.name} stopped unexpectedly")
            .message(
                "The game crashed or was killed during its last run.\n\n" +
                    "NativeMorph can auto-repair it: the pack is re-compiled and " +
                    "verified (broken settings are fixed from the game's own " +
                    "source), and the game relaunches with the safe " +
                    "Compatibility renderer."
            )
            .positive("Repair") { repairGame(meta) }
            .negative("Skip")
            .show()
    }

    private fun repairGame(meta: GameMeta) {
        val progTitle = Ui.body(this, "Repairing ${meta.name}...")
        val progStage = Ui.body(this, "Re-compiling the pack...", true)
        val bar = ProgressBar(this).apply { isIndeterminate = true }
        val box = Ui.vertical(this, 22).apply { addView(progTitle); addView(progStage); addView(bar) }
        importDialog?.dismiss()
        importDialog = NmDialog(this).view(box)
        importDialog?.setCancelable(false)
        importDialog?.show()

        val progress = object : NativeBridge.Progress {
            override fun onProgress(stage: String, pct: Int, msg: String) {
                runOnUiThread { progStage.text = "[$stage] $msg" }
            }
        }

        thread {
            val reportJson = try {
                NativeBridge.repairGame(
                    meta.pckAbsPath,
                    File(meta.pckAbsPath).parent ?: "",
                    Profiles.optsJson(Profiles.COMPAT, Prefs.fpsCap(this)),
                    progress,
                )
            } catch (e: Exception) {
                null
            }
            runOnUiThread {
                finishImportDialog()
                val j = try {
                    JSONObject(reportJson ?: "")
                } catch (e: Exception) {
                    null
                }
                if (j != null && j.optBoolean("ok")) {
                    GameLibrary.save(this, meta.copy(profile = Profiles.COMPAT))
                    Toast.makeText(
                        this,
                        "Repair complete - launching with the safe renderer",
                        Toast.LENGTH_SHORT
                    ).show()
                    refreshLibrary()
                    launchGame(meta.copy(profile = Profiles.COMPAT))
                } else {
                    NmDialog(this)
                        .title("Repair failed")
                        .message(
                            j?.optString("error")
                                ?: "The pack could not be repaired on-device."
                        )
                        .positive("OK")
                        .show()
                }
            }
        }
    }

    private fun checkForUpdates(manual: Boolean) {
        UpdateChecker.checkAsync { upd ->
            runOnUiThread {
                if (upd == null) {
                    if (manual)
                        Toast.makeText(
                            this, "No update found (you are up to date)",
                            Toast.LENGTH_SHORT
                        ).show()
                    return@runOnUiThread
                }
                val current = UpdateChecker.currentVersion(this)
                if (!UpdateChecker.isNewer(current, upd.version)) {
                    if (manual)
                        Toast.makeText(this, "You are up to date (v$current)",
                            Toast.LENGTH_SHORT).show()
                    return@runOnUiThread
                }
                if (!manual && Prefs.skippedUpdate(this) == upd.version) {
                    return@runOnUiThread
                }
                XmbSounds.confirm()
                NmDialog(this)
                    .title("Update available - v${upd.version}")
                    .message(
                        "A new version of NativeMorph is available.\n\n" +
                            upd.notes + "\n\n" +
                            "You currently run v${current}."
                    )
                    .positive("Download") {
                        UpdateChecker.openDownload(this, upd)
                    }
                    .negative("Skip") {
                        Prefs.setSkippedUpdate(this, upd.version)
                    }
                    .show()
            }
        }
    }

    private fun showAbout() {
        NmDialog(this)
            .title("NativeMorph Engine")
            .message(
                "Run your Godot games natively on Android - no emulation.\n\n" +
                    "Embedded runtimes: Godot 4.7.2 and Godot 3.6.2 (ARM64).\n" +
                    "Import a game FOLDER: the engine data inside (.pck, " +
                    "self-contained .exe, .zip, Godot .apk, .obb) is detected " +
                    "automatically, compile-checked, auto-repaired when needed, " +
                    "optimized on-device and run from the app sandbox.\n\n" +
                    "This project used AI.\n\n" +
                    "UI icons: Material Symbols Rounded (Google, Apache-2.0)."
            )
            .positive("OK")
            .show()
    }

    private fun showGameSheet(g: GameMeta) {
        val ctx = this
        val box = Ui.vertical(ctx, 6)
        box.addView(Ui.title(ctx, g.name))
        box.addView(
            Ui.body(ctx, "Godot ${g.engineVersion} - ${g.files} files - ${g.sizeHuman}", true)
        )

        box.addView(Ui.caption(ctx, "MOBILE UI LAYOUT").let { it.setPadding(0, Ui.dp(14f), 0, Ui.dp(4f)); it })
        var chosen = g.layoutOverride ?: Prefs.layout(ctx)
        val rows = LinkedHashMap<String, LinearLayout>()
        for (id in Layouts.all) {
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, Ui.dp(6f), 0, Ui.dp(6f))
                setOnClickListener {
                    chosen = id
                    rows.forEach { (k, v) -> v.alpha = if (k == id) 1f else 0.55f }
                }
            }
            val textCol = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
            }
            textCol.addView(Ui.body(ctx, Layouts.label(id)).apply { typeface = Typeface.DEFAULT_BOLD })
            textCol.addView(Ui.body(ctx, Layouts.description(id), true))
            row.addView(
                textCol,
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
            )
            rows[id] = row
            box.addView(row)
        }
        rows.forEach { (k, v) -> v.alpha = if (k == chosen) 1f else 0.55f }

        val scroll = android.widget.ScrollView(ctx)
        scroll.addView(box)
        NmDialog(ctx)
            .view(scroll)
            .positive(getString(R.string.play)) {
                GameLibrary.setLayoutOverride(ctx, g, if (chosen == Prefs.layout(ctx)) null else chosen)
                launchGame(g)
            }
            .negative("Close")
            .show()
    }

    private fun confirmDelete(g: GameMeta) {
        NmDialog(this)
            .title("Delete ${g.name}?")
            .message("The imported game data is removed from the app. " +
                "Your original files are not touched.")
            .positive(getString(R.string.delete)) {
                GameLibrary.delete(this, g.id)
                refreshLibrary()
            }
            .negative("Cancel")
            .show()
    }

    private fun showReport(g: GameMeta) {
        val sb = StringBuilder()
        sb.append("Engine: Godot ${g.engineVersion}\n")
        sb.append("Files in pack: ${g.files}\n")
        sb.append("Optimized size: ${g.sizeHuman}\n")
        sb.append("Profile: ${Profiles.description(g.profile)}\n\n")
        val notes = try {
            JSONArray(g.notesJson)
        } catch (e: Exception) {
            JSONArray()
        }
        sb.append(if (notes.length() == 0) "No portability notes." else formatNotes(notes))
        NmDialog(this)
            .title(getString(R.string.report))
            .message(sb.toString())
            .positive("OK")
            .show()
    }

    private fun formatNotes(notes: JSONArray): String {
        val sb = StringBuilder()
        for (i in 0 until notes.length()) {
            val n = notes.optJSONObject(i) ?: continue
            sb.append("- [${if (n.optBoolean("blocker")) "!" else "i"}] ${n.optString("message")}\n")
        }
        return sb.toString().trimEnd()
    }
}
