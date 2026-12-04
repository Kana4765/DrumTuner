package com.drumtuner.app.tuning

import com.drumtuner.app.dsp.PitchMath
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln

enum class HeadPly(val label: String, val lugFactor: Double) {
    /** Single-ply 10 mil: reference. */
    ONE_PLY_10("1-Ply 10mil", 1.00),
    /**
     * Two-ply 14 mil: the extra mass and inter-ply damping lower the overtone ratio,
     * so the same fundamental sits ~3 % (≈ 53 ¢) lower at the lug.
     */
    TWO_PLY_14("2-Ply 14mil", 0.97),
}

enum class TuningStyle(val label: String, val resonantRatio: Double) {
    /** Resonant head 12 % above batter: shorter pitch-bend-down, punchy attack. */
    PUNCHY("Punchy Rock/Metal", 1.12),
    /** Both heads at the same pitch: longest sustain. */
    MAX_SUSTAIN("Max Sustain", 1.00),
}

enum class ScaleType(val intervals: IntArray) {
    MINOR(intArrayOf(0, 2, 3, 5, 7, 8, 10)),
    MAJOR(intArrayOf(0, 2, 4, 5, 7, 9, 11)),
}

enum class BandKey(val label: String, val rootPitchClass: Int, val scale: ScaleType) {
    E_MINOR("E Minor", 4, ScaleType.MINOR),
    D_MINOR("D Minor", 2, ScaleType.MINOR),
    C_SHARP_MINOR("C# Minor", 1, ScaleType.MINOR),
    DROP_C("Drop C", 0, ScaleType.MINOR),
    DROP_D("Drop D", 2, ScaleType.MINOR),
    A_MINOR("A Minor", 9, ScaleType.MINOR),
    G_MINOR("G Minor", 7, ScaleType.MINOR),
    B_MINOR("B Minor", 11, ScaleType.MINOR),
    F_SHARP_MINOR("F# Minor", 6, ScaleType.MINOR),
    F_MINOR("F Minor", 5, ScaleType.MINOR),
    C_MINOR("C Minor", 0, ScaleType.MINOR),
    E_MAJOR("E Major", 4, ScaleType.MAJOR),
    A_MAJOR("A Major", 9, ScaleType.MAJOR),
    G_MAJOR("G Major", 7, ScaleType.MAJOR),
    D_MAJOR("D Major", 2, ScaleType.MAJOR),
    C_MAJOR("C Major", 0, ScaleType.MAJOR);

    val fifthPitchClass: Int get() = (rootPitchClass + 7) % 12

    fun contains(midi: Int): Boolean {
        val rel = Math.floorMod(midi - rootPitchClass, 12)
        return scale.intervals.contains(rel)
    }
}

/** One drum in a kit. A kit holds any number of shells (dual snares, 2 floor toms, …). */
data class Shell(
    val id: String,
    val role: DrumRole,
    val label: String,
    val diameterIn: Int,
    val depthIn: Double,
    val ply: HeadPly = HeadPly.ONE_PLY_10,
    val lugCount: Int,
    val enabled: Boolean = true,
    /** Manual offset applied to the target fundamental (buzz nudge, ±1 Hz trim, direct entry). */
    val nudgeHz: Double = 0.0,
    /** Measured f11/f01 ratio from "Calibrate Shell"; null → theoretical 1.593 × ply factor. */
    val calibratedRatio: Double? = null,
    /** Reference centre-hit pitch saved from a line check. */
    val refPitchHz: Double? = null,
    /** Reference sustain saved from a line check. */
    val refDecayMs: Double? = null,
) {
    val sizeLabel: String get() = "$diameterIn\"x${fmt(depthIn)}\""

    /** Ratio used to convert this shell's fundamental into its lug (f11) target. */
    val f11Ratio: Double get() = calibratedRatio ?: (DrumAcoustics.F11_OVER_F01 * ply.lugFactor)

    private fun fmt(v: Double): String = if (v == v.toLong().toDouble()) v.toLong().toString() else v.toString()
}

data class BuzzWarning(
    /** e.g. "E (root)" */
    val conflictLabel: String,
    val conflictHz: Double,
    /** Which of the drum's targets is too close: "fundamental" or "batter lug". */
    val targetKind: String,
    val distanceHz: Double,
)

