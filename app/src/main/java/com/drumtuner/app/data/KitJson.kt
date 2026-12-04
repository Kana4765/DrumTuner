package com.drumtuner.app.data

import com.drumtuner.app.tuning.BandKey
import com.drumtuner.app.tuning.DrumRole
import com.drumtuner.app.tuning.HeadPly
import com.drumtuner.app.tuning.Shell
import com.drumtuner.app.tuning.StarPattern
import com.drumtuner.app.tuning.TuningStyle
import java.util.UUID
import kotlin.math.roundToInt

/**
 * Versioned JSON format for kit backups. Writes version 2:
 * {
 *   "format": "drumtuner-kits", "version": 2,
 *   "kits": [ { "id", "name", "key", "style",
 *               "shells": [ { "id", "role", "label", "diameterIn", "depthIn", "ply", "lugCount",
 *                             "enabled", "nudgeHz", "calibratedRatio"?, "refPitchHz"?, "refDecayMs"? } ] } ]
 * }
 * Reads version 1 files too: their fixed slots ("drum": "SNARE" | "TOM1" | "TOM2" | "FLOOR" | "KICK")
 * become role + label + a stable generated id.
 */
object KitJson {
    const val FORMAT = "drumtuner-kits"
    const val VERSION = 2

    /** Version 1 slot name → (id, role, label). */
    private val LEGACY_SLOTS = mapOf(
        "SNARE" to Triple("snare", DrumRole.SNARE, "Snare"),
        "TOM1" to Triple("tom1", DrumRole.TOM, "Tom 1"),
        "TOM2" to Triple("tom2", DrumRole.TOM, "Tom 2"),
        "FLOOR" to Triple("floor1", DrumRole.FLOOR_TOM, "Floor Tom"),
        "KICK" to Triple("kick", DrumRole.KICK, "Kick"),
    )

    fun encode(kits: List<KitProfile>): String = MiniJson.stringify(
        linkedMapOf(
            "format" to FORMAT,
            "version" to VERSION,
            "kits" to kits.map { kitToMap(it) },
        )
    )

    /** Accepts the wrapper object, a bare array of kits, or a single kit object (v1 or v2). */
    fun decode(text: String, newId: () -> String = { UUID.randomUUID().toString() }): List<KitProfile> {
        val root = MiniJson.parse(text)
        val list: List<*> = when (root) {
            is Map<*, *> -> (root["kits"] as? List<*>) ?: listOf(root)
            is List<*> -> root
            else -> throw MiniJson.ParseException("Not a kit file")
        }
        return list.mapNotNull { (it as? Map<*, *>)?.let { m -> kitFromMap(m, newId) } }
    }

    private fun kitToMap(k: KitProfile): Map<String, Any?> = linkedMapOf(
        "id" to k.id,
        "name" to k.name,
        "key" to k.key.name,
        "style" to k.style.name,
        "shells" to k.shells.map { s ->
            linkedMapOf<String, Any?>(
                "id" to s.id,
                "role" to s.role.name,
                "label" to s.label,
                "diameterIn" to s.diameterIn,
                "depthIn" to s.depthIn,
                "ply" to s.ply.name,
                "lugCount" to s.lugCount,
                "enabled" to s.enabled,
                "nudgeHz" to s.nudgeHz,
            ).apply {
                s.calibratedRatio?.let { put("calibratedRatio", it) }
                s.refPitchHz?.let { put("refPitchHz", it) }
                s.refDecayMs?.let { put("refDecayMs", it) }
            }
        },
    )

    private fun kitFromMap(m: Map<*, *>, newId: () -> String): KitProfile? {
        val id = m["id"] as? String ?: return null
        val name = m["name"] as? String ?: "Kit"
        val key = enumOr(m["key"], BandKey.E_MINOR)
        val style = enumOr(m["style"], TuningStyle.PUNCHY)
        val shells = (m["shells"] as? List<*>).orEmpty().mapNotNull { (it as? Map<*, *>)?.let { s -> shellFromMap(s, newId) } }
        return KitProfile(id, name, shells, key, style).normalized()
    }

    private fun shellFromMap(m: Map<*, *>, newId: () -> String): Shell? {
        val role: DrumRole
        val label: String
        val id: String
        val v2Role = enumOrNull<DrumRole>(m["role"])
        if (v2Role != null) {
            role = v2Role
            label = (m["label"] as? String)?.takeIf { it.isNotBlank() } ?: v2Role.label
            id = (m["id"] as? String)?.takeIf { it.isNotBlank() } ?: newId()
        } else {
            val legacy = LEGACY_SLOTS[m["drum"] as? String] ?: return null
            id = legacy.first
            role = legacy.second
            label = legacy.third
        }
        val lugs = (m["lugCount"] as? Number)?.toInt()?.takeIf { it in StarPattern.SUPPORTED_LUG_COUNTS } ?: 8
        return Shell(
            id = id,
            role = role,
            label = label.take(30),
            diameterIn = ((m["diameterIn"] as? Number)?.toDouble()?.coerceIn(6.0, 28.0) ?: 12.0).roundToInt(),
            depthIn = (m["depthIn"] as? Number)?.toDouble()?.coerceIn(2.0, 26.0) ?: 8.0,
            ply = enumOr(m["ply"], HeadPly.ONE_PLY_10),
            lugCount = lugs,
            enabled = m["enabled"] as? Boolean ?: true,
            nudgeHz = (m["nudgeHz"] as? Number)?.toDouble() ?: 0.0,
            calibratedRatio = (m["calibratedRatio"] as? Number)?.toDouble()?.coerceIn(1.35, 1.85),
            refPitchHz = (m["refPitchHz"] as? Number)?.toDouble(),
            refDecayMs = (m["refDecayMs"] as? Number)?.toDouble(),
        )
    }

    private inline fun <reified E : Enum<E>> enumOrNull(v: Any?): E? =
        (v as? String)?.let { name -> enumValues<E>().firstOrNull { it.name == name } }

    private inline fun <reified E : Enum<E>> enumOr(v: Any?, default: E): E = enumOrNull<E>(v) ?: default
}
