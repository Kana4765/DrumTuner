package com.drumtuner.app.session

import com.drumtuner.app.data.MiniJson
import com.drumtuner.app.tuning.HeadSide

/**
 * Persistence format for head measurements (`heads_json`), keyed by kit id + shell id + head side:
 * {
 *   "version": 1,
 *   "heads": [ { "kitId", "shellId", "side", "lugCount", "activeLug", "complete", "savedAtEpochMs",
 *                "lugs": [ { "lug", "hits": [..], "lockedHz"?, "decays": [..] } ] } ]
 * }
 */
object HeadsJson {
    const val VERSION = 1

    fun encode(byKit: Map<String, Map<HeadKey, HeadState>>): String {
        val entries = mutableListOf<Map<String, Any?>>()
        for ((kitId, heads) in byKit) {
            for ((key, head) in heads) {
                if (!head.hasMeasurements) continue
                entries += linkedMapOf(
                    "kitId" to kitId,
                    "shellId" to key.shellId,
                    "side" to key.side.name,
                    "lugCount" to head.lugCount,
                    "activeLug" to head.activeLug,
                    "complete" to head.complete,
                    "savedAtEpochMs" to (head.savedAtEpochMs ?: 0L),
                    "lugs" to head.lugs.toSortedMap().map { (n, lug) ->
                        linkedMapOf<String, Any?>(
                            "lug" to n,
                            "hits" to lug.hits,
                            "decays" to lug.decays,
                        ).apply { lug.lockedHz?.let { put("lockedHz", it) } }
                    },
                )
            }
        }
        return MiniJson.stringify(linkedMapOf("version" to VERSION, "heads" to entries), indent = 0)
    }

    /** Parses stored heads; malformed entries are skipped. Restored heads are flagged [HeadState.restored]. */
    fun decode(text: String?): Map<String, Map<HeadKey, HeadState>> {
        if (text.isNullOrBlank()) return emptyMap()
        val root = try {
            MiniJson.parse(text) as? Map<*, *>
        } catch (e: MiniJson.ParseException) {
            null
        } ?: return emptyMap()
        val out = LinkedHashMap<String, MutableMap<HeadKey, HeadState>>()
        for (item in (root["heads"] as? List<*>).orEmpty()) {
            val m = item as? Map<*, *> ?: continue
            val kitId = m["kitId"] as? String ?: continue
            val shellId = m["shellId"] as? String ?: continue
            val side = HeadSide.values().firstOrNull { it.name == m["side"] } ?: continue
            val lugCount = (m["lugCount"] as? Number)?.toInt() ?: continue
            val lugs = LinkedHashMap<Int, LugState>()
            for (l in (m["lugs"] as? List<*>).orEmpty()) {
                val lm = l as? Map<*, *> ?: continue
                val n = (lm["lug"] as? Number)?.toInt()?.takeIf { it in 1..lugCount } ?: continue
                lugs[n] = LugState(
                    hits = numbers(lm["hits"]),
                    lockedHz = (lm["lockedHz"] as? Number)?.toDouble(),
                    decays = numbers(lm["decays"]),
                )
            }
            val saved = (m["savedAtEpochMs"] as? Number)?.toLong()?.takeIf { it > 0 }
            out.getOrPut(kitId) { LinkedHashMap() }[HeadKey(shellId, side)] = HeadState(
                lugCount = lugCount,
                lugs = lugs,
                activeLug = ((m["activeLug"] as? Number)?.toInt() ?: 1).coerceIn(1, lugCount),
                complete = m["complete"] as? Boolean ?: false,
                savedAtEpochMs = saved,
                restored = true,
            )
        }
        return out
    }

    private fun numbers(v: Any?): List<Double> = (v as? List<*>).orEmpty().mapNotNull { (it as? Number)?.toDouble() }

    /** "Saved just now", "Saved 12m ago", "Saved 3h ago", "Saved 2d ago". */
    fun ageLabel(savedAtEpochMs: Long, nowEpochMs: Long): String {
        val s = ((nowEpochMs - savedAtEpochMs) / 1000).coerceAtLeast(0)
        return when {
            s < 60 -> "Saved just now"
            s < 3_600 -> "Saved ${s / 60}m ago"
            s < 86_400 -> "Saved ${s / 3_600}h ago"
            else -> "Saved ${s / 86_400}d ago"
        }
    }
}
