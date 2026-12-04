# DrumTuner

An offline, native Android drum-tuning app (Kotlin + Jetpack Compose). It listens to a tap near each lug, measures the **f11 overtone** to sub-0.2 Hz, and walks you around the head in a true star pattern until every lug matches.

* 100 % offline. The only permission is `RECORD_AUDIO`. No `INTERNET`, no accounts.
* No third-party audio libraries. The DSP is pure Kotlin: Hann window, 8192-point radix-2 FFT, parabolic peak interpolation, RMS decay envelope.
* The screen stays awake while tuning.

## Get the APK (no PC needed)

Every push to `main`/`master` builds the app in GitHub Actions:

1. Open the repo on GitHub, then tap **Actions** (in the mobile browser, use the ☰ / "…" menu if the tab is hidden).
2. Tap the latest **Build DrumTuner APK** run with a green ✓.
3. Scroll to **Artifacts** and tap **DrumTuner-debug-apk**. It downloads a `.zip`.
4. Open the zip and tap `app-debug.apk`. Allow "Install unknown apps" for your browser or file manager when Android asks.

To rebuild without pushing, go to **Actions → Build DrumTuner APK → Run workflow**.

## Features (v2)

| Tab | What it does |
|---|---|
| **Tuner** | Fits one portrait screen with no scrolling; at 600 dp or wider (landscape phones, tablets) it splits into two panes. Pick a drum from the kit's own list and choose Batter or Resonant. The lug count is shown as a read-only pill (`6 LUGS`). The lug radar shows each lug's ±Hz. The centre readout shows Hz, delta, TIGHTEN ↑ / IN TUNE ✓ / LOOSEN ↓, note + cents, sustain and hit dots, with an `f11 … · f01 …` line underneath. The tuner auto-advances along the star pattern. Also here: Reset Head (with "Saved Xm ago" when restored), ▶ Target tone (Mode B), the trigger threshold (−60…0 dBFS) with **Auto** (12 dB above room noise), and the Phone Mic / USB Mic / Piezo input profile. |
| **Kit & Key** | Any number of drums: add a Snare, Rack Tom, Floor Tom or Kick, then rename, reorder or delete them. Each drum has its size, head type and lug count. You also set the band key and style. Toms chain down by M3/P4 from smallest to largest. Every drum has −6/−1/+1/+6 Hz nudges, tap-to-type target Hz, a ▶ f01 tone, and **Calibrate** (2-tap f01 → f11 ratio). |
| **Soundcheck** | Snare Wire Tension Meter (Rattly → Crisp Sweet Spot → Choked) and a line check of every enabled drum against saved references. |
| **Presets** | Multiple kits stored locally. Export/import them as `.json` through the Android file picker (writes v2 and reads v1 backups). |

Header: **Graphite** (dark, default) / **Paper** (bright stage) theme toggle, and on the Tuner tab a 🔔 lock-chime toggle (880 Hz blip per locked lug, rising two-note chime on "Head complete"; the mic is ignored while a chime or tone plays).

### Tuning modes
* **A · Relative:** Lug 1 sets the 0.0 Hz baseline, and every other lug is compared with it.
* **B · Kit & Key Target:** every lug is compared with the calculated target for that drum and head.

## How the measurement works

1. **Capture:** `AudioRecord` at 44.1 kHz mono PCM16, using `UNPROCESSED` when the device reports support and `VOICE_RECOGNITION` otherwise. USB-C interfaces and wired/piezo inputs are preferred automatically when plugged in.
2. **Transient gate:** a hit triggers a capture once it crosses the threshold and rises at least 9 dB (13 dB in Piezo mode) above the recent level, so a drum that is still ringing doesn't retrigger. The first 25 ms of stick impact are skipped, 8,192 samples are captured, then there is a 400 ms cooldown.
3. **Pitch:** Hann window → FFT → the **top 3 peaks**, parabolically interpolated. `OvertoneSelector` uses membrane mode ratios to stop the fundamental (f11/f01 ≈ 1.53–1.66, within 18 dB) or the f21 overtone (f21/f11 ≈ 1.30–1.38) from hijacking the lug reading.
4. **Smart 2-to-3 hit filter:** if two hits agree within ±0.5 Hz, their average locks. Otherwise a third hit is requested and the median locks.
5. **Sustain:** the time for the 10 ms RMS envelope to fall 20 dB, extrapolated if it is interrupted.
6. **Targets:** f01 note chosen in key → lug target = f01 × the shell's ratio (calibrated, or 1.593 × ply factor), split between batter and resonant by tuning style.

Kits, preferences (`app_theme`, `chimesEnabled`, input profile, threshold) and head measurements (`heads_json`) are stored in SharedPreferences, so a tuning session survives the app being closed.

## Release APK

CI also builds `assembleRelease`. To get a **signed** release APK, add these repository secrets: `KEYSTORE_BASE64` (the base64 of your `.jks`), `KEYSTORE_PASSWORD`, `KEY_ALIAS` and `KEY_PASSWORD`. Without them the workflow uploads an unsigned `app-release-unsigned.apk` in the **DrumTuner-release-apk** artifact. Use the debug APK for direct installs.

## Project layout

```
app/src/main/java/com/drumtuner/app/
  dsp/        Fft, SpectrumAnalyzer (Hann + top-3 peaks), TransientGate, DecayTracker, SnareWire, PitchMath, ToneSynth
  tuning/     DrumModel (roles, bands), OvertoneSelector, HitMedianFilter, StarPattern, DrumAcoustics
  session/    TunerSession + HeadsJson: all app state logic in pure Kotlin (unit-tested)
  data/       KitProfile, KitJson (v2, reads v1) + MiniJson, KitRepository (SharedPreferences)
  audio/      AudioTunerEngine (AudioRecord thread), TonePlayer (AudioTrack), EngineEvent
  ui/         Compose screens, LugRadar canvas, stage theme
app/src/test/ 93 JUnit 4 tests: FFT, peak accuracy, f11/f01/f21 selection, gate timing,
              onset profiles, tone synthesis, decay, 2-of-3 median, star patterns, dynamic-kit
              acoustics, calibration, session flows, head persistence, KitJson v1→v2 migration
```

## Build stack

Gradle 8.7 (installed by the workflow, no wrapper jar), AGP 8.5.2, Kotlin 2.0.0 + Compose Compiler plugin, JDK 17, compileSdk/targetSdk 34, minSdk 26, Compose BOM 2024.06.00 (Material 3).

Local build: `gradle testDebugUnitTest assembleDebug assembleRelease`
