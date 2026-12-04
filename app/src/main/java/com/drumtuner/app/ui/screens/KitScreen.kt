package com.drumtuner.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drumtuner.app.TunerViewModel
import com.drumtuner.app.session.CalibrationStep
import com.drumtuner.app.session.SessionState
import com.drumtuner.app.tuning.BandKey
import com.drumtuner.app.tuning.DrumAcoustics
import com.drumtuner.app.tuning.DrumRole
import com.drumtuner.app.tuning.DrumTarget
import com.drumtuner.app.tuning.HeadPly
import com.drumtuner.app.tuning.Shell
import com.drumtuner.app.tuning.StarPattern
import com.drumtuner.app.tuning.TuningStyle
import com.drumtuner.app.ui.components.Badge
import com.drumtuner.app.ui.components.ConfirmDialog
import com.drumtuner.app.ui.components.HzEntryDialog
import com.drumtuner.app.ui.components.LevelMeter
import com.drumtuner.app.ui.components.SectionCard
import com.drumtuner.app.ui.components.SegmentedRow
import com.drumtuner.app.ui.components.SmallButton
import com.drumtuner.app.ui.components.Stepper
import com.drumtuner.app.ui.components.TextEntryDialog
import com.drumtuner.app.ui.components.fmt1
import com.drumtuner.app.ui.components.fmtSigned1
import com.drumtuner.app.ui.theme.LocalStagePalette
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale

private fun sizeText(v: Double): String = if (v == Math.rint(v)) "${v.toInt()}\"" else "${fmt1(v)}\""

private sealed interface KitDialog {
    data class Rename(val shell: Shell) : KitDialog
    data class Delete(val shell: Shell) : KitDialog
    data class TargetHz(val target: DrumTarget) : KitDialog
}

@Composable
fun KitScreen(vm: TunerViewModel, state: SessionState, inputLevelDb: StateFlow<Float>) {
    val p = LocalStagePalette.current
    val kit = state.kit
    var dialog by remember { mutableStateOf<KitDialog?>(null) }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Kit: ${kit.name}", color = p.textPrimary, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        if (state.calibration == null) {
            state.message?.let { Text(it, color = p.accent, fontWeight = FontWeight.SemiBold, fontSize = 13.sp) }
        }

        SectionCard("Band key & tuning style") {
            KeyPicker(selected = kit.key, onSelect = { k -> vm.act { setKey(k) } })
            SegmentedRow(
                options = TuningStyle.values().map { it.label },
                selectedIndex = kit.style.ordinal,
                onSelect = { vm.act { setStyle(TuningStyle.values()[it]) } },
            )
            Text(
                when (kit.style) {
                    TuningStyle.PUNCHY -> "Resonant lugs +12% above batter: punchy attack, controlled pitch drop."
                    TuningStyle.MAX_SUSTAIN -> "Resonant = batter: longest, most open sustain."
                },
                color = p.textSecondary,
                fontSize = 13.sp,
            )
        }

        SectionCard("Targets in ${kit.key.label}") {
            val targets = state.targets
            if (targets.isEmpty()) Text("Enable at least one drum below.", color = p.textSecondary)
            kit.shells.forEach { shell ->
                val t = targets[shell.id]
                if (t != null) {
                    TargetRow(
                        t = t,
                        shell = shell,
                        onNudge = { d -> vm.act { nudge(shell.id, d) } },
                        onReset = { vm.act { resetNudge(shell.id) } },
                        onEditHz = { dialog = KitDialog.TargetHz(t) },
                        onPlay = { vm.playTone(t.fundamentalHz) },
                    )
                    HorizontalDivider(color = p.border)
                }
            }
            Text(
                "Tap a target Hz to type an exact pitch. Lug targets = f01 × the shell's f11/f01 ratio (1.593 in theory, or its calibrated value). Toms chain down by major 3rds / perfect 4ths from the smallest.",
                color = p.textSecondary,
                fontSize = 12.sp,
            )
        }

        kit.shells.forEachIndexed { index, shell ->
            ShellEditor(
                shell = shell,
                isFirst = index == 0,
                isLast = index == kit.shells.lastIndex,
                state = state,
                inputLevelDb = inputLevelDb,
                onChange = { transform -> vm.act { updateShell(shell.id, transform) } },
                onMove = { delta -> vm.act { moveShell(shell.id, delta) } },
                onRename = { dialog = KitDialog.Rename(shell) },
                onDelete = { dialog = KitDialog.Delete(shell) },
                onCalibrate = { vm.act { startCalibration(shell.id) } },
                onCancelCalibration = { vm.act { cancelCalibration() } },
                onResetRatio = { vm.act { resetCalibratedRatio(shell.id) } },
            )
        }

        AddDrumButton(onAdd = { role -> vm.act { addShell(role) } })
        Spacer(Modifier.height(12.dp))
    }

    when (val d = dialog) {
        null -> Unit
        is KitDialog.Rename -> TextEntryDialog(
            title = "Rename drum",
            label = "Name",
            initial = d.shell.label,
            maxLength = 30,
            onConfirm = { name -> vm.act { renameShell(d.shell.id, name) }; dialog = null },
            onDismiss = { dialog = null },
        )
        is KitDialog.Delete -> ConfirmDialog(
            title = "Delete ${d.shell.label}?",
            text = if (kit.shells.size <= 1) "A kit needs at least one drum." else "Its measurements and calibration are removed from this kit.",
            confirmLabel = "Delete",
            onConfirm = { vm.act { deleteShell(d.shell.id) }; dialog = null },
            onDismiss = { dialog = null },
        )
        is KitDialog.TargetHz -> HzEntryDialog(
            title = "${d.target.label}: target pitch",
            hint = "Key note ${d.target.noteName} = ${fmt1(d.target.baseNoteHz)} Hz. The difference is stored as the drum's nudge.",
            initialHz = d.target.fundamentalHz,
            onConfirm = { hz -> vm.act { setTargetFundamental(d.target.shellId, hz) }; dialog = null },
            onDismiss = { dialog = null },
        )
    }
}

