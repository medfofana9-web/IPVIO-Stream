package com.ipvio.stream

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Local observations only. Never open a parallel stream on a single-connection playlist. */
internal object SportHealth {
    const val COOL_MS = 10 * 60_000L
    const val KEEP_MS = 7 * 86_400_000L
    data class Record(val quality: Int = 0, val failedAt: Long = 0, val at: Long = 0) {
        fun recent(now: Long) = now - at in 0L until KEEP_MS
        fun cooling(now: Long) = failedAt > 0 && now - failedAt in 0L until COOL_MS
        fun observe(value: Int, now: Long): Record {
            val prior = if (recent(now)) quality else 0
            return Record((prior * 2 / 3 + value).coerceIn(-12, 12),
                if (value == -6) now else if (value > 0) 0L else failedAt, now)
        }
    }

    fun key(league: String, id: String) = "$league|$id"
    private val rows = LinkedHashMap<String, Record>()
    private var loaded = false
    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences("fof_sport_health", Context.MODE_PRIVATE)

    private fun load(c: Context) {
        if (loaded) return
        loaded = true
        runCatching {
            val data = JSONObject(prefs(c).getString("v1", "{}") ?: "{}")
            for (key in data.keys()) data.optJSONArray(key)?.let {
                rows[key] = Record(it.optInt(0), it.optLong(1), it.optLong(2))
            }
        }
    }

    @Synchronized fun snapshot(c: Context?): Map<String, Record> {
        if (c == null) return emptyMap()
        load(c)
        return rows.toMap()
    }

    @Synchronized fun note(c: Context, id: String, value: Int) {
        if (!SportSession.owns(id)) return
        val game = SportSession.game(id) ?: return
        // A feed with no picture before the start is not a bad feed: many event channels open only at the start (T-316)
        if (value < 0 && Pregame.notBegun(game)) return
        load(c)
        val now = System.currentTimeMillis()
        val k = key(game.league, id)
        rows[k] = (rows[k] ?: Record()).observe(value, now)
        val data = JSONObject()
        val keep = rows.entries.filter { it.value.recent(now) }.sortedByDescending { it.value.at }.take(240)
        rows.keys.retainAll(keep.mapTo(HashSet()) { it.key })
        for ((name, stat) in rows) data.put(name, JSONArray().put(stat.quality).put(stat.failedAt).put(stat.at))
        prefs(c).edit().putString("v1", data.toString()).apply()
    }
}
