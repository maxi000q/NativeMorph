package com.nativemorph.engine

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.os.Handler
import android.os.Looper
import android.view.View
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.nativemorph.engine.core.CrashSentinel
import com.nativemorph.engine.core.GameLibrary
import com.nativemorph.engine.core.GameMeta
import com.nativemorph.engine.core.Gpu
import com.nativemorph.engine.core.Profiles
import com.nativemorph.engine.overlay.ControlOverlay
import com.nativemorph.engine.ui.Icons
import com.nativemorph.engine.ui.IconGlyphs
import com.nativemorph.engine.ui.Ui
import org.godotengine.godot.utils.ProcessPhoenix
import org.godotengine.godot.GodotActivity
import java.io.File

class GameActivity : GodotActivity() {
    companion object {
        const val EXTRA_GAME_ID = "game_id"
        const val EXTRA_FORCE_RENDERER = "force_renderer"
        private const val WATCHDOG_MS = 18_000L

        fun launch(ctx: Context, gameId: String, forceRenderer: String? = null) {
            ctx.startActivity(
                Intent(ctx, GameActivity::class.java)
                    .putExtra(EXTRA_GAME_ID, gameId)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    .apply { forceRenderer?.let { putExtra(EXTRA_FORCE_RENDERER, it) } }
            )
        }

        fun restartGame(
            act: Activity,
            gameId: String,
            engineMajor3: Boolean,
            forceRenderer: String? = null,
        ) {
            val main = Intent(act, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val target =
                if (engineMajor3) Game3Activity::class.java else GameActivity::class.java
            val game = Intent(act, target)
                .putExtra(EXTRA_GAME_ID, gameId)
                .apply { forceRenderer?.let { putExtra(EXTRA_FORCE_RENDERER, it) } }
            try {
                ProcessPhoenix.triggerRebirth(act, main, game)
            } catch (e: Exception) {
                act.finish()
                launch(act, gameId, forceRenderer)
            }
        }

        fun killGameProcess(act: Activity, gameId: String? = null) {
            if (gameId != null) {
                try {
                    CrashSentinel.markCleanExit(act, gameId)
                } catch (e: Exception) {
                }
            }
            try {
                ProcessPhoenix.triggerRebirth(
                    act,
                    Intent(act, MainActivity::class.java),
                )
            } catch (e: Exception) {
                act.finish()
            }
        }
    }

    private var gameId: String? = null
    private var meta: GameMeta? = null
    private var forceRenderer: String? = null
    private var mainLoopStarted = false
    private val main = Handler(Looper.getMainLooper())
    private val watchdog = Runnable { maybeEngineStuck() }

    override fun onCreate(savedInstanceState: Bundle?) {
        gameId = intent.getStringExtra(EXTRA_GAME_ID)
        meta = gameId?.let { GameLibrary.get(this, it) }
        forceRenderer = intent.getStringExtra(EXTRA_FORCE_RENDERER)

        if (meta == null) {
            finish()
            return
        }

        super.onCreate(savedInstanceState)

        gameId?.let { CrashSentinel.markRunning(this, it) }

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        hideSystemBars()

        findViewById<ControlOverlay>(R.id.control_overlay)?.attach(this, gameId ?: "")

        main.postDelayed(watchdog, WATCHDOG_MS)
    }

    override fun onDestroy() {
        main.removeCallbacks(watchdog)
        if (mainLoopStarted) gameId?.let { CrashSentinel.markCleanExit(this, it) }
        super.onDestroy()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val newId = intent.getStringExtra(EXTRA_GAME_ID) ?: return
        val newRenderer = intent.getStringExtra(EXTRA_FORCE_RENDERER)
        if (newId == gameId && newRenderer == forceRenderer) return
        restartGame(this, newId, false, newRenderer)
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        findViewById<ControlOverlay>(R.id.control_overlay)
            ?.onRecordPermissionResult(requestCode, grantResults)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 9102) {
            findViewById<ControlOverlay>(R.id.control_overlay)
                ?.onRecordProjectionResult(resultCode, data)
        }
    }

