package com.nativemorph.engine.core

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream
import java.util.zip.ZipInputStream

object EnvPacks {
    const val ENV_WINDOWS = "windows"
    const val ENV_LINUX = "linux"

    private const val REPO_API = "https://api.github.com/repos/maxi000q/NativeMorph/releases"
    private const val REPO_PAGE = "https://github.com/maxi000q/NativeMorph/releases"

    class AssetInfo(val url: String, val size: Long)

    fun dir(ctx: Context, envId: String): File =
        File(ctx.filesDir, "env/$envId").apply { mkdirs() }

    fun rootfs(ctx: Context, envId: String): File = File(dir(ctx, envId), "rootfs")

    fun bin(ctx: Context, envId: String): File = File(dir(ctx, envId), "bin")

    fun lib(ctx: Context, envId: String): File = File(dir(ctx, envId), "lib")

    private fun installedMarker(ctx: Context, envId: String): File =
        File(dir(ctx, envId), "installed.json")

    fun installedVersion(ctx: Context, envId: String): Int {
        val j = readInstalled(ctx, envId) ?: return 0
        if (!File(bin(ctx, envId), "proot").isFile) return 0
        if (!rootfs(ctx, envId).isDirectory) return 0
        return j.optInt("version", 0)
    }

    fun installedSize(ctx: Context, envId: String): Long {
        val j = readInstalled(ctx, envId) ?: return 0L
        var size = j.optLong("size", 0L)
        if (envId == ENV_WINDOWS) {
            windowsDisk(ctx)?.let { size += it.length() }
        }
        return size
    }

    private fun readInstalled(ctx: Context, envId: String): JSONObject? {
        val f = installedMarker(ctx, envId)
        if (!f.isFile) return null
        return try {
            JSONObject(f.readText())
        } catch (e: Exception) {
            null
        }
    }

    fun isInstalled(ctx: Context, envId: String): Boolean =
        installedVersion(ctx, envId) > 0

    fun diskDir(ctx: Context): File =
        File(ctx.getExternalFilesDir(null), "env").apply { mkdirs() }

    fun windowsDisk(ctx: Context): File? {
        val custom = Prefs.envDiskFile(ctx)
        if (custom.isNotEmpty()) {
            val f = File(custom)
            if (f.isFile && f.length() > 0) return f
        }
        for (name in listOf("windows7.qcow2", "windows7.img")) {
            val def = File(diskDir(ctx), name)
            if (def.isFile && def.length() > 0) return def
        }
        return null
    }

    fun diskFormat(f: File): String = try {
        val head = FileInputStream(f).use { s ->
            val b = ByteArray(8)
            var n = 0
            while (n < 8) {
                val r = s.read(b, n, 8 - n)
                if (r < 0) break
                n += r
            }
            b.copyOf(n)
        }
        when {
            head.size >= 4 && head[0] == 'Q'.code.toByte() &&
                head[1] == 'F'.code.toByte() &&
                head[2] == 'I'.code.toByte() &&
                head[3] == 0xFB.toByte() -> "qcow2"
            head.size >= 4 && head[0] == 'Q'.code.toByte() &&
                head[1] == 'E'.code.toByte() &&
                head[2] == 'M'.code.toByte() &&
                head[3] == 'U'.code.toByte() -> "qcow"
            head.size >= 8 && head[0] == 'c'.code.toByte() &&
                head[1] == 'o'.code.toByte() &&
                head[2] == 'n'.code.toByte() &&
                head[3] == 'e'.code.toByte() -> "vpc"
            head.size >= 4 && head[0] == 0x7F.toByte() &&
                head[1] == 0x10.toByte() &&
                head[2] == 0xDA.toByte() &&
                head[3] == 0xBE.toByte() -> "vdi"
            else -> "raw"
        }
    } catch (e: Exception) {
        "raw"
    }

    fun deleteEnv(ctx: Context, envId: String) {
        EnvRuntime.stop(ctx, envId)
        dir(ctx, envId).deleteRecursively()
        if (envId == ENV_WINDOWS) {
            for (name in listOf("windows7.qcow2", "windows7.img")) {
                File(diskDir(ctx), name).delete()
            }
        }
    }

    class Cancelled : Exception("cancelled")

    interface Progress {
        fun onStep(step: String, done: Long, total: Long)
    }

