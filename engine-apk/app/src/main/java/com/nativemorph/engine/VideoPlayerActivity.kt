package com.nativemorph.engine

import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.nativemorph.engine.core.MediaItem
import com.nativemorph.engine.ui.IconGlyphs
import com.nativemorph.engine.ui.Icons
import com.nativemorph.engine.ui.Ui
import java.util.Locale

class VideoPlayerActivity : android.app.Activity(),
    SurfaceHolder.Callback, MediaPlayer.OnPreparedListener,
    MediaPlayer.OnCompletionListener, MediaPlayer.OnErrorListener,
    MediaPlayer.OnVideoSizeChangedListener {

    companion object {
        private const val EXTRA_PATH = "video_path"
        private const val EXTRA_NAME = "video_name"

        private val SPEEDS = floatArrayOf(1f, 1.5f, 2f, 3f, 4f, 6f, 8f, 0.5f)

        private const val S_IDLE = 0
        private const val S_PREPARING = 1
        private const val S_READY = 2
        private const val S_PLAYING = 3
        private const val S_PAUSED = 4
        private const val S_DONE = 5
        private const val S_ERROR = 6

        fun launch(ctx: Context, item: MediaItem) {
            ctx.startActivity(
                Intent(ctx, VideoPlayerActivity::class.java)
                    .putExtra(EXTRA_PATH, item.path)
                    .putExtra(EXTRA_NAME, item.name)
            )
        }
    }

    private var player: MediaPlayer? = null
    private lateinit var surface: SurfaceView
    private lateinit var controls: LinearLayout
    private lateinit var playBtn: TextView
    private lateinit var speedBtn: TextView
    private lateinit var seek: SeekBar
    private lateinit var timeNow: TextView
    private lateinit var timeTotal: TextView
    private lateinit var title: TextView
    private val handler = Handler(Looper.getMainLooper())
    private var controlsVisible = true
    private var state = S_IDLE
    private var wantPlay = true
    private var speedIdx = 0
    private var seeking = false
    private var videoW = 0
    private var videoH = 0
    private var videoPath: String? = null
    private var lastPosition = 0
    private var resumeAt = 0
    private val hideControls = Runnable { setControlsVisible(false) }

    private val tick = object : Runnable {
        override fun run() {
            val p = player
            if (p != null && (state == S_PLAYING || state == S_PAUSED)) {
                try {
                    val dur = p.duration
                    if (dur > 0) {
                        if (!seeking) {
                            val pos = p.currentPosition
                            lastPosition = pos
                            seek.progress = pos
                            timeNow.text = fmt(pos)
                        }
                        if (state == S_PLAYING) scheduleHide()
                    }
                } catch (e: Exception) {
                }
            }
            handler.postDelayed(this, 250)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }

        val path = intent.getStringExtra(EXTRA_PATH) ?: run { finish(); return }
        val name = intent.getStringExtra(EXTRA_NAME) ?: "Video"
        videoPath = path

        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }

        surface = SurfaceView(this)
        surface.holder.addCallback(this)
        root.addView(
            surface,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        player = MediaPlayer()
        player?.let { p ->
            p.setOnPreparedListener(this)
            p.setOnCompletionListener(this)
            p.setOnErrorListener(this)
            p.setOnVideoSizeChangedListener(this)
            try {
                p.setDataSource(this, Uri.fromFile(java.io.File(path)))
                p.setScreenOnWhilePlaying(true)
                state = S_PREPARING
                p.prepareAsync()
            } catch (e: Exception) {
                Toast.makeText(this, "Could not open video", Toast.LENGTH_LONG).show()
                finish()
                return
            }
        }

        buildControls(name)
        root.addView(
            controls,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM
            ).apply {
                marginStart = Ui.dp(20f); marginEnd = Ui.dp(20f); bottomMargin = Ui.dp(20f)
            }
        )

        root.setOnClickListener { setControlsVisible(!controlsVisible) }
        setContentView(root)
        handler.post(tick)
    }

    private fun ctrlButton(
        glyph: String,
        sizeDp: Int,
        tint: Int,
        onClick: () -> Unit,
    ): TextView {
        val bg = GradientDrawable().apply {
            setColor(0x26FFFFFF.toInt())
            cornerRadius = Ui.dp((sizeDp / 2f)).toFloat()
            setStroke(1, 0x40FFFFFF.toInt())
        }
        return Icons.icon(this, glyph, sizeDp * 0.42f, tint).apply {
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            background = RippleDrawable(ColorStateList.valueOf(0x339C86FF.toInt()), bg, null)
            setOnTouchListener { v, ev ->
                when (ev.actionMasked) {
                    android.view.MotionEvent.ACTION_DOWN -> v.alpha = 0.65f
                    android.view.MotionEvent.ACTION_UP,
                    android.view.MotionEvent.ACTION_CANCEL -> v.alpha = 1f
                }
                false
            }
            setOnClickListener { onClick(); if (state == S_PLAYING) scheduleHide() }
            layoutParams = LinearLayout.LayoutParams(Ui.dp(sizeDp.toFloat()), Ui.dp(sizeDp.toFloat())).apply {
                marginStart = Ui.dp(5f); marginEnd = Ui.dp(5f)
            }
        }
    }

    private fun buildControls(name: String) {
        controls = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(Ui.dp(20f), Ui.dp(14f), Ui.dp(20f), Ui.dp(16f))
            isClickable = true
            isFocusable = true
            background = GradientDrawable().apply {
                setColor(0xD9050812.toInt())
                cornerRadius = Ui.dp(18f).toFloat()
                setStroke(1, 0x33FFFFFF.toInt())
            }
        }

        title = TextView(this).apply {
            text = name
            setTextColor(0xFFEDF0F7.toInt())
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 1
        }
        controls.addView(title)

        val seekRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, Ui.dp(10f), 0, Ui.dp(4f))
        }
        timeNow = TextView(this).apply {
            text = "0:00"
            setTextColor(0xFF9AA3B5.toInt())
            textSize = 12f
        }
        seekRow.addView(timeNow)
        seek = SeekBar(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                .also { it.setMargins(Ui.dp(10f), 0, Ui.dp(10f), 0) }
            progressTintList = ColorStateList.valueOf(0xFF9C86FF.toInt())
            thumbTintList = ColorStateList.valueOf(0xFF9C86FF.toInt())
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, v: Int, fromUser: Boolean) {
                    if (fromUser) {
                        seeking = true
                        timeNow.text = fmt(v)
                    }
                }

                override fun onStartTrackingTouch(sb: SeekBar?) {
                    handler.removeCallbacks(hideControls)
                    seeking = true
                }

                override fun onStopTrackingTouch(sb: SeekBar?) {
                    seeking = false
                    val target = sb?.progress ?: 0
                    val p = player
                    when {
                        p == null -> rebuildPlayer(target)
                        state == S_ERROR -> rebuildPlayer(target)
                        state == S_PLAYING || state == S_PAUSED || state == S_DONE -> {
                            try {
                                lastPosition = target
                                p.seekTo(target)
                                if (state == S_DONE) {
                                    state = S_PAUSED
                                    startPlayback()
                                }
                            } catch (e: Exception) {
                                rebuildPlayer(target)
                            }
                        }
                    }
                    scheduleHide()
                }
            })
        }
        seekRow.addView(seek)
        timeTotal = TextView(this).apply {
            setTextColor(0xFF9AA3B5.toInt())
            textSize = 12f
        }
        seekRow.addView(timeTotal)
        controls.addView(seekRow)

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }

        btnRow.addView(ctrlButton(IconGlyphs.FAST_REWIND, 52, 0xFFEDF0F7.toInt()) { skip(-10000) })
        playBtn = ctrlButton(IconGlyphs.PAUSE, 64, 0xFF9C86FF.toInt()) { togglePlay() }
        (playBtn.background as? RippleDrawable)?.let { rd ->
            (rd.getDrawable(0) as? GradientDrawable)?.apply {
                setColor(0x336C4DFF.toInt())
                setStroke(2, 0x806C4DFF.toInt())
            }
        }
        btnRow.addView(playBtn)
        btnRow.addView(ctrlButton(IconGlyphs.FAST_FORWARD, 52, 0xFFEDF0F7.toInt()) { skip(10000) })

        speedBtn = TextView(this).apply {
            text = speedLabel()
            setTextColor(0xFF9C86FF.toInt())
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            setPadding(Ui.dp(16f), 0, Ui.dp(16f), 0)
            val chip = GradientDrawable().apply {
                setColor(0x26FFFFFF.toInt())
                cornerRadius = Ui.dp(13f).toFloat()
                setStroke(1, 0x4D6C4DFF.toInt())
            }
            background = RippleDrawable(
                ColorStateList.valueOf(0x339C86FF.toInt()), chip, null,
            )
            setOnTouchListener { v, ev ->
                when (ev.actionMasked) {
                    android.view.MotionEvent.ACTION_DOWN -> v.alpha = 0.65f
                    android.view.MotionEvent.ACTION_UP,
                    android.view.MotionEvent.ACTION_CANCEL -> v.alpha = 1f
                }
                false
            }
            setOnClickListener { cycleSpeed(); if (state == S_PLAYING) scheduleHide() }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, Ui.dp(52f)
            ).apply {
                marginStart = Ui.dp(10f); marginEnd = Ui.dp(10f)
                gravity = Gravity.CENTER_VERTICAL
            }
        }
        btnRow.addView(speedBtn)
        btnRow.addView(ctrlButton(IconGlyphs.CLOSE, 52, 0xFF9AA3B5.toInt()) { finish() })
        controls.addView(btnRow)
    }

    private fun speedLabel(): String {
        val s = SPEEDS[speedIdx]
        return if (s == s.toInt().toFloat()) "${s.toInt()}x" else "${s}x"
    }

    private fun cycleSpeed() {
        val next = (speedIdx + 1) % SPEEDS.size
        if (applySpeed(SPEEDS[next])) {
            speedIdx = next
            speedBtn.text = speedLabel()
            Toast.makeText(this, "Speed ${speedLabel()}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun applySpeed(speed: Float): Boolean {
        val p = player ?: return false
        if (state != S_PLAYING && state != S_PAUSED && state != S_READY && state != S_DONE)
            return false
        return try {
            val wasPlaying = state == S_PLAYING || p.isPlaying
            p.playbackParams = p.playbackParams.setSpeed(speed).setPitch(1f)
            if (wasPlaying) p.start() else p.pause()
            true
        } catch (e: Exception) {
            Toast.makeText(this, "This video does not support ${speed}x", Toast.LENGTH_SHORT).show()
            false
        }
    }

    private fun rebuildPlayer(positionMs: Int) {
        val path = videoPath ?: return
        try {
            player?.release()
        } catch (e: Exception) {
        }
        player = null
        lastPosition = positionMs
        val p = MediaPlayer()
        player = p
        p.setOnPreparedListener(this)
        p.setOnCompletionListener(this)
        p.setOnErrorListener(this)
        p.setOnVideoSizeChangedListener(this)
        try {
            p.setDataSource(this, Uri.fromFile(java.io.File(path)))
            if (surface.holder.surface.isValid) {
                try {
                    p.setDisplay(surface.holder)
                } catch (e: Exception) {
                }
            }
            p.setScreenOnWhilePlaying(true)
            resumeAt = positionMs
            state = S_PREPARING
            playBtn.text = IconGlyphs.PAUSE
            p.prepareAsync()
        } catch (e: Exception) {
            markError("Could not reopen this video")
        }
    }

    private fun startPlayback() {
        val p = player ?: return
        try {
            if (state == S_DONE) {
                p.seekTo(0)
                p.playbackParams = p.playbackParams.setSpeed(SPEEDS[speedIdx]).setPitch(1f)
                lastPosition = 0
            }
            p.start()
            state = S_PLAYING
            wantPlay = true
            playBtn.text = IconGlyphs.PAUSE
            scheduleHide()
        } catch (e: Exception) {
            rebuildPlayer(lastPosition)
        }
    }

    private fun pausePlayback() {
        val p = player ?: return
        try {
            p.pause()
            state = S_PAUSED
            wantPlay = false
            playBtn.text = IconGlyphs.PLAY_ARROW
            handler.removeCallbacks(hideControls)
            setControlsVisible(true)
        } catch (e: Exception) {
            rebuildPlayer(lastPosition)
        }
    }

    private fun togglePlay() {
        val p = player
        when {
            p == null -> rebuildPlayer(lastPosition)
            state == S_PREPARING ->
                Toast.makeText(this, "Loading video...", Toast.LENGTH_SHORT).show()
            state == S_ERROR -> rebuildPlayer(lastPosition)
            else -> {
                val playing = try {
                    state == S_PLAYING || p.isPlaying
                } catch (e: Exception) {
                    false
                }
                if (playing) pausePlayback() else startPlayback()
            }
        }
    }

    private fun skip(ms: Int) {
        val p = player ?: return
        if (state == S_PREPARING || state == S_IDLE) return
        if (state == S_ERROR) {
            rebuildPlayer((lastPosition + ms).coerceAtLeast(0))
            return
        }
        try {
            val dur = p.duration
            if (dur <= 0) return
            val from = try {
                p.currentPosition
            } catch (e: Exception) {
                lastPosition
            }
            val target = (from + ms).coerceIn(0, dur)
            lastPosition = target
            p.seekTo(target)
            if (state == S_DONE && target < dur) {
                state = S_PAUSED
                if (wantPlay) startPlayback() else playBtn.text = IconGlyphs.PLAY_ARROW
            }
            playBtn.text =
                if (state == S_PLAYING || (wantPlay && state != S_PAUSED))
                    IconGlyphs.PAUSE
                else IconGlyphs.PLAY_ARROW
        } catch (e: Exception) {
            rebuildPlayer((lastPosition + ms).coerceAtLeast(0))
        }
    }

    private fun markError(msg: String) {
        state = S_ERROR
        playBtn.text = IconGlyphs.PLAY_ARROW
        setControlsVisible(true)
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }
    private fun setControlsVisible(v: Boolean) {
        controlsVisible = v
        controls.visibility = if (v) View.VISIBLE else View.GONE
        if (v) scheduleHide()
    }

    private fun scheduleHide() {
        handler.removeCallbacks(hideControls)
        handler.postDelayed(hideControls, 3500)
    }

    private fun fmt(ms: Int): String {
        val s = ms / 1000
        return String.format(Locale.getDefault(), "%d:%02d", s / 60, s % 60)
    }

    private fun fitVideo() {
        if (videoW <= 0 || videoH <= 0) return
        val vw = videoW.toFloat()
        val vh = videoH.toFloat()
        val sw = surface.width.toFloat()
        val sh = surface.height.toFloat()
        if (sw <= 0f || sh <= 0f) return
        val scale = Math.min(sw / vw, sh / vh)
        val w = (vw * scale).toInt()
        val h = (vh * scale).toInt()
        val lp = surface.layoutParams as FrameLayout.LayoutParams
        lp.width = w
        lp.height = h
        lp.gravity = Gravity.CENTER
        surface.layoutParams = lp
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        try {
            player?.setDisplay(holder)
        } catch (e: Exception) {
        }
    }

    override fun surfaceChanged(holder: SurfaceHolder, fmt: Int, w: Int, h: Int) {
        fitVideo()
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        try {
            player?.setDisplay(null)
        } catch (e: Exception) {
        }
    }

    override fun onPrepared(mp: MediaPlayer) {
        state = S_READY
        try {
            seek.max = mp.duration
            timeTotal.text = fmt(mp.duration)
            if (resumeAt > 0 && resumeAt < mp.duration) {
                mp.seekTo(resumeAt)
                seek.progress = resumeAt
                timeNow.text = fmt(resumeAt)
            }
            resumeAt = 0
        } catch (e: Exception) {
        }
        startPlayback()
    }

    override fun onCompletion(mp: MediaPlayer) {
        state = S_DONE
        wantPlay = false
        lastPosition = 0
        playBtn.text = IconGlyphs.REPLAY
        handler.removeCallbacks(hideControls)
        setControlsVisible(true)
    }

    override fun onVideoSizeChanged(mp: MediaPlayer, w: Int, h: Int) {
        videoW = w
        videoH = h
        fitVideo()
    }

    override fun onError(mp: MediaPlayer, what: Int, extra: Int): Boolean {
        state = S_ERROR
        playBtn.text = IconGlyphs.PLAY_ARROW
        handler.removeCallbacks(hideControls)
        setControlsVisible(true)
        Toast.makeText(
            this, "Playback error - tap play to resume from " + fmt(lastPosition),
            Toast.LENGTH_SHORT
        ).show()
        return true
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        try {
            player?.release()
        } catch (e: Exception) {
        }
        player = null
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (controlsVisible) setControlsVisible(false) else super.onBackPressed()
    }
}