@Composable
private fun KeyPicker(selected: BandKey, onSelect: (BandKey) -> Unit) {
    val p = LocalStagePalette.current
    var expanded by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Band key", color = p.textSecondary, modifier = Modifier.weight(1f))
        Box {
            SmallButton("${selected.label}  ▾", onClick = { expanded = true })
            DropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false },
                modifier = Modifier.background(p.surface),
            ) {
                BandKey.values().forEach { key ->
                    DropdownMenuItem(
                        text = { Text(key.label, color = p.textPrimary, fontWeight = if (key == selected) FontWeight.Bold else FontWeight.Normal) },
                        onClick = {
                            expanded = false
                            onSelect(key)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun TargetRow(
    t: DrumTarget,
    shell: Shell,
    onNudge: (Double) -> Unit,
    onReset: () -> Unit,
    onEditHz: () -> Unit,
    onPlay: () -> Unit,
) {
    val p = LocalStagePalette.current
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "${t.label} ${shell.sizeLabel}",
                color = p.textPrimary,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                "${t.noteName}  ${fmt1(t.fundamentalHz)} Hz ✎" + (t.intervalFromAbove?.let { "  ($it)" } ?: ""),
                color = p.accent,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(onClick = onEditHz)
                    .padding(horizontal = 4.dp, vertical = 2.dp),
            )
        }
        val ratioNote = if (shell.calibratedRatio != null) "calibrated ratio ${String.format(Locale.US, "%.3f", t.f11Ratio)}" else "ratio ${String.format(Locale.US, "%.3f", t.f11Ratio)}"
        Text(
            "Batter lug ${fmt1(t.batterLugHz)} · Reso lug ${fmt1(t.resonantLugHz)} Hz · $ratioNote",
            color = p.textSecondary,
            fontSize = 12.sp,
        )
        val w = t.buzzWarning
        if (w != null) {
            Badge("⚠ Buzz risk: ${w.targetKind} ${fmt1(w.distanceHz)} Hz from ${w.conflictLabel} (${fmt1(w.conflictHz)} Hz)", p.near)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            SmallButton("−6 Hz", onClick = { onNudge(-DrumAcoustics.NUDGE_STEP_HZ) })
            SmallButton("−1 Hz", onClick = { onNudge(-DrumAcoustics.FINE_STEP_HZ) })
            SmallButton("+1 Hz", onClick = { onNudge(DrumAcoustics.FINE_STEP_HZ) })
            SmallButton("+6 Hz", onClick = { onNudge(DrumAcoustics.NUDGE_STEP_HZ) })
            SmallButton("▶", onClick = onPlay)
        }
        if (shell.nudgeHz != 0.0) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Nudge ${fmtSigned1(shell.nudgeHz)} Hz", color = p.textSecondary, fontSize = 12.sp)
                TextButton(onClick = onReset) { Text("Reset", color = p.accent, fontSize = 12.sp) }
            }
        }
    }
}

