package com.drumtuner.app.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drumtuner.app.TunerViewModel
import com.drumtuner.app.dsp.PitchMath
import com.drumtuner.app.dsp.SnareWire
import com.drumtuner.app.dsp.WireReading
import com.drumtuner.app.dsp.WireZone
import com.drumtuner.app.session.SessionState
import com.drumtuner.app.session.SoundcheckMode
import com.drumtuner.app.tuning.Shell
import com.drumtuner.app.ui.components.SectionCard
import com.drumtuner.app.ui.components.SegmentedRow
import com.drumtuner.app.ui.components.SmallButton
import com.drumtuner.app.ui.components.fmt1
import com.drumtuner.app.ui.components.fmtMs
import com.drumtuner.app.ui.theme.LocalStagePalette
import com.drumtuner.app.ui.theme.StagePalette
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

@Composable
fun SoundcheckScreen(vm: TunerViewModel, state: SessionState) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SegmentedRow(
            options = SoundcheckMode.values().map { it.label },
            selectedIndex = state.soundcheckMode.ordinal,
            onSelect = { vm.act { selectSoundcheckMode(SoundcheckMode.values()[it]) } },
        )
        when (state.soundcheckMode) {
            SoundcheckMode.WIRES -> WirePanel(state)
            SoundcheckMode.LINE_CHECK -> LineCheckPanel(vm, state)
        }
    }
}

private fun zoneColor(zone: WireZone, p: StagePalette): Color = when (zone) {
    WireZone.RATTLY -> p.near
    WireZone.CRISP -> p.inTune
    WireZone.CHOKED -> p.far
}

