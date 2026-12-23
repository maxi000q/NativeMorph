package com.nativemorph.engine.core

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.view.PixelCopy
import android.view.Surface
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.view.Window
import java.io.File
import java.nio.ByteBuffer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

object KeyLabels {
    fun label(code: Int): String = when (code) {
        android.view.KeyEvent.KEYCODE_DPAD_UP -> "↑"
        android.view.KeyEvent.KEYCODE_DPAD_DOWN -> "↓"
        android.view.KeyEvent.KEYCODE_DPAD_LEFT -> "←"
        android.view.KeyEvent.KEYCODE_DPAD_RIGHT -> "→"
        android.view.KeyEvent.KEYCODE_DPAD_CENTER -> "OK"
        android.view.KeyEvent.KEYCODE_SPACE -> "SPACE"
        android.view.KeyEvent.KEYCODE_ENTER -> "ENTER"
        android.view.KeyEvent.KEYCODE_ESCAPE, android.view.KeyEvent.KEYCODE_BACK -> "ESC"
        android.view.KeyEvent.KEYCODE_TAB -> "TAB"
        android.view.KeyEvent.KEYCODE_SHIFT_LEFT, android.view.KeyEvent.KEYCODE_SHIFT_RIGHT -> "SHIFT"
        android.view.KeyEvent.KEYCODE_CTRL_LEFT, android.view.KeyEvent.KEYCODE_CTRL_RIGHT -> "CTRL"
        android.view.KeyEvent.KEYCODE_ALT_LEFT, android.view.KeyEvent.KEYCODE_ALT_RIGHT -> "ALT"
        android.view.KeyEvent.KEYCODE_BUTTON_A -> "A"
        android.view.KeyEvent.KEYCODE_BUTTON_B -> "B"
        android.view.KeyEvent.KEYCODE_BUTTON_X -> "X"
        android.view.KeyEvent.KEYCODE_BUTTON_Y -> "Y"
        android.view.KeyEvent.KEYCODE_BUTTON_START -> "START"
        android.view.KeyEvent.KEYCODE_BUTTON_SELECT -> "SELECT"
        android.view.KeyEvent.KEYCODE_BUTTON_L1 -> "L1"
        android.view.KeyEvent.KEYCODE_BUTTON_R1 -> "R1"
        android.view.KeyEvent.KEYCODE_BUTTON_L2 -> "L2"
        android.view.KeyEvent.KEYCODE_BUTTON_R2 -> "R2"
        else -> {
            val s = android.view.KeyEvent.keyCodeToString(code)
                .removePrefix("KEYCODE_").replace('_', ' ')
            if (s.length > 8) s.take(8) else s
        }
    }
}

class InputHud {
    private class Chip(
        val label: String,
        val kind: Int,
        var until: Long,
        var x: Float,
        var y: Float,
        var positional: Boolean,
    )

    companion object {
        const val KIND_KEY = 0
        const val KIND_TOUCH = 1
        private const val HOLD_MS = 350_000L
        private const val LINGER_MS = 450L
    }

    private val chips = ArrayList<Chip>()
    private val active = HashMap<String, Chip>()

