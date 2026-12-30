package com.jongwook.siteboard

import android.content.Context
import java.io.ByteArrayOutputStream
import java.net.URL
import javax.net.ssl.HttpsURLConnection

/** The HTML document contains its own CSS and JS so a release is fetched atomically. */
internal class WebScreenStore(context: Context, private val page: String = "index") {
    private val prefs = context.getSharedPreferences("web_442_$page", Context.MODE_PRIVATE)
    private val bundled = context.assets.open("web/$page.html").bufferedReader().use { it.readText() }

    fun current(): String {
        val fallback = fallback()
        return prefs.getString("candidate", null)
            ?.takeIf { releaseOf(it) >= releaseOf(fallback) } ?: fallback
    }

    fun fallback() = prefs.getString("working", null)
        ?.takeIf { releaseOf(it) >= releaseOf(bundled) } ?: bundled
    fun builtIn() = bundled

    fun confirmed(html: String) {
        synchronized(lock) {
            if (prefs.getString("candidate", null) == html)
                prefs.edit().putString("working", html).remove("candidate").apply()
        }
    }

    fun rejected(html: String) {
        synchronized(lock) {
            val editor = prefs.edit().putString("rejected", html)
            if (prefs.getString("candidate", null) == html) editor.remove("candidate")
            if (prefs.getString("working", null) == html) editor.remove("working")
            editor.apply()
        }
    }

    fun fetch() {
        synchronized(lock) {
            val now = android.os.SystemClock.elapsedRealtime()
            if (now - (lastFetch[page] ?: -60000L) < 60000L) return
            lastFetch[page] = now
        }
        val minimumRelease = releaseOf(current())
        val html = sequenceOf(
            "https://leean0121.github.io/siteboard/$page.html",
            "https://raw.githubusercontent.com/LeeAn0121/siteboard/refs/heads/siteboard-web-v1/web/$page.html"
        ).firstNotNullOfOrNull { url ->
            runCatching { download(URL(url)) }.getOrNull()
                ?.takeIf { isCompatible(it) && releaseOf(it) >= minimumRelease }
        } ?: return

        synchronized(lock) {
            if (html == prefs.getString("rejected", null) || releaseOf(html) < releaseOf(current())) return
            val editor = prefs.edit()
            if (html == fallback()) editor.remove("candidate") else editor.putString("candidate", html)
            editor.apply()
        }
    }

    private fun releaseOf(html: String): Int =
        releasePattern.find(html)?.groupValues?.get(1)?.toIntOrNull() ?: 0

    private fun isCompatible(html: String): Boolean {
        if (releaseOf(html) < 10) return false
        if (!html.trimEnd().endsWith("</html>")) return false
        if (!html.contains("<meta name=\"siteboard-api\" content=\"1\">")) return false
        return if (page == "index") html.contains("<meta name=\"workspace-version\" content=\"2\">")
        else html.contains("<meta name=\"siteboard-page\" content=\"$page\">")
    }

    private fun download(url: URL): String? {
        val connection = url.openConnection() as HttpsURLConnection
        try {
            connection.connectTimeout = 5000
            connection.readTimeout = 5000
            connection.instanceFollowRedirects = false
            if (connection.responseCode != 200) return null
            val bytes = ByteArrayOutputStream()
            connection.inputStream.use { stream ->
                val buffer = ByteArray(8192)
                while (true) {
                    val count = stream.read(buffer)
                    if (count < 0) break
                    require(bytes.size() + count <= 512 * 1024)
                    bytes.write(buffer, 0, count)
                }
            }
            return bytes.toString("UTF-8")
        } finally {
            connection.disconnect()
        }
    }
    private companion object {
        val lock = Any()
        val lastFetch = mutableMapOf<String, Long>()
        val releasePattern = Regex("""<meta name="siteboard-release" content="web-(\d+)">""")
    }
}