data class DrumTarget(
    val shellId: String,
    val role: DrumRole,
    val label: String,
    val noteMidi: Int,
    /** Equal-tempered frequency of [noteMidi], before the nudge. */
    val baseNoteHz: Double,
    /** Target fundamental (f01) incl. nudge. */
    val fundamentalHz: Double,
    /** Target f11 lug frequency for the batter head. */
    val batterLugHz: Double,
    /** Target f11 lug frequency for the resonant head. */
    val resonantLugHz: Double,
    /** Ratio used for the lug targets (calibrated or theoretical). */
    val f11Ratio: Double,
    /** Interval from the next-higher tom, e.g. "P4" or "M3". */
    val intervalFromAbove: String? = null,
    val buzzWarning: BuzzWarning? = null,
) {
    val noteName: String get() = PitchMath.noteName(noteMidi)

    fun lugTarget(side: HeadSide): Double = if (side == HeadSide.BATTER) batterLugHz else resonantLugHz
}

/**
 * Acoustic target calculator.
 *
 * Model (documented approximations):
 *  - An ideal circular membrane has f11 / f01 = j₁,₁ / j₀,₁ = 3.8317 / 2.4048 ≈ 1.593. A shell can
 *    replace that with its own measured ratio ([Shell.calibratedRatio]).
 *  - The perceived fundamental of a two-headed drum follows the mean of both heads, so with a
 *    resonant/batter ratio r: batter = 2·L/(1+r), resonant = r·batter, where L is the mean lug target.
 *  - Each shell has a practical ("shell-safe") fundamental range that depends on its diameter
 *    (and slightly on depth); targets are only picked inside it.
 */
object DrumAcoustics {
    const val F11_OVER_F01 = 1.593
    const val BUZZ_WINDOW_HZ = 3.0
    const val NUDGE_STEP_HZ = 6.0
    const val FINE_STEP_HZ = 1.0
    const val MIN_CALIBRATED_RATIO = 1.35
    const val MAX_CALIBRATED_RATIO = 1.85
    const val MIN_TARGET_HZ = 20.0
    const val MAX_TARGET_HZ = 1000.0

    private data class RangePoint(val diameter: Double, val lowHz: Double, val highHz: Double)

    private val TOM_RANGES = listOf(
        RangePoint(8.0, 175.0, 262.0),
        RangePoint(10.0, 147.0, 220.0),
        RangePoint(12.0, 123.0, 185.0),
        RangePoint(13.0, 110.0, 165.0),
        RangePoint(14.0, 98.0, 147.0),
        RangePoint(15.0, 87.0, 131.0),
        RangePoint(16.0, 78.0, 117.0),
        RangePoint(18.0, 65.0, 98.0),
    )
    private val KICK_RANGES = listOf(
        RangePoint(18.0, 55.0, 82.0),
        RangePoint(20.0, 48.0, 72.0),
        RangePoint(22.0, 43.0, 64.0),
        RangePoint(24.0, 38.0, 57.0),
        RangePoint(26.0, 34.0, 51.0),
    )
    private val SNARE_RANGES = listOf(
        RangePoint(10.0, 240.0, 360.0),
        RangePoint(12.0, 215.0, 320.0),
        RangePoint(13.0, 200.0, 300.0),
        RangePoint(14.0, 180.0, 270.0),
    )

    /** Allowed diameters per role, used by the kit editor. */
    fun diameterLimits(role: DrumRole): IntRange = when (role) {
        DrumRole.KICK -> 16..28
        DrumRole.SNARE -> 10..15
        DrumRole.FLOOR_TOM -> 13..20
        DrumRole.TOM -> 6..16
    }

    /** Shell-safe fundamental range for a shell. */
    fun shellRange(shell: Shell): Band {
        val table: List<RangePoint>
        val typicalDepthRatio: Double
        when (shell.role) {
            DrumRole.KICK -> { table = KICK_RANGES; typicalDepthRatio = 0.8 }
            DrumRole.SNARE -> { table = SNARE_RANGES; typicalDepthRatio = 0.43 }
            else -> { table = TOM_RANGES; typicalDepthRatio = 0.75 }
        }
        val diameter = shell.diameterIn.toDouble()
        val base = interpolate(table, diameter)
        val ratio = if (diameter > 0) shell.depthIn / diameter else typicalDepthRatio
        // Deeper shells have more air mass and sit slightly lower.
        val depthFactor = (1.0 - 0.08 * (ratio - typicalDepthRatio)).coerceIn(0.93, 1.05)
        return Band(base.lowHz * depthFactor, base.highHz * depthFactor)
    }