    private val chipPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xE6232A3D.toInt()
    }
    private val chipStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f
        color = 0xFF8B7BFF.toInt()
    }
    private val chipHotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xE86C4DFF.toInt()
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt()
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x996C4DFF.toInt()
    }
    private val dotRim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f
        color = 0xCCFFFFFF.toInt()
    }
    private val cursorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt()
    }
    private val cursorRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.5f
        color = 0xFF6C4DFF.toInt()
    }
    private val cursorPath = Path()

    @Volatile
    private var cursorX = -1f

    @Volatile
    private var cursorY = -1f

    fun keyDown(code: Int) {
        val label = KeyLabels.label(code)
        press("$code", label, KIND_KEY, -1f, -1f)
    }

    fun keyUp(code: Int) {
        release("$code")
    }

    fun buttonDown(label: String, x: Float, y: Float) {
        press(label, label, KIND_TOUCH, x, y)
    }

    fun buttonUp(label: String) {
        release(label)
    }

    fun setCursor(x: Float, y: Float, visible: Boolean) {
        cursorX = if (visible) x else -1f
        cursorY = if (visible) y else -1f
    }

    fun clear() {
        synchronized(chips) {
            chips.clear()
            active.clear()
        }
        cursorX = -1f
    }

    private fun press(id: String, label: String, kind: Int, x: Float, y: Float) {
        if (label.isEmpty()) return
        val now = SystemClock.elapsedRealtime()
        synchronized(chips) {
            active[id]?.let { existing ->
                existing.until = now + HOLD_MS
                existing.x = x
                existing.y = y
                existing.positional = x >= 0f
                return
            }
            val chip = Chip(label, kind, now + HOLD_MS, x, y, x >= 0f)
            chips.add(chip)
            active[id] = chip
            while (chips.size > 24) {
                chips.removeAt(0)
            }
        }
    }

    private fun release(id: String) {
        val now = SystemClock.elapsedRealtime()
        synchronized(chips) {
            active.remove(id)?.let { it.until = now + LINGER_MS }
        }
    }

    fun draw(c: Canvas, viewW: Float, viewH: Float, scale: Float) {
        val now = SystemClock.elapsedRealtime()
        val pad = 12f * scale
        val chipH = 30f * scale
        val gap = 7f * scale
        val maxW = viewW * 0.44f

        labelPaint.textSize = 15f * scale
        val fm = labelPaint.fontMetrics

        val current: List<Chip>
        synchronized(chips) {
            val iter = chips.iterator()
            while (iter.hasNext()) {
                if (iter.next().until <= now) iter.remove()
            }
            current = ArrayList(chips)
        }

        for (ch in current) {
            if (ch.positional && ch.x in 0f..viewW && ch.y in 0f..viewH) {
                val r = 10f * scale
                c.drawCircle(ch.x, ch.y, r, dotPaint)
                c.drawCircle(ch.x, ch.y, r, dotRim)
            }
        }

        val stack = current.filter { !it.positional }
        if (stack.isNotEmpty()) {
            var x = viewW - pad
            var y = viewH - pad - chipH
            for (i in stack.indices.reversed()) {
                val ch = stack[i]
                val w = labelPaint.measureText(ch.label) + pad * 1.5f
                if (x - w < viewW - maxW) {
                    x = viewW - pad - w
                    y -= chipH + gap
                }
                if (y < viewH * 0.35f) break
                val hot = ch.until - now > LINGER_MS
                val rect = RectF(x - w, y, x, y + chipH)
                c.drawRoundRect(rect, chipH / 2f, chipH / 2f, if (hot) chipHotPaint else chipPaint)
                c.drawRoundRect(rect, chipH / 2f, chipH / 2f, chipStroke)
                c.drawText(
                    ch.label, x - w / 2f,
                    y + chipH / 2f - (fm.ascent + fm.descent) / 2f, labelPaint,
                )
                x -= w + gap
            }
        }

        val cx = cursorX
        val cy = cursorY
        if (cx >= 0f && cy >= 0f && cx < viewW && cy < viewH) {
            cursorPath.reset()
            val s = 1.6f * scale
            cursorPath.moveTo(cx, cy)
            cursorPath.lineTo(cx, cy + 29.4f * s)
            cursorPath.lineTo(cx + 6.8f * s, cy + 23.8f * s)
            cursorPath.lineTo(cx + 11.1f * s, cy + 32.8f * s)
            cursorPath.lineTo(cx + 15.7f * s, cy + 30.9f * s)
            cursorPath.lineTo(cx + 11.3f * s, cy + 22.2f * s)
            cursorPath.lineTo(cx + 18.4f * s, cy + 21.9f * s)
            cursorPath.close()
            c.drawPath(cursorPath, cursorRimPaint)
            c.drawPath(cursorPath, cursorPaint)
        }
    }
}

class GameRecorder(private val activity: Activity) {
    companion object {
        private const val FRAME_MS = 33L
        private const val BIT_RATE = 12_000_000
        private const val I_FRAME = 2

        fun supported(): Boolean = Build.VERSION.SDK_INT >= 26

        fun recordingsDir(ctx: android.content.Context): File =
            File(ctx.getExternalFilesDir(null), "media/video").apply { mkdirs() }
    }

    val running = AtomicBoolean(false)
    val hud = InputHud()
    var hudEnabled = true
    var audioEnabled = true
    var micEnabled = false
    var onSaved: ((File) -> Unit)? = null
    var onFailed: (() -> Unit)? = null
    var hidePlayerHud: (() -> Unit)? = null
    var showPlayerHud: (() -> Unit)? = null

