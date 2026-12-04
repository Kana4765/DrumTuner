package com.drumtuner.app.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.drumtuner.app.dsp.ToneSynth

/**
 * Zero-dependency tone output: reference tones and lock chimes as static PCM16 buffers
 * (44.1 kHz mono, 15 ms cosine fades) played through [AudioTrack] in MODE_STATIC.
 * Call from the main thread.
 */
class TonePlayer {

    private val handler = Handler(Looper.getMainLooper())
    private var track: AudioTrack? = null
    private var releaseTask: Runnable? = null

    /** Plays the reference tone at [frequencyHz]; returns its duration in ms (0 if it failed). */
    fun playReference(frequencyHz: Double): Double {
        if (!(frequencyHz > 20.0 && frequencyHz < 4_000.0)) return 0.0
        return play(listOf(ToneSynth.Note(frequencyHz, ToneSynth.REFERENCE_TONE_MS)), REFERENCE_AMPLITUDE)
    }

    fun playLockChime(): Double = play(ToneSynth.LOCK_CHIME, CHIME_AMPLITUDE)

    fun playHeadCompleteChime(): Double = play(ToneSynth.HEAD_COMPLETE_CHIME, CHIME_AMPLITUDE)

    /** Plays [notes]; returns the duration in ms, or 0 when the device refused to play. */
    fun play(notes: List<ToneSynth.Note>, amplitude: Double): Double {
        stop()
        val pcm = ToneSynth.sequence(notes, amplitude)
        val durationMs = ToneSynth.durationMs(notes)
        return try {
            val t = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(ToneSynth.SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(pcm.size * 2)
                .build()
            val written = t.write(pcm, 0, pcm.size)
            if (written <= 0) {
                t.release()
                return 0.0
            }
            t.play()
            track = t
            val task = Runnable { stop() }
            releaseTask = task
            handler.postDelayed(task, durationMs.toLong() + 150L)
            durationMs
        } catch (e: Exception) {
            Log.w(TAG, "Tone playback failed", e)
            0.0
        }
    }

    fun stop() {
        releaseTask?.let { handler.removeCallbacks(it) }
        releaseTask = null
        track?.let {
            try {
                it.stop()
            } catch (ignored: IllegalStateException) {
            }
            it.release()
        }
        track = null
    }

    private companion object {
        const val TAG = "TonePlayer"
        const val REFERENCE_AMPLITUDE = 0.6
        /** Subtle: chimes should be heard, not startle. */
        const val CHIME_AMPLITUDE = 0.25
    }
}
