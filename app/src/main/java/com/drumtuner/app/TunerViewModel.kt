package com.drumtuner.app

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.drumtuner.app.audio.AudioTunerEngine
import com.drumtuner.app.audio.EngineEvent
import com.drumtuner.app.audio.TonePlayer
import com.drumtuner.app.data.KitProfile
import com.drumtuner.app.data.KitRepository
import com.drumtuner.app.session.AppTheme
import com.drumtuner.app.session.HeadKey
import com.drumtuner.app.session.HeadState
import com.drumtuner.app.session.InputProfile
import com.drumtuner.app.session.Readout
import com.drumtuner.app.session.SessionState
import com.drumtuner.app.session.SoundCue
import com.drumtuner.app.session.TunerSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Thin Android wrapper around [TunerSession]: wires the audio engine's events in, republishes
 * state for Compose, plays tones/chimes, persists kits, preferences and head measurements,
 * and handles SAF import/export. All session access happens on the main thread.
 */
class TunerViewModel(app: Application) : AndroidViewModel(app) {

    private val repo = KitRepository(app)
    private val engine = AudioTunerEngine(app)
    private val tones = TonePlayer()
    private val session = TunerSession(repo.loadKits(), repo.activeKitId(), repo.loadHeadsJson())

    private val _state = MutableStateFlow(session.state)
    val state: StateFlow<SessionState> = _state.asStateFlow()

    val inputLevelDb: StateFlow<Float> = engine.inputLevelDb
    val listening: StateFlow<Boolean> = engine.running
    val sourceLabel: StateFlow<String> = engine.sourceLabel

    // What has already been written to storage, to avoid redundant writes
    private var savedKits: List<KitProfile>? = null
    private var savedActiveId: String? = null
    private var savedHeads: Map<HeadKey, HeadState>? = null
    private var savedHeadsKitId: String? = null
    private var savedThreshold: Float? = null
    private var savedTheme: AppTheme? = null
    private var savedChimes: Boolean? = null
    private var savedProfile: InputProfile? = null

    init {
        session.setThreshold(repo.loadThreshold(-30f))
        repo.loadTheme()?.let { name -> AppTheme.values().firstOrNull { it.name == name } }?.let { session.setTheme(it) }
        session.setChimesEnabled(repo.loadChimesEnabled())
        repo.loadInputProfile()?.let { name -> InputProfile.values().firstOrNull { it.name == name } }?.let { session.setInputProfile(it) }
        // Nothing to write back right after loading
        savedHeads = session.state.heads
        savedHeadsKitId = session.state.activeKitId
        publish()

        viewModelScope.launch {
            engine.events.collect { event ->
                when (event) {
                    is EngineEvent.Hit -> session.onHit(
                        event.id, event.frequencyHz, event.sizzleRatio, event.secondaryPeakHz, event.detectedFundamentalHz,
                    )
                    is EngineEvent.Decay -> session.onDecay(event.id, event.decayMs)
                }
                publish()
            }
        }
        viewModelScope.launch {
            engine.noiseFloorDb.collect { db ->
                val before = session.state
                session.setNoiseFloor(db)
                if (session.state !== before) publish()
            }
        }
    }

    private fun publish() {
        val s = session.state
        _state.value = s
        engine.searchSpec = session.searchSpec(s)
        engine.thresholdDb = s.thresholdDb.toDouble()
        engine.onsetJumpDb = s.inputProfile.onsetJumpDb

        for (cue in session.drainCues()) {
            val ms = when (cue) {
                SoundCue.LUG_LOCK -> tones.playLockChime()
                SoundCue.HEAD_COMPLETE -> tones.playHeadCompleteChime()
            }
            if (ms > 0) engine.suppressInput(ms)
        }
        persist(s)
    }