    private fun fetchReleases(): org.json.JSONArray? {
        val conn = URL(REPO_API).openConnection() as HttpURLConnection
        conn.connectTimeout = 15000
        conn.readTimeout = 15000
        conn.setRequestProperty("Accept", "application/vnd.github+json")
        return try {
            if (conn.responseCode !in 200..299) return null
            org.json.JSONArray(conn.inputStream.bufferedReader().readText())
        } catch (e: Exception) {
            null
        } finally {
            conn.disconnect()
        }
    }

    fun findPackAsset(envId: String, version: Int): String? =
        findPackAssetInfo(envId, version)?.url

    fun findPackAssetInfo(envId: String, version: Int): AssetInfo? {
        val cap = envId.replaceFirstChar { it.uppercase() }
        val want = "NativeMorph${cap}Env-v$version.zip"
        val releases = fetchReleases() ?: return null
        for (i in 0 until releases.length()) {
            val assets = releases.optJSONObject(i)?.optJSONArray("assets") ?: continue
            for (j in 0 until assets.length()) {
                val a = assets.optJSONObject(j) ?: continue
                if (a.optString("name") == want) {
                    return AssetInfo(
                        a.optString("browser_download_url"),
                        a.optLong("size", 0L),
                    )
                }
            }
        }
        return null
    }

    fun latestPackVersion(envId: String): Int {
        val cap = envId.replaceFirstChar { it.uppercase() }
        val prefix = "NativeMorph${cap}Env-v"
        var best = 0
        val releases = fetchReleases() ?: return 0
        for (i in 0 until releases.length()) {
            val assets = releases.optJSONObject(i)?.optJSONArray("assets") ?: continue
            for (j in 0 until assets.length()) {
                val name = assets.optJSONObject(j)?.optString("name") ?: continue
                if (name.startsWith(prefix) && name.endsWith(".zip")) {
                    val v = name.removePrefix(prefix).removeSuffix(".zip").toIntOrNull() ?: 0
                    if (v > best) best = v
                }
            }
        }
        return best
    }

    fun findAssetByName(name: String): AssetInfo? {
        val releases = fetchReleases() ?: return null
        for (i in 0 until releases.length()) {
            val assets = releases.optJSONObject(i)?.optJSONArray("assets") ?: continue
            for (j in 0 until assets.length()) {
                val a = assets.optJSONObject(j) ?: continue
                if (a.optString("name") == name) {
                    return AssetInfo(
                        a.optString("browser_download_url"),
                        a.optLong("size", 0L),
                    )
                }
            }
        }
        return null
    }

    fun download(
        url: String,
        out: File,
        totalHint: Long,
        p: Progress?,
        cancelled: () -> Boolean,
    ) {
        var partial = out.length()
        var redirected = url
        for (attempt in 0 until 6) {
            if (cancelled()) throw Cancelled()
            val conn = URL(redirected).openConnection() as HttpURLConnection
            conn.connectTimeout = 20000
            conn.readTimeout = 30000
            conn.instanceFollowRedirects = true
            if (partial > 0) conn.setRequestProperty("Range", "bytes=$partial-")
            val code = conn.responseCode
            if (code in 300..399) {
                redirected = conn.getHeaderField("Location") ?: break
                conn.disconnect()
                continue
            }
            if (code == 416) {
                conn.disconnect()
                return
            }
            if (code !in 200..299) {
                conn.disconnect()
                if (code == 404) throw IOException("not found")
                throw IOException("HTTP $code")
            }
            val total = when {
                conn.getHeaderField("Content-Range")?.startsWith("bytes ") == true ->
                    conn.getHeaderField("Content-Range")
                        .substringAfter('/').toLongOrNull() ?: totalHint
                conn.contentLengthLong > 0 -> conn.contentLengthLong + partial
                else -> totalHint
            }
            if (total in 1 until partial) partial = 0
            val append = partial > 0 && code == 206
            if (!append) partial = 0
            val input = conn.inputStream
            val output = FileOutputStream(out, append)
            try {
                copyWithProgress(input, output, partial, total, p, cancelled)
            } finally {
                try {
                    input.close()
                } catch (e: Exception) {
                }
                output.close()
                conn.disconnect()
            }
            return
        }
        throw IOException("too many redirects")
    }

