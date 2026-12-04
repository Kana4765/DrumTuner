package com.drumtuner.app.session

import com.drumtuner.app.data.KitProfile
import com.drumtuner.app.dsp.WireReading
import com.drumtuner.app.tuning.DrumAcoustics
import com.drumtuner.app.tuning.DrumTarget
import com.drumtuner.app.tuning.DrumRole
import com.drumtuner.app.tuning.HeadSide
import com.drumtuner.app.tuning.Shell

enum class AppTab(val label: String) {
    TUNER("Tuner"),
    KIT("Kit & Key"),
    SOUNDCHECK("Soundcheck"),
    PRESETS("Presets"),
}

enum class TuningMode(val label: String) {
    /** Mode A: every lug is compared with Lug 1. */
    RELATIVE("Relative"),
    /** Mode B: every lug is compared with the kit/key target. */
    TARGET("Key Target"),
}

enum class SoundcheckMode(val label: String) {
    WIRES("Snare Wires"),
    LINE_CHECK("Line Check"),
}

enum class AppTheme(val label: String) {
    STAGE_GRAPHITE("Graphite"),
    DAYLIGHT_PAPER("Paper"),
}

/** Input source profile: controls how big a level jump counts as a new hit. */
enum class InputProfile(val label: String, val onsetJumpDb: Double) {
    PHONE_MIC("Phone Mic", 9.0),
    USB_MIC("USB Mic", 9.0),
    /** Contact pickups also hear shell vibration, so they need a larger jump to re-trigger. */
    PIEZO("Piezo", 13.0),
}

/** Short sounds the app should play (hands-free feedback). */
enum class SoundCue { LUG_LOCK, HEAD_COMPLETE }

data class LugState(
    val hits: List<Double> = emptyList(),
    val lockedHz: Double? = null,
    val decays: List<Double> = emptyList(),
) {
    val isLocked: Boolean get() = lockedHz != null
    val displayHz: Double? get() = lockedHz ?: hits.lastOrNull()
    val decayMs: Double? get() = medianOrNull(decays)
}

/** One head of one shell in the active kit. */
data class HeadKey(val shellId: String, val side: HeadSide)

data class HeadState(
    val lugCount: Int,
    val lugs: Map<Int, LugState> = emptyMap(),
    val activeLug: Int = 1,
    val complete: Boolean = false,
    /** Wall-clock time of the last change (epoch ms), persisted with the head. */
    val savedAtEpochMs: Long? = null,
    /** True while the measurements are the ones restored from storage (cleared on the next change). */
    val restored: Boolean = false,
) {
    fun lug(n: Int): LugState = lugs[n] ?: LugState()
    val hasMeasurements: Boolean get() = lugs.values.any { it.hits.isNotEmpty() || it.isLocked }
}

data class LineCheckEntry(val pitchHz: Double? = null, val decayMs: Double? = null)

enum class CalibrationStep { CENTRE, LUG }

/** Guided "Calibrate Shell" capture in progress. */
data class Calibration(val shellId: String, val step: CalibrationStep, val f01Hz: Double? = null)

/** Peak diagnostics of the most recent tuner hit. */
data class Diagnostic(
    val head: HeadKey,
    val f11Hz: Double?,
    val f01Hz: Double?,
    val secondaryHz: Double?,
)

data class SessionState(
    val kits: List<KitProfile>,
    val activeKitId: String,
    val tab: AppTab = AppTab.TUNER,
    val mode: TuningMode = TuningMode.RELATIVE,
    /** Selected shell on the Tuner tab. */
    val shellId: String = "",
    val side: HeadSide = HeadSide.BATTER,
    val heads: Map<HeadKey, HeadState> = emptyMap(),
    val thresholdDb: Float = -30f,
    val inputProfile: InputProfile = InputProfile.PHONE_MIC,
    /** Smoothed idle input peak level (dBFS) reported by the engine; null until known. */
    val noiseFloorDb: Float? = null,
    val theme: AppTheme = AppTheme.STAGE_GRAPHITE,
    val chimesEnabled: Boolean = true,
    val soundcheckMode: SoundcheckMode = SoundcheckMode.WIRES,
    val wire: WireReading? = null,
    val wirePitchHz: Double? = null,
    val lineCheck: Map<String, LineCheckEntry> = emptyMap(),
    val lineCheckShellId: String? = null,
    val calibration: Calibration? = null,
    val lastDiagnostic: Diagnostic? = null,
    /** Short status message for the UI (e.g. "Hit 2/3…", "No clear tone"). */
    val message: String? = null,
) {
    val kit: KitProfile get() = kits.firstOrNull { it.id == activeKitId } ?: kits.first()

    val targets: Map<String, DrumTarget> by lazy {
        DrumAcoustics.calculateTargets(kit.shells, kit.key, kit.style)
    }

    val enabledShells: List<Shell> get() = kit.shells.filter { it.enabled }

    /** The shell shown on the Tuner tab (falls back to the first shell if the id is stale). */
    val selectedShell: Shell get() = kit.shell(shellId) ?: kit.shells.first()

    val headKey: HeadKey get() = HeadKey(selectedShell.id, side)

    fun head(key: HeadKey): HeadState =
        heads[key] ?: HeadState(kit.shell(key.shellId)?.lugCount ?: 8)

    val currentHead: HeadState get() = head(headKey)

    /** The snare used by the wire meter: first enabled snare, else any snare, else the first shell. */
    val wireShell: Shell
        get() = enabledShells.firstOrNull { it.role == DrumRole.SNARE }
            ?: kit.shells.firstOrNull { it.role == DrumRole.SNARE } ?: kit.shells.first()
}

enum class TuneStatus { NONE, BASELINE, IN_TUNE, TIGHTEN, LOOSEN }

enum class Severity { OK, WARN, BAD, NEUTRAL }

/** Everything the centre of the lug radar needs. */
data class Readout(
    val lug: Int,
    val displayHz: Double?,
    val referenceHz: Double?,
    val deltaHz: Double?,
    val status: TuneStatus,
    val severity: Severity,
    val noteLabel: String?,
    val decayMs: Double?,
    val dots: String,
    val prompt: String,
)

fun medianOrNull(values: List<Double>): Double? {
    if (values.isEmpty()) return null
    val s = values.sorted()
    val m = s.size / 2
    return if (s.size % 2 == 1) s[m] else (s[m - 1] + s[m]) / 2.0
}
