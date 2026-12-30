package com.jongwook.siteboard

import android.content.Context
import android.graphics.Color
import android.os.SystemClock
import android.util.Log
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.URL
import javax.net.ssl.HttpsURLConnection

internal data class HomeSettings(
    val notebookSections: List<String> = listOf("photo", "recent"),
    val recentCount: Int = 2,
    val notebookAction: String = "사진으로 기록",
    val notebookAccent: String = "indigo",
    val journalColumns: Int = 2,
    val journalAction: String = "새 사진 기록",
    val journalAccent: String = "forest",
    val inspectionSections: List<String> = listOf("due", "upcoming"),
    val upcomingCount: Int = 3,
    val inspectionAction: String = "사진으로 점검 기록",
    val inspectionAccent: String = "blue"
)

internal object HomeSettingsStore {
    private const val ENDPOINT = "https://raw.githubusercontent.com/LeeAn0121/siteboard/siteboard-home-config/remote-ui/home-v1.json"
    private const val MAX_BYTES = 8192
    private val colors = mapOf("indigo" to "#343CEB", "forest" to "#245A46", "blue" to "#2463EB")
    private var lastAttempt = -60000L

    fun color(key: String) = Color.parseColor(colors.getValue(key))

    private fun prefs(context: Context) = context.getSharedPreferences("home_presentation", Context.MODE_PRIVATE)

    fun cached(context: Context): HomeSettings {
        val json = prefs(context).getString("validated", null) ?: return HomeSettings()
        return runCatching { parse(json) }.getOrDefault(HomeSettings())
    }

    private fun parse(json: String): HomeSettings {
        val root = JSONObject(json)
        fun JSONObject.number(key: String, range: IntRange) =
            (get(key) as Int).also { require(it in range) }
        fun JSONObject.action() = (get("action") as String).trim().also {
            require(it.isNotEmpty() && it.length <= 24 && it.none(Char::isISOControl))
        }
        fun JSONObject.accent() = (get("accent") as String).also { require(it in colors) }
        fun JSONObject.sections(vararg options: String): List<String> {
            val array = getJSONArray("sections")
            require(array.length() in 1..options.size)
            val items = (0 until array.length()).map { array.get(it) as String }
            require(items.all { it in options } && items.distinct() == items)
            return items
        }
        root.number("schema", 1..1)
        val n = root.getJSONObject("notebook")
        val j = root.getJSONObject("journal")
        val i = root.getJSONObject("inspection")
        return HomeSettings(n.sections("photo", "recent"), n.number("recentCount", 1..8), n.action(), n.accent(),
            j.number("columns", 1..3), j.action(), j.accent(), i.sections("due", "upcoming"),
            i.number("upcomingCount", 1..8), i.action(), i.accent())
    }

    /** Called on IO. Only a fully validated document replaces the previous one. */
    @Synchronized fun refresh(context: Context) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastAttempt < 60000) return
        lastAttempt = now
        try {
            val connection = URL(ENDPOINT).openConnection() as HttpsURLConnection
            try {
                connection.connectTimeout = 4000
                connection.readTimeout = 4000
                connection.instanceFollowRedirects = false
                if (connection.responseCode != 200) return
                val bytes = ByteArrayOutputStream()
                connection.inputStream.use { input ->
                    val buffer = ByteArray(1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        require(bytes.size() + count <= MAX_BYTES)
                        bytes.write(buffer, 0, count)
                    }
                }
                val json = bytes.toString("UTF-8")
                parse(json)
                prefs(context).edit().putString("validated", json).apply()
            } finally {
                connection.disconnect()
            }
        } catch (e: Exception) {
            Log.d("HomeSettings", "Keeping last validated home settings", e)
        }
    }
}
