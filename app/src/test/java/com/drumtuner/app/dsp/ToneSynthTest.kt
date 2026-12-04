package com.drumtuner.app.dsp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class ToneSynthTest {

    @Test
    fun referenceToneHasRightLengthAndPitch() {
        val pcm = ToneSynth.sine(278.0, ToneSynth.REFERENCE_TONE_MS)
        assertEquals(52_920, pcm.size) // 1.2 s at 44.1 kHz
        val analyzer = SpectrumAnalyzer()
        val f = FloatArray(8192) { pcm[10_000 + it] / 32768f }
        analyzer.analyze(f)
        assertEquals(278.0, analyzer.findPeak(200.0, 400.0)!!.frequencyHz, 0.2)
    }

    @Test
    fun fadesInAndOutWithoutClicks() {
        val pcm = ToneSynth.sine(440.0, 200.0, amplitude = 0.5)
        val fade = (ToneSynth.FADE_MS * 44.1).toInt() // 661 samples
        assertEquals(0, pcm.first().toInt())
        assertTrue(abs(pcm.last().toInt()) < 40)
        // Envelope rises gradually: early samples are far below full amplitude
        val early = (0 until 60).maxOf { abs(pcm[it].toInt()) }
        val full = (fade until pcm.size - fade).maxOf { abs(pcm[it].toInt()) }
        assertTrue("early $early vs full $full", early < full * 0.05)
        assertTrue(full <= (0.5 * Short.MAX_VALUE).toInt() + 1)
        // No sample-to-sample jump larger than a full-amplitude sine step
        val maxStep = (1 until pcm.size).maxOf { abs(pcm[it] - pcm[it - 1]) }
        assertTrue(maxStep < 0.5 * Short.MAX_VALUE * 2 * Math.PI * 440 / 44_100 * 1.05)
    }

    @Test
    fun chimeDurations() {
        assertEquals(3_087, ToneSynth.sequence(ToneSynth.LOCK_CHIME).size)          // 70 ms
        assertEquals(7_056, ToneSynth.sequence(ToneSynth.HEAD_COMPLETE_CHIME).size) // 160 ms
        assertEquals(160.0, ToneSynth.durationMs(ToneSynth.HEAD_COMPLETE_CHIME), 0.0)
        // Second note of the head-complete chime is the higher D6
        val pcm = ToneSynth.sequence(ToneSynth.HEAD_COMPLETE_CHIME)
        val zeroCrossings = { from: Int, to: Int -> (from + 1 until to).count { (pcm[it - 1] < 0) != (pcm[it] < 0) } }
        assertTrue(zeroCrossings(3_528 + 700, 7_056 - 700) > zeroCrossings(700, 3_528 - 700))
    }
}