    private fun interpolate(table: List<RangePoint>, diameter: Double): Band {
        if (diameter <= table.first().diameter) return table.first().let { Band(it.lowHz, it.highHz) }
        if (diameter >= table.last().diameter) return table.last().let { Band(it.lowHz, it.highHz) }
        for (i in 0 until table.size - 1) {
            val a = table[i]
            val b = table[i + 1]
            if (diameter >= a.diameter && diameter <= b.diameter) {
                val t = (diameter - a.diameter) / (b.diameter - a.diameter)
                return Band(geo(a.lowHz, b.lowHz, t), geo(a.highHz, b.highHz, t))
            }
        }
        return table.last().let { Band(it.lowHz, it.highHz) }
    }

    private fun geo(a: Double, b: Double, t: Double): Double = exp(ln(a) + (ln(b) - ln(a)) * t)

    /** Preferred position inside the range, 0 = bottom, 1 = top (log scale). */
    private fun preferredPosition(role: DrumRole): Double = when (role) {
        DrumRole.KICK -> 0.45
        DrumRole.SNARE -> 0.5
        else -> 0.55
    }

    private fun centerMidi(shell: Shell): Double {
        val r = shellRange(shell)
        val lo = PitchMath.hzToMidi(r.lowHz)
        val hi = PitchMath.hzToMidi(r.highHz)
        return lo + (hi - lo) * preferredPosition(shell.role)
    }

    private fun scaleNotesIn(range: Band, key: BandKey): List<Int> {
        val lo = kotlin.math.ceil(PitchMath.hzToMidi(range.lowHz)).toInt()
        val hi = kotlin.math.floor(PitchMath.hzToMidi(range.highHz)).toInt()
        return (lo..hi).filter { key.contains(it) }
    }

    fun intervalName(semitones: Int): String = when (semitones) {
        0 -> "P1"; 1 -> "m2"; 2 -> "M2"; 3 -> "m3"; 4 -> "M3"; 5 -> "P4"; 6 -> "TT"
        7 -> "P5"; 8 -> "m6"; 9 -> "M6"; 10 -> "m7"; 11 -> "M7"; 12 -> "P8"
        else -> "${semitones}st"
    }

    /** Toms ordered highest-pitched first: smallest diameter, rack before floor, then kit order. */
    fun tomOrder(shells: List<Shell>): List<Shell> {
        val indexed = shells.withIndex().filter { it.value.enabled && it.value.role.isTom }
        return indexed.sortedWith(
            compareBy<IndexedValue<Shell>>({ it.value.diameterIn }, { if (it.value.role == DrumRole.TOM) 0 else 1 }, { it.index })
        ).map { it.value }
    }

    /**
     * Chooses notes for toms already in [tomOrder] (highest first), spaced downward by a Perfect 4th
     * or Major 3rd inside the key, minimising the distance from each shell's sweet spot.
     * Returns (midi note, interval-from-above or null) in the same order.
     */
    fun chooseTomNotes(sortedToms: List<Shell>, key: BandKey): List<Pair<Int, String?>> {
        if (sortedToms.isEmpty()) return emptyList()
        val firstCandidates = scaleNotesIn(shellRange(sortedToms[0]), key)
            .ifEmpty { listOf(Math.round(centerMidi(sortedToms[0])).toInt()) }

        var bestCost = Double.MAX_VALUE
        var best: List<Pair<Int, String?>> = emptyList()

        for (start in firstCandidates) {
            val chain = mutableListOf<Pair<Int, String?>>(start to null)
            var cost = abs(start - centerMidi(sortedToms[0]))
            var prev = start
            for (i in 1 until sortedToms.size) {
                val shell = sortedToms[i]
                val range = shellRange(shell)
                val center = centerMidi(shell)
                val inRange = { m: Int -> PitchMath.midiToHz(m) in range }
                val preferred = listOf(prev - 5, prev - 4).filter { key.contains(it) && inRange(it) }
                val pick: Int
                if (preferred.isNotEmpty()) {
                    pick = preferred.minBy { abs(it - center) }
                } else {
                    val below = scaleNotesIn(range, key).filter { it < prev }
                    if (below.isNotEmpty()) {
                        pick = below.minBy { abs(it - center) }
                        cost += 6.0
                    } else {
                        pick = scaleNotesIn(range, key).minByOrNull { abs(it - center) }
                            ?: Math.round(center).toInt()
                        cost += 10.0
                    }
                }
                cost += abs(pick - center)
                chain += pick to intervalName(prev - pick)
                prev = pick
            }
            if (cost < bestCost) {
                bestCost = cost
                best = chain
            }
        }
        return best
    }

