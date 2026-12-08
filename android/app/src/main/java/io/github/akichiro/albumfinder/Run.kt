package io.github.akichiro.albumfinder

import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class Item(val id: String, val title: String, val artist: String, val titles: List<String>, val queries: List<String>, val tracks: Int)
data class Opts(val preferFlac: Boolean, val waitSec: Int, val dryRun: Boolean)

/** State of the current/last autopilot run, shared between the accessibility service and the web UI. */
object Run {
    @Volatile var running = false
    @Volatile var stopReq = false
    @Volatile var total = 0
    @Volatile var index = 0
    @Volatile var current = ""
    @Volatile var ok = 0
    @Volatile var fail = 0
    @Volatile var dry = false
    private val results = LinkedHashMap<String, String>()
    private val log = StringBuilder()
    private val clock = SimpleDateFormat("HH:mm:ss", Locale.US)

    @Synchronized fun reset(n: Int, dryRun: Boolean) {
        running = true; stopReq = false; total = n; index = 0; current = ""; ok = 0; fail = 0; dry = dryRun
        results.clear(); log.setLength(0)
    }

    @Synchronized fun log(s: String) {
        log.append(clock.format(Date())).append("  ").append(s).append('\n')
        if (log.length > 30000) log.delete(0, log.length - 30000)
    }

    @Synchronized fun result(id: String, r: String) {
        results[id] = r
        if (r == "done" || r == "dry") ok++ else fail++
    }

    @Synchronized fun finish() { running = false; index = total; current = "" }

    @Synchronized fun json(): String = JSONObject()
        .put("running", running).put("total", total).put("index", index).put("current", current)
        .put("ok", ok).put("fail", fail).put("dry", dry)
        .put("results", JSONObject(results as Map<*, *>))
        .put("log", log.toString())
        .toString()

    fun parseItems(json: String): List<Item> {
        val a = JSONArray(json)
        return (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            Item(
                id = o.getString("id"),
                title = o.optString("title"),
                artist = o.optString("artist"),
                titles = o.optJSONArray("titles").strings().ifEmpty { listOf(o.optString("title")) },
                queries = o.optJSONArray("queries").strings(),
                tracks = o.optInt("tracks", 0),
            )
        }.filter { it.queries.isNotEmpty() }
    }

    fun parseOpts(json: String): Opts {
        val o = JSONObject(json)
        return Opts(o.optBoolean("preferFlac", true), o.optInt("waitSec", 15).coerceIn(5, 120), o.optBoolean("dryRun", false))
    }

    private fun JSONArray?.strings(): List<String> =
        if (this == null) emptyList() else (0 until length()).map { optString(it) }.filter { it.isNotBlank() }
}
