package com.drumtuner.app.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drumtuner.app.TunerViewModel
import com.drumtuner.app.data.KitProfile
import com.drumtuner.app.session.SessionState
import com.drumtuner.app.ui.components.Badge
import com.drumtuner.app.ui.components.ConfirmDialog
import com.drumtuner.app.ui.components.SectionCard
import com.drumtuner.app.ui.components.SmallButton
import com.drumtuner.app.ui.components.TextEntryDialog
import com.drumtuner.app.ui.theme.LocalStagePalette

private sealed interface PresetDialog {
    data object New : PresetDialog
    data class Rename(val kit: KitProfile) : PresetDialog
    data class Delete(val kit: KitProfile) : PresetDialog
}

@Composable
fun PresetsScreen(vm: TunerViewModel, state: SessionState) {
    val p = LocalStagePalette.current
    var dialog by remember { mutableStateOf<PresetDialog?>(null) }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri: Uri? -> if (uri != null) vm.exportTo(uri) }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? -> if (uri != null) vm.importFrom(uri) }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Kit Presets", color = p.textPrimary, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Text("Saved on this device only. No account, no internet.", color = p.textSecondary, fontSize = 13.sp)
        state.message?.let { Text(it, color = p.accent, fontWeight = FontWeight.SemiBold) }

        state.kits.forEach { kit ->
            KitCard(
                kit = kit,
                active = kit.id == state.activeKitId,
                onUse = { vm.act { selectKit(kit.id) } },
                onRename = { dialog = PresetDialog.Rename(kit) },
                onDuplicate = { vm.act { duplicateKit(kit.id) } },
                onDelete = { dialog = PresetDialog.Delete(kit) },
            )
        }

        Button(
            onClick = { dialog = PresetDialog.New },
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent),
        ) { Text("+ New kit") }

        SectionCard("Offline JSON backup") {
            Text(
                "Export all kits to a .json file (e.g. Downloads or a USB stick) and import them on another phone. Backups from v1 import too.",
                color = p.textSecondary,
                fontSize = 13.sp,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SmallButton("Export .json", onClick = { exportLauncher.launch("drumtuner-kits.json") })
                SmallButton("Import .json", onClick = { importLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) })
            }
        }
        Spacer(Modifier.height(12.dp))
    }

    when (val d = dialog) {
        null -> Unit
        PresetDialog.New -> TextEntryDialog(
            title = "New kit",
            label = "Kit name",
            initial = "",
            maxLength = 40,
            onConfirm = { name -> vm.act { newKit(name) }; dialog = null },
            onDismiss = { dialog = null },
        )
        is PresetDialog.Rename -> TextEntryDialog(
            title = "Rename kit",
            label = "Kit name",
            initial = d.kit.name,
            maxLength = 40,
            onConfirm = { name -> vm.act { renameKit(d.kit.id, name) }; dialog = null },
            onDismiss = { dialog = null },
        )
        is PresetDialog.Delete -> ConfirmDialog(
            title = "Delete ${d.kit.name}?",
            text = "This removes the kit and its saved measurements from this device. Export a backup first if you might need it.",
            confirmLabel = "Delete",
            onConfirm = { vm.act { deleteKit(d.kit.id) }; dialog = null },
            onDismiss = { dialog = null },
        )
    }
}

@Composable
private fun KitCard(
    kit: KitProfile,
    active: Boolean,
    onUse: () -> Unit,
    onRename: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit,
) {
    val p = LocalStagePalette.current
    SectionCard(title = null, borderColor = if (active) p.accent else null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(kit.name, color = p.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            if (active) Badge("ACTIVE", p.inTune)
        }
        Text("${kit.key.label} · ${kit.style.label} · ${kit.shells.count { it.enabled }} drums", color = p.accent, fontSize = 13.sp)
        Text(
            kit.shells.filter { it.enabled }.joinToString("  ·  ") { "${it.label} ${it.sizeLabel}" },
            color = p.textSecondary,
            fontSize = 13.sp,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (!active) {
                Button(
                    onClick = onUse,
                    colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent),
                ) { Text("Use") }
            }
            TextButton(onClick = onRename) { Text("Rename", color = p.accent) }
            TextButton(onClick = onDuplicate) { Text("Duplicate", color = p.accent) }
            TextButton(onClick = onDelete) { Text("Delete", color = p.far) }
        }
    }
}