    private fun chooseSingleNote(shell: Shell, key: BandKey, preferRootOrFifth: Boolean): Int {
        val range = shellRange(shell)
        val center = centerMidi(shell)
        val notes = scaleNotesIn(range, key)
        if (preferRootOrFifth) {
            val rf = notes.filter {
                val pc = Math.floorMod(it, 12)
                pc == key.rootPitchClass || pc == key.fifthPitchClass
            }
            if (rf.isNotEmpty()) return rf.minBy { abs(it - center) }
        }
        return notes.minByOrNull { abs(it - center) } ?: Math.round(center).toInt()
    }

    /** Batter/resonant lug targets for a fundamental, using the shell's f11/f01 ratio. */
    fun lugTargets(fundamentalHz: Double, f11Ratio: Double, style: TuningStyle): Pair<Double, Double> {
        val meanLug = fundamentalHz * f11Ratio
        val r = style.resonantRatio
        val batter = 2.0 * meanLug / (1.0 + r)
        return batter to batter * r
    }

    /** Convenience overload using the theoretical ratio for a head type. */
    fun lugTargets(fundamentalHz: Double, ply: HeadPly, style: TuningStyle): Pair<Double, Double> =
        lugTargets(fundamentalHz, F11_OVER_F01 * ply.lugFactor, style)

    /** Ratio saved by "Calibrate Shell" from a centre hit (f01) and a lug hit (f11). */
    fun calibratedRatio(f01Hz: Double, f11Hz: Double): Double =
        (f11Hz / f01Hz).coerceIn(MIN_CALIBRATED_RATIO, MAX_CALIBRATED_RATIO)

    /** Nudge needed so that the target fundamental becomes exactly [desiredFundamentalHz]. */
    fun nudgeForTarget(target: DrumTarget, desiredFundamentalHz: Double): Double =
        desiredFundamentalHz.coerceIn(MIN_TARGET_HZ, MAX_TARGET_HZ) - target.baseNoteHz

    /** All root/fifth "bass note" frequencies between 30 Hz and 1 kHz for [key]. */
    fun rootAndFifthFrequencies(key: BandKey): List<Pair<String, Double>> {
        val out = mutableListOf<Pair<String, Double>>()
        for (midi in 23..83) {
            val pc = Math.floorMod(midi, 12)
            val role = when (pc) {
                key.rootPitchClass -> "root"
                key.fifthPitchClass -> "fifth"
                else -> null
            } ?: continue
            out += "${PitchMath.NOTE_NAMES[pc]} ($role)" to PitchMath.midiToHz(midi)
        }
        return out
    }

    /** Snares and rack toms only: is a target within ±3 Hz of the key's root or fifth? */
    fun buzzWarning(role: DrumRole, fundamentalHz: Double, batterLugHz: Double, key: BandKey): BuzzWarning? {
        if (role != DrumRole.SNARE && role != DrumRole.TOM) return null
        var best: BuzzWarning? = null
        for ((label, hz) in rootAndFifthFrequencies(key)) {
            for ((kind, target) in listOf("fundamental" to fundamentalHz, "batter lug" to batterLugHz)) {
                val d = abs(target - hz)
                if (d <= BUZZ_WINDOW_HZ && (best == null || d < best.distanceHz)) {
                    best = BuzzWarning(label, hz, kind, d)
                }
            }
        }
        return best
    }

