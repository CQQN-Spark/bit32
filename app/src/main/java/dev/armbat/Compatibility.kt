package dev.armbat

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * The bundled snapshot of community compatibility reports.
 *
 * The reports come from the Armbat project's public `comp` issue label: each
 * one names a package, the tester's device and build, one of five outcomes
 * (Playable, In game, Menus, Boots, Nothing) and usually a short note about
 * what worked or what to try. The snapshot is generated at build time into
 * `assets/compatibility.json`, so the hint is available completely offline.
 */
object Compatibility {

    data class Report(
        val status: String,
        val device: String,
        val version: String,
        val build: String,
        val notes: String,
        val date: String,
    )

    data class Game(
        val packageName: String,
        val name: String,
        val status: String,
        val reportCount: Int,
        val reports: List<Report>,
    ) {
        /** Reports that describe the same outcome as the best one, for a quick count. */
        val bestReport: Report? get() = reports.firstOrNull()
    }

    @Volatile
    private var cache: Map<String, Game>? = null

    fun lookup(context: Context, packageName: String): Game? = load(context)[packageName]

    fun load(context: Context): Map<String, Game> {
        cache?.let { return it }
        synchronized(this) {
            cache?.let { return it }
            val parsed = runCatching { parse(context.applicationContext) }.getOrDefault(emptyMap())
            cache = parsed
            return parsed
        }
    }

    private fun parse(context: Context): Map<String, Game> {
        val text = context.assets.open("compatibility.json").bufferedReader().use { it.readText() }
        val root = JSONObject(text)
        val games = root.optJSONObject("games") ?: return emptyMap()
        val out = HashMap<String, Game>(games.length() * 2)
        val keys = games.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val obj = games.optJSONObject(key) ?: continue
            val reports = mutableListOf<Report>()
            val array: JSONArray? = obj.optJSONArray("reports")
            if (array != null) {
                for (index in 0 until array.length()) {
                    val item = array.optJSONObject(index) ?: continue
                    reports += Report(
                        status = item.optString("status").lowercase(),
                        device = item.optString("device"),
                        version = item.optString("version"),
                        build = item.optString("build"),
                        notes = item.optString("notes"),
                        date = item.optString("date"),
                    )
                }
            }
            out[key] = Game(
                packageName = key,
                name = obj.optString("name", key),
                status = obj.optString("status").lowercase(),
                reportCount = obj.optInt("count", reports.size).coerceAtLeast(reports.size),
                reports = reports,
            )
        }
        return out
    }
}
