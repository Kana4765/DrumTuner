package com.drumtuner.app.session

import com.drumtuner.app.dsp.WireZone
import com.drumtuner.app.tuning.BandKey
import com.drumtuner.app.tuning.DrumRole
import com.drumtuner.app.tuning.HeadSide
import com.drumtuner.app.tuning.PeakMode
import com.drumtuner.app.tuning.StarPattern
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TunerSessionTest {

    private var ids = 0
    private var now = 1_700_000_000_000L
    private fun session(headsJson: String? = null) =
        TunerSession(emptyList(), null, headsJson, newId = { "id${ids++}" }, clock = { now })
    private var hitId = 1L

    private fun TunerSession.hit(hz: Double?, sizzle: Double = 0.0, secondary: Double? = null, fundamental: Double? = null) =
        onHit(hitId++, hz, sizzle, secondary, fundamental)

    // ───────────── v1 behaviour on the dynamic shell model ─────────────

    @Test
    fun walksTheStarPatternLockingEachLug() {
        val s = session()
        s.selectShell("tom1") // 6 lugs in the default kit
        assertEquals(6, s.state.currentHead.lugCount)
        val visited = mutableListOf<Int>()
        repeat(6) {
            visited += s.state.currentHead.activeLug
            s.hit(180.0); s.hit(180.3)
        }
        assertEquals(StarPattern.sequence(6), visited)
        assertTrue(s.state.currentHead.complete)
        assertEquals("Head complete ✓", s.state.message)
    }

    @Test
    fun thirdHitMedianIsLocked() {
        val s = session()
        s.hit(200.0); s.hit(230.0)
        assertEquals("● ● ○", s.readout().dots)
        s.hit(200.4)
        assertEquals(200.4, s.state.currentHead.lug(1).lockedHz!!, 1e-9)
        assertEquals(StarPattern.sequence(10)[1], s.state.currentHead.activeLug)
    }

    @Test
    fun relativeModeComparesWithLug1() {
        val s = session()
        s.selectShell("tom2")
        s.hit(180.0); s.hit(180.0)
        assertEquals(TuneStatus.BASELINE, s.lugReadout(1).status)
        s.hit(176.4)
        val r = s.readout()
        assertEquals(-3.6, r.deltaHz!!, 1e-9)
        assertEquals(TuneStatus.TIGHTEN, r.status)
        assertEquals(Severity.WARN, r.severity)
    }

    @Test
    fun targetModeComparesWithKitTargetAndPlaysTargetTone() {
        val s = session()
        s.selectMode(TuningMode.TARGET)
        s.selectShell("floor1")
        val target = s.state.targets.getValue("floor1").batterLugHz
        assertEquals(target, s.targetToneHz()!!, 1e-9)
        s.hit(target + 0.4)
        assertEquals(TuneStatus.IN_TUNE, s.readout().status)
        s.selectSide(HeadSide.RESONANT)
        assertEquals(s.state.targets.getValue("floor1").resonantLugHz, s.referenceHz()!!, 1e-9)
        val spec = s.searchSpec()
        assertEquals(PeakMode.LUG_OVERTONE, spec.mode)
        assertTrue(s.referenceHz()!! in spec.band)
        s.selectMode(TuningMode.RELATIVE)
        assertNull(s.targetToneHz())
    }

    @Test
    fun tapLugClearsAndReMeasures() {
        val s = session()
        s.hit(200.0); s.hit(200.0)
        s.tapLug(1)
        assertNull(s.state.currentHead.lug(1).lockedHz)
        s.resetHead()
        assertTrue(s.state.currentHead.lugs.isEmpty())
    }

    @Test
    fun decayAttachesToTheRightLugAndFlagsDeadHead() {
        val s = session()
        s.selectShell("tom1")
        val seq = StarPattern.sequence(6)
        val decays = listOf(420.0, 410.0, 430.0, 200.0, 415.0, 425.0)
        for (i in 0 until 6) {
            val a = hitId; s.hit(180.0)
            val b = hitId; s.hit(180.1)
            s.onDecay(a, decays[i]); s.onDecay(b, decays[i])
        }
        assertEquals(listOf(seq[3]), s.deadLugs())
    }

    @Test
    fun wireMeterAndLineCheckOverDynamicShells() {
        val s = session()
        s.selectTab(AppTab.SOUNDCHECK)
        s.hit(220.0, sizzle = 2.0)
        assertEquals(WireZone.RATTLY, s.state.wire!!.zone)

        s.addShell(DrumRole.FLOOR_TOM) // 6 drums now
        s.selectSoundcheckMode(SoundcheckMode.LINE_CHECK)
        s.startLineCheck()
        val order = mutableListOf<String>()
        while (s.state.lineCheckShellId != null) {
            order += s.state.lineCheckShellId!!
            val id = hitId
            s.hit(100.0 + order.size)
            s.onDecay(id, 500.0)
        }
        assertEquals(s.state.kit.shells.map { it.id }, order)
        s.saveLineCheckAsReference()
        assertEquals(106.0, s.state.kit.shells.last().refPitchHz!!, 0.0)
        assertEquals(PeakMode.STRONGEST, s.searchSpec().mode)
    }

    @Test
    fun hitsOnKitTabAreIgnoredUnlessCalibrating() {
        val s = session()
        s.selectTab(AppTab.KIT)
        s.hit(200.0)
        assertTrue(s.state.heads.isEmpty())
    }

    // ───────────── v2: multi-peak diagnostics ─────────────

    @Test
    fun diagnosticLineAndFundamentalOnlyMessage() {
        val s = session()
        s.selectShell("tom1")
        s.hit(278.0, fundamental = 174.5, secondary = 174.5)
        assertEquals("f11 278.0 Hz · f01 174.5 Hz", s.diagnosticLine())
        s.hit(278.2, secondary = 372.6)
        assertEquals("f11 278.2 Hz · 2nd peak 372.6 Hz", s.diagnosticLine())
        val hitsBefore = s.state.currentHead.lug(4).hits.size
        s.hit(null, fundamental = 175.0)
        assertEquals("Fundamental strong — tap 1\" from lug", s.state.message)
        assertEquals(hitsBefore, s.state.currentHead.lug(4).hits.size) // not counted as a hit
        s.selectShell("tom2")
        assertNull(s.diagnosticLine()) // diagnostics belong to the head that was hit
    }

    // ───────────── v2: dynamic shells & editing ─────────────

    @Test
    fun addRenameMoveAndDeleteShells() {
        val s = session()
        val id = s.addShell(DrumRole.TOM)
        assertEquals("Tom 3", s.state.kit.shell(id)!!.label)
        s.renameShell(id, "  Tom 3 (12\")  ")
        assertEquals("Tom 3 (12\")", s.state.kit.shell(id)!!.label)
        s.moveShell(id, -1)
        assertEquals(id, s.state.kit.shells[4].id)
        s.moveShell(s.state.kit.shells.first().id, -1) // can't move above the top
        assertEquals("snare", s.state.kit.shells.first().id)

        s.selectShell(id)
        s.hit(200.0)
        s.deleteShell(id)
        assertNull(s.state.kit.shell(id))
        assertEquals("snare", s.state.selectedShell.id)
        assertTrue(s.state.heads.keys.none { it.shellId == id })

        // Never below one drum
        for (sh in s.state.kit.shells.toList()) s.deleteShell(sh.id)
        assertEquals(1, s.state.kit.shells.size)
        assertEquals("A kit needs at least one drum", s.state.message)
    }

    @Test
    fun fineNudgeAndDirectTargetEntry() {
        val s = session()
        val before = s.state.targets.getValue("snare").fundamentalHz
        s.nudge("snare", 1.0); s.nudge("snare", 1.0); s.nudge("snare", -6.0)
        assertEquals(before - 4.0, s.state.targets.getValue("snare").fundamentalHz, 1e-9)
        s.setTargetFundamental("snare", 231.25)
        assertEquals(231.25, s.state.targets.getValue("snare").fundamentalHz, 1e-9)
        s.resetNudge("snare")
        assertEquals(before, s.state.targets.getValue("snare").fundamentalHz, 1e-9)
    }

    @Test
    fun lugCountIsChangedFromKitEditorAndClearsThatShell() {
        val s = session()
        s.hit(200.0)
        s.updateShell("snare") { it.copy(lugCount = 8) }
        assertEquals(8, s.state.currentHead.lugCount)
        assertTrue(s.state.currentHead.lugs.isEmpty())
    }

    // ───────────── v2: calibrate shell ─────────────

    @Test
    fun calibrationTwoTapFlowSavesRatio() {
        val s = session()
        s.selectTab(AppTab.KIT)
        s.startCalibration("tom1")
        assertEquals("Hit centre of Tom 1 (measures f01)", s.state.message)
        assertEquals(PeakMode.STRONGEST, s.searchSpec().mode)
        s.hit(175.0)
        assertEquals(CalibrationStep.LUG, s.state.calibration!!.step)
        assertTrue(s.state.message!!.startsWith("Hit near a tuned lug (measures f11)"))
        val band = s.searchSpec().band
        assertTrue(175.0 * 1.6 in band && 175.0 * 1.3 !in band)
        s.hit(175.0 * 1.52)
        assertNull(s.state.calibration)
        assertEquals(1.52, s.state.kit.shell("tom1")!!.calibratedRatio!!, 1e-9)
        val t = s.state.targets.getValue("tom1")
        assertEquals(1.52, t.f11Ratio, 1e-9)
        assertEquals(t.fundamentalHz * 1.52, (t.batterLugHz + t.resonantLugHz) / 2, 1e-9) // Punchy: mean of both heads
        s.resetCalibratedRatio("tom1")
        assertNull(s.state.kit.shell("tom1")!!.calibratedRatio)
    }

    @Test
    fun calibrationRatioIsClampedAndCanBeCancelled() {
        val s = session()
        s.startCalibration("kick")
        s.hit(50.0); s.hit(120.0) // ratio 2.4 → clamped to 1.85
        assertEquals(1.85, s.state.kit.shell("kick")!!.calibratedRatio!!, 0.0)
        assertTrue(s.state.message!!.endsWith("(clamped)"))
        s.startCalibration("snare")
        s.cancelCalibration()
        assertNull(s.state.calibration)
    }

    // ───────────── v2: auto-threshold, profiles, chimes ─────────────

    @Test
    fun autoThresholdIs12dbAboveNoiseWithinLimits() {
        assertEquals(-28f, TunerSession.autoThresholdFor(-40f), 0f)
        assertEquals(-55f, TunerSession.autoThresholdFor(-80f), 0f)
        assertEquals(-12f, TunerSession.autoThresholdFor(-10f), 0f)

        val s = session()
        s.autoThreshold()
        assertTrue(s.state.message!!.startsWith("Still measuring"))
        s.setNoiseFloor(-40f)
        s.autoThreshold()
        assertEquals(-28f, s.state.thresholdDb, 0f)
        assertEquals("Threshold set to -28 dBFS (12 dB above room noise)", s.state.message)
        s.setThreshold(5f)
        assertEquals(0f, s.state.thresholdDb, 0f) // slider ceiling is now 0 dBFS
        s.setInputProfile(InputProfile.PIEZO)
        assertEquals(13.0, s.state.inputProfile.onsetJumpDb, 0.0)
    }

    @Test
    fun chimesOnLockAndHeadComplete() {
        val s = session()
        s.selectShell("tom1")
        s.hit(180.0)
        assertTrue(s.drainCues().isEmpty())
        s.hit(180.0)
        assertEquals(listOf(SoundCue.LUG_LOCK), s.drainCues())
        assertTrue(s.drainCues().isEmpty())
        repeat(5) { s.hit(181.0); s.hit(181.0) }
        val cues = s.drainCues()
        assertEquals(SoundCue.HEAD_COMPLETE, cues.last())
        assertEquals(4, cues.count { it == SoundCue.LUG_LOCK })
        s.setChimesEnabled(false)
        s.hit(181.0); s.hit(181.0)
        assertTrue(s.drainCues().isEmpty())
    }

    // ───────────── v2: persisted heads ─────────────

    @Test
    fun headsSurviveProcessDeathAndShowSavedAge() {
        val s = session()
        s.selectShell("tom1")
        s.hit(180.0); s.hit(180.2)
        val decayId = hitId; s.hit(176.0)
        s.onDecay(decayId, 410.0)
        s.selectSide(HeadSide.RESONANT)
        s.hit(200.0)
        assertNull(s.savedAgeLabel()) // live measurements, not restored
        val kits = com.drumtuner.app.data.KitJson.decode(s.exportJson())
        val json = s.exportHeadsJson()

        now += 12 * 60_000L // 12 minutes later, new process
        val r = TunerSession(kits, s.state.activeKitId, json, newId = { "x" }, clock = { now })
        assertEquals(s.state.heads.keys, r.state.heads.keys)
        r.selectShell("tom1")
        val head = r.state.currentHead
        assertEquals(180.1, head.lug(1).lockedHz!!, 1e-9)
        assertEquals(listOf(176.0), head.lug(4).hits)
        assertEquals(listOf(410.0), head.lug(4).decays)
        assertEquals(4, head.activeLug)
        assertEquals("Saved 12m ago", r.savedAgeLabel())
        r.hit(176.5) // new measurement → no longer "restored"
        assertNull(r.savedAgeLabel())
        r.resetHead()
        assertFalse(HeadsJson.decode(r.exportHeadsJson()).values.any { m -> m.keys.any { it.shellId == "tom1" && it.side == HeadSide.BATTER } })
    }

    @Test
    fun restoredHeadsAreDroppedWhenLugCountChanged() {
        val s = session()
        s.hit(200.0)
        val json = s.exportHeadsJson()
        val kits = com.drumtuner.app.data.KitJson.decode(s.exportJson()).map { k ->
            k.withShell(k.shell("snare")!!.copy(lugCount = 8))
        }
        val r = TunerSession(kits, s.state.activeKitId, json)
        assertTrue(r.state.heads.isEmpty())
        assertTrue(HeadsJson.decode("garbage").isEmpty())
    }

    @Test
    fun eachKitKeepsItsOwnHeads() {
        val s = session()
        val first = s.state.activeKitId
        s.hit(200.0)
        s.newKit("Second")
        assertTrue(s.state.heads.isEmpty())
        s.hit(300.0)
        s.selectKit(first)
        assertEquals(listOf(200.0), s.state.currentHead.lug(1).hits)
        val all = HeadsJson.decode(s.exportHeadsJson())
        assertEquals(2, all.size)
    }

    /** Lug values, decays and position of every head, ignoring the transient "restored" flag. */
    private fun snapshot(heads: Map<HeadKey, HeadState>) =
        heads.mapValues { (_, h) -> Triple(h.lugs, h.activeLug, h.complete) }

    @Test
    fun switchingKitsAndBackRestoresHeadMeasurements() {
        val s = session()
        val kitA = s.state.activeKitId

        // Kit A: tom 1 batter (lug 1 locked, lug 4 started, with a decay) + snare resonant
        s.selectShell("tom1")
        s.hit(180.0); s.hit(180.2)
        val decayId = hitId; s.hit(176.0)
        s.onDecay(decayId, 410.0)
        s.selectShell("snare"); s.selectSide(HeadSide.RESONANT)
        s.hit(330.0)
        val headsA = snapshot(s.state.heads)
        assertEquals(2, headsA.size)

        // Kit B gets its own, different measurements
        s.newKit("Club backline")
        val kitB = s.state.activeKitId
        assertTrue(s.state.heads.isEmpty())
        s.selectShell("floor1")
        s.hit(150.0); s.hit(150.1)
        val headsB = snapshot(s.state.heads)

        // A → B → A in memory: nothing is wiped
        s.selectKit(kitA)
        assertEquals(headsA, snapshot(s.state.heads))
        s.selectShell("tom1"); s.selectSide(HeadSide.BATTER)
        assertEquals(180.1, s.state.currentHead.lug(1).lockedHz!!, 1e-9)
        assertEquals(listOf(410.0), s.state.currentHead.lug(4).decays)
        s.selectKit(kitB)
        assertEquals(headsB, snapshot(s.state.heads))

        // Process death while kit B is active: both kits come back from heads_json
        val kits = com.drumtuner.app.data.KitJson.decode(s.exportJson())
        val json = s.exportHeadsJson()
        assertEquals(setOf(kitA, kitB), HeadsJson.decode(json).keys)
        now += 5 * 60_000L
        val r = TunerSession(kits, kitB, json, newId = { "r" }, clock = { now })
        assertEquals(headsB, snapshot(r.state.heads))
        r.selectKit(kitA)
        assertEquals(headsA, snapshot(r.state.heads))
        assertTrue(r.state.heads.values.all { it.restored })
        r.selectShell("tom1")
        assertEquals("Saved 5m ago", r.savedAgeLabel())
        r.selectKit(kitB)
        assertEquals(headsB, snapshot(r.state.heads))
    }

    @Test
    fun ageLabels() {
        assertEquals("Saved just now", HeadsJson.ageLabel(0, 30_000))
        assertEquals("Saved 5m ago", HeadsJson.ageLabel(0, 5 * 60_000L + 10_000))
        assertEquals("Saved 3h ago", HeadsJson.ageLabel(0, 3 * 3_600_000L))
        assertEquals("Saved 2d ago", HeadsJson.ageLabel(0, 2 * 86_400_000L))
    }

    // ───────────── presets ─────────────

    @Test
    fun presetsExportImportRoundTrip() {
        val s = session()
        s.renameKit(s.state.activeKitId, "Studio \"Maple\" Kit")
        s.addShell(DrumRole.FLOOR_TOM)
        s.setKey(BandKey.DROP_C)
        val json = s.exportJson()
        val other = session()
        assertEquals(1, other.importJson(json))
        val imported = other.state.kits.last()
        assertEquals("Studio \"Maple\" Kit", imported.name)
        assertEquals(6, imported.shells.size)
        assertEquals(BandKey.DROP_C, imported.key)
        other.importJson(json)
        assertEquals(3, other.state.kits.map { it.id }.toSet().size)
    }

    @Test
    fun deleteLastKitKeepsADefault() {
        val s = session()
        s.deleteKit(s.state.activeKitId)
        assertEquals(1, s.state.kits.size)
        assertNotNull(s.state.kit.shell("snare"))
    }
}
