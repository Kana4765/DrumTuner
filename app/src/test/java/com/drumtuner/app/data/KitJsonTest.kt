package com.drumtuner.app.data

import com.drumtuner.app.tuning.BandKey
import com.drumtuner.app.tuning.DrumAcoustics
import com.drumtuner.app.tuning.DrumRole
import com.drumtuner.app.tuning.HeadPly
import com.drumtuner.app.tuning.Shell
import com.drumtuner.app.tuning.TuningStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KitJsonTest {

    /** A backup exactly as written by DrumTuner v1 (fixed "drum" slots, version 1). */
    private val v1File = """
        {
          "format": "drumtuner-kits",
          "version": 1,
          "kits": [{
            "id": "kit-a", "name": "Studio Maple", "key": "D_MINOR", "style": "MAX_SUSTAIN",
            "shells": [
              {"drum": "SNARE", "diameterIn": 14, "depthIn": 5.5, "ply": "ONE_PLY_10", "lugCount": 10, "enabled": true, "nudgeHz": 6, "refPitchHz": 216.4, "refDecayMs": 395},
              {"drum": "TOM1", "diameterIn": 12, "depthIn": 8, "ply": "ONE_PLY_10", "lugCount": 6, "enabled": true, "nudgeHz": 0},
              {"drum": "TOM2", "diameterIn": 13, "depthIn": 9, "ply": "ONE_PLY_10", "lugCount": 6, "enabled": false, "nudgeHz": 0},
              {"drum": "FLOOR", "diameterIn": 16, "depthIn": 16, "ply": "TWO_PLY_14", "lugCount": 8, "enabled": true, "nudgeHz": 0},
              {"drum": "KICK", "diameterIn": 20, "depthIn": 16, "ply": "TWO_PLY_14", "lugCount": 10, "enabled": true, "nudgeHz": 0}
            ]
          }]
        }
    """.trimIndent()

    @Test
    fun migratesVersion1Backups() {
        val kits = KitJson.decode(v1File)
        assertEquals(1, kits.size)
        val kit = kits[0]
        assertEquals("Studio Maple", kit.name)
        assertEquals(BandKey.D_MINOR, kit.key)
        assertEquals(TuningStyle.MAX_SUSTAIN, kit.style)
        assertEquals(listOf("snare", "tom1", "tom2", "floor1", "kick"), kit.shells.map { it.id })
        assertEquals(listOf(DrumRole.SNARE, DrumRole.TOM, DrumRole.TOM, DrumRole.FLOOR_TOM, DrumRole.KICK), kit.shells.map { it.role })
        assertEquals(listOf("Snare", "Tom 1", "Tom 2", "Floor Tom", "Kick"), kit.shells.map { it.label })
        val snare = kit.shell("snare")!!
        assertEquals(14, snare.diameterIn)
        assertEquals(5.5, snare.depthIn, 0.0)
        assertEquals(6.0, snare.nudgeHz, 0.0)
        assertEquals(216.4, snare.refPitchHz!!, 0.0)
        assertNull(snare.calibratedRatio)
        assertFalse(kit.shell("tom2")!!.enabled)
        assertEquals(HeadPly.TWO_PLY_14, kit.shell("floor1")!!.ply)
    }

    @Test
    fun writesVersion2AndRoundTripsDynamicShells() {
        val shells = listOf(
            Shell("s1", DrumRole.SNARE, "Main Snare", 14, 6.5, lugCount = 10, calibratedRatio = 1.552),
            Shell("s2", DrumRole.SNARE, "Side \"Popcorn\"", 10, 5.0, lugCount = 8),
            Shell("t1", DrumRole.TOM, "Tom 1", 10, 7.0, lugCount = 6, nudgeHz = -1.0),
            Shell("t2", DrumRole.TOM, "Tom 2", 12, 8.0, lugCount = 6),
            Shell("f1", DrumRole.FLOOR_TOM, "Floor Tom 1", 14, 12.0, lugCount = 8),
            Shell("f2", DrumRole.FLOOR_TOM, "Floor Tom 2", 16, 14.0, lugCount = 8, enabled = false),
            Shell("k", DrumRole.KICK, "Kick", 22, 18.0, HeadPly.TWO_PLY_14, lugCount = 10),
        )
        val kit = KitProfile("kit-b", "Big Kit", shells, BandKey.C_SHARP_MINOR, TuningStyle.PUNCHY)
        val json = KitJson.encode(listOf(kit))
        assertTrue(json.contains("\"version\": 2"))
        assertTrue(json.contains("\"role\": \"FLOOR_TOM\""))
        assertFalse(json.contains("\"drum\""))
        val back = KitJson.decode(json).single()
        assertEquals(kit, back)
    }

    @Test
    fun v2ShellWithoutIdGetsGeneratedId() {
        var n = 0
        val kits = KitJson.decode("""{"kits":[{"id":"k","shells":[{"role":"TOM","diameterIn":10},{"role":"TOM","diameterIn":12}]}]}""") { "gen${n++}" }
        assertEquals(listOf("gen0", "gen1"), kits[0].shells.map { it.id })
        assertEquals(listOf("Rack Tom", "Rack Tom"), kits[0].shells.map { it.label })
    }

    @Test
    fun toleratesMissingFieldsAndEmptyKits() {
        val kits = KitJson.decode("""{"kits":[{"id":"a","shells":[{"drum":"KICK","diameterIn":24}]},{"id":"b","shells":[]}]}""")
        assertEquals(24, kits[0].shell("kick")!!.diameterIn)
        assertEquals(1, kits[0].shells.size) // no longer padded to five slots
        assertEquals(DrumAcoustics.defaultShells(), kits[1].shells) // an empty kit gets the default drums
        assertEquals(8, kits[0].shells[0].lugCount)
    }

    @Test
    fun duplicateShellIdsAreMadeUnique() {
        val kit = KitProfile("k", "K", listOf(
            Shell("x", DrumRole.TOM, "A", 10, 7.0, lugCount = 6),
            Shell("x", DrumRole.TOM, "B", 12, 8.0, lugCount = 6),
        )).normalized()
        assertEquals(listOf("x", "x-2"), kit.shells.map { it.id })
    }
}
