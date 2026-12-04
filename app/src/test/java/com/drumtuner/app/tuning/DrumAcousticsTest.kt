package com.drumtuner.app.tuning

import com.drumtuner.app.dsp.PitchMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class DrumAcousticsTest {

    private val shells = DrumAcoustics.defaultShells()

    private fun tomChainOk(t: Map<String, DrumTarget>, orderedIds: List<String>, key: BandKey) {
        val notes = orderedIds.map { t.getValue(it).noteMidi }
        for (i in 1 until notes.size) {
            val gap = notes[i - 1] - notes[i]
            assertTrue("$key gap $gap in $notes", gap == 4 || gap == 5)
            val iv = t.getValue(orderedIds[i]).intervalFromAbove
            assertTrue("$key interval $iv", iv == "M3" || iv == "P4")
        }
        for (n in notes) assertTrue("$key $n in key", key.contains(n))
    }

    @Test
    fun defaultTomsDescendByMajorThirdOrPerfectFourthInEveryKey() {
        for (key in BandKey.values()) {
            val t = DrumAcoustics.calculateTargets(shells, key, TuningStyle.PUNCHY)
            tomChainOk(t, listOf("tom1", "tom2", "floor1"), key)
            assertNull(t.getValue("tom1").intervalFromAbove)
        }
    }

    @Test
    fun twoRackAndTwoFloorTomsChainSmallestToLargest() {
        // 2-up / 2-down kit, listed in a scrambled order on purpose
        val kit = listOf(
            Shell("f18", DrumRole.FLOOR_TOM, "Floor Tom 2", 18, 16.0, lugCount = 8),
            Shell("snare", DrumRole.SNARE, "Snare", 14, 6.5, lugCount = 10),
            Shell("t12", DrumRole.TOM, "Tom 2", 12, 8.0, lugCount = 6),
            Shell("f16", DrumRole.FLOOR_TOM, "Floor Tom 1", 16, 14.0, lugCount = 8),
            Shell("t10", DrumRole.TOM, "Tom 1", 10, 7.0, lugCount = 6),
            Shell("kick", DrumRole.KICK, "Kick", 22, 18.0, HeadPly.TWO_PLY_14, lugCount = 10),
        )
        assertEquals(listOf("t10", "t12", "f16", "f18"), DrumAcoustics.tomOrder(kit).map { it.id })
        var keysWithFullChain = 0
        for (key in BandKey.values()) {
            val t = DrumAcoustics.calculateTargets(kit, key, TuningStyle.MAX_SUSTAIN)
            assertEquals(6, t.size)
            val notes = listOf("t10", "t12", "f16", "f18").map { t.getValue(it).noteMidi }
            assertTrue("$key strictly descending $notes", notes.zipWithNext().all { (a, b) -> a > b })
            if (notes.zipWithNext().all { (a, b) -> a - b == 4 || a - b == 5 }) keysWithFullChain++
            // Result keyed by shell id, in kit order
            assertEquals(kit.map { it.id }, t.keys.toList())
        }
        assertTrue("most keys allow a pure M3/P4 chain ($keysWithFullChain)", keysWithFullChain >= BandKey.values().size / 2)
    }

    @Test
    fun threeUpKitAndDualSnaresAreSupported() {
        val kit = listOf(
            Shell("s14", DrumRole.SNARE, "Snare", 14, 6.5, lugCount = 10),
            Shell("s12", DrumRole.SNARE, "Snare 2", 12, 5.0, lugCount = 8),
            Shell("t8", DrumRole.TOM, "Tom 1", 8, 7.0, lugCount = 6),
            Shell("t10", DrumRole.TOM, "Tom 2", 10, 8.0, lugCount = 6),
            Shell("t12", DrumRole.TOM, "Tom 3", 12, 9.0, lugCount = 6),
            Shell("k", DrumRole.KICK, "Kick", 22, 18.0, lugCount = 10),
        )
        val t = DrumAcoustics.calculateTargets(kit, BandKey.D_MINOR, TuningStyle.PUNCHY)
        tomChainOk(t, listOf("t8", "t10", "t12"), BandKey.D_MINOR)
        // The 12" side snare sits higher than the 14" main snare
        assertTrue(t.getValue("s12").fundamentalHz > t.getValue("s14").fundamentalHz)
        for (id in listOf("s14", "s12")) {
            val sh = kit.first { it.id == id }
            assertTrue(t.getValue(id).fundamentalHz in DrumAcoustics.shellRange(sh))
        }
    }

    @Test
    fun targetsStayInsideShellSafeRanges() {
        for (key in BandKey.values()) {
            val t = DrumAcoustics.calculateTargets(shells, key, TuningStyle.MAX_SUSTAIN)
            for (shell in shells) {
                val f0 = PitchMath.midiToHz(t.getValue(shell.id).noteMidi)
                val r = DrumAcoustics.shellRange(shell)
                assertTrue("$key ${shell.label} $f0 in $r", f0 in r)
            }
        }
    }

    @Test
    fun lugTargetsFallInsideDetectionBands() {
        for (key in BandKey.values()) for (style in TuningStyle.values()) {
            val t = DrumAcoustics.calculateTargets(shells, key, style)
            for (target in t.values) {
                for (side in HeadSide.values()) {
                    val hz = target.lugTarget(side)
                    assertTrue("$key $style ${target.label} $side $hz", hz in DetectionBands.lugBand(target.role, side))
                }
            }
        }
    }

    @Test
    fun calibratedRatioReplacesTheoreticalRatio() {
        val base = DrumAcoustics.calculateTargets(shells, BandKey.E_MINOR, TuningStyle.MAX_SUSTAIN).getValue("tom1")
        assertEquals(1.593, base.f11Ratio, 1e-12)
        assertEquals(base.fundamentalHz * 1.593, base.batterLugHz, 1e-9)

        val calibrated = shells.map { if (it.id == "tom1") it.copy(calibratedRatio = 1.48) else it }
        val t = DrumAcoustics.calculateTargets(calibrated, BandKey.E_MINOR, TuningStyle.MAX_SUSTAIN).getValue("tom1")
        assertEquals(base.fundamentalHz, t.fundamentalHz, 1e-12) // note choice unchanged
        assertEquals(1.48, t.f11Ratio, 1e-12)
        assertEquals(t.fundamentalHz * 1.48, t.batterLugHz, 1e-9)

        // 2-ply without calibration uses 1.593 × 0.97; calibration overrides the ply factor
        val kick = shells.first { it.role == DrumRole.KICK }
        assertEquals(1.593 * 0.97, kick.f11Ratio, 1e-12)
        assertEquals(1.7, kick.copy(calibratedRatio = 1.7).f11Ratio, 0.0)
    }

    @Test
    fun calibratedRatioIsClamped() {
        assertEquals(1.6, DrumAcoustics.calibratedRatio(100.0, 160.0), 1e-12)
        assertEquals(1.35, DrumAcoustics.calibratedRatio(100.0, 120.0), 0.0)
        assertEquals(1.85, DrumAcoustics.calibratedRatio(100.0, 230.0), 0.0)
    }

    @Test
    fun fineNudgeAndDirectTargetEntry() {
        val t = DrumAcoustics.calculateTargets(shells, BandKey.E_MINOR, TuningStyle.PUNCHY).getValue("snare")
        // Direct entry: nudge = desired − equal-tempered note
        val nudge = DrumAcoustics.nudgeForTarget(t, 223.5)
        assertEquals(223.5 - t.baseNoteHz, nudge, 1e-12)
        val shifted = shells.map { if (it.id == "snare") it.copy(nudgeHz = nudge) else it }
        val t2 = DrumAcoustics.calculateTargets(shifted, BandKey.E_MINOR, TuningStyle.PUNCHY).getValue("snare")
        assertEquals(223.5, t2.fundamentalHz, 1e-9)
        // Lug targets follow the nudged fundamental
        assertEquals(223.5 * 1.593, (t2.batterLugHz + t2.resonantLugHz) / 2, 1e-9)
    }

    @Test
    fun punchyResonantIs12PercentAboveBatterAndSustainIsEqual() {
        val (b, r) = DrumAcoustics.lugTargets(150.0, HeadPly.ONE_PLY_10, TuningStyle.PUNCHY)
        assertEquals(1.12, r / b, 1e-12)
        assertEquals(150.0 * DrumAcoustics.F11_OVER_F01, (b + r) / 2, 1e-9)
        val (b2, r2) = DrumAcoustics.lugTargets(150.0, HeadPly.ONE_PLY_10, TuningStyle.MAX_SUSTAIN)
        assertEquals(b2, r2, 0.0)
    }

    @Test
    fun twoPlyHeadsTargetSlightlyLower() {
        val (one, _) = DrumAcoustics.lugTargets(150.0, HeadPly.ONE_PLY_10, TuningStyle.PUNCHY)
        val (two, _) = DrumAcoustics.lugTargets(150.0, HeadPly.TWO_PLY_14, TuningStyle.PUNCHY)
        assertTrue(two < one && two > one * 0.95)
    }

    @Test
    fun buzzWarningForSnaresAndRackTomsOnly() {
        val e3 = PitchMath.midiToHz(52)
        val w = DrumAcoustics.buzzWarning(DrumRole.TOM, e3 + 1.0, 400.0, BandKey.E_MINOR)
        assertNotNull(w)
        assertEquals("E (root)", w!!.conflictLabel)
        assertNull(DrumAcoustics.buzzWarning(DrumRole.TOM, e3 + 6.0, 400.0, BandKey.E_MINOR))
        val b3 = PitchMath.midiToHz(59)
        assertEquals("B (fifth)", DrumAcoustics.buzzWarning(DrumRole.SNARE, 300.0, b3 - 2.0, BandKey.E_MINOR)!!.conflictLabel)
        assertNull(DrumAcoustics.buzzWarning(DrumRole.KICK, e3, e3, BandKey.E_MINOR))
        assertNull(DrumAcoustics.buzzWarning(DrumRole.FLOOR_TOM, e3, e3, BandKey.E_MINOR))
    }

    @Test
    fun nudgeMovesTargetAndClearsWarning() {
        var tested = false
        for (key in BandKey.values()) {
            val t = DrumAcoustics.calculateTargets(shells, key, TuningStyle.PUNCHY)
            val warned = t.values.firstOrNull { it.buzzWarning != null } ?: continue
            val nudged = shells.map { if (it.id == warned.shellId) it.copy(nudgeHz = DrumAcoustics.NUDGE_STEP_HZ) else it }
            val t2 = DrumAcoustics.calculateTargets(nudged, key, TuningStyle.PUNCHY).getValue(warned.shellId)
            assertEquals(warned.fundamentalHz + 6.0, t2.fundamentalHz, 1e-9)
            val w2 = t2.buzzWarning
            assertTrue(w2 == null || abs(w2.conflictHz - warned.buzzWarning!!.conflictHz) > 1e-9)
            tested = true
        }
        assertTrue(tested)
    }

    @Test
    fun largerShellsHaveLowerRanges() {
        fun tom(d: Int, depth: Double) = Shell("x", DrumRole.TOM, "x", d, depth, lugCount = 6)
        assertTrue(DrumAcoustics.shellRange(tom(10, 7.0)).lowHz > DrumAcoustics.shellRange(tom(12, 8.0)).lowHz)
        assertTrue(DrumAcoustics.shellRange(tom(12, 10.0)).highHz < DrumAcoustics.shellRange(tom(12, 7.0)).highHz)
    }

    @Test
    fun disabledShellsGetNoTarget() {
        val noTom2 = shells.map { if (it.id == "tom2") it.copy(enabled = false) else it }
        val t = DrumAcoustics.calculateTargets(noTom2, BandKey.D_MINOR, TuningStyle.PUNCHY)
        assertNull(t["tom2"])
        assertTrue(t.getValue("tom1").noteMidi > t.getValue("floor1").noteMidi)
    }

    @Test
    fun newShellLabelsAndSizes() {
        val t3 = DrumAcoustics.newShell(DrumRole.TOM, shells, "n1")
        assertEquals("Tom 3", t3.label)
        assertEquals(14, t3.diameterIn)
        val f2 = DrumAcoustics.newShell(DrumRole.FLOOR_TOM, shells, "n2")
        assertEquals("Floor Tom 2", f2.label)
        assertEquals(18, f2.diameterIn)
        assertEquals("Snare 2", DrumAcoustics.newShell(DrumRole.SNARE, shells, "n3").label)
        assertTrue(DrumAcoustics.newShell(DrumRole.KICK, emptyList(), "k").diameterIn in DrumAcoustics.diameterLimits(DrumRole.KICK))
    }

    @Test
    fun trackingBandNarrowsAroundTarget() {
        val b = DetectionBands.trackingBand(DetectionBands.RACK_TOM, 250.0)
        assertTrue(b.lowHz >= 250.0 / 1.3 - 1e-9 && b.highHz <= 250.0 * 1.3 + 1e-9)
        assertEquals(DetectionBands.RACK_TOM, DetectionBands.trackingBand(DetectionBands.RACK_TOM, null))
    }
}
