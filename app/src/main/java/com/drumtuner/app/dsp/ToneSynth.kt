package com.drumtuner.app.dsp

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * PCM16 sine synthesis for the reference tone and lock chimes.
 * Every note gets a raised-cosine fade-in/out so playback starts and stops without clicks.
 */
object ToneSynth {
    const val SAMPLE_RATE = 44_100
    const val FADE_MS = 15.0

    /** One note: frequency and duration. */
    data class Note(val frequencyHz: Double, val durationMs: Double)

    /** Reference tone: 1.2 s sine at the target pitch. */
    const val REFERENCE_TONE_MS = 1_200.0

    /** Lug-lock blip: 880 Hz, 70 ms. */
    val LOCK_CHIME = listOf(Note(880.0, 70.0))

    /** Head-complete chime: 880 Hz → 1174.7 Hz (A5 → D6), 160 ms in total. */
    val HEAD_COMPLETE_CHIME = listOf(Note(880.0, 80.0), Note(1174.7, 80.0))

    fun sine(
        frequencyHz: Double,
        durationMs: Double,
        amplitude: Double = 0.5,
        sampleRate: Int = SAMPLE_RATE,
        fadeMs: Double = FADE_MS,
    ): ShortArray = sequence(listOf(Note(frequencyHz, durationMs)), amplitude, sampleRate, fadeMs)

    /** Notes back to back, each with its own fade so note boundaries are click-free too. */
    fun sequence(
        notes: List<Note>,
        amplitude: Double = 0.5,
        sampleRate: Int = SAMPLE_RATE,
        fadeMs: Double = FADE_MS,
    ): ShortArray {
        val lengths = notes.map { (it.durationMs * sampleRate / 1000.0).roundToInt().coerceAtLeast(1) }
        val out = ShortArray(lengths.sum())
        var offset = 0
        notes.forEachIndexed { idx, note ->
            val n = lengths[idx]
            val fade = min((fadeMs * sampleRate / 1000.0).roundToInt(), n / 2).coerceAtLeast(1)
            val w = 2.0 * PI * note.frequencyHz / sampleRate
            for (i in 0 until n) {
                val env = when {
                    i < fade -> 0.5 - 0.5 * cos(PI * i / fade)
                    i >= n - fade -> 0.5 - 0.5 * cos(PI * (n - 1 - i) / fade)
                    else -> 1.0
                }
                val v = amplitude.coerceIn(0.0, 1.0) * env * sin(w * i)
                out[offset + i] = (v * Short.MAX_VALUE).roundToInt().toShort()
            }
            offset += n
        }
        return out
    }

    fun durationMs(notes: List<Note>): Double = notes.sumOf { it.durationMs }
}
