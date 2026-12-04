package com.drumtuner.app.session

import com.drumtuner.app.data.KitJson
import com.drumtuner.app.data.KitProfile
import com.drumtuner.app.dsp.PitchMath
import com.drumtuner.app.dsp.SnareWire
import com.drumtuner.app.tuning.Band
import com.drumtuner.app.tuning.BandKey
import com.drumtuner.app.tuning.DetectionBands
import com.drumtuner.app.tuning.DrumAcoustics
import com.drumtuner.app.tuning.DrumRole
import com.drumtuner.app.tuning.FilterResult
import com.drumtuner.app.tuning.HeadSide
import com.drumtuner.app.tuning.HitMedianFilter
import com.drumtuner.app.tuning.PeakMode
import com.drumtuner.app.tuning.SearchSpec
import com.drumtuner.app.tuning.Shell
import com.drumtuner.app.tuning.StarPattern
import com.drumtuner.app.tuning.TuningStyle
import java.util.Locale
import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * All tuning-session logic in pure Kotlin (no Android), driven by engine events and UI actions.
 * The ViewModel owns one instance and republishes [state] after every call.
 *
 * @param initialHeadsJson persisted head measurements ([HeadsJson]); the active kit's are restored.
 * @param clock wall clock in epoch ms, used to time-stamp head measurements.
 */
