package com.nativemorph.engine.core

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

object UpdateChecker {
    data class Update(
        val version: String,
        val url: String,
        val notes: String,
        val apkUrl: String?,
    )

    private const val API =
        "https://api.github.com/repos/maxi000q/NativeMorph/releases/latest"

    fun currentVersion(ctx: Context): String {
        return try {
            val pm = ctx.packageManager
            @Suppress("DEPRECATION") val pi = pm.getPackageInfo(ctx.packageName, 0)
            @Suppress("DEPRECATION") pi.versionName ?: "?"
        } catch (e: Exception) {
            "?"
        }
    }

    private fun parseVersion(v: String): List<Int> =
        v.trim().removePrefix("v").removePrefix("V")
            .split('.', '-', '+')
            .mapNotNull { it.toIntOrNull() }

    fun isNewer(current: String, remote: String): Boolean {
        val a = parseVersion(current)
        val b = parseVersion(remote)
        if (a.isEmpty() || b.isEmpty()) return false
        val n = maxOf(a.size, b.size)
        for (i in 0 until n) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (y != x) return y > x
        }
        return false
    }

    fun checkAsync(onResult: (Update?) -> Unit) {
        thread {
            val u = try {
                check()
            } catch (e: Exception) {
                null
            }
            onResult(u)
        }
    }

    private fun check(): Update? {
        val conn = URL(API).openConnection() as HttpURLConnection
        conn.connectTimeout = 8000
        conn.readTimeout = 8000
        conn.setRequestProperty("Accept", "application/vnd.github+json")
        conn.setRequestProperty("User-Agent", "NativeMorph-UpdateCheck")
        try {
            if (conn.responseCode != 200) return null
            val text = BufferedReader(InputStreamReader(conn.inputStream)).use { r ->
                r.readText()
            }
            val j = JSONObject(text)
            val tag = j.optString("tag_name", "")
            if (tag.isEmpty() || j.optBoolean("draft") || j.optBoolean("prerelease"))
                return null
            var apk: String? = null
            val assets = j.optJSONArray("assets")
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val a = assets.optJSONObject(i) ?: continue
                    val name = a.optString("name", "")
                    if (name.endsWith(".apk", true)) {
                        apk = a.optString("browser_download_url")
                        break
                    }
                }
            }
            return Update(
                version = tag.removePrefix("v").removePrefix("V"),
                url = j.optString("html_url", "https://github.com/maxi000q/NativeMorph/releases"),
                notes = j.optString("body", "").take(1200),
                apkUrl = apk,
            )
        } finally {
            conn.disconnect()
        }
    }

    fun openDownload(ctx: Context, upd: Update) {
        try {
            val uri = Uri.parse(upd.apkUrl ?: upd.url)
            ctx.startActivity(
                Intent(Intent.ACTION_VIEW, uri)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (e: Exception) {
            try {
                ctx.startActivity(
                    Intent(Intent.ACTION_VIEW, Uri.parse(upd.url))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            } catch (e2: Exception) {
            }
        }
    }
}
