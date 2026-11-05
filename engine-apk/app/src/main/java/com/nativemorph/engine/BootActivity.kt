package com.nativemorph.engine

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.view.WindowManager
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.nativemorph.engine.core.Prefs
import com.nativemorph.engine.ui.XmbWaveRenderer
import kotlin.math.exp
import kotlin.math.sin

class BootActivity : android.app.Activity() {
    private val wave = XmbWaveRenderer()
    private var start = 0L
    private var done = false

    private val tTextIn = 300f
    private val tTextOut = 2100f
    private val tWaveIn = 2600f
    private val tLogoIn = 3300f
    private val tSweep = 4400f
    private val tHold = 5400f
    private val tFadeOut = 6300f
    private val tEnd = 7000f

    private val wordmarkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        letterSpacing = 0.24f
        typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
    }

    private val logoPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        letterSpacing = 0.12f
        isFakeBoldText = true
        typeface = Typeface.create("sans-serif-thin", Typeface.NORMAL)
    }

    private val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xB3FFFFFF.toInt()
        textAlign = Paint.Align.CENTER
        letterSpacing = 0.40f
        typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
    }

    private val sweepPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fadePaint = Paint().apply { color = Color.BLACK }

    @SuppressLint("ClickableViewAccessibility")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Prefs.bootPlayed(this)) {
            finishToMenu()
            return
        }

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }

        val view = object : View(this) {
            override fun onDraw(c: Canvas) {
                val w = width.toFloat()
                val h = height.toFloat()
                val t = (SystemClock.elapsedRealtime() - start).toFloat()

                c.drawColor(Color.BLACK)

                if (t > tWaveIn) {
                    val surge = 0.35f + 0.65f * ((t - tWaveIn) / (tLogoIn - tWaveIn))
                        .coerceIn(0f, 1f)
                    wave.draw(c, w, h, t / 1000f + 7f, surge)
                }

                if (t in tTextIn..tTextOut) {
                    val p = (t - tTextIn) / (tTextOut - tTextIn)
                    val a = when {
                        p < 0.25f -> p / 0.25f
                        p > 0.8f -> (1f - p) / 0.2f
                        else -> 1f
                    }
                    wordmarkPaint.textSize = w * 0.030f
                    wordmarkPaint.alpha = (255 * a * 0.92f).toInt()
                    c.drawText(
                        "NATIVEMORPH ENGINE",
                        w / 2f, h / 2f,
                        wordmarkPaint,
                    )
                }

                if (t > tLogoIn) {
                    val p = ((t - tLogoIn) / (tHold - tLogoIn)).coerceIn(0f, 1f)
                    val ease = 1f - exp(-3.2f * p).toFloat()
                    val alpha = (p * 2.2f).coerceAtMost(1f) * ease
                    val scale = 0.92f + 0.10f * ease
                    logoPaint.textSize = w * 0.085f * scale
                    logoPaint.alpha = (255 * alpha).toInt()
                    c.drawText("NativeMorph", w / 2f, h * 0.475f, logoPaint)
                    subPaint.textSize = w * 0.018f
                    subPaint.alpha = (255 * alpha * 0.85f).toInt()
                    c.drawText("ENGINE", w / 2f, h * 0.475f + w * 0.055f, subPaint)
                }

                if (t > tSweep && t < tSweep + 700f) {
                    val p = (t - tSweep) / 700f
                    val sx = w * (-0.3f + 1.6f * p)
                    sweepPaint.shader = LinearGradient(
                        sx - w * 0.18f, 0f, sx + w * 0.18f, 0f,
                        intArrayOf(
                            0x00FFFFFF.toInt(), 0x66FFFFFF.toInt(), 0x00FFFFFF.toInt(),
                        ),
                        floatArrayOf(0f, 0.5f, 1f),
                        Shader.TileMode.CLAMP,
                    )
                    c.drawRect(
                        sx - w * 0.2f, h * 0.38f, sx + w * 0.2f, h * 0.55f,
                        sweepPaint,
                    )
                }

                if (t > tFadeOut) {
                    fadePaint.alpha =
                        (255 * ((t - tFadeOut) / (tEnd - tFadeOut)).coerceIn(0f, 1f)).toInt()
                    c.drawRect(0f, 0f, w, h, fadePaint)
                }

                if (t >= tEnd) finishToMenu()

                postInvalidateOnAnimation()
            }
        }
        view.setOnClickListener { finishToMenu() }
        setContentView(view)
        start = SystemClock.elapsedRealtime()
        playChime()
    }

    private fun finishToMenu() {
        if (done) return
        done = true
        Prefs.setBootPlayed(this)
        startActivity(
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        )
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
        finish()
    }

    private fun playChime() {
        try {
            val sr = 44100
            val durMs = 4200
            val n = sr * durMs / 1000
            val pcm = ShortArray(n)
            val freqs = floatArrayOf(220f, 277.18f, 329.63f, 440f, 110f)
            val gains = floatArrayOf(0.16f, 0.11f, 0.12f, 0.10f, 0.12f)
            for (i in 0 until n) {
                val t = i.toFloat() / sr

                val env = when {
                    t < 1.8f -> (t / 1.8f) * (t / 1.8f)
                    else -> exp(-(t - 1.8f) * 0.55f).toFloat()
                }
                var v = 0f
                for (k in freqs.indices) {
                    v += (gains[k] *
                        sin(2.0 * Math.PI * (freqs[k] + 0.7f * sin(t * 0.9f + k)) * t)).toFloat()
                }
                pcm[i] = (v * env * Short.MAX_VALUE * 0.55f).toInt().toShort()
            }
            val track = AudioTrack(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build(),
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sr)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
                n * 2,
                AudioTrack.MODE_STATIC,
                0,
            )
            track.write(pcm, 0, n)
            track.play()
        } catch (e: Exception) {
        }
    }

    override fun onBackPressed() {
    }
}
