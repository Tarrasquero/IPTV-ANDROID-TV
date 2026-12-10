package es.tarrasquero.iptvandroidtv

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString

@Composable
fun InfoTip(
    title: String,
    message: String,
    diagnostic: String = ""
) {
    var showInfo by remember(title) { mutableStateOf(false) }
    var showDiagnostic by remember(title) { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current

    TextButton(onClick = { showInfo = true }) { Text("ⓘ Más información") }

    if (showInfo) {
        AlertDialog(
            onDismissRequest = { showInfo = false },
            title = { Text(title) },
            text = { Text(message) },
            confirmButton = {
                TextButton(onClick = {
                    showInfo = false
                    if (diagnostic.isNotBlank()) showDiagnostic = true
                }) { Text(if (diagnostic.isNotBlank()) "Ver diagnóstico" else "Cerrar") }
            },
            dismissButton = {
                TextButton(onClick = { showInfo = false }) { Text("Cerrar") }
            }
        )
    }

    if (showDiagnostic) {
        AlertDialog(
            onDismissRequest = { showDiagnostic = false },
            title = { Text("Diagnóstico detallado") },
            text = { Text(diagnostic) },
            confirmButton = {
                TextButton(onClick = {
                    clipboard.setText(AnnotatedString(diagnostic))
                    showDiagnostic = false
                }) { Text("Copiar diagnóstico") }
            },
            dismissButton = {
                TextButton(onClick = { showDiagnostic = false }) { Text("Cerrar") }
            }
        )
    }
}
