package com.nativemorph.engine.core

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import java.io.File
import java.util.UUID

data class MediaItem(
    val id: String,
    val path: String,
    val name: String,
    val sizeBytes: Long,
    val durationMs: Long,
    val kind: String,
) {
    val sizeHuman: String
        get() = human(sizeBytes)

    val durationHuman: String
        get() = if (durationMs <= 0) "" else {
            val s = durationMs / 1000
            "%d:%02d".format(s / 60, s % 60)
        }

    companion object {
        fun human(n: Long): String = when {
            n >= 1L shl 30 -> "%.2f GB".format(n / 1073741824.0)
            n >= 1L shl 20 -> "%.1f MB".format(n / 1048576.0)
            n >= 1L shl 10 -> "%d KB".format(n / 1024)
            else -> "$n B"
        }
    }
}

object MediaLibrary {
    fun musicDir(ctx: Context): File =
        File(ctx.getExternalFilesDir(null), "media/music").apply { mkdirs() }

    fun videoDir(ctx: Context): File =
        File(ctx.getExternalFilesDir(null), "media/video").apply { mkdirs() }

    fun list(ctx: Context, kind: String): List<MediaItem> {
        val dir = if (kind == "music") musicDir(ctx) else videoDir(ctx)
        return dir.listFiles { f -> f.isFile && !f.name.endsWith(".dur") }
            ?.map { f ->
                MediaItem(
                    id = f.name,
                    path = f.absolutePath,
                    name = f.nameWithoutExtension.take(64),
                    sizeBytes = f.length(),
                    durationMs = readCachedDuration(f),
                    kind = kind,
                )
            }
            ?.sortedBy { it.name.lowercase() }
            ?: emptyList()
    }

    private fun readCachedDuration(f: File): Long {
        val side = File(f.parentFile, f.name + ".dur")
        if (!side.isFile) return 0L
        return side.readText().trim().toLongOrNull() ?: 0L
    }

    private fun probeDuration(f: File): Long {
        val cached = readCachedDuration(f)
        if (cached > 0) return cached
        return try {
            val mmr = MediaMetadataRetriever()
            mmr.setDataSource(f.absolutePath)
            val d = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            mmr.release()
            File(f.parentFile, f.name + ".dur").writeText(d.toString())
            d
        } catch (e: Exception) {
            0L
        }
    }

    fun import(
        ctx: Context,
        uri: Uri,
        displayName: String,
        kind: String,
    ): MediaItem? {
        val dir = if (kind == "music") musicDir(ctx) else videoDir(ctx)
        val safe = Names.safeFile(displayName, "media_${UUID.randomUUID()}")
        val dst = uniqueFile(dir, safe)
        return try {
            ctx.contentResolver.openInputStream(uri)?.use { input ->
                dst.outputStream().use { output ->
                    input.copyTo(output, 1 shl 16)
                }
            } ?: return null

            probeDuration(dst)
            val item = MediaItem(
                id = dst.name,
                path = dst.absolutePath,
                name = dst.nameWithoutExtension.take(64),
                sizeBytes = dst.length(),
                durationMs = readCachedDuration(dst),
                kind = kind,
            )
            return item
        } catch (e: Exception) {
            null
        }
    }

    private fun uniqueFile(dir: File, name: String): File {
        var f = File(dir, name)
        if (!f.exists()) return f
        val base = f.nameWithoutExtension
        val ext = f.extension
        var i = 1
        while (f.exists() && i < 500) {
            f = if (ext.isEmpty()) File(dir, "$base ($i)") else File(dir, "$base ($i).$ext")
            i++
        }
        return f
    }

    fun delete(item: MediaItem) {
        File(item.path).delete()
        File(item.path + ".dur").delete()
    }
}

object CrashSentinel {
    private const val MARKER = "running.marker"

    fun markRunning(ctx: Context, gameId: String) {
        try {
            val dir = File(GameLibrary.dir(ctx), gameId)
            if (dir.isDirectory) File(dir, MARKER).writeText(
                System.currentTimeMillis().toString()
            )
        } catch (e: Exception) {
        }
    }

    fun markCleanExit(ctx: Context, gameId: String) {
        try {
            File(File(GameLibrary.dir(ctx), gameId), MARKER).delete()
        } catch (e: Exception) {
        }
    }

    fun crashedGames(ctx: Context): List<Pair<String, Long>> {
        val out = mutableListOf<Pair<String, Long>>()
        val root = GameLibrary.dir(ctx)
        root.listFiles { d -> d.isDirectory }?.forEach { d ->
            val m = File(d, MARKER)
            if (m.isFile) {
                val at = m.readText().trim().toLongOrNull() ?: 0L
                out.add(d.name to at)
            }
        }
        return out
    }

    fun clearMarker(ctx: Context, gameId: String) = markCleanExit(ctx, gameId)
}
