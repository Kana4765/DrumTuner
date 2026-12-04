package com.drumtuner.app.audio

import com.drumtuner.app.tuning.Band

sealed interface EngineEvent {
    /**
     * A hit was captured and analysed. [frequencyHz] is the selected measurement (f11 for lug taps,
     * strongest peak for centre hits), or null if no usable peak was found.
     */
    data class Hit(
        val id: Long,
        val frequencyHz: Double?,
        val peakLevelDb: Double?,
        val sizzleRatio: Double,
        val band: Band,
        /** Strongest peak that was not selected (diagnostics). */
        val secondaryPeakHz: Double? = null,
        /** f01 identified next to the f11 tone, or the lone fundamental when no f11 rang. */
        val detectedFundamentalHz: Double? = null,
    ) : EngineEvent

    /** Sustain for hit [id] (20 dB decay time). */
    data class Decay(val id: Long, val decayMs: Double) : EngineEvent
}
