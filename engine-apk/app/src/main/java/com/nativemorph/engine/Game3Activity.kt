package com.nativemorph.engine

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.nativemorph.engine.core.CrashSentinel
import com.nativemorph.engine.core.GameLibrary
import com.nativemorph.engine.core.GameMeta
import com.nativemorph.engine.overlay.ControlOverlay
import org.nativemorph.god3x.FullScreenGodotApp

class Game3Activity : FullScreenGodotApp() {
    companion object {
        const val EXTRA_GAME_ID = GameActivity.EXTRA_GAME_ID

        fun launch(ctx: Context, gameId: String) {
            ctx.startActivity(
                Intent(ctx, Game3Activity::class.java).putExtra(EXTRA_GAME_ID, gameId)
            )
        }
    }

    private var gameId: String? = null
    private var meta: GameMeta? = null
    private lateinit var overlay: ControlOverlay

    override fun onCreate(savedInstanceState: Bundle?) {
        gameId = intent.getStringExtra(EXTRA_GAME_ID)
        meta = gameId?.let { GameLibrary.get(this, it) }

        if (meta == null) {
            finish()
            return
        }

        super.onCreate(savedInstanceState)

        gameId?.let { CrashSentinel.markRunning(this, it) }

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        hideSystemBars()

        overlay = ControlOverlay(this)
        addContentView(
            overlay,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            ),
        )
        overlay.attach(this, gameId ?: "", 3)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val newId = intent.getStringExtra(EXTRA_GAME_ID) ?: return
        if (newId == gameId) return
        GameActivity.restartGame(this, newId, true)
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        overlay.onRecordPermissionResult(requestCode, grantResults)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 9102) {
            overlay.onRecordProjectionResult(resultCode, data)
        }
    }

    override fun onGodotMainLoopStarted() {
        super.onGodotMainLoopStarted()
        gameId?.let { CrashSentinel.markCleanExit(this, it) }
    }

    override fun onDestroy() {
        gameId?.let { CrashSentinel.markCleanExit(this, it) }
        super.onDestroy()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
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
        args.add("--main-pack")
        args.add(m.pckAbsPath)
        return args
    }
}