@Composable
private fun ShellEditor(
    shell: Shell,
    isFirst: Boolean,
    isLast: Boolean,
    state: SessionState,
    inputLevelDb: StateFlow<Float>,
    onChange: ((Shell) -> Shell) -> Unit,
    onMove: (Int) -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onCalibrate: () -> Unit,
    onCancelCalibration: () -> Unit,
    onResetRatio: () -> Unit,
) {
    val p = LocalStagePalette.current
    val calibrating = state.calibration?.shellId == shell.id
    SectionCard(title = null, borderColor = if (calibrating) p.accent else null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    "${shell.label} ✎",
                    color = p.textPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.clickable(onClick = onRename),
                )
                Text("${shell.role.label} · ${shell.sizeLabel}", color = p.textSecondary, fontSize = 12.sp)
            }
            GlyphButton("↑", enabled = !isFirst, onClick = { onMove(-1) })
            GlyphButton("↓", enabled = !isLast, onClick = { onMove(1) })
            GlyphButton("✕", color = p.far, onClick = onDelete)
            Switch(
                checked = shell.enabled,
                onCheckedChange = { on -> onChange { it.copy(enabled = on) } },
                colors = SwitchDefaults.colors(checkedTrackColor = p.accent, checkedThumbColor = p.onAccent),
            )
        }
        if (shell.enabled) {
            val limits = DrumAcoustics.diameterLimits(shell.role)
            Stepper(
                label = "Diameter",
                value = "${shell.diameterIn}\"",
                onMinus = { onChange { it.copy(diameterIn = (it.diameterIn - 1).coerceIn(limits.first, limits.last)) } },
                onPlus = { onChange { it.copy(diameterIn = (it.diameterIn + 1).coerceIn(limits.first, limits.last)) } },
            )
            Stepper(
                label = "Depth",
                value = sizeText(shell.depthIn),
                onMinus = { onChange { it.copy(depthIn = (it.depthIn - 0.5).coerceIn(3.0, 24.0)) } },
                onPlus = { onChange { it.copy(depthIn = (it.depthIn + 0.5).coerceIn(3.0, 24.0)) } },
            )
            Text("Batter head", color = p.textSecondary, fontSize = 13.sp)
            SegmentedRow(
                options = HeadPly.values().map { it.label },
                selectedIndex = shell.ply.ordinal,
                onSelect = { i -> onChange { it.copy(ply = HeadPly.values()[i]) } },
                compact = true,
            )
            Text("Lugs (changing this clears the drum's measurements)", color = p.textSecondary, fontSize = 13.sp)
            val counts = StarPattern.SUPPORTED_LUG_COUNTS
            SegmentedRow(
                options = counts.map { it.toString() },
                selectedIndex = counts.indexOf(shell.lugCount).coerceAtLeast(0),
                onSelect = { i -> onChange { it.copy(lugCount = counts[i]) } },
                compact = true,
            )
            if (calibrating) {
                CalibrationPanel(state, inputLevelDb, onCancelCalibration)
            } else {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val ratio = shell.calibratedRatio
                    Text(
                        if (ratio != null) "f11/f01 ${String.format(Locale.US, "%.3f", ratio)} (calibrated)"
                        else "f11/f01 ${String.format(Locale.US, "%.3f", shell.f11Ratio)} (theory)",
                        color = p.textSecondary,
                        fontSize = 12.sp,
                        modifier = Modifier.weight(1f),
                    )
                    if (ratio != null) SmallButton("Reset ratio", onClick = onResetRatio)
                    SmallButton("Calibrate", onClick = onCalibrate, enabled = state.calibration == null)
                }
            }
        }
    }
}

/** Compact 36 dp tap target with a single glyph (move up/down, delete). */
@Composable
private fun GlyphButton(glyph: String, onClick: () -> Unit, enabled: Boolean = true, color: androidx.compose.ui.graphics.Color? = null) {
    val p = LocalStagePalette.current
    Box(
        Modifier
            .size(36.dp)
            .clip(RoundedCornerShape(18.dp))
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(glyph, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = if (!enabled) p.inactive else (color ?: p.textPrimary))
    }
}

@Composable
private fun CalibrationPanel(state: SessionState, inputLevelDb: StateFlow<Float>, onCancel: () -> Unit) {
    val p = LocalStagePalette.current
    val cal = state.calibration ?: return
    val level by inputLevelDb.collectAsState()
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(p.accentContainer)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            "Calibrate shell · step ${if (cal.step == CalibrationStep.CENTRE) 1 else 2} of 2",
            color = p.textPrimary,
            fontWeight = FontWeight.Bold,
        )
        Text(state.message ?: "", color = p.accent, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
        Text(
            if (cal.step == CalibrationStep.CENTRE) "Mute the other head and hit the dead centre once."
            else "Now tap ~1\" in from any lug that is already in tune.",
            color = p.textSecondary,
            fontSize = 12.sp,
        )
        LevelMeter(levelDb = level, thresholdDb = state.thresholdDb)
        Row {
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onCancel) { Text("Cancel", color = p.far) }
        }
    }
}

@Composable
private fun AddDrumButton(onAdd: (DrumRole) -> Unit) {
    val p = LocalStagePalette.current
    var expanded by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth()) {
        Button(
            onClick = { expanded = true },
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent),
        ) { Text("+ Add Drum") }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.background(p.surface),
        ) {
            listOf(DrumRole.SNARE, DrumRole.TOM, DrumRole.FLOOR_TOM, DrumRole.KICK).forEach { role ->
                DropdownMenuItem(
                    text = { Text(role.label, color = p.textPrimary) },
                    onClick = {
                        expanded = false
                        onAdd(role)
                    },
                )
            }
        }
    }
}