    fun downloadAsset(
        url: String,
        expectedSize: Long,
        out: File,
        p: Progress?,
        cancelled: () -> Boolean,
    ) {
        val part = File(out.parentFile, out.name + ".part")
        val sidecar = File(out.parentFile, out.name + ".url")
        if (out.isFile && out.length() > 0 &&
            (expectedSize <= 0 || out.length() == expectedSize)
        ) {
            part.delete()
            sidecar.delete()
            return
        }
        if (part.isFile) {
            val prevUrl = try {
                if (sidecar.isFile) sidecar.readText().trim() else ""
            } catch (e: Exception) {
                ""
            }
            if (prevUrl != url) {
                part.delete()
                sidecar.delete()
            }
        }
        if (!part.isFile) {
            sidecar.writeText(url)
            part.delete()
            part.createNewFile()
        }
        try {
            download(url, part, expectedSize, p, cancelled)
            if (expectedSize > 0 && part.length() != expectedSize) {
                part.delete()
                sidecar.delete()
                throw IOException("the download did not complete - try again")
            }
            if (out.exists()) out.delete()
            if (!part.renameTo(out)) {
                FileInputStream(part).use { ins ->
                    FileOutputStream(out).use { ins.copyTo(it) }
                }
                part.delete()
            }
            sidecar.delete()
        } catch (e: Cancelled) {
            throw e
        } catch (e: Exception) {
            part.delete()
            sidecar.delete()
            throw e
        }
    }

    private fun copyWithProgress(
        input: InputStream,
        output: OutputStream,
        already: Long,
        total: Long,
        p: Progress?,
        cancelled: () -> Boolean,
    ) {
        val buf = ByteArray(1 shl 16)
        var done = already
        var lastReport = 0L
        while (true) {
            if (cancelled()) throw Cancelled()
            val n = input.read(buf)
            if (n < 0) break
            output.write(buf, 0, n)
            done += n
            val now = System.currentTimeMillis()
            if (p != null && now - lastReport > 250) {
                lastReport = now
                p.onStep("downloading", done, total)
            }
        }
        p?.onStep("downloading", done, total)
        if (total > 0 && done < total) throw IOException("truncated download ($done/$total)")
    }

    private fun zipIntact(zip: File, wantVersion: Int): Boolean = try {
        var ok = false
        ZipInputStream(FileInputStream(zip)).use { zin ->
            while (true) {
                val e = zin.nextEntry ?: break
                if (e.name == "pack.json") {
                    val meta = JSONObject(zin.readBytes().toString(Charsets.UTF_8))
                    if (meta.optInt("version") == wantVersion) ok = true
                } else {
                    val buf = ByteArray(1 shl 16)
                    while (zin.read(buf) >= 0) {
                    }
                }
                zin.closeEntry()
            }
        }
        ok
    } catch (e: Exception) {
        false
    }

    fun install(
        ctx: Context,
        envId: String,
        version: Int,
        p: Progress?,
        cancelled: () -> Boolean,
    ) {
        val envDir = dir(ctx, envId)
        val zipFile = File(envDir, "pack.zip")

        val asset = findPackAssetInfo(envId, version)
            ?: throw IOException("pack asset v$version not published yet")

        if (zipFile.isFile && zipFile.length() > 0) {
            p?.onStep("Checking the downloaded files", 0, -1)
            if (!zipIntact(zipFile, version)) zipFile.delete()
        }
        if (!zipFile.isFile) {
            p?.onStep("Downloading the $envId files", 0, asset.size)
            downloadAsset(asset.url, asset.size, zipFile, p, cancelled)
            p?.onStep("Checking the downloaded files", 0, -1)
            if (!zipIntact(zipFile, version)) {
                zipFile.delete()
                throw IOException(
                    "the downloaded files were damaged in transfer - " +
                        "connect to a stable network and try again",
                )
            }
        }

        p?.onStep("Preparing the runtime", 0, -1)
        val binDir = bin(ctx, envId).apply { mkdirs() }
        val libDir = lib(ctx, envId).apply { mkdirs() }
        val staging = File(envDir, "rootfs.new")
        staging.deleteRecursively()
        staging.mkdirs()

        var rootfsBytes = 0L
        try {
            ZipInputStream(FileInputStream(zipFile)).use { zin ->
                while (true) {
                    val e = zin.nextEntry ?: break
                    val name = e.name
                    when {
                        name == "pack.json" || name.startsWith("bin/") ||
                            name.startsWith("lib/") -> {
                            val f = when {
                                name.startsWith("bin/") -> File(binDir, name.removePrefix("bin/"))
                                name.startsWith("lib/") -> File(libDir, name.removePrefix("lib/"))
                                else -> File(envDir, "pack.json")
                            }
                            f.parentFile?.mkdirs()
                            FileOutputStream(f).use { zin.copyTo(it) }
                            if (name.startsWith("bin/")) {
                                f.setExecutable(true, true)
                                f.setReadable(true, true)
                                f.setWritable(true, true)
                            }
                        }
                        name == "rootfs.tar.gz" -> {
                            rootfsBytes = e.size
                            untar(zin, staging, p, cancelled)
                        }
                    }
                    zin.closeEntry()
                }
            }
        } catch (e: Cancelled) {
            staging.deleteRecursively()
            throw e
        } catch (e: Exception) {
            staging.deleteRecursively()
            zipFile.delete()
            throw IOException(
                "the system files could not be unpacked " +
                    "(${e.message ?: e.javaClass.simpleName}) - try again",
            )
        }

        if (!File(staging, "usr/local/share/nm/start.sh").isFile) {
            staging.deleteRecursively()
            zipFile.delete()
            throw IOException("the pack is missing its boot script - try again")
        }

        val rootfs = rootfs(ctx, envId)
        val old = File(envDir, "rootfs.old")
        old.deleteRecursively()
        if (rootfs.exists()) rootfs.renameTo(old)
        if (!staging.renameTo(rootfs)) {
            if (old.exists() && !rootfs.exists()) old.renameTo(rootfs)
            staging.deleteRecursively()
            throw IOException("could not place the system files - try again")
        }
        old.deleteRecursively()

        JSONObject()
            .put("id", envId)
            .put("version", version)
            .put("size", rootfsBytes)
            .toString()
            .let { installedMarker(ctx, envId).writeText(it) }

        zipFile.delete()
        p?.onStep("Ready", 1, 1)
    }

