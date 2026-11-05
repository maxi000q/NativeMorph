package com.nativemorph.engine.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import com.nativemorph.engine.core.Prefs
import java.io.File

/**
 * One place for everything the user can do with the app background:
 * the wave color, whether the wave moves, and their own wallpaper image.
 * XmbView and AuroraBackground both read their paint colors from here.
 */
object Backdrop {
    const val MODE_WAVE = "wave"
    const val MODE_IMAGE = "image"

    const val DEFAULT_ACCENT = 0xFF6C4DFF.toInt()

    private var cachedWallpaper: Bitmap? = null
    private var cachedVersion = -1

    /** Bumped whenever the stored wallpaper changes, so views can refresh. */
    var version = 0
        private set

    fun mode(ctx: Context): String {
        val m = Prefs.bgMode(ctx)
        return if (m == MODE_IMAGE && imageFile(ctx).isFile) MODE_IMAGE else MODE_WAVE
    }

    fun accent(ctx: Context): Int = Prefs.bgColor(ctx)

    fun animate(ctx: Context): Boolean = Prefs.bgAnimate(ctx)

    fun imageFile(ctx: Context): File =
        File(File(ctx.filesDir, "bg"), "wallpaper")

    fun hasImage(ctx: Context): Boolean = imageFile(ctx).isFile

    fun importImage(ctx: Context, uri: Uri): Boolean {
        val dst = imageFile(ctx)
        try {
            dst.parentFile?.mkdirs()
            ctx.contentResolver.openInputStream(uri)?.use { input ->
                dst.outputStream().use { input.copyTo(it, 1 shl 16) }
            } ?: return false
        } catch (e: Exception) {
            dst.delete()
            return false
        }

        val check = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(dst.absolutePath, check)
        if (check.outWidth <= 0 || check.outHeight <= 0) {
            dst.delete()
            return false
        }
        cachedWallpaper = null
        version++
        return true
    }

    fun clearImage(ctx: Context) {
        imageFile(ctx).delete()
        cachedWallpaper = null
        version++
    }

    /** Decoded wallpaper, subsampled so the long side stays under ~1600 px. */
    fun wallpaper(ctx: Context): Bitmap? {
        if (cachedVersion == version && cachedWallpaper != null) return cachedWallpaper
        cachedWallpaper = null
        val f = imageFile(ctx)
        if (!f.isFile) {
            cachedVersion = version
            return null
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.absolutePath, bounds)
        if (bounds.outWidth <= 0) {
            cachedVersion = version
            return null
        }
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 1600) sample *= 2
        val bmp = try {
            BitmapFactory.decodeFile(
                f.absolutePath,
                BitmapFactory.Options().apply { inSampleSize = sample },
            )
        } catch (e: Exception) {
            null
        }
        cachedWallpaper = bmp
        cachedVersion = version
        return bmp
    }

    fun hueOf(color: Int): Float {
        val hsv = FloatArray(3)
        Color.colorToHSV(color, hsv)
        return hsv[0]
    }

    /**
     * A family of four glow colors derived from a single accent, the same
     * way the stock purple background was built: main tone, two hue-shifted
     * variants and one washed-out one.
     */
    fun glowFamily(accent: Int): IntArray {
        val hsv = FloatArray(3)
        Color.colorToHSV(accent, hsv)
        val h = hsv[0]
        val s = hsv[1]
        val v = hsv[2]

        fun at(hueShift: Float, satMul: Float, valMul: Float, alpha: Int): Int {
            val c = floatArrayOf(
                ((h + hueShift) % 360f + 360f) % 360f,
                (s * satMul).coerceIn(0f, 1f),
                (v * valMul).coerceIn(0f, 1f),
            )
            return Color.HSVToColor(alpha, c)
        }

        return intArrayOf(
            at(0f, 0.92f, 0.98f, 0x33),
            at(14f, 0.55f, 1f, 0x2E),
            at(-16f, 0.78f, 0.90f, 0x26),
            at(30f, 0.42f, 1f, 0x22),
        )
    }

    /** Very dark, slightly hue-matched base color behind the glows. */
    fun baseColor(accent: Int): Int {
        val hsv = FloatArray(3)
        Color.colorToHSV(accent, hsv)
        return Color.HSVToColor(0xFF, floatArrayOf(hsv[0], hsv[1] * 0.45f, 0.055f))
    }
}
