package com.drumtuner.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drumtuner.app.TunerViewModel
import com.drumtuner.app.session.InputProfile
import com.drumtuner.app.session.Readout
import com.drumtuner.app.session.SessionState
import com.drumtuner.app.session.Severity
import com.drumtuner.app.session.TuneStatus
import com.drumtuner.app.session.TuningMode
import com.drumtuner.app.tuning.HeadSide
import com.drumtuner.app.ui.components.Badge
import com.drumtuner.app.ui.components.InfoPill
import com.drumtuner.app.ui.components.LevelMeter
import com.drumtuner.app.ui.components.LugRadar
import com.drumtuner.app.ui.components.LugVisual
import com.drumtuner.app.ui.components.SegmentedRow
import com.drumtuner.app.ui.components.SmallButton
import com.drumtuner.app.ui.components.fmt1
import com.drumtuner.app.ui.components.fmtMs
import com.drumtuner.app.ui.components.fmtSigned1
import com.drumtuner.app.ui.theme.LocalStagePalette
import com.drumtuner.app.ui.theme.StagePalette
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.roundToInt

/**
 * Tuner tab. Phones: one column that never scrolls — the radar takes whatever height is left.
 * Width ≥ 600 dp (landscape phones, tablets): radar on the left, controls on the right.
 */
@Composable
fun TunerScreen(
    vm: TunerViewModel,
    state: SessionState,
    inputLevelDb: StateFlow<Float>,
    sourceLabel: String,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (maxWidth >= 600.dp) {
            Row(
                Modifier
                    .fillMaxSize()
                    .padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    RadarArea(vm, state, Modifier.weight(1f).fillMaxWidth())
                    StatusLines(vm, state)
                }
                Column(
                    Modifier
                        .width(380.dp)
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ModeAndDrumControls(vm, state)
                    ReferenceLine(state)
                    ResetRow(vm, state)
                    ThresholdControls(vm, state, inputLevelDb, sourceLabel)
                }
            }
        } else {
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                ModeAndDrumControls(vm, state)
                ReferenceLine(state)
                RadarArea(vm, state, Modifier.weight(1f).fillMaxWidth())
                StatusLines(vm, state)
                ResetRow(vm, state)
                ThresholdControls(vm, state, inputLevelDb, sourceLabel)
            }
        }
    }
}