    private fun hideSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    override fun getCommandLine(): MutableList<String> {
        val args: MutableList<String> = ArrayList(super.getCommandLine() ?: emptyList())
        val m = meta ?: return args
        args += listOf("--main-pack", m.pckAbsPath)
        val renderer = forceRenderer ?: Gpu.launchRenderer(m.profile)
        if (renderer != null) args += listOf("--rendering-method", renderer)
        if (m.profile == Profiles.BATTERY && m.fpsCap <= 0)
            args += listOf("--fixed-fps", "60")
        return args
    }

    override fun onGodotSetupCompleted() {
        super.onGodotSetupCompleted()
        main.removeCallbacks(watchdog)

        main.postDelayed(watchdog, WATCHDOG_MS / 2)
    }

    override fun onGodotMainLoopStarted() {
        super.onGodotMainLoopStarted()
        mainLoopStarted = true
        main.removeCallbacks(watchdog)

        gameId?.let { CrashSentinel.markCleanExit(this, it) }
    }

    private fun maybeEngineStuck() {
        if (mainLoopStarted || isFinishing || isDestroyed) return
        val m = meta ?: return
        val pck = File(m.pckAbsPath)
        val exists = pck.isFile
        val size = if (exists) pck.length() else 0L

        val diag = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(Ui.dp(26f), Ui.dp(26f), Ui.dp(26f), Ui.dp(18f))
            setBackgroundColor(0xF20B0714.toInt())
        }
        diag.addView(Icons.icon(this, IconGlyphs.WARNING, 44f, 0xFFFFB454.toInt()).apply {
            gravity = Gravity.CENTER_HORIZONTAL
        })
        diag.addView(TextView(this).apply {
            text = "${m.name} did not start"
            setTextColor(0xFFEDF0F7.toInt())
            textSize = 21f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(0, Ui.dp(14f), 0, Ui.dp(4f))
        })
        val packOk = exists && size > 0
        diag.addView(TextView(this).apply {
            text = buildString {
                append("The engine did not reach its main loop.\n\n")
                append("Game pack: ")
                append(when {
                    !exists -> "missing (re-import the game)"
                    size <= 0 -> "empty (re-import the game)"
                    else -> "present (${m.sizeHuman})"
                })
                append("\nRuntime: Godot ${m.engineVersion} (4.7.2 engine)")
                append("\nProfile: ${Profiles.label(m.profile)}")
                append("\n\nMost black-screen games are fixed by running them " +
                    "with the conservative OpenGL renderer.")
            }
            setTextColor(0xFF9AA3B5.toInt())
            textSize = 14f
            setLineSpacing(0f, 1.35f)
        })

        val retry = Button(this).apply {
            text = "Retry with Compatibility renderer (GL)"
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                setColor(0xFF6C4DFF.toInt())
                cornerRadius = Ui.dp(14f).toFloat()
            }
            setOnClickListener {
                restartGame(this@GameActivity, m.id, false, "gl_compatibility")
            }
        }
        diag.addView(retry, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(52f)).apply {
            topMargin = Ui.dp(18f)
        })
        val back = Button(this).apply {
            text = "Back to library"
            setTextColor(0xFF9AA3B5.toInt())
            background = GradientDrawable().apply {
                setColor(0xFF171221.toInt())
                cornerRadius = Ui.dp(14f).toFloat()
                setStroke(1, 0xFF2A3244.toInt())
            }
            setOnClickListener { killGameProcess(this@GameActivity, m.id) }
        }
        diag.addView(back, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(48f)).apply {
            topMargin = Ui.dp(10f)
        })

        setContentView(diag)
        findViewById<ControlOverlay>(R.id.control_overlay)?.visibility = View.GONE
    }

    override fun getGodotAppLayout(): Int = R.layout.activity_game
}
