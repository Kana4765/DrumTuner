package com.drumtuner.app.tuning

/** What kind of drum a shell is. A kit can contain any number of each. */
enum class DrumRole(val label: String) {
    SNARE("Snare"),
    TOM("Rack Tom"),
    FLOOR_TOM("Floor Tom"),
    KICK("Kick");

    val isTom: Boolean get() = this == TOM || this == FLOOR_TOM
}

enum class HeadSide(val label: String) {
    BATTER("Batter (Top)"),
    RESONANT("Resonant (Bottom)"),
}

/** A frequency search band in Hz. */
data class Band(val lowHz: Double, val highHz: Double) {
    val width: Double get() = highHz - lowHz
    operator fun contains(hz: Double): Boolean = hz in lowHz..highHz

    fun intersect(other: Band): Band? {
        val lo = maxOf(lowHz, other.lowHz)
        val hi = minOf(highHz, other.highHz)
        return if (hi > lo) Band(lo, hi) else null
    }
}

/** How the engine should pick the measured peak inside the search band. */
enum class PeakMode {
    /** Tapping near a lug: prefer the f11 overtone, reject f01 / f21 hijacks. */
    LUG_OVERTONE,
    /** Take the strongest peak in the band (centre hits for f01, calibration f11 window). */
    STRONGEST,
}

data class SearchSpec(val band: Band, val mode: PeakMode)

/** Expected f11 (lug overtone) search bands per drum role. */
object DetectionBands {
    val KICK = Band(45.0, 160.0)
    val FLOOR_TOM = Band(80.0, 260.0)
    val RACK_TOM = Band(110.0, 420.0)
    val SNARE_BATTER = Band(150.0, 500.0)
    val SNARE_RESONANT = Band(250.0, 650.0)

    fun lugBand(role: DrumRole, side: HeadSide): Band = when (role) {
        DrumRole.KICK -> KICK
        DrumRole.FLOOR_TOM -> FLOOR_TOM
        DrumRole.TOM -> RACK_TOM
        DrumRole.SNARE -> if (side == HeadSide.BATTER) SNARE_BATTER else SNARE_RESONANT
    }

    /**
     * Narrows the role's band around a known target/baseline (±30 %, ≈ ±4.5 semitones) so that
     * the f01 fundamental or a strong neighbouring mode cannot be mistaken for the f11 lug tone.
     * If the target sits outside the nominal band, the target window wins.
     */
    fun trackingBand(base: Band, targetHz: Double?): Band {
        if (targetHz == null || !(targetHz > 0.0)) return base
        val window = Band(targetHz / 1.3, targetHz * 1.3)
        val inter = base.intersect(window)
        return if (inter != null && inter.width >= window.width * 0.3) inter else window
    }

    /** Band for a centre hit (fundamental f01): line check, wire pitch, calibration step 1. */
    fun fundamentalBand(role: DrumRole, targetHz: Double?): Band {
        if (targetHz != null && targetHz > 0.0) return Band(targetHz / 1.35, targetHz * 1.35)
        val lug = lugBand(role, HeadSide.BATTER)
        return Band(lug.lowHz / DrumAcoustics.F11_OVER_F01 * 0.8, lug.highHz / DrumAcoustics.F11_OVER_F01 * 1.1)
    }

    /** Band for calibration step 2: the f11 tone of a drum whose f01 was just measured. */
    fun calibrationOvertoneBand(f01Hz: Double): Band =
        Band(f01Hz * DrumAcoustics.MIN_CALIBRATED_RATIO * 0.98, f01Hz * DrumAcoustics.MAX_CALIBRATED_RATIO * 1.02)
}