    private var codec: MediaCodec? = null
    private var inputSurface: Surface? = null
    private var muxer: MediaMuxer? = null
    private var videoTrack = -1
    private var muxerStarted = false
    private var outFile: File? = null
    private var thread: HandlerThread? = null
    private var ioHandler: Handler? = null
    private var width = 0
    private var height = 0
    private var buffer: Bitmap? = null
    private var scale = 1f
    private val stopped = AtomicBoolean(false)
    private var basePts = -1L

    private var tapReader: NmAudioTap.Reader? = null
    private var micRecord: AudioRecord? = null
    private var audioCodec: MediaCodec? = null
    private var audioThread: Thread? = null
    private var audioTrack = -1
    private var audioFormatOk = false
    private var audioBasePts = -1L
    private var sampleRate = NmAudioTap.SAMPLE_RATE
    private var audioFramesRead = 0L

    fun start(): Boolean {
        if (!supported()) {
            onFailed?.invoke()
            return false
        }
        if (running.get()) return true

        val decor = activity.window.decorView
        val surfaceView = findSurfaceView(decor)
        val w: Int
        val h: Int
        if (surfaceView != null) {
            w = surfaceView.width
            h = surfaceView.height
        } else {
            w = decor.width
            h = decor.height
        }
        if (w <= 0 || h <= 0) {
            onFailed?.invoke()
            return false
        }
        width = even(w)
        height = even(h)

        return try {
            val format = MediaFormat.createVideoFormat(
                MediaFormat.MIMETYPE_VIDEO_AVC, width, height,
            ).apply {
                setInteger(
                    MediaFormat.KEY_COLOR_FORMAT,
                    MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface,
                )
                setInteger(MediaFormat.KEY_BIT_RATE, BIT_RATE)
                setInteger(MediaFormat.KEY_FRAME_RATE, 30)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, I_FRAME)
            }
            val c = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            c.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val surface = c.createInputSurface()
            c.start()
            codec = c
            inputSurface = surface

            val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
            val f = File(recordingsDir(activity), "NativeMorph-$stamp.mp4")
            muxer = MediaMuxer(f.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            outFile = f

            buffer = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            scale = width / 1080f

            stopped.set(false)
            basePts = -1L
            hud.clear()
            running.set(true)

            if (audioEnabled) {
                NmAudioTap.reset()
                NmAudioTap.start()
            }
            startAudioIfWanted()

            thread = HandlerThread("nm-recorder").also { it.start() }
            ioHandler = Handler(thread!!.looper)
            val srcView: View? = surfaceView
            val srcWindow: Window? = if (surfaceView == null) activity.window else null
            ioHandler?.post(loop(srcView, srcWindow))

            true
        } catch (e: Exception) {
            release()
            onFailed?.invoke()
            false
        }
    }

    private fun even(v: Int): Int = if (v % 2 == 0) v else v - 1

    private fun startAudioIfWanted() {
        if (!audioEnabled && !micEnabled) return
        if (!audioEnabled) {
            tapReader = null
        }
        startAudio()
    }

    private fun startAudio() {
        try {
            sampleRate = NmAudioTap.SAMPLE_RATE
            tapReader = NmAudioTap.newReader()
            if (micEnabled) {
                val minBuf = AudioRecord.getMinBufferSize(
                    sampleRate,
                    AudioFormat.CHANNEL_IN_STEREO,
                    AudioFormat.ENCODING_PCM_16BIT,
                )
                if (minBuf > 0) {
                    micRecord = AudioRecord(
                        android.media.MediaRecorder.AudioSource.MIC,
                        sampleRate,
                        AudioFormat.CHANNEL_IN_STEREO,
                        AudioFormat.ENCODING_PCM_16BIT,
                        minBuf * 4,
                    )
                    if (micRecord?.state != AudioRecord.STATE_INITIALIZED) {
                        try {
                            micRecord?.release()
                        } catch (e: Exception) {
                        }
                        micRecord = null
                    }
                }
            }
            audioFormat = MediaFormat.createAudioFormat(
                MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, 2,
            ).apply {
                setInteger(
                    MediaFormat.KEY_AAC_PROFILE,
                    MediaCodecInfo.CodecProfileLevel.AACObjectLC,
                )
                setInteger(MediaFormat.KEY_BIT_RATE, 128_000)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 65536)
            }
            val enc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            enc.configure(audioFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            enc.start()
            audioCodec = enc
            micRecord?.startRecording()
            audioThread = Thread(AudioLoop(), "nm-rec-audio").apply { start() }
        } catch (e: Exception) {
            stopAudio()
        }
    }

