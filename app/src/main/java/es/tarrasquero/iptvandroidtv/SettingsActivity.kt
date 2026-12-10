package es.tarrasquero.iptvandroidtv

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

class SettingsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme { PlaybackSettingsScreen() } }
    }
}

@Composable
private fun PlaybackSettingsScreen() {
    val context = LocalContext.current
    var settings by remember { mutableStateOf(PlaybackSettings.load(context)) }
    var logs by remember { mutableStateOf(PlaybackLog.read(context)) }

    fun update(next: PlaybackSettings) {
        settings = next
        PlaybackSettings.save(context, next)
    }

    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text("Configuración del reproductor", style = MaterialTheme.typography.headlineMedium)
            Text("Motor: AndroidX Media3 / ExoPlayer", style = MaterialTheme.typography.bodyMedium)
            InfoTip(
                title = "Información del reproductor",
                message = "Los iconos ⓘ abren explicaciones manejables con el mando. Si hay una incidencia, «Ver diagnóstico» muestra los datos técnicos y permite copiarlos.",
                diagnostic = "Motor: AndroidX Media3 / ExoPlayer\\nRegistro: PlaybackLog\\nLos datos detallados aparecen aquí cuando el motor registra una incidencia."
            )

            Text("Búfer", style = MaterialTheme.typography.titleLarge)
            Text("Ajusta el tiempo de precarga. Un búfer mayor puede ayudar con conexiones inestables, pero tarda más en iniciar.")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("low" to "Bajo", "normal" to "Normal", "high" to "Alto").forEach { (key, label) ->
                    Button(onClick = { update(settings.copy(bufferProfile = key)) }) {
                        Text(if (settings.bufferProfile == key) "✓ $label" else label)
                    }
                }
            }

            Text("Decodificación", style = MaterialTheme.typography.titleLarge)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Column(Modifier.weight(1f)) {
                    Text("Compatibilidad de decodificadores")
                    Text("Permite probar otro decodificador si el principal falla.", style = MaterialTheme.typography.bodySmall)
                }
                Switch(settings.decoderFallback, onCheckedChange = {
                    update(settings.copy(decoderFallback = it))
                })
            }

            Text("Códec de vídeo preferido", style = MaterialTheme.typography.titleMedium)
            Text(
                "Elige una preferencia cuando la emisión ofrezca varias pistas. Automático es lo recomendado; la disponibilidad depende del hardware y de los decodificadores del dispositivo.",
                style = MaterialTheme.typography.bodySmall
            )
            listOf(
                listOf("auto" to "Automático", "h264" to "H.264 / AVC", "hevc" to "H.265 / HEVC", "vp9" to "VP9"),
                listOf("av1" to "AV1", "mpeg2" to "MPEG-2", "mpeg4" to "MPEG-4", "h263" to "H.263")
            ).forEach { codecRow ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    codecRow.forEach { (key, label) ->
                        Button(onClick = { update(settings.copy(preferredVideo = key)) }) {
                            Text(if (settings.preferredVideo == key) "✓ $label" else label)
                        }
                    }
                }
            }
            Text("Códec de audio preferido", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("auto" to "Automático", "aac" to "AAC", "ac3" to "AC3").forEach { (key, label) ->
                    Button(onClick = { update(settings.copy(preferredAudio = key)) }) {
                        Text(if (settings.preferredAudio == key) "✓ $label" else label)
                    }
                }
            }

            Text("AceStream", style = MaterialTheme.typography.titleLarge)
            Text("Proxy HTTP de tu servidor AceStream. Convierte enlaces acestream:// y hashes de 40 caracteres en una URL reproducible.", style = MaterialTheme.typography.bodySmall)
            androidx.compose.material3.OutlinedTextField(
                value = settings.aceStreamProxy,
                onValueChange = { update(settings.copy(aceStreamProxy = it.trim().trimEnd('/'))) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Dirección del proxy") },
                placeholder = { Text("http://192.168.0.172:6878") },
                singleLine = true
            )

            Text("Identificación HTTP", style = MaterialTheme.typography.titleLarge)
            Text("El User-Agent puede ser necesario en algunos servidores IPTV.")
            androidx.compose.material3.OutlinedTextField(
                value = settings.userAgent,
                onValueChange = { update(settings.copy(userAgent = it)) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("User-Agent") },
                singleLine = true
            )

            Text("Registro de reproducción", style = MaterialTheme.typography.titleLarge)
            InfoTip(
                title = "Cómo interpretar el registro",
                message = "Este registro recoge los estados del reproductor y los errores que se producen al sintonizar o reproducir un canal. Actualízalo justo después de reproducir un canal que falle.",
                diagnostic = logs.ifBlank { "Todavía no hay incidencias registradas." }
            )
            Text("Se guardan estados del motor, sintonización, conexión de vídeo y errores de reproducción.")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { logs = PlaybackLog.read(context) }) { Text("Actualizar") }
                Button(onClick = { PlaybackLog.clear(context); logs = "" }) { Text("Borrar registro") }
            }
            Surface(color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxWidth()) {
                Text(
                    logs.ifBlank { "Todavía no hay incidencias registradas." },
                    Modifier.padding(12.dp),
                    style = MaterialTheme.typography.bodySmall
                )
            }
            Text("Los cambios se aplican al iniciar el siguiente canal.", style = MaterialTheme.typography.bodySmall)
        }
    }
}
