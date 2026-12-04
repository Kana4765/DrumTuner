package com.drumtuner.app.dsp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import com.drumtuner.app.tuning.Band
import com.drumtuner.app.tuning.DetectionBands
import com.drumtuner.app.tuning.OvertoneSelector
import com.drumtuner.app.tuning.PeakMode
import com.drumtuner.app.tuning.PeakSelection
import kotlin.math.abs

class SpectrumAnalyzerTest {

    private val analyzer = SpectrumAnalyzer(44_100, 8_192)

    @Test
    fun peakAccuracyBetterThan0_2HzAcrossAllDrumBands() {
        var worst = 0.0
        var f = 45.0
        while (f <= 650.0) {
            val sig = TestSignals.decayingTone(listOf(f to 0.5), 8192, tauSec = 0.3)
            analyzer.analyze(sig)
            val peak = analyzer.findPeak(f * 0.8, f * 1.2)
            assertNotNull("no peak for $f Hz", peak)
            worst = maxOf(worst, abs(peak!!.frequencyHz - f))
            f += 3.7
        }
        assertTrue("worst error $worst Hz", worst < 0.2)
    }

    @Test
    fun accurateWithOvertonesAndNoise() {
        // f01, f11 (≈1.593×), f21 (≈2.136×) like a real membrane, plus white noise
        val f11 = 182.4
        val f01 = f11 / 1.593
        val sig = TestSignals.decayingTone(
            listOf(f01 to 0.25, f11 to 0.5, f11 * 1.341 to 0.3),
            8192, tauSec = 0.25, noise = 0.01,
        )
        analyzer.analyze(sig)
        val peak = analyzer.findPeak(150.0, 220.0)!!
        assertEquals(f11, peak.frequencyHz, 0.2)
    }

    @Test
    fun bandRestrictionSelectsRequestedMode() {
        // A louder 100 Hz tone must not win when searching the 150–500 Hz band.
        val sig = TestSignals.decayingTone(listOf(100.0 to 0.8, 310.0 to 0.2), 8192)
        analyzer.analyze(sig)
        assertEquals(310.0, analyzer.findPeak(150.0, 500.0)!!.frequencyHz, 0.2)
        assertEquals(100.0, analyzer.findPeak(45.0, 160.0)!!.frequencyHz, 0.2)
    }

    @Test
    fun fullScaleSineReadsNearZeroDb() {
        val sig = TestSignals.decayingTone(listOf(250.0 to 1.0), 8192, tauSec = 1e9)
        analyzer.analyze(sig)
        val peak = analyzer.findPeak(200.0, 300.0)!!
        assertEquals(0.0, peak.levelDb, 1.6) // Hann scalloping ≤ 1.42 dB
    }

    @Test
    fun silenceHasNoPeak() {
        analyzer.analyze(FloatArray(8192))
        assertNull(analyzer.findPeak(100.0, 400.0))
    }

    @Test
    fun sizzleRatioSeparatesWireStates() {
        val rattly = TestSignals.decayingTone(listOf(220.0 to 0.3, 4_500.0 to 0.4, 6_000.0 to 0.3), 8192)
        val choked = TestSignals.decayingTone(listOf(220.0 to 0.6, 4_500.0 to 0.01), 8192)
        analyzer.analyze(rattly)
        val r = SnareWire.classify(SnareWire.sizzleRatio(analyzer))
        analyzer.analyze(choked)
        val c = SnareWire.classify(SnareWire.sizzleRatio(analyzer))
        assertEquals(WireZone.RATTLY, r.zone)
        assertEquals(WireZone.CHOKED, c.zone)
        assertTrue(r.gaugePosition > c.gaugePosition)
        assertEquals(WireZone.CRISP, SnareWire.classify(0.05).zone) // -13 dB
    }

    // ───────────── v2: multi-peak + f11 / f01 / f21 disambiguation ─────────────