    private var audioFormat: MediaFormat? = null

    private inner class AudioLoop : Runnable {
        override fun run() {
            val enc = audioCodec ?: return
            val reader = tapReader
            val mic = micRecord
            val info = MediaCodec.BufferInfo()
            val chunk = ShortArray(NmAudioTap.SAMPLE_RATE / 10 * NmAudioTap.CHANNELS)
            val micBuf = if (mic != null) ShortArray(chunk.size) else null
            var idleSpins = 0
            while (!stopped.get()) {
                try {
                    var gotFrames = 0
                    val inIdx = enc.dequeueInputBuffer(10_000)
                    if (inIdx >= 0) {
                        val inBuf = enc.getInputBuffer(inIdx)!!
                        inBuf.clear()
                        var frames = 0
                        if (reader != null) {
                            frames = reader.read(chunk, chunk.size / NmAudioTap.CHANNELS)
                            if (frames > 0) {
                                val shorts = frames * NmAudioTap.CHANNELS
                                for (i in 0 until shorts) {
                                    inBuf.putShort(chunk[i])
                                }
                                audioFramesRead += frames
                                gotFrames += frames
                            }
                        }
                        if (frames == 0 && micBuf != null && mic != null) {
                            val n = mic.read(micBuf, 0, micBuf.size)
                            if (n > 0) {
                                for (i in 0 until n) {
                                    inBuf.putShort(micBuf[i])
                                }
                                val f = n / NmAudioTap.CHANNELS
                                audioFramesRead += f
                                gotFrames += f
                            }
                        }
                        if (gotFrames > 0) {
                            val pts = (audioFramesRead * 1_000_000L) / sampleRate
                            enc.queueInputBuffer(
                                inIdx, 0, gotFrames * NmAudioTap.BYTES_PER_FRAME,
                                pts - (gotFrames * 1_000_000L) / sampleRate,
                                0,
                            )
                        } else {
                            enc.queueInputBuffer(inIdx, 0, 0, 0, 0)
                        }
                    }
                    if (gotFrames == 0) {
                        idleSpins++
                        if (idleSpins % 40 == 0 && reader != null && reader.lagSeconds() < 0.05) {
                            Thread.sleep(20)
                        }
                    } else {
                        idleSpins = 0
                    }
                    drainAudio(enc, info)
                } catch (e: Exception) {
                    return
                }
            }
            try {
                val inIdx = enc.dequeueInputBuffer(50_000)
                if (inIdx >= 0) {
                    enc.queueInputBuffer(
                        inIdx, 0, 0, 0,
                        MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                    )
                }
                drainAudio(enc, info)
            } catch (e: Exception) {
            }
        }
    }

