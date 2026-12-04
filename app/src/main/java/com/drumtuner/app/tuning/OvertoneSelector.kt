package com.drumtuner.app.tuning

import com.drumtuner.app.dsp.SpectralPeak

/** Result of picking the lug tone among several spectral peaks. */
data class PeakSelection(
    /** Frequency to use as the measurement, or null when no usable peak was found. */
    val frequencyHz: Double?,
    /** Level of the chosen peak (dB re full-scale sine). */
    val levelDb: Double?,
    /** The strongest peak that was *not* chosen, for diagnostics. */
    val secondaryPeakHz: Double?,
    /** The drum's f01 when it was identified next to the f11 tone. */
    val detectedFundamentalHz: Double?,
) {
    /** Only the fundamental rang: the user tapped too close to the centre. */
    val fundamentalOnly: Boolean get() = frequencyHz == null && detectedFundamentalHz != null
}

/**
 * Disambiguates the f11 lug overtone from the f01 fundamental and the f21 overtone using
 * ideal-membrane mode ratios (f11/f01 ≈ 1.59, f21/f11 ≈ 1.34).
 *
 * Peaks are searched in [analysisBand] — the lug band widened downward so a fundamental below
 * it is visible — while the chosen lug frequency must lie in the expected lug [band].
 */
object OvertoneSelector {
    val F11_OVER_F01 = 1.53..1.66
    val F21_OVER_F11 = 1.30..1.38
    const val MAX_LEVEL_GAP_DB = 18.0
    const val MAX_PEAKS = 3

    /** Lug band widened downward to include a fundamental at band.low / 1.66. */
    fun analysisBand(band: Band): Band = Band(band.lowHz / F11_OVER_F01.endInclusive, band.highHz)

    fun select(peaks: List<SpectralPeak>, band: Band, mode: PeakMode): PeakSelection {
        val sorted = peaks.sortedByDescending { it.levelDb }
        if (sorted.isEmpty()) return PeakSelection(null, null, null, null)

        if (mode == PeakMode.STRONGEST) {
            val inBand = sorted.filter { it.frequencyHz in band }
            val best = inBand.firstOrNull() ?: return PeakSelection(null, null, null, null)
            return PeakSelection(best.frequencyHz, best.levelDb, inBand.getOrNull(1)?.frequencyHz, null)
        }

        val f1 = sorted.first()
        val others = sorted.drop(1)
        fun near(p: SpectralPeak) = f1.levelDb - p.levelDb <= MAX_LEVEL_GAP_DB

        // 1) Loudest peak is f01: a higher peak at ~1.59× is the real lug tone (f11).
        val overtone = others.firstOrNull { p ->
            p.frequencyHz > f1.frequencyHz && (p.frequencyHz / f1.frequencyHz) in F11_OVER_F01 && near(p) && p.frequencyHz in band
        }
        if (overtone != null) {
            return PeakSelection(overtone.frequencyHz, overtone.levelDb, f1.frequencyHz, f1.frequencyHz)
        }

        // 2) Loudest peak is f21: a lower peak at f1/1.34 inside the lug band is the lug tone.
        val underneath = others.firstOrNull { p ->
            p.frequencyHz < f1.frequencyHz && (f1.frequencyHz / p.frequencyHz) in F21_OVER_F11 && p.frequencyHz in band
        }
        if (underneath != null) {
            return PeakSelection(underneath.frequencyHz, underneath.levelDb, f1.frequencyHz, null)
        }

        // 3) Loudest peak is in the lug band: take it.
        if (f1.frequencyHz in band) {
            return PeakSelection(f1.frequencyHz, f1.levelDb, others.firstOrNull()?.frequencyHz, null)
        }

        // 4) Loudest peak lies below the lug band (a fundamental with no matching overtone):
        //    accept a comparably strong in-band peak, otherwise report "fundamental only".
        val inBand = others.firstOrNull { it.frequencyHz in band && near(it) }
        return if (inBand != null) {
            PeakSelection(inBand.frequencyHz, inBand.levelDb, f1.frequencyHz, null)
        } else {
            PeakSelection(null, null, null, if (f1.frequencyHz < band.lowHz) f1.frequencyHz else null)
        }
    }
}