    private fun select(sig: FloatArray, band: Band, mode: PeakMode = PeakMode.LUG_OVERTONE): PeakSelection {
        analyzer.analyze(sig)
        val a = OvertoneSelector.analysisBand(band)
        return OvertoneSelector.select(analyzer.findPeaks(a.lowHz, a.highHz, OvertoneSelector.MAX_PEAKS), band, mode)
    }

    @Test
    fun findPeaksReturnsTopThreeSortedByLevel() {
        val sig = TestSignals.decayingTone(listOf(120.0 to 0.2, 200.0 to 0.6, 310.0 to 0.4, 400.0 to 0.1), 8192)
        analyzer.analyze(sig)
        val peaks = analyzer.findPeaks(100.0, 450.0, 3)
        assertEquals(3, peaks.size)
        assertEquals(200.0, peaks[0].frequencyHz, 0.2)
        assertEquals(310.0, peaks[1].frequencyHz, 0.2)
        assertEquals(120.0, peaks[2].frequencyHz, 0.2)
        assertTrue(peaks[0].levelDb > peaks[1].levelDb && peaks[1].levelDb > peaks[2].levelDb)
        assertEquals(peaks[0], analyzer.findPeak(100.0, 450.0))
    }

    @Test
    fun loudFundamentalDoesNotHijackLugReading() {
        // f01 = 174.5 Hz is 6 dB louder than the f11 lug tone at 278.0 Hz (ratio 1.593)
        val sig = TestSignals.decayingTone(listOf(174.5 to 0.6, 278.0 to 0.3), 8192, noise = 0.002)
        analyzer.analyze(sig)
        assertEquals(174.5, analyzer.findPeak(110.0, 420.0)!!.frequencyHz, 0.3) // naive answer is wrong
        val sel = select(sig, DetectionBands.RACK_TOM)
        assertEquals(278.0, sel.frequencyHz!!, 0.2)
        assertEquals(174.5, sel.detectedFundamentalHz!!, 0.3)
        assertEquals(174.5, sel.secondaryPeakHz!!, 0.3)
    }

    @Test
    fun loudF21OvertoneDoesNotHijackLugReading() {
        // f21 ≈ 1.34 × f11 rings louder than f11
        val f11 = 300.0
        val sig = TestSignals.decayingTone(listOf(f11 to 0.3, f11 * 1.34 to 0.6), 8192, noise = 0.002)
        val sel = select(sig, DetectionBands.SNARE_BATTER)
        assertEquals(f11, sel.frequencyHz!!, 0.2)
        assertEquals(f11 * 1.34, sel.secondaryPeakHz!!, 0.3)
        assertEquals(null, sel.detectedFundamentalHz)
    }

    @Test
    fun overtoneMoreThan18dbBelowFundamentalIsIgnored() {
        val sig = TestSignals.decayingTone(listOf(174.5 to 0.6, 278.0 to 0.05), 8192) // −21.6 dB
        val sel = select(sig, DetectionBands.RACK_TOM)
        assertEquals(174.5, sel.frequencyHz!!, 0.3)
    }

    @Test
    fun fundamentalOnlyIsReported() {
        // Centre-ish tap: only a 95 Hz fundamental, below the rack-tom lug band
        val sig = TestSignals.decayingTone(listOf(95.0 to 0.6), 8192, noise = 0.001)
        val sel = select(sig, DetectionBands.RACK_TOM)
        assertTrue(sel.fundamentalOnly)
        assertEquals(null, sel.frequencyHz)
        assertEquals(95.0, sel.detectedFundamentalHz!!, 0.3)
    }

    @Test
    fun strongestModeTakesLoudestInBand() {
        val sig = TestSignals.decayingTone(listOf(174.5 to 0.6, 278.0 to 0.3), 8192)
        val sel = select(sig, Band(120.0, 240.0), PeakMode.STRONGEST)
        assertEquals(174.5, sel.frequencyHz!!, 0.3)
        assertEquals(null, sel.detectedFundamentalHz)
    }
}