    private fun drainAudio(enc: MediaCodec, info: MediaCodec.BufferInfo) {
        while (true) {
            val idx = enc.dequeueOutputBuffer(info, 0)
            when {
                idx == MediaCodec.INFO_TRY_AGAIN_LATER -> return
                idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    audioFormatOk = true
                }
                idx >= 0 -> {
                    val buf = enc.getOutputBuffer(idx) ?: return
                    if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) {
                        info.size = 0
                    }
                    if (info.size > 0 && audioFormatOk && muxerStarted && audioTrack >= 0) {
                        if (audioBasePts < 0) audioBasePts = info.presentationTimeUs
                        info.presentationTimeUs -= audioBasePts
                        if (info.presentationTimeUs >= 0) {
                            muxer?.writeSampleData(audioTrack, buf, info)
                        }
                    }
                    enc.releaseOutputBuffer(idx, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                }
            }
        }
    }

    private fun stopAudio() {
        try {
            audioThread?.join(500)
        } catch (e: Exception) {
        }
        audioThread = null
        try {
            micRecord?.stop()
        } catch (e: Exception) {
        }
        try {
            micRecord?.release()
        } catch (e: Exception) {
        }
        micRecord = null
        tapReader = null
        try {
            audioCodec?.stop()
        } catch (e: Exception) {
        }
        try {
            audioCodec?.release()
        } catch (e: Exception) {
        }
        audioCodec = null
        audioTrack = -1
        audioFormatOk = false
        audioBasePts = -1L
        audioFramesRead = 0L
    }

    private fun findSurfaceView(root: View): SurfaceView? {
        if (root is SurfaceView) return root
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                findSurfaceView(root.getChildAt(i))?.let { return it }
            }
        }
        return null
    }

    private fun loop(srcView: View?, srcWindow: Window?): Runnable = object : Runnable {
        override fun run() {
            if (stopped.get()) return
            val surface = inputSurface ?: return
            val bmp = buffer ?: return
            val windowMode = srcView == null
            try {
                if (windowMode) {
                    activity.runOnUiThread { hidePlayerHud?.invoke() }
                    Thread.sleep(16)
                }
                val done = PixelCopy.OnPixelCopyFinishedListener { res ->
                    try {
                        if (res == PixelCopy.SUCCESS) pushFrame(bmp, surface)
                    } catch (e: Exception) {
                    }
                    if (windowMode) {
                        activity.runOnUiThread { showPlayerHud?.invoke() }
                    }
                    if (!stopped.get()) ioHandler?.postDelayed(this, FRAME_MS)
                }
                val listenerHandler = ioHandler
                if (listenerHandler != null) {
                    if (srcView != null) {
                        PixelCopy.request(srcView as SurfaceView, bmp, done, listenerHandler)
                    } else {
                        PixelCopy.request(srcWindow!!, bmp, done, listenerHandler)
                    }
                }
            } catch (e: Exception) {
                if (windowMode) {
                    activity.runOnUiThread { showPlayerHud?.invoke() }
                }
                if (!stopped.get()) ioHandler?.postDelayed(this, FRAME_MS)
            }
        }
    }

    private fun pushFrame(bmp: Bitmap, surface: Surface) {
        val c = codec ?: return
        val canvas = surface.lockCanvas(null)
        try {
            canvas.drawBitmap(bmp, 0f, 0f, null)
            if (hudEnabled) {
                hud.draw(canvas, width.toFloat(), height.toFloat(), scale)
            }
        } finally {
            surface.unlockCanvasAndPost(canvas)
        }
        drain(c, false)
    }

    private fun drain(c: MediaCodec, endOfStream: Boolean) {
        val info = MediaCodec.BufferInfo()
        while (true) {
            val idx = c.dequeueOutputBuffer(info, if (endOfStream) 10_000L else 0L)
            when {
                idx == MediaCodec.INFO_TRY_AGAIN_LATER -> if (!endOfStream) return
                idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    val m = muxer ?: return
                    if (audioFormatOk && audioTrack < 0 && audioFormat != null) {
                        audioTrack = m.addTrack(audioFormat!!)
                    }
                    videoTrack = m.addTrack(c.outputFormat)
                    m.start()
                    muxerStarted = true
                }
                idx >= 0 -> {
                    val buf = c.getOutputBuffer(idx) ?: return
                    if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) {
                        info.size = 0
                    }
                    if (info.size > 0 && muxerStarted) {
                        if (basePts < 0) basePts = info.presentationTimeUs
                        info.presentationTimeUs = info.presentationTimeUs - basePts
                        if (info.presentationTimeUs >= 0) {
                            muxer?.writeSampleData(videoTrack, buf, info)
                        }
                    }
                    c.releaseOutputBuffer(idx, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                }
            }
        }
    }

    fun stop() {
        if (!running.getAndSet(false)) return
        stopped.set(true)
        ioHandler?.removeCallbacksAndMessages(null)
        try {
            codec?.signalEndOfInputStream()
            codec?.let { drain(it, true) }
        } catch (e: Exception) {
        }
        stopAudio()
        NmAudioTap.stop()
        val f = outFile
        release()
        if (f != null && f.isFile && f.length() > 0) {
            onSaved?.invoke(f)
        }
    }

    private fun release() {
        try {
            codec?.stop()
        } catch (e: Exception) {
        }
        try {
            codec?.release()
        } catch (e: Exception) {
        }
        codec = null
        try {
            if (muxerStarted) muxer?.stop()
        } catch (e: Exception) {
        }
        try {
            muxer?.release()
        } catch (e: Exception) {
        }
        muxer = null
        muxerStarted = false
        inputSurface = null
        buffer = null
        thread?.quitSafely()
        thread = null
        ioHandler = null
        audioFormat = null
    }
}