@Composable
private fun ModeAndDrumControls(vm: TunerViewModel, state: SessionState) {
    val p = LocalStagePalette.current
    SegmentedRow(
        options = listOf("A · Relative (Lug 1)", "B · Kit & Key Target"),
        selectedIndex = state.mode.ordinal,
        onSelect = { vm.act { selectMode(TuningMode.values()[it]) } },
        compact = true,
    )
    val shells = state.kit.shells
    val selectedIndex = shells.indexOfFirst { it.id == state.selectedShell.id }.coerceAtLeast(0)
    ScrollableTabRow(
        selectedTabIndex = selectedIndex,
        edgePadding = 0.dp,
        containerColor = p.background,
        contentColor = p.textPrimary,
        divider = {},
    ) {
        shells.forEach { shell ->
            val selected = shell.id == state.selectedShell.id
            Tab(
                selected = selected,
                onClick = { vm.act { selectShell(shell.id) } },
                text = {
                    Text(
                        shell.label,
                        fontSize = 14.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                        color = if (!shell.enabled) p.inactive else if (selected) p.textPrimary else p.textSecondary,
                        maxLines = 1,
                    )
                },
            )
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SegmentedRow(
            options = HeadSide.values().map { it.label },
            selectedIndex = state.side.ordinal,
            onSelect = { vm.act { selectSide(HeadSide.values()[it]) } },
            modifier = Modifier.weight(1f),
            compact = true,
        )
        // Read-only: the lug count is edited on the Kit & Key tab so a stray tap can't wipe a head
        InfoPill("${state.currentHead.lugCount} LUGS")
    }
}

@Composable
private fun ReferenceLine(state: SessionState) {
    val p = LocalStagePalette.current
    val head = state.currentHead
    val target = state.targets[state.selectedShell.id]
    val text = when (state.mode) {
        TuningMode.RELATIVE -> head.lug(1).lockedHz?.let { "Baseline: Lug 1 = ${fmt1(it)} Hz" }
            ?: "Hit Lug 1 to set the 0.0 Hz baseline"
        TuningMode.TARGET -> if (target != null) {
            "Target ${target.noteName} (${fmt1(target.fundamentalHz)} Hz) · ${if (state.side == HeadSide.BATTER) "batter" else "reso"} lug ${fmt1(target.lugTarget(state.side))} Hz"
        } else {
            "${state.selectedShell.label} is disabled in the kit — using Lug 1 baseline"
        }
    }
    Text(text, color = p.textSecondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun RadarArea(vm: TunerViewModel, state: SessionState, modifier: Modifier) {
    val p = LocalStagePalette.current
    val head = state.currentHead
    val readout = vm.readout(state)
    val dead = vm.deadLugs(state)
    LugRadar(
        lugCount = head.lugCount,
        activeLug = head.activeLug,
        lugVisual = { n -> lugVisual(vm.lugReadout(n, state), p) },
        deadLugs = dead.toSet(),
        onLugTap = { n -> vm.act { tapLug(n) } },
        modifier = modifier,
    ) { diameter ->
        CenterReadout(readout, diameter)
    }
}

@Composable
private fun StatusLines(vm: TunerViewModel, state: SessionState) {
    val p = LocalStagePalette.current
    val head = state.currentHead
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = state.message ?: "Tap ~1\" in from Lug ${head.activeLug}. Mute the other head.",
            textAlign = TextAlign.Center,
            color = p.accent,
            fontWeight = FontWeight.SemiBold,
            fontSize = 13.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        val diag = vm.diagnosticLine(state)
        if (diag != null) {
            Text(diag, color = p.textSecondary, fontSize = 11.sp, maxLines = 1)
        }
    }
    val dead = vm.deadLugs(state)
    if (dead.isNotEmpty()) {
        Badge("⚠ Dead head: lug ${dead.joinToString(", ")} sustain >35% below median — check dents/seating", p.far, maxLines = 2)
    }
    val buzz = state.targets[state.selectedShell.id]?.buzzWarning
    if (state.mode == TuningMode.TARGET && buzz != null) {
        Badge("⚠ Buzz: ${buzz.targetKind} ${fmt1(buzz.distanceHz)} Hz from ${buzz.conflictLabel} — nudge on Kit & Key", p.near, maxLines = 1)
    }
}

@Composable
private fun ResetRow(vm: TunerViewModel, state: SessionState) {
    val p = LocalStagePalette.current
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SmallButton("Reset Head", onClick = { vm.act { resetHead() } })
        val toneHz = vm.targetToneHz(state)
        if (toneHz != null) {
            SmallButton("▶ Target ${fmt1(toneHz)} Hz", onClick = { vm.playTargetTone() })
        }
        Spacer(Modifier.weight(1f))
        vm.savedAgeLabel(state)?.let { Text(it, color = p.textSecondary, fontSize = 11.sp, maxLines = 1) }
    }
}

@Composable
private fun ThresholdControls(vm: TunerViewModel, state: SessionState, inputLevelDb: StateFlow<Float>, sourceLabel: String) {
    val p = LocalStagePalette.current
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Trigger ${state.thresholdDb.roundToInt()} dBFS", color = p.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        SmallButton("Auto", onClick = { vm.act { autoThreshold() } })
        Spacer(Modifier.weight(1f))
        val room = state.noiseFloorDb?.let { "room ${it.roundToInt()} dB" } ?: ""
        Text(
            listOf(room, sourceLabel).filter { it.isNotBlank() }.joinToString(" · "),
            color = p.textSecondary,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
    SegmentedRow(
        options = InputProfile.values().map { it.label },
        selectedIndex = state.inputProfile.ordinal,
        onSelect = { vm.act { setInputProfile(InputProfile.values()[it]) } },
        compact = true,
    )
    Box {
        Column {
            LiveLevelMeter(inputLevelDb, state.thresholdDb)
            Slider(
                value = state.thresholdDb,
                onValueChange = { vm.setThreshold(it) },
                valueRange = -60f..0f,
                colors = SliderDefaults.colors(
                    thumbColor = p.accent,
                    activeTrackColor = p.accent,
                    inactiveTrackColor = p.well,
                ),
            )
        }
    }
}

/** Collects the fast-changing input level here so only the meter recomposes ~43×/s. */
@Composable
private fun LiveLevelMeter(level: StateFlow<Float>, thresholdDb: Float) {
    val db by level.collectAsState()
    LevelMeter(levelDb = db, thresholdDb = thresholdDb, modifier = Modifier.padding(top = 4.dp))
}

private fun lugVisual(r: Readout, p: StagePalette): LugVisual {
    val color = when {
        r.displayHz == null -> p.inactive
        r.status == TuneStatus.BASELINE -> p.baseline
        else -> p.severity(r.severity)
    }
    val delta = r.deltaHz
    val label = when {
        r.displayHz == null -> null
        r.status == TuneStatus.BASELINE -> "0.0"
        delta != null -> fmtSigned1(delta)
        else -> null
    }
    return LugVisual(color, label)
}

/** Centre readout; text sizes scale with the radar so it fits on small screens. */
@Composable
private fun CenterReadout(r: Readout, diameter: Dp) {
    val p = LocalStagePalette.current
    val d = diameter.value
    fun sz(f: Float, max: Float) = (d * f).coerceIn(9f, max).sp
    val color = if (r.displayHz == null) p.inactive else when (r.status) {
        TuneStatus.BASELINE -> p.baseline
        else -> p.severity(r.severity)
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text("LUG ${r.lug}", color = p.textSecondary, fontSize = sz(0.042f, 12f), fontWeight = FontWeight.Bold)
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = r.displayHz?.let { fmt1(it) } ?: "---.-",
                fontSize = sz(0.15f, 44f),
                fontWeight = FontWeight.Black,
                color = p.textPrimary,
                maxLines = 1,
            )
            Text(" Hz", fontSize = sz(0.055f, 16f), color = p.textSecondary, modifier = Modifier.padding(bottom = 6.dp))
        }
        val delta = r.deltaHz
        Text(
            text = when {
                delta != null -> "${fmtSigned1(delta)} Hz"
                r.status == TuneStatus.BASELINE -> "0.0 Hz"
                else -> " "
            },
            fontSize = sz(0.068f, 20f),
            fontWeight = FontWeight.Bold,
            color = color,
        )
        Text(
            text = r.prompt,
            fontSize = sz(0.062f, 18f),
            fontWeight = FontWeight.Black,
            color = if (r.severity == Severity.NEUTRAL) p.textSecondary else color,
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
        Text(
            text = listOfNotNull(r.noteLabel, r.decayMs?.let { fmtMs(it) }).joinToString("  ·  ").ifEmpty { " " },
            fontSize = sz(0.045f, 13f),
            color = p.textSecondary,
            maxLines = 1,
        )
        Text(r.dots, fontSize = sz(0.05f, 16f), color = p.accent)
    }
}
