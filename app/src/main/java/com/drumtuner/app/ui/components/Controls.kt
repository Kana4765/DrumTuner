package com.drumtuner.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drumtuner.app.ui.theme.LocalStagePalette
import java.util.Locale
import kotlin.math.roundToInt

fun fmt1(v: Double): String = String.format(Locale.US, "%.1f", v)

fun fmtSigned1(v: Double): String = String.format(Locale.US, "%+.1f", v)

fun fmtMs(v: Double?): String = if (v == null) "— ms" else "${v.roundToInt()} ms"

/** A row of mutually exclusive options (stable replacement for experimental segmented buttons). */
@Composable
fun SegmentedRow(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val p = LocalStagePalette.current
    val shape = RoundedCornerShape(9.dp)
    Row(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(p.well)
            .border(1.dp, p.border, shape),
    ) {
        options.forEachIndexed { i, label ->
            val selected = i == selectedIndex
            Box(
                modifier = Modifier
                    .weight(1f)
                    .background(if (selected) p.accent else Color.Transparent)
                    .clickable { onSelect(i) }
                    .padding(vertical = if (compact) 6.dp else 9.dp, horizontal = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    color = if (selected) p.onAccent else p.textPrimary,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                    fontSize = if (compact) 12.sp else 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
fun SectionCard(
    title: String?,
    modifier: Modifier = Modifier,
    borderColor: Color? = null,
    content: @Composable () -> Unit,
) {
    val p = LocalStagePalette.current
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(p.surface)
            .border(1.dp, borderColor ?: p.border, shape)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (title != null) {
            Text(title, color = p.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        }
        content()
    }
}

/** Coloured pill badge, e.g. a warning. */
@Composable
fun Badge(text: String, color: Color, modifier: Modifier = Modifier, maxLines: Int = Int.MAX_VALUE) {
    Box(
        modifier
            .clip(RoundedCornerShape(8.dp))
            .background(color.copy(alpha = 0.14f))
            .border(1.dp, color, RoundedCornerShape(8.dp))
            .padding(horizontal = 10.dp, vertical = 5.dp),
    ) {
        Text(text, color = color, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
    }
}

/** Read-only information pill, e.g. "6 LUGS". */
@Composable
fun InfoPill(text: String, modifier: Modifier = Modifier) {
    val p = LocalStagePalette.current
    Box(
        modifier
            .clip(RoundedCornerShape(50))
            .background(p.well)
            .border(1.dp, p.border, RoundedCornerShape(50))
            .padding(horizontal = 12.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = p.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

/** Small outlined button for dense rows. */
@Composable
fun SmallButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val p = LocalStagePalette.current
    OutlinedButton(
        onClick = onClick,
        modifier = modifier.height(34.dp),
        enabled = enabled,
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = p.accent),
    ) {
        Text(text, fontSize = 13.sp, maxLines = 1)
    }
}

/** − value + stepper. */
@Composable
fun Stepper(
    label: String,
    value: String,
    onMinus: () -> Unit,
    onPlus: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = LocalStagePalette.current
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), color = p.textSecondary)
        SmallButton("−", onMinus)
        Text(value, Modifier.width(64.dp), color = p.textPrimary, textAlign = TextAlign.Center, fontWeight = FontWeight.Bold)
        SmallButton("+", onPlus)
    }
}

/** Horizontal input meter with the trigger-threshold marker (range −70…0 dBFS). */
@Composable
fun LevelMeter(levelDb: Float, thresholdDb: Float, modifier: Modifier = Modifier) {
    val p = LocalStagePalette.current
    val track = p.well
    val below = p.baseline
    val above = p.inTune
    val marker = p.textPrimary
    Canvas(
        modifier
            .fillMaxWidth()
            .height(8.dp),
    ) {
        val minDb = -70f
        val maxDb = 0f
        val frac = ((levelDb - minDb) / (maxDb - minDb)).coerceIn(0f, 1f)
        val thr = ((thresholdDb - minDb) / (maxDb - minDb)).coerceIn(0f, 1f)
        val radius = CornerRadius(size.height / 2f, size.height / 2f)
        drawRoundRect(color = track, cornerRadius = radius)
        drawRoundRect(
            color = if (levelDb >= thresholdDb) above else below,
            size = Size(size.width * frac, size.height),
            cornerRadius = radius,
        )
        val x = size.width * thr
        drawLine(color = marker, start = Offset(x, -2f), end = Offset(x, size.height + 2f), strokeWidth = 2.5.dp.toPx())
    }
}
