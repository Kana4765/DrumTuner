package com.drumtuner.app.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.sp
import com.drumtuner.app.ui.theme.LocalStagePalette

/** Single-line text entry (kit / drum names). */
@Composable
fun TextEntryDialog(
    title: String,
    label: String,
    initial: String,
    maxLength: Int,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val p = LocalStagePalette.current
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = p.surface,
        titleContentColor = p.textPrimary,
        textContentColor = p.textPrimary,
        title = { Text(title) },
        text = {
            Column {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it.take(maxLength) },
                    label = { Text(label) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(text) }, enabled = text.isNotBlank()) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Numeric entry in Hz (direct target pitch). Accepts "," or "." as decimal separator. */
@Composable
fun HzEntryDialog(
    title: String,
    hint: String,
    initialHz: Double,
    onConfirm: (Double) -> Unit,
    onDismiss: () -> Unit,
) {
    val p = LocalStagePalette.current
    var text by remember { mutableStateOf(fmt1(initialHz)) }
    val value = text.replace(',', '.').toDoubleOrNull()
    val valid = value != null && value in 20.0..1000.0
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = p.surface,
        titleContentColor = p.textPrimary,
        textContentColor = p.textPrimary,
        title = { Text(title) },
        text = {
            Column {
                OutlinedTextField(
                    value = text,
                    onValueChange = { s -> text = s.filter { it.isDigit() || it == '.' || it == ',' }.take(7) },
                    label = { Text("Target f01 (Hz)") },
                    singleLine = true,
                    isError = !valid,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(hint, color = p.textSecondary, fontSize = 12.sp)
            }
        },
        confirmButton = {
            TextButton(onClick = { if (value != null && valid) onConfirm(value) }, enabled = valid) { Text("Set") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Yes/no confirmation. */
@Composable
fun ConfirmDialog(
    title: String,
    text: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val p = LocalStagePalette.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = p.surface,
        titleContentColor = p.textPrimary,
        textContentColor = p.textSecondary,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(confirmLabel, color = p.far) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