class TunerSession(
    initialKits: List<KitProfile>,
    activeKitId: String?,
    initialHeadsJson: String? = null,
    private val newId: () -> String = { UUID.randomUUID().toString() },
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    var state: SessionState
        private set

    private sealed interface DecayTarget {
        data class Lug(val key: HeadKey, val lug: Int) : DecayTarget
        data class Line(val shellId: String) : DecayTarget
    }

    private val pendingDecays = LinkedHashMap<Long, DecayTarget>()

    /** Head measurements of kits other than the active one (kept so switching back restores them). */
    private val otherKitHeads = LinkedHashMap<String, Map<HeadKey, HeadState>>()

    private val cues = mutableListOf<SoundCue>()

    init {
        val kits = initialKits.map { it.normalized() }.ifEmpty { listOf(defaultKit()) }
        val active = kits.firstOrNull { it.id == activeKitId }?.id ?: kits.first().id
        val stored = HeadsJson.decode(initialHeadsJson)
        for ((kitId, heads) in stored) {
            val kit = kits.firstOrNull { it.id == kitId } ?: continue
            otherKitHeads[kitId] = validHeads(kit, heads)
        }
        val activeKit = kits.first { it.id == active }
        state = SessionState(
            kits = kits,
            activeKitId = active,
            shellId = activeKit.shells.first().id,
            heads = otherKitHeads.remove(active).orEmpty(),
        )
    }

    fun defaultKit(name: String = "My Kit"): KitProfile = KitProfile(id = newId(), name = name)

    /** Drops stored heads whose shell is gone or whose lug count no longer matches. */
    private fun validHeads(kit: KitProfile, heads: Map<HeadKey, HeadState>): Map<HeadKey, HeadState> =
        heads.filter { (key, head) -> kit.shell(key.shellId)?.lugCount == head.lugCount }

    /** Sounds requested since the last call (lock chime, head-complete chime). */
    fun drainCues(): List<SoundCue> = cues.toList().also { cues.clear() }

    /** All head measurements (every kit) in the persistence format. */
    fun exportHeadsJson(): String = HeadsJson.encode(otherKitHeads + (state.activeKitId to state.heads))

    // ───────────────────────────── Engine events ─────────────────────────────

    fun onHit(
        id: Long,
        frequencyHz: Double?,
        sizzleRatio: Double,
        secondaryPeakHz: Double? = null,
        detectedFundamentalHz: Double? = null,
    ) {
        val s = state
        if (s.calibration != null) {
            onCalibrationHit(frequencyHz)
            return
        }
        when (s.tab) {
            AppTab.TUNER -> onTunerHit(id, frequencyHz, secondaryPeakHz, detectedFundamentalHz)
            AppTab.SOUNDCHECK -> when (s.soundcheckMode) {
                SoundcheckMode.WIRES -> state = s.copy(
                    wire = SnareWire.classify(sizzleRatio),
                    wirePitchHz = frequencyHz,
                    message = null,
                )
                SoundcheckMode.LINE_CHECK -> onLineCheckHit(id, frequencyHz)
            }
            else -> Unit
        }
    }

    fun onDecay(id: Long, decayMs: Double) {
        val target = pendingDecays.remove(id) ?: return
        val s = state
        state = when (target) {
            is DecayTarget.Lug -> {
                val head = s.heads[target.key] ?: return // head was reset meanwhile
                val lug = head.lug(target.lug)
                s.copy(heads = s.heads + (target.key to head.copy(lugs = head.lugs + (target.lug to lug.copy(decays = lug.decays + decayMs)), savedAtEpochMs = clock())))
            }
            is DecayTarget.Line -> {
                val e = s.lineCheck[target.shellId] ?: LineCheckEntry()
                s.copy(lineCheck = s.lineCheck + (target.shellId to e.copy(decayMs = decayMs)))
            }
        }
    }

    private fun remember(id: Long, target: DecayTarget) {
        pendingDecays[id] = target
        while (pendingDecays.size > 32) pendingDecays.remove(pendingDecays.keys.first())
    }

    private fun onTunerHit(id: Long, frequencyHz: Double?, secondaryHz: Double?, fundamentalHz: Double?) {
        val s = state
        val key = s.headKey
        if (frequencyHz == null) {
            state = if (fundamentalHz != null) {
                s.copy(
                    message = "Fundamental strong — tap 1\" from lug",
                    lastDiagnostic = Diagnostic(key, null, fundamentalHz, null),
                )
            } else {
                s.copy(message = "No clear tone in band — hit closer to the lug")
            }
            return
        }
        var head = s.currentHead
        val lugNo = head.activeLug
        var lug = head.lug(lugNo)
        if (lug.isLocked) lug = LugState() // re-measure a locked lug (e.g. after head complete)

        val hits = lug.hits + frequencyHz
        remember(id, DecayTarget.Lug(key, lugNo))

        var message: String?
        when (val r = HitMedianFilter.evaluate(hits)) {
            is FilterResult.NeedMore -> {
                lug = lug.copy(hits = hits, lockedHz = null)
                head = head.copy(lugs = head.lugs + (lugNo to lug), complete = false)
                message = if (r.hitsRequired == 3) "Hits disagree — Hit 3/3…" else "Hit ${r.hitsSoFar + 1}/2…"
            }
            is FilterResult.Locked -> {
                lug = lug.copy(hits = hits, lockedHz = r.valueHz)
                val lugs = head.lugs + (lugNo to lug)
                val next = StarPattern.nextLug(head.lugCount, lugNo) { n -> lugs[n]?.isLocked == true }
                head = if (next != null) {
                    head.copy(lugs = lugs, activeLug = next, complete = false)
                } else {
                    head.copy(lugs = lugs, complete = true)
                }
                message = if (next != null) "Lug $lugNo locked → Lug $next" else "Head complete ✓"
                if (r.usedMedian) message += " (median of 3)"
                if (s.chimesEnabled) cues += if (next != null) SoundCue.LUG_LOCK else SoundCue.HEAD_COMPLETE
            }
        }
        head = head.copy(savedAtEpochMs = clock(), restored = false)
        state = s.copy(
            heads = s.heads + (key to head),
            message = message,
            lastDiagnostic = Diagnostic(key, frequencyHz, fundamentalHz, secondaryHz),
        )
    }

    private fun onLineCheckHit(id: Long, frequencyHz: Double?) {
        val s = state
        val shellId = s.lineCheckShellId ?: return
        val shell = s.kit.shell(shellId) ?: return
        if (frequencyHz == null) {
            state = s.copy(message = "No clear tone — hit ${shell.label} in the centre")
            return
        }
        remember(id, DecayTarget.Line(shellId))
        val lineCheck = s.lineCheck + (shellId to LineCheckEntry(pitchHz = frequencyHz))
        val order = s.enabledShells.map { it.id }
        val idx = order.indexOf(shellId)
        val next = (order.drop(idx + 1) + order.take(idx + 1)).firstOrNull { lineCheck[it]?.pitchHz == null }
        state = s.copy(
            lineCheck = lineCheck,
            lineCheckShellId = next,
            message = if (next != null) "Now hit ${s.kit.shell(next)?.label}" else "Line check complete",
        )
    }

    // ───────────────────────────── Tuner actions ─────────────────────────────

    fun selectTab(tab: AppTab) { state = state.copy(tab = tab, message = null) }

    fun selectMode(mode: TuningMode) { state = state.copy(mode = mode) }

    fun selectShell(shellId: String) {
        if (state.kit.shell(shellId) == null) return
        state = state.copy(shellId = shellId, message = null)
    }

    fun selectSide(side: HeadSide) { state = state.copy(side = side, message = null) }

    fun setThreshold(db: Float) { state = state.copy(thresholdDb = db.coerceIn(MIN_THRESHOLD_DB, MAX_THRESHOLD_DB)) }

    fun setInputProfile(profile: InputProfile) { state = state.copy(inputProfile = profile) }

    fun setTheme(theme: AppTheme) { state = state.copy(theme = theme) }

    fun setChimesEnabled(enabled: Boolean) { state = state.copy(chimesEnabled = enabled) }

    /** Engine report of the room noise (smoothed idle peak level). Ignores sub-0.5 dB changes. */
    fun setNoiseFloor(db: Float?) {
        val old = state.noiseFloorDb
        if (db == null || old == null || abs(db - old) >= 0.5f) state = state.copy(noiseFloorDb = db)
    }

    /** One-tap threshold: 12 dB above the measured room noise, kept within −55…−12 dBFS. */
    fun autoThreshold() {
        val nf = state.noiseFloorDb
        if (nf == null) {
            state = state.copy(message = "Still measuring room noise — try again in a second")
            return
        }
        val t = autoThresholdFor(nf)
        state = state.copy(
            thresholdDb = t,
            message = "Threshold set to ${t.roundToInt()} dBFS (${(t - nf).roundToInt()} dB above room noise)",
        )
    }

    /** Tap on a lug: make it active and clear it so it is re-measured. */
    fun tapLug(lug: Int) {
        val s = state
        val head = s.currentHead
        if (lug !in 1..head.lugCount) return
        val updated = head.copy(lugs = head.lugs - lug, activeLug = lug, complete = false, savedAtEpochMs = clock(), restored = false)
        state = s.copy(heads = s.heads + (s.headKey to updated), message = "Re-measuring Lug $lug")
    }

    fun resetHead() {
        val s = state
        state = s.copy(heads = s.heads - s.headKey, message = "Head reset — start at Lug 1")
    }

    // ───────────────────────────── Derived values ─────────────────────────────

    /** Reference for the current head: Lug 1 (Mode A) or the kit target (Mode B). */
    fun referenceHz(s: SessionState = state): Double? = when (s.mode) {
        TuningMode.RELATIVE -> s.currentHead.lug(1).lockedHz
        TuningMode.TARGET -> s.targets[s.selectedShell.id]?.lugTarget(s.side) ?: s.currentHead.lug(1).lockedHz
    }

    /** Pitch of the "Play Target Tone" button on the Tuner tab (Mode B only). */
    fun targetToneHz(s: SessionState = state): Double? =
        if (s.mode == TuningMode.TARGET) s.targets[s.selectedShell.id]?.lugTarget(s.side) else null

    fun readout(s: SessionState = state): Readout = buildReadout(s, s.currentHead.activeLug)

    fun lugReadout(lug: Int, s: SessionState = state): Readout = buildReadout(s, lug)

    private fun buildReadout(s: SessionState, lugNo: Int): Readout {
        val head = s.currentHead
        val lug = head.lug(lugNo)
        val hz = lug.displayHz
        val ref = referenceHz(s)
        val isBaseline = s.mode == TuningMode.RELATIVE && lugNo == 1
        val delta = if (hz != null && ref != null && !isBaseline) hz - ref else null
        val status = when {
            hz == null -> TuneStatus.NONE
            isBaseline || ref == null || delta == null -> TuneStatus.BASELINE
            abs(delta) <= IN_TUNE_HZ -> TuneStatus.IN_TUNE
            delta < 0 -> TuneStatus.TIGHTEN
            else -> TuneStatus.LOOSEN
        }
        val severity = when (status) {
            TuneStatus.IN_TUNE -> Severity.OK
            TuneStatus.TIGHTEN, TuneStatus.LOOSEN -> if (abs(delta ?: 0.0) <= WARN_HZ) Severity.WARN else Severity.BAD
            else -> Severity.NEUTRAL
        }
        val prompt = when (status) {
            TuneStatus.NONE -> "Hit Lug $lugNo"
            TuneStatus.BASELINE -> if (lug.isLocked) "BASELINE 0.0 Hz" else "Measuring…"
            TuneStatus.IN_TUNE -> "IN TUNE ✓"
            TuneStatus.TIGHTEN -> "TIGHTEN ↑"
            TuneStatus.LOOSEN -> "LOOSEN ↓"
        }
        return Readout(
            lug = lugNo,
            displayHz = hz,
            referenceHz = ref,
            deltaHz = delta,
            status = status,
            severity = severity,
            noteLabel = hz?.let { PitchMath.reading(it)?.label },
            decayMs = lug.decayMs,
            dots = HitMedianFilter.dots(lug.hits),
            prompt = prompt,
        )
    }

    /** "f11 278.0 Hz · f01 174.5 Hz" for the latest hit on the current head, if any. */
    fun diagnosticLine(s: SessionState = state): String? {
        val d = s.lastDiagnostic ?: return null
        if (d.head != s.headKey) return null
        val parts = mutableListOf<String>()
        d.f11Hz?.let { parts += "f11 ${fmt1(it)} Hz" }
        d.f01Hz?.let { parts += "f01 ${fmt1(it)} Hz" }
        if (d.f01Hz == null) d.secondaryHz?.let { parts += "2nd peak ${fmt1(it)} Hz" }
        return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
    }

    /** "Saved 12m ago" when the current head shows measurements restored from storage. */
    fun savedAgeLabel(s: SessionState = state, nowEpochMs: Long = clock()): String? {
        val head = s.heads[s.headKey] ?: return null
        val saved = head.savedAtEpochMs ?: return null
        if (!head.restored || !head.hasMeasurements) return null
        return HeadsJson.ageLabel(saved, nowEpochMs)
    }

    /** Lugs whose sustain is >35 % shorter than the head's median sustain. */
    fun deadLugs(s: SessionState = state): List<Int> {
        val head = s.currentHead
        val decays = (1..head.lugCount).mapNotNull { n -> head.lug(n).decayMs?.let { n to it } }
        if (decays.size < 3) return emptyList()
        val median = medianOrNull(decays.map { it.second }) ?: return emptyList()
        return decays.filter { it.second < median * (1.0 - DEAD_HEAD_FRACTION) }.map { it.first }
    }

    /** Frequency band and peak-picking mode the engine should use in the current context. */
    fun searchSpec(s: SessionState = state): SearchSpec {
        val cal = s.calibration
        if (cal != null) {
            val shell = s.kit.shell(cal.shellId) ?: s.selectedShell
            return when (cal.step) {
                CalibrationStep.CENTRE -> SearchSpec(
                    DetectionBands.fundamentalBand(shell.role, s.targets[shell.id]?.fundamentalHz),
                    PeakMode.STRONGEST,
                )
                CalibrationStep.LUG -> SearchSpec(DetectionBands.calibrationOvertoneBand(cal.f01Hz ?: 100.0), PeakMode.STRONGEST)
            }
        }
        return when (s.tab) {
            AppTab.TUNER -> {
                val shell = s.selectedShell
                val base = DetectionBands.lugBand(shell.role, s.side)
                val activeIsLug1Relative = s.mode == TuningMode.RELATIVE && s.currentHead.activeLug == 1
                SearchSpec(DetectionBands.trackingBand(base, if (activeIsLug1Relative) null else referenceHz(s)), PeakMode.LUG_OVERTONE)
            }
            AppTab.SOUNDCHECK -> {
                val shell = if (s.soundcheckMode == SoundcheckMode.WIRES) s.wireShell
                else (s.lineCheckShellId?.let { s.kit.shell(it) } ?: s.wireShell)
                SearchSpec(DetectionBands.fundamentalBand(shell.role, lineCheckReferenceHz(shell.id, s)), PeakMode.STRONGEST)
            }
            else -> SearchSpec(Band(45.0, 650.0), PeakMode.STRONGEST)
        }
    }

    // ───────────────────────────── Soundcheck ─────────────────────────────

    fun selectSoundcheckMode(mode: SoundcheckMode) { state = state.copy(soundcheckMode = mode, message = null) }

    fun startLineCheck() {
        val first = state.enabledShells.firstOrNull()
        state = state.copy(lineCheck = emptyMap(), lineCheckShellId = first?.id, message = first?.let { "Hit ${it.label} in the centre" })
    }

    fun selectLineCheckShell(shellId: String) {
        val shell = state.kit.shell(shellId) ?: return
        state = state.copy(lineCheckShellId = shellId, lineCheck = state.lineCheck - shellId, message = "Hit ${shell.label} in the centre")
    }

    /** Saved reference pitch for a centre hit, falling back to the computed key target. */
    fun lineCheckReferenceHz(shellId: String, s: SessionState = state): Double? =
        s.kit.shell(shellId)?.refPitchHz ?: s.targets[shellId]?.fundamentalHz

    fun saveLineCheckAsReference() {
        val s = state
        var kit = s.kit
        for ((shellId, entry) in s.lineCheck) {
            val shell = kit.shell(shellId) ?: continue
            kit = kit.withShell(shell.copy(refPitchHz = entry.pitchHz ?: shell.refPitchHz, refDecayMs = entry.decayMs ?: shell.refDecayMs))
        }
        state = replaceKit(kit).copy(message = "Saved as reference for ${kit.name}")
    }

    fun clearReferences() {
        val s = state
        val kit = s.kit.copy(shells = s.kit.shells.map { it.copy(refPitchHz = null, refDecayMs = null) })
        state = replaceKit(kit).copy(message = "References cleared")
    }

    // ───────────────────────────── Calibrate Shell ─────────────────────────────

    fun startCalibration(shellId: String) {
        val shell = state.kit.shell(shellId) ?: return
        state = state.copy(
            calibration = Calibration(shellId, CalibrationStep.CENTRE),
            message = "Hit centre of ${shell.label} (measures f01)",
        )
    }

    fun cancelCalibration() { state = state.copy(calibration = null, message = "Calibration cancelled") }

    private fun onCalibrationHit(frequencyHz: Double?) {
        val s = state
        val cal = s.calibration ?: return
        val shell = s.kit.shell(cal.shellId) ?: run { state = s.copy(calibration = null); return }
        if (frequencyHz == null) {
            state = s.copy(message = "No clear tone — " + if (cal.step == CalibrationStep.CENTRE) "hit the centre of ${shell.label} again" else "hit ~1\" from a tuned lug again")
            return
        }
        state = when (cal.step) {
            CalibrationStep.CENTRE -> s.copy(
                calibration = cal.copy(step = CalibrationStep.LUG, f01Hz = frequencyHz),
                message = "Hit near a tuned lug (measures f11) · f01 ${fmt1(frequencyHz)} Hz",
            )
            CalibrationStep.LUG -> {
                val f01 = cal.f01Hz ?: frequencyHz
                val raw = frequencyHz / f01
                val ratio = DrumAcoustics.calibratedRatio(f01, frequencyHz)
                val clamped = abs(raw - ratio) > 1e-9
                replaceKit(s.kit.withShell(shell.copy(calibratedRatio = ratio))).copy(
                    calibration = null,
                    message = "Calibrated ${shell.label}: f11/f01 = ${String.format(Locale.US, "%.3f", ratio)}" + if (clamped) " (clamped)" else "",
                )
            }
        }
    }

    fun resetCalibratedRatio(shellId: String) = updateShell(shellId) { it.copy(calibratedRatio = null) }

    // ───────────────────────────── Kit editing ─────────────────────────────

    /** Edits a shell; changing its lug count clears that shell's measurements (both heads). */
    fun updateShell(shellId: String, transform: (Shell) -> Shell) {
        val s = state
        val before = s.kit.shell(shellId) ?: return
        val after = transform(before).copy(id = before.id)
        var next = replaceKit(s.kit.withShell(after))
        if (after.lugCount != before.lugCount) {
            next = next.copy(heads = next.heads - HeadKey(shellId, HeadSide.BATTER) - HeadKey(shellId, HeadSide.RESONANT))
        }
        state = next
    }

    fun addShell(role: DrumRole): String {
        val s = state
        val shell = DrumAcoustics.newShell(role, s.kit.shells, newId())
        state = replaceKit(s.kit.copy(shells = s.kit.shells + shell)).copy(message = "Added ${shell.label}")
        return shell.id
    }

    fun renameShell(shellId: String, label: String) {
        val clean = label.trim().take(30)
        if (clean.isEmpty()) return
        updateShell(shellId) { it.copy(label = clean) }
    }

    /** Moves a shell up (-1) or down (+1) in the kit order. */
    fun moveShell(shellId: String, delta: Int) {
        val s = state
        val list = s.kit.shells.toMutableList()
        val i = list.indexOfFirst { it.id == shellId }
        val j = i + delta
        if (i < 0 || j !in list.indices) return
        val tmp = list[i]; list[i] = list[j]; list[j] = tmp
        state = replaceKit(s.kit.copy(shells = list))
    }

    /** Deletes a shell, keeping at least one drum in the kit. */
    fun deleteShell(shellId: String) {
        val s = state
        if (s.kit.shells.size <= 1) {
            state = s.copy(message = "A kit needs at least one drum")
            return
        }
        val shell = s.kit.shell(shellId) ?: return
        val kit = s.kit.copy(shells = s.kit.shells.filter { it.id != shellId })
        val next = replaceKit(kit)
        state = next.copy(
            heads = next.heads.filterKeys { it.shellId != shellId },
            lineCheck = next.lineCheck - shellId,
            lineCheckShellId = next.lineCheckShellId?.takeIf { it != shellId },
            shellId = if (next.shellId == shellId) kit.shells.first().id else next.shellId,
            calibration = next.calibration?.takeIf { it.shellId != shellId },
            message = "Deleted ${shell.label}",
        )
    }

    fun setKey(key: BandKey) { state = replaceKit(state.kit.copy(key = key)) }

    fun setStyle(style: TuningStyle) { state = replaceKit(state.kit.copy(style = style)) }

    /** ±1 Hz fine trim or ±6 Hz buzz nudge of a shell's target fundamental. */
    fun nudge(shellId: String, deltaHz: Double) = updateShell(shellId) { it.copy(nudgeHz = round2(it.nudgeHz + deltaHz)) }

    fun resetNudge(shellId: String) = updateShell(shellId) { it.copy(nudgeHz = 0.0) }

    /** Direct entry: sets the nudge so the shell's target fundamental becomes exactly [hz]. */
    fun setTargetFundamental(shellId: String, hz: Double) {
        val target = state.targets[shellId] ?: return
        if (!(hz > 0.0)) return
        val nudge = DrumAcoustics.nudgeForTarget(target, hz)
        updateShell(shellId) { it.copy(nudgeHz = nudge) }
        state = state.copy(message = "${target.label} target set to ${fmt1(target.baseNoteHz + nudge)} Hz")
    }

    // ───────────────────────────── Presets ─────────────────────────────

    fun selectKit(id: String) {
        val s = state
        val kit = s.kits.firstOrNull { it.id == id } ?: return
        if (id == s.activeKitId) return
        otherKitHeads[s.activeKitId] = s.heads
        val restored = otherKitHeads.remove(id)?.let { validHeads(kit, it) }.orEmpty()
        state = s.copy(
            activeKitId = id,
            shellId = kit.shells.first().id,
            heads = restored,
            lineCheck = emptyMap(),
            lineCheckShellId = null,
            calibration = null,
            lastDiagnostic = null,
        )
    }

    fun newKit(name: String) {
        val kit = defaultKit(name.ifBlank { "Kit ${state.kits.size + 1}" })
        val s = state
        otherKitHeads[s.activeKitId] = s.heads
        state = s.copy(kits = s.kits + kit, activeKitId = kit.id, shellId = kit.shells.first().id, heads = emptyMap(),
            lineCheck = emptyMap(), lineCheckShellId = null, calibration = null, lastDiagnostic = null)
    }

    fun duplicateKit(id: String) {
        val src = state.kits.firstOrNull { it.id == id } ?: return
        val copy = src.copy(id = newId(), name = "${src.name} (copy)")
        state = state.copy(kits = state.kits + copy)
        selectKit(copy.id)
    }

    fun renameKit(id: String, name: String) {
        if (name.isBlank()) return
        state = state.copy(kits = state.kits.map { if (it.id == id) it.copy(name = name.trim()) else it })
    }

    fun deleteKit(id: String) {
        val s = state
        val remaining = s.kits.filter { it.id != id }.ifEmpty { listOf(defaultKit()) }
        otherKitHeads.remove(id)
        if (s.activeKitId == id) {
            val next = remaining.first()
            val restored = otherKitHeads.remove(next.id)?.let { validHeads(next, it) }.orEmpty()
            state = s.copy(kits = remaining, activeKitId = next.id, shellId = next.shells.first().id, heads = restored,
                lineCheck = emptyMap(), lineCheckShellId = null, calibration = null, lastDiagnostic = null)
        } else {
            state = s.copy(kits = remaining)
        }
    }

    fun exportJson(): String = KitJson.encode(state.kits)

    /** Imports kits from backup JSON (v1 or v2); kits whose id already exists get a fresh id. Returns count. */
    fun importJson(text: String): Int {
        val imported = KitJson.decode(text, newId)
        if (imported.isEmpty()) return 0
        val existing = state.kits.map { it.id }.toMutableSet()
        val fresh = imported.map { k ->
            if (k.id in existing) k.copy(id = newId()).also { existing += it.id } else k.also { existing += it.id }
        }
        state = state.copy(kits = state.kits + fresh, message = "Imported ${fresh.size} kit(s)")
        return fresh.size
    }

    fun clearMessage() { state = state.copy(message = null) }

    fun showMessage(text: String) { state = state.copy(message = text) }

    private fun replaceKit(kit: KitProfile): SessionState {
        val s = state
        return s.copy(kits = s.kits.map { if (it.id == kit.id) kit else it })
    }

    companion object {
        const val IN_TUNE_HZ = 1.0
        const val WARN_HZ = 5.0
        const val DEAD_HEAD_FRACTION = 0.35
        const val MIN_THRESHOLD_DB = -60f
        const val MAX_THRESHOLD_DB = 0f
        const val AUTO_THRESHOLD_MARGIN_DB = 12f
        const val AUTO_THRESHOLD_MIN_DB = -55f
        const val AUTO_THRESHOLD_MAX_DB = -12f

        fun autoThresholdFor(noiseFloorDb: Float): Float =
            (noiseFloorDb + AUTO_THRESHOLD_MARGIN_DB).coerceIn(AUTO_THRESHOLD_MIN_DB, AUTO_THRESHOLD_MAX_DB)

        private fun fmt1(v: Double): String = String.format(Locale.US, "%.1f", v)

        private fun round2(v: Double): Double = Math.round(v * 100.0) / 100.0
    }
}