    fun untar(
        gzIn: InputStream,
        dest: File,
        p: Progress?,
        cancelled: () -> Boolean,
        gzip: Boolean = true,
    ): Long {
        var totalOut = 0L
        val header = ByteArray(512)
        val gz = if (gzip) GZIPInputStream(gzIn, 1 shl 16) else gzIn
        var nextLong: String? = null
        var paxPath: String? = null
        var paxSize = -1L
        var entries = 0
        var lastReport = 0L
        val deferredLinks = ArrayList<Pair<File, String>>()

        fun str(off: Int, len: Int): String {
            var end = off
            val stop = minOf(off + len, 512)
            while (end < stop && header[end] != 0.toByte()) end++
            return String(header, off, end - off, Charsets.UTF_8).trim()
        }

        fun skipPad(size: Long) {
            val rem = ((512 - size % 512) % 512).toInt()
            if (rem > 0) readExactly(gz, ByteArray(rem), rem)
        }

        fun discardBody(size: Long) {
            var left = size
            val skip = ByteArray(1 shl 16)
            while (left > 0) {
                val n = gz.read(skip, 0, minOf(skip.size.toLong(), left).toInt())
                if (n < 0) throw IOException("truncated system archive")
                left -= n
            }
            skipPad(size)
        }

        while (true) {
            if (cancelled()) throw Cancelled()
            val got = readExactly(gz, header, 512)
            if (got == 0) break
            if (got != 512) throw IOException("truncated system archive")
            if (header.all { it == 0.toByte() }) continue

            var name = str(0, 100)
            val mode = str(100, 8).toLongOrNull(8)
            val size = str(124, 12).toLongOrNull(8)
            val typ = header[156].toInt().toChar()
            val link = str(157, 100)
            val magic = str(257, 6)
            if (size == null || mode == null || name.isEmpty()) {
                throw IOException("damaged system archive")
            }
            if (magic.startsWith("ustar")) {
                val prefix = str(345, 155)
                if (prefix.isNotEmpty()) name = "$prefix/$name"
            }
            if (nextLong != null) {
                name = nextLong!!
                nextLong = null
            }
            if (paxPath != null) {
                name = paxPath!!
                paxPath = null
            }
            var entrySize = size
            if (paxSize >= 0) {
                entrySize = paxSize
                paxSize = -1
            }
            if (name.startsWith("./")) name = name.removePrefix("./")
            while (name.length > 1 && name.endsWith("/")) name = name.dropLast(1)
            if (name.isEmpty() || name == "/") {
                if (entrySize > 0) skipPad(entrySize)
                continue
            }
            if (name.startsWith("/") ||
                name.split('/').any { it == ".." || it == "" }
            ) {
                if (entrySize > 0) skipPad(entrySize)
                continue
            }
            entries++

            val out = File(dest, name)
            when (typ) {
                'L' -> {
                    val buf = readExactly(gz, entrySize)
                    nextLong = String(buf, Charsets.UTF_8).substringBefore('\u0000')
                    skipPad(entrySize)
                }
                'x', 'g' -> {
                    val buf = readExactly(gz, entrySize)
                    val text = String(buf, Charsets.UTF_8)
                    for (line in text.split('\n')) {
                        val m = Regex("^(\\d+) (\\w+)=(.*)$").find(line.trim()) ?: continue
                        when (m.groupValues[2]) {
                            "path" -> paxPath = m.groupValues[3]
                            "size" -> paxSize = m.groupValues[3].toLongOrNull() ?: -1L
                        }
                    }
                    skipPad(entrySize)
                }
                '5' -> {
                    out.mkdirs()
                    out.setLastModified(System.currentTimeMillis())
                }
                '1' -> {
                    val target = File(dest, link.removePrefix("./"))
                    out.parentFile?.mkdirs()
                    if (!out.exists()) {
                        var made = false
                        try {
                            java.nio.file.Files.createLink(out.toPath(), target.toPath())
                            made = true
                        } catch (e: Throwable) {
                        }
                        if (!made && target.isFile) {
                            try {
                                target.copyTo(out, overwrite = true)
                                made = true
                            } catch (e: Exception) {
                            }
                        }
                        if (!made) deferredLinks.add(Pair(out, link))
                    }
                }
                '2' -> {
                    out.parentFile?.mkdirs()
                    if (!out.exists()) {
                        var made = false
                        try {
                            java.nio.file.Files.createSymbolicLink(
                                out.toPath(),
                                java.nio.file.Paths.get(link),
                            )
                            made = true
                        } catch (e: Throwable) {
                        }
                        if (!made) {
                            val t = File(dest, link.removePrefix("./"))
                            if (t.isFile) {
                                try {
                                    t.copyTo(out, overwrite = true)
                                    made = true
                                } catch (e: Exception) {
                                }
                            }
                        }
                        if (!made) deferredLinks.add(Pair(out, link))
                    }
                }
                '0', '7', ' ' -> {
                    var write = true
                    if (out.isDirectory) {
                        val empty = out.listFiles()?.isEmpty() ?: true
                        if (empty) out.delete() else write = false
                    }
                    if (write) {
                        out.parentFile?.mkdirs()
                        FileOutputStream(out).use { fo ->
                            var left = entrySize
                            val buf = ByteArray(1 shl 16)
                            while (left > 0) {
                                if (cancelled()) throw Cancelled()
                                val n = gz.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
                                if (n < 0) throw IOException("truncated system archive: $name")
                                fo.write(buf, 0, n)
                                left -= n
                                totalOut += n
                            }
                        }
                        skipPad(entrySize)
                        if (mode != null && mode and 0x49L != 0L) out.setExecutable(true, false)
                    } else {
                        discardBody(entrySize)
                    }
                }
                else -> {
                    if (entrySize > 0) discardBody(entrySize)
                }
            }
            val now = System.currentTimeMillis()
            if (p != null && now - lastReport > 400) {
                lastReport = now
                p.onStep("Unpacking the system files", entries.toLong(), -1L)
            }
        }
        for ((out, link) in deferredLinks) {
            if (out.exists()) continue
            try {
                val t = File(dest, link.removePrefix("./"))
                if (t.isFile) t.copyTo(out, overwrite = true)
            } catch (e: Exception) {
            }
        }
        return totalOut
    }

    private fun readExactly(`in`: InputStream, n: Long): ByteArray {
        val buf = ByteArray(n.toInt())
        var done = 0
        while (done < n) {
            val r = `in`.read(buf, done, (n - done).toInt())
            if (r < 0) break
            done += r
        }
        return if (done == n.toInt()) buf else buf.copyOfRange(0, done)
    }

    private fun readExactly(`in`: InputStream, buf: ByteArray, n: Int): Int {
        var done = 0
        while (done < n) {
            val r = `in`.read(buf, done, n - done)
            if (r < 0) break
            done += r
        }
        return done
    }

    fun human(bytes: Long): String = when {
        bytes >= 1L shl 30 -> String.format(java.util.Locale.US, "%.1f GB", bytes / 1073741824.0)
        bytes >= 1L shl 20 -> String.format(java.util.Locale.US, "%.0f MB", bytes / 1048576.0)
        bytes >= 1L shl 10 -> String.format(java.util.Locale.US, "%.0f KB", bytes / 1024.0)
        else -> "$bytes B"
    }
}
