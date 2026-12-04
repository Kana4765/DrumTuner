package com.drumtuner.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drumtuner.app.TunerViewModel
import com.drumtuner.app.session.AppTab
import com.drumtuner.app.session.AppTheme
import com.drumtuner.app.session.SessionState
import com.drumtuner.app.ui.components.SectionCard
import com.drumtuner.app.ui.components.SegmentedRow
import com.drumtuner.app.ui.screens.KitScreen
import com.drumtuner.app.ui.screens.PresetsScreen
import com.drumtuner.app.ui.screens.SoundcheckScreen
import com.drumtuner.app.ui.screens.TunerScreen
import com.drumtuner.app.ui.theme.LocalStagePalette

private fun tabGlyph(tab: AppTab): String = when (tab) {
    AppTab.TUNER -> "◎"
    AppTab.KIT -> "♪"
    AppTab.SOUNDCHECK -> "≋"
    AppTab.PRESETS -> "▤"
}

@Composable
fun DrumTunerApp(
    viewModel: TunerViewModel,
    state: SessionState,
    hasMicPermission: Boolean,
    onRequestPermission: () -> Unit,
) {
    val p = LocalStagePalette.current
    val source by viewModel.sourceLabel.collectAsState()

    Scaffold(
        containerColor = p.background,
        topBar = { Header(viewModel, state) },
        bottomBar = {
            NavigationBar(containerColor = p.surface, contentColor = p.textPrimary) {
                AppTab.values().forEach { tab ->
                    NavigationBarItem(
                        selected = state.tab == tab,
                        onClick = { viewModel.act { selectTab(tab) } },
                        icon = { Text(tabGlyph(tab), fontSize = 19.sp, fontWeight = FontWeight.Bold) },
                        label = { Text(tab.label, fontSize = 12.sp) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = p.onAccent,
                            selectedTextColor = p.accent,
                            indicatorColor = p.accent,
                            unselectedIconColor = p.textSecondary,
                            unselectedTextColor = p.textSecondary,
                        ),
                    )
                }
            }
        },
    ) { padding ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            Column(Modifier.fillMaxSize()) {
                if (!hasMicPermission) {
                    Box(Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                        SectionCard("Microphone access needed") {
                            Text(
                                "DrumTuner listens to your drum through the microphone (or a USB/piezo input). " +
                                    "Audio never leaves the phone — the app has no internet permission.",
                                color = p.textSecondary,
                            )
                            Button(
                                onClick = onRequestPermission,
                                colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent),
                            ) { Text("Allow microphone") }
                        }
                    }
                }
                when (state.tab) {
                    AppTab.TUNER -> TunerScreen(viewModel, state, viewModel.inputLevelDb, source)
                    AppTab.KIT -> KitScreen(viewModel, state, viewModel.inputLevelDb)
                    AppTab.SOUNDCHECK -> SoundcheckScreen(viewModel, state)
                    AppTab.PRESETS -> PresetsScreen(viewModel, state)
                }
            }
        }
    }
}

/** Compact top header: app + kit name, chimes toggle (Tuner tab), Graphite / Paper theme toggle. */
@Composable
private fun Header(viewModel: TunerViewModel, state: SessionState) {
    val p = LocalStagePalette.current
    Row(
        Modifier
            .fillMaxWidth()
            .height(46.dp)
            .background(p.surface)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text("DrumTuner", color = p.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            Text(state.kit.name, color = p.textSecondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (state.tab == AppTab.TUNER) {
            val on = state.chimesEnabled
            Box(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .border(1.dp, if (on) p.accent else p.border, RoundedCornerShape(50))
                    .clickable { viewModel.act { setChimesEnabled(!on) } }
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    if (on) "🔔 Chimes" else "🔕 Muted",
                    color = if (on) p.accent else p.textSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
        SegmentedRow(
            options = AppTheme.values().map { it.label },
            selectedIndex = state.theme.ordinal,
            onSelect = { viewModel.act { setTheme(AppTheme.values()[it]) } },
            modifier = Modifier.width(148.dp),
            compact = true,
        )
    }
}
