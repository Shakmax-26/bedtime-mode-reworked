package app.bedtimemode

import org.json.JSONArray
import org.json.JSONObject

data class SessionRecord(
    val start: Long,
    val end: Long,
    val held: Int,
    val returned: Int,
    /** package -> number of notifications held. */
    val apps: Map<String, Int>,
    /** Keys that never came back to the shade (see [Returns.lost]). */
    val missing: List<String> = emptyList(),
    /** For [missing] keys: [LostCopies.COPIED] or why there was no copy ([LostCopies.Skip] name). */
    val outcomes: Map<String, String> = emptyMap(),
    /** For [missing] keys: what made them go, as far as the phone can tell. No entry if it can't. */
    val causes: Map<String, Causes.Cause> = emptyMap(),
)

/** Finished sessions, newest first, so the user can see what was hidden and what came back. */
object History {
    private const val MAX = 30

    /** Notification key format: "user|pkg|id|tag|uid". */
    fun pkgOf(key: String): String = key.split('|').getOrNull(1) ?: key

    fun appCounts(keys: Set<String>): Map<String, Int> =
        keys.groupingBy(::pkgOf).eachCount().toList().sortedByDescending { it.second }.toMap()

    fun read(p: Prefs): List<SessionRecord> = runCatching {
        val arr = JSONArray(p.historyJson)
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            val appsObj = o.optJSONObject("apps") ?: JSONObject()
            val missing = o.optJSONArray("missing") ?: JSONArray()
            val outcomes = o.optJSONObject("outcomes") ?: JSONObject()
            val causes = o.optJSONObject("causes") ?: JSONObject()
            SessionRecord(
                start = o.getLong("start"),
                end = o.getLong("end"),
                held = o.getInt("held"),
                returned = o.optInt("returned"),
                apps = appsObj.keys().asSequence().associateWith { appsObj.getInt(it) },
                missing = (0 until missing.length()).map { missing.getString(it) },
                outcomes = outcomes.keys().asSequence().associateWith { outcomes.getString(it) },
                causes = causes.keys().asSequence().mapNotNull { k -> Causes.Cause.parse(causes.getString(k))?.let { k to it } }.toMap(),
            )
        }
    }.getOrDefault(emptyList())

    private fun write(p: Prefs, list: List<SessionRecord>) {
        val arr = JSONArray()
        list.take(MAX).forEach { r ->
            arr.put(
                JSONObject()
                    .put("start", r.start)
                    .put("end", r.end)
                    .put("held", r.held)
                    .put("returned", r.returned)
                    .put("apps", JSONObject(r.apps))
                    .put("missing", JSONArray(r.missing))
                    .apply {
                        if (r.outcomes.isNotEmpty()) put("outcomes", JSONObject(r.outcomes))
                        if (r.causes.isNotEmpty()) put("causes", JSONObject(r.causes.mapValues { it.value.toString() }))
                    },
            )
        }
        p.historyJson = arr.toString()
    }

    fun add(p: Prefs, record: SessionRecord) = write(p, listOf(record) + read(p))

    /** Changes the newest session (late returns are credited to the night that just ended). */
    fun updateLatest(p: Prefs, change: (SessionRecord) -> SessionRecord) {
        val list = read(p)
        if (list.isEmpty()) return
        write(p, listOf(change(list[0])) + list.drop(1))
    }
}