@Composable
private fun WirePanel(state: SessionState) {
    val p = LocalStagePalette.current
    SectionCard("Snare Wire Tension Meter") {
        Text("Engage the snares and hit the centre of ${state.wireShell.label} once.", color = p.textSecondary, fontSize = 13.sp)
        WireGauge(state.wire)
        val w = state.wire
        Text(
            text = w?.zone?.label ?: "Waiting for a hit…",
            modifier = Modifier.fillMaxWidth(),
            textAlign = TextAlign.Center,
            fontSize = 26.sp,
            fontWeight = FontWeight.Black,
            color = w?.let { zoneColor(it.zone, p) } ?: p.inactive,
        )
        if (w != null) {
            val pitch = state.wirePitchHz
            Text(
                "Sizzle ratio ${fmt1(w.ratioDb)} dB (3–8 kHz vs 150–450 Hz)" +
                    (pitch?.let { "  ·  pitch ${fmt1(it)} Hz ${PitchMath.reading(it)?.label ?: ""}" } ?: ""),
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center,
                color = p.textSecondary,
                fontSize = 13.sp,
            )
            Text(
                when (w.zone) {
                    WireZone.RATTLY -> "Wires too loose: tighten the strainer ¼ turn and hit again."
                    WireZone.CRISP -> "Sweet spot: crisp response without choking the drum."
                    WireZone.CHOKED -> "Wires too tight: back the strainer off ¼ turn."
                },
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center,
                color = p.textPrimary,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

/** Semicircular gauge: Rattly (left) → Crisp Sweet Spot → Choked (right). */
@Composable
private fun WireGauge(reading: WireReading?) {
    val p = LocalStagePalette.current
    val rattlyEnd = 1f - ((SnareWire.RATTLY_ABOVE_DB + 32.0) / 34.0).toFloat()
    val chokedStart = 1f - ((SnareWire.CHOKED_BELOW_DB + 32.0) / 34.0).toFloat()
    val needle = p.textPrimary
    val segments = listOf(
        Triple(0f, rattlyEnd, p.near),
        Triple(rattlyEnd, chokedStart, p.inTune),
        Triple(chokedStart, 1f, p.far),
    )
    Canvas(
        Modifier
            .fillMaxWidth()
            .aspectRatio(2f),
    ) {
        val stroke = 22.dp.toPx()
        val r = min(size.width / 2f, size.height) - stroke
        val c = Offset(size.width / 2f, size.height - stroke / 2f)
        val topLeft = Offset(c.x - r, c.y - r)
        val arcSize = Size(r * 2, r * 2)
        for ((from, to, color) in segments) {
            drawArc(
                color = color,
                startAngle = 180f + from * 180f,
                sweepAngle = (to - from) * 180f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = stroke, cap = StrokeCap.Butt),
            )
        }
        if (reading != null) {
            val x = 1f - reading.gaugePosition
            val angle = PI + x * PI
            val end = Offset(c.x + (r * 0.92f) * cos(angle).toFloat(), c.y + (r * 0.92f) * sin(angle).toFloat())
            drawLine(color = needle, start = c, end = end, strokeWidth = 5.dp.toPx(), cap = StrokeCap.Round)
        }
        drawCircle(color = needle, radius = 8.dp.toPx(), center = c)
    }
    Row(Modifier.fillMaxWidth()) {
        Text("Rattly", color = p.near, fontSize = 12.sp, modifier = Modifier.weight(1f))
        Text("Crisp Sweet Spot", color = p.inTune, fontSize = 12.sp, modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
        Text("Choked", color = p.far, fontSize = 12.sp, modifier = Modifier.weight(1f), textAlign = TextAlign.End)
    }
}

@Composable
private fun LineCheckPanel(vm: TunerViewModel, state: SessionState) {
    val p = LocalStagePalette.current
    SectionCard("60-Second Line Check") {
        Text(
            "Hit each drum once in the centre. Pitch is compared with the saved reference (or the key target), sustain with the saved reference.",
            color = p.textSecondary,
            fontSize = 13.sp,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(
                onClick = { vm.act { startLineCheck() } },
                colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent),
            ) {
                Text(if (state.lineCheck.isEmpty() && state.lineCheckShellId == null) "Start" else "Restart")
            }
            SmallButton("Save as reference", onClick = { vm.act { saveLineCheckAsReference() } }, enabled = state.lineCheck.isNotEmpty())
        }
        state.message?.let { Text(it, color = p.accent, fontWeight = FontWeight.SemiBold) }
        state.enabledShells.forEach { shell -> LineCheckRow(vm, state, shell) }
        SmallButton("Clear saved references", onClick = { vm.act { clearReferences() } })
    }
}

@Composable
private fun LineCheckRow(vm: TunerViewModel, state: SessionState, shell: Shell) {
    val p = LocalStagePalette.current
    val active = state.lineCheckShellId == shell.id
    val entry = state.lineCheck[shell.id]
    val ref = vm.lineCheckReferenceHz(shell.id, state)
    val refDecay = shell.refDecayMs
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(if (active) p.accentContainer else p.well)
            .clickable { vm.act { selectLineCheckShell(shell.id) } }
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(shell.label, color = p.textPrimary, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            if (active) Text("◀ HIT NOW", color = p.accent, fontWeight = FontWeight.Black)
        }
        val pitch = entry?.pitchHz
        val pitchText = when {
            pitch == null -> "Pitch: —"
            ref == null -> "Pitch: ${fmt1(pitch)} Hz"
            else -> {
                val cents = PitchMath.centsBetween(pitch, ref).roundToInt()
                val tag = if (abs(cents) <= 15) "✓" else if (cents < 0) "flat" else "sharp"
                "Pitch: ${fmt1(pitch)} Hz vs ${fmt1(ref)} Hz  (${if (cents >= 0) "+" else ""}$cents¢ $tag)"
            }
        }
        val pitchColor = when {
            pitch == null || ref == null -> p.textSecondary
            abs(PitchMath.centsBetween(pitch, ref)) <= 15 -> p.inTune
            abs(PitchMath.centsBetween(pitch, ref)) <= 50 -> p.near
            else -> p.far
        }
        Text(pitchText, color = pitchColor, fontSize = 14.sp)
        val decay = entry?.decayMs
        val sustainText = when {
            decay == null -> "Sustain: —"
            refDecay == null -> "Sustain: ${fmtMs(decay)}"
            else -> {
                val pct = ((decay / refDecay - 1.0) * 100).roundToInt()
                "Sustain: ${fmtMs(decay)} vs ${fmtMs(refDecay)}  (${if (pct >= 0) "+" else ""}$pct%)"
            }
        }
        val sustainColor = if (decay != null && refDecay != null && decay < refDecay * 0.65) p.far else p.textSecondary
        Text(sustainText, color = sustainColor, fontSize = 14.sp)
    }
}
