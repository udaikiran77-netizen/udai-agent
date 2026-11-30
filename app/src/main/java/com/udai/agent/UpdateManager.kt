package com.udai.agent

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

data class ReleaseInfo(
    val version: String,
    val notes: String,
    val apkUrl: String,
    val sizeBytes: Long
)

/** In-app updates from this app's own GitHub Releases (StreamOne-style). */
object UpdateManager {

    private const val LATEST_URL =
        "https://api.github.com/repos/udaikiran77-netizen/udai-agent/releases/latest"

    private const val CHANGELOG_URL =
        "https://raw.githubusercontent.com/udaikiran77-netizen/udai-agent/main/CHANGELOG.md"

    /** Returns release info if a NEWER version exists, else null. Throws on network error. */
    suspend fun checkLatest(): ReleaseInfo? = withContext(Dispatchers.IO) {
        val conn = URL(LATEST_URL).openConnection() as HttpURLConnection
        conn.setRequestProperty("Accept", "application/vnd.github+json")
        conn.connectTimeout = 15000
        conn.readTimeout = 15000
        if (conn.responseCode !in 200..299) throw RuntimeException("GitHub check fail: ${conn.responseCode}")
        val root = JSONObject(conn.inputStream.bufferedReader().readText())
        val tag = root.optString("tag_name", "").removePrefix("v")
        if (tag.isEmpty() || !isNewer(tag, BuildConfig.VERSION_NAME)) return@withContext null
        val assets = root.optJSONArray("assets") ?: return@withContext null
        var apkUrl: String? = null
        var legacyUrl: String? = null
        var size = 0L
        for (i in 0 until assets.length()) {
            val a = assets.getJSONObject(i)
            when (a.optString("name")) {
                "phone-agent.apk" -> {
                    apkUrl = a.optString("browser_download_url")
                    size = a.optLong("size", 0L)
                }
                "udai-agent.apk" -> legacyUrl = a.optString("browser_download_url")
            }
        }
        if (apkUrl == null && legacyUrl != null) {
            apkUrl = legacyUrl
            for (i in 0 until assets.length()) {
                val a = assets.getJSONObject(i)
                if (a.optString("name") == "udai-agent.apk") size = a.optLong("size", 0L)
            }
        }
        val url = apkUrl ?: return@withContext null
        var notes = root.optString("body", "")
        if (WhatsNew.bulletsFromNotes(notes).isEmpty()) {
            // Release body placeholder hai to repo ke CHANGELOG.md se is version ke notes lo.
            notes = fetchChangelogNotes(tag).ifBlank { notes }
        }
        ReleaseInfo(tag, notes, url, size)
    }

    /** CHANGELOG.md (repo, main branch) se version ka section laata hai; fail ho to khaali. */
    private fun fetchChangelogNotes(version: String): String {
        return try {
            val conn = URL(CHANGELOG_URL).openConnection() as HttpURLConnection
            conn.connectTimeout = 10000
            conn.readTimeout = 10000
            if (conn.responseCode !in 200..299) return ""
            WhatsNew.sectionFor(conn.inputStream.bufferedReader().readText(), version)
        } catch (e: Exception) {
            ""
        }
    }

    private fun isNewer(remote: String, local: String): Boolean {
        val r = remote.split(".").map { it.toIntOrNull() ?: 0 }
        val l = local.split(".").map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(r.size, l.size)) {
            val rv = r.getOrElse(i) { 0 }
            val lv = l.getOrElse(i) { 0 }
            if (rv != lv) return rv > lv
        }
        return false
    }

    /** Downloads the APK into cacheDir/updates, reporting 0..100 progress. */
    suspend fun download(ctx: Context, info: ReleaseInfo, onProgress: (Int) -> Unit): File =
        withContext(Dispatchers.IO) {
            val dir = File(ctx.cacheDir, "updates").apply { mkdirs() }
            val outFile = File(dir, "phone-agent-${info.version}.apk")
            val conn = URL(info.apkUrl).openConnection() as HttpURLConnection
            conn.connectTimeout = 20000
            conn.readTimeout = 30000
            conn.instanceFollowRedirects = true
            if (conn.responseCode !in 200..299) throw RuntimeException("Download fail: ${conn.responseCode}")
            val total = if (info.sizeBytes > 0) info.sizeBytes else conn.contentLength.toLong()
            conn.inputStream.use { input ->
                FileOutputStream(outFile).use { out ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        if (total > 0) onProgress(((done * 100) / total).toInt().coerceIn(0, 100))
                    }
                }
            }
            outFile
        }

    /** Opens the system installer for the downloaded APK. Returns false if installs are blocked. */
    fun install(ctx: Context, apk: File): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !ctx.packageManager.canRequestPackageInstalls()
        ) {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:" + ctx.packageName)
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(intent)
            return false
        }
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".fileprovider", apk)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        ctx.startActivity(intent)
        return true
    }
}
