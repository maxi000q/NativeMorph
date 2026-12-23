package com.nativemorph.engine.core

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack

object NmAudioTap {
    const val SAMPLE_RATE = 44100
    const val CHANNELS = 2
    const val BYTES_PER_FRAME = 4

    private const val RING_FRAMES = SAMPLE_RATE * 20

    private val lock = Object()
    private var ring: ShortArray = ShortArray(RING_FRAMES * CHANNELS)
    private var writePos = 0
    private var totalFrames = 0L
    private var droppedFrames = 0L

    @Volatile
    var active = false
        private set

    fun start() {
        synchronized(lock) {
            writePos = 0
            totalFrames = 0L
            droppedFrames = 0L
            active = true
        }
    }

    fun stop() {
        synchronized(lock) {
            active = false
        }
    }

    fun reset() {
        synchronized(lock) {
            writePos = 0
            totalFrames = 0L
            droppedFrames = 0L
        }
    }

    fun pushPcm16(pcm: ShortArray, count: Int) {
        if (count <= 0) return
        synchronized(lock) {
            if (!active) return
            var off = 0
            var left = count
            while (left > 0) {
                val space = ring.size - writePos
                val n = if (left < space) left else space
                System.arraycopy(pcm, off, ring, writePos, n)
                writePos += n
                if (writePos == ring.size) writePos = 0
                off += n
                left -= n
            }
            totalFrames += count / CHANNELS
        }
    }

    fun pushBytes(bytes: ByteArray, count: Int) {
        if (count <= 1) return
        val shorts = count / 2
        val buf = ShortArray(shorts)
        var i = 0
        var j = 0
        while (i + 1 < count) {
            val lo = bytes[i].toInt() and 0xff
            val hi = bytes[i + 1].toInt()
            buf[j] = ((hi shl 8) or lo).toShort()
            i += 2
            j++
        }
        pushPcm16(buf, shorts)
    }

    class Reader {
        private var readPos = 0
        private var readTotal = 0L

        fun availableFrames(): Long {
            synchronized(lock) {
                return totalFrames - readTotal
            }
        }

        fun read(dest: ShortArray, maxFrames: Int): Int {
            synchronized(lock) {
                val avail = (totalFrames - readTotal).toInt()
                if (avail <= 0) return 0
                var frames = if (maxFrames < avail) maxFrames else avail
                if (frames * CHANNELS > dest.size) frames = dest.size / CHANNELS
                if (frames <= 0) return 0
                var left = frames * CHANNELS
                var off = 0
                var pos = ((readTotal % RING_FRAMES) * CHANNELS).toInt()
                while (left > 0) {
                    val space = ring.size - pos
                    val n = if (left < space) left else space
                    System.arraycopy(ring, pos, dest, off, n)
                    pos += n
                    if (pos == ring.size) pos = 0
                    off += n
                    left -= n
                }
                readTotal += frames
                readPos = pos
                return frames
            }
        }

        fun lagSeconds(): Double = synchronized(lock) {
            ((totalFrames - readTotal).toDouble() / SAMPLE_RATE)
        }
    }

    fun newReader(): Reader = Reader()

    class MirrorTrack private constructor(private val track: AudioTrack) {
        companion object {
            fun create(): MirrorTrack? {
                return try {
                    val minBuf = AudioTrack.getMinBufferSize(
                        SAMPLE_RATE,
                        AudioFormat.CHANNEL_OUT_STEREO,
                        AudioFormat.ENCODING_PCM_16BIT,
                    )
                    if (minBuf <= 0) return null
                    val track = AudioTrack(
                        AudioManager.STREAM_MUSIC,
                        SAMPLE_RATE,
                        AudioFormat.CHANNEL_OUT_STEREO,
                        AudioFormat.ENCODING_PCM_16BIT,
                        minBuf * 4,
                        AudioTrack.MODE_STREAM,
                    )
                    try {
                        @Suppress("DEPRECATION")
                        track.setVolume(0f)
                    } catch (e: Exception) {
                    }
                    MirrorTrack(track)
                } catch (e: Exception) {
                    null
                }
            }
        }

        fun write(pcm: ShortArray, count: Int) {
            if (count <= 0) return
            pushPcm16(pcm, count)
            try {
                track.write(pcm, 0, count, AudioTrack.WRITE_BLOCKING)
            } catch (e: Exception) {
            }
        }

        fun release() {
            try {
                track.stop()
            } catch (e: Exception) {
            }
            try {
                track.release()
            } catch (e: Exception) {
            }
        }
    }
}

class AudioTapBridge {
    @android.webkit.JavascriptInterface
    fun pcm(sampleRate: Int, data: Any) {
        if (sampleRate != NmAudioTap.SAMPLE_RATE) return
        val bytes = when (data) {
            is java.nio.ByteBuffer -> {
                val arr = ByteArray(data.remaining())
                data.get(arr)
                arr
            }
            is ByteArray -> data
            else -> return
        }
        NmAudioTap.pushBytes(bytes, bytes.size)
    }
}