    /** Targets for every enabled shell, keyed by shell id, in kit order. */
    fun calculateTargets(
        shells: List<Shell>,
        key: BandKey,
        style: TuningStyle,
    ): Map<String, DrumTarget> {
        val notes = mutableMapOf<String, Pair<Int, String?>>()

        val toms = tomOrder(shells)
        chooseTomNotes(toms, key).forEachIndexed { i, n -> notes[toms[i].id] = n }
        for (shell in shells) {
            if (!shell.enabled) continue
            when (shell.role) {
                DrumRole.SNARE -> notes[shell.id] = chooseSingleNote(shell, key, preferRootOrFifth = false) to null
                DrumRole.KICK -> notes[shell.id] = chooseSingleNote(shell, key, preferRootOrFifth = true) to null
                else -> Unit
            }
        }

        val result = linkedMapOf<String, DrumTarget>()
        for (shell in shells) {
            if (!shell.enabled) continue
            val (midi, interval) = notes[shell.id] ?: continue
            val baseHz = PitchMath.midiToHz(midi)
            val f0 = baseHz + shell.nudgeHz
            val ratio = shell.f11Ratio
            val (batter, reso) = lugTargets(f0, ratio, style)
            result[shell.id] = DrumTarget(
                shellId = shell.id,
                role = shell.role,
                label = shell.label,
                noteMidi = midi,
                baseNoteHz = baseHz,
                fundamentalHz = f0,
                batterLugHz = batter,
                resonantLugHz = reso,
                f11Ratio = ratio,
                intervalFromAbove = interval,
                buzzWarning = buzzWarning(shell.role, f0, batter, key),
            )
        }
        return result
    }

    fun defaultShells(): List<Shell> = listOf(
        Shell("snare", DrumRole.SNARE, "Snare", 14, 6.5, HeadPly.ONE_PLY_10, lugCount = 10),
        Shell("tom1", DrumRole.TOM, "Tom 1", 10, 7.0, HeadPly.ONE_PLY_10, lugCount = 6),
        Shell("tom2", DrumRole.TOM, "Tom 2", 12, 8.0, HeadPly.ONE_PLY_10, lugCount = 6),
        Shell("floor1", DrumRole.FLOOR_TOM, "Floor Tom", 16, 14.0, HeadPly.ONE_PLY_10, lugCount = 8),
        Shell("kick", DrumRole.KICK, "Kick", 22, 18.0, HeadPly.TWO_PLY_14, lugCount = 10),
    )

    /** Sensible new shell for "+ Add Drum", labelled and sized relative to what the kit already has. */
    fun newShell(role: DrumRole, existing: List<Shell>, id: String): Shell {
        val same = existing.filter { it.role == role }
        val n = same.size + 1
        val label = when (role) {
            DrumRole.TOM -> "Tom $n"
            DrumRole.FLOOR_TOM -> if (n == 1) "Floor Tom" else "Floor Tom $n"
            DrumRole.SNARE -> if (n == 1) "Snare" else "Snare $n"
            DrumRole.KICK -> if (n == 1) "Kick" else "Kick $n"
        }
        val limits = diameterLimits(role)
        val largest = same.maxOfOrNull { it.diameterIn }
        return when (role) {
            DrumRole.SNARE -> Shell(id, role, label, if (largest == null) 14 else 12, if (largest == null) 6.5 else 5.0, lugCount = if (largest == null) 10 else 8)
            DrumRole.TOM -> {
                val d = ((largest ?: 8) + 2).coerceIn(limits.first, limits.last)
                Shell(id, role, label, d, (d * 0.7).let { Math.round(it * 2) / 2.0 }, lugCount = 6)
            }
            DrumRole.FLOOR_TOM -> {
                val d = ((largest ?: 14) + 2).coerceIn(limits.first, limits.last)
                Shell(id, role, label, d, (d * 0.9).let { Math.round(it * 2) / 2.0 }, lugCount = 8)
            }
            DrumRole.KICK -> Shell(id, role, label, if (largest == null) 22 else 20, if (largest == null) 18.0 else 16.0, HeadPly.TWO_PLY_14, lugCount = 10)
        }
    }
}