    private fun persist(s: SessionState) {
        if (s.kits != savedKits || s.activeKitId != savedActiveId) {
            repo.save(s.kits, s.activeKitId)
            savedKits = s.kits
            savedActiveId = s.activeKitId
        }
        if (s.heads != savedHeads || s.activeKitId != savedHeadsKitId) {
            repo.saveHeadsJson(session.exportHeadsJson())
            savedHeads = s.heads
            savedHeadsKitId = s.activeKitId
        }
        if (s.thresholdDb != savedThreshold) {
            repo.saveThreshold(s.thresholdDb)
            savedThreshold = s.thresholdDb
        }
        if (s.theme != savedTheme) {
            repo.saveTheme(s.theme.name)
            savedTheme = s.theme
        }
        if (s.chimesEnabled != savedChimes) {
            repo.saveChimesEnabled(s.chimesEnabled)
            savedChimes = s.chimesEnabled
        }
        if (s.inputProfile != savedProfile) {
            repo.saveInputProfile(s.inputProfile.name)
            savedProfile = s.inputProfile
        }
    }

    /** Runs a session action and republishes. */
    fun act(action: TunerSession.() -> Unit) {
        session.action()
        publish()
    }

    fun setThreshold(db: Float) = act { setThreshold(db) }

    /** Plays a 1.2 s reference sine and keeps the microphone from hearing it as a hit. */
    fun playTone(frequencyHz: Double) {
        val ms = tones.playReference(frequencyHz)
        if (ms > 0) engine.suppressInput(ms)
    }

    /** "Play Target Tone" on the Tuner tab (Mode B): the active head's target lug frequency. */
    fun playTargetTone() {
        session.targetToneHz()?.let { playTone(it) }
    }

    // Derived values for the UI (pure functions of the given state)
    fun readout(s: SessionState): Readout = session.readout(s)
    fun lugReadout(lug: Int, s: SessionState): Readout = session.lugReadout(lug, s)
    fun deadLugs(s: SessionState): List<Int> = session.deadLugs(s)
    fun referenceHz(s: SessionState): Double? = session.referenceHz(s)
    fun targetToneHz(s: SessionState): Double? = session.targetToneHz(s)
    fun diagnosticLine(s: SessionState): String? = session.diagnosticLine(s)
    fun savedAgeLabel(s: SessionState): String? = session.savedAgeLabel(s)
    fun lineCheckReferenceHz(shellId: String, s: SessionState): Double? = session.lineCheckReferenceHz(shellId, s)

    fun startListening(): Boolean {
        val ok = engine.start()
        if (!ok) act { showMessage("Microphone unavailable — is another app recording?") }
        return ok
    }

    fun stopListening() {
        engine.stop()
        tones.stop()
    }

    fun exportTo(uri: Uri) {
        val json = session.exportJson()
        val resolver = getApplication<Application>().contentResolver
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                try {
                    val out = try {
                        resolver.openOutputStream(uri, "wt")
                    } catch (e: Exception) {
                        resolver.openOutputStream(uri)
                    }
                    out?.use { it.write(json.toByteArray(Charsets.UTF_8)) } != null
                } catch (e: Exception) {
                    false
                }
            }
            act { showMessage(if (ok) "Exported ${state.kits.size} kit(s)" else "Export failed") }
        }
    }

    fun importFrom(uri: Uri) {
        val resolver = getApplication<Application>().contentResolver
        viewModelScope.launch {
            val text = withContext(Dispatchers.IO) {
                try {
                    resolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
                } catch (e: Exception) {
                    null
                }
            }
            act {
                if (text == null) {
                    showMessage("Could not read file")
                } else {
                    val count = try {
                        importJson(text)
                    } catch (e: Exception) {
                        -1
                    }
                    when {
                        count < 0 -> showMessage("Not a valid DrumTuner kit file")
                        count == 0 -> showMessage("No kits found in file")
                    }
                }
            }
        }
    }

    override fun onCleared() {
        engine.stop()
        tones.stop()
        super.onCleared()
    }
}
