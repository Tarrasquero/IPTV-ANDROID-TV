package es.tarrasquero.iptvandroidtv

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import es.tarrasquero.iptvandroidtv.data.PlaylistRepository
import es.tarrasquero.iptvandroidtv.data.PlaylistSource
import es.tarrasquero.iptvandroidtv.data.TvChannel
import es.tarrasquero.iptvandroidtv.tv.IptvChannelStore

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                IptvHome()
            }
        }
    }
}

@Composable
private fun IptvHome() {
    val context = LocalContext.current
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    val sources = remember {
        mutableStateListOf<PlaylistSource>().apply {
            addAll(PlaylistRepository.loadSources(context))
        }
    }
    var showAddDialog by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var channelCount by remember { mutableStateOf(0) }
    var status by remember { mutableStateOf("Añade una lista M3U para comenzar.") }

    fun persist() = PlaylistRepository.saveSources(context, sources)

    fun refreshPlaylists() {
        val activeSources = sources.filter { it.enabled }
        if (activeSources.isEmpty()) {
            status = "No hay listas activadas."
            channelCount = 0
            return
        }
        loading = true
        status = "Descargando ${activeSources.size} lista(s)..."
        Thread {
            val groups = mutableListOf<List<TvChannel>>()
            val errors = mutableListOf<String>()
            activeSources.forEach { source ->
                try {
                    groups += PlaylistRepository.downloadChannels(source)
                } catch (exception: Exception) {
                    errors += "${source.name}: ${exception.message ?: "error de descarga"}"
                }
            }
            val merged = PlaylistRepository.mergeChannels(groups)
            var publishedCount: Int? = null
            if (merged.isNotEmpty()) {
                try {
                    publishedCount = IptvChannelStore.sync(context, merged)
                } catch (exception: Exception) {
                    errors += "Live Channels: ${exception.message ?: "no se pudieron publicar los canales"}"
                }
            }
            mainHandler.post {
                channelCount = merged.size
                loading = false
                status = if (errors.isEmpty()) {
                    "Actualización completada: ${publishedCount ?: 0} canales publicados en Live Channels."
                } else {
                    "Importados ${merged.size}; publicados ${publishedCount ?: 0}. Avisos: ${errors.joinToString(" | ")}"
                }
            }
        }.start()
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = 28.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text("IPTV Android TV", style = MaterialTheme.typography.headlineLarge)
            Text("Gestión de listas", style = MaterialTheme.typography.titleLarge)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(onClick = { showAddDialog = true }) {
                    Text("Añadir lista")
                }
                Button(onClick = { refreshPlaylists() }, enabled = !loading && sources.any { it.enabled }) {
                    Text(if (loading) "Actualizando..." else "Actualizar")
                }
            }

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("Canales disponibles: $channelCount", style = MaterialTheme.typography.titleMedium)
                    Text(status, style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "Fuentes: ${sources.count { it.enabled }} activas de ${sources.size}",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }

            if (sources.isEmpty()) {
                Text(
                    "Todavía no has añadido ninguna lista. Pulsa «Añadir lista» e introduce la dirección M3U.",
                    style = MaterialTheme.typography.bodyLarge
                )
            } else {
                Text("Mis listas", style = MaterialTheme.typography.titleMedium)
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    contentPadding = PaddingValues(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(sources, key = { it.id }) { source ->
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(source.name, style = MaterialTheme.typography.titleMedium)
                                        Text(
                                            source.url,
                                            style = MaterialTheme.typography.bodySmall,
                                            maxLines = 2
                                        )
                                    }
                                    Switch(
                                        checked = source.enabled,
                                        onCheckedChange = { enabled ->
                                            val index = sources.indexOfFirst { it.id == source.id }
                                            if (index >= 0) {
                                                sources[index] = source.copy(enabled = enabled)
                                                persist()
                                            }
                                        }
                                    )
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.End
                                ) {
                                    TextButton(onClick = {
                                        val index = sources.indexOfFirst { it.id == source.id }
                                        if (index >= 0) {
                                            sources.removeAt(index)
                                            persist()
                                        }
                                    }) {
                                        Text("Eliminar")
                                    }
                                }
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.padding(bottom = 2.dp))
        }
    }

    if (showAddDialog) {
        AddPlaylistDialog(
            onDismiss = { showAddDialog = false },
            onAdd = { name, url ->
                val duplicate = sources.any { it.url.equals(url.trim(), ignoreCase = true) }
                if (!duplicate) {
                    sources.add(PlaylistRepository.createSource(name, url))
                    persist()
                    status = "Lista añadida. Pulsa Actualizar para importar sus canales."
                } else {
                    status = "Esa dirección ya está añadida."
                }
                showAddDialog = false
            }
        )
    }
}

@Composable
private fun AddPlaylistDialog(
    onDismiss: () -> Unit,
    onAdd: (String, String) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Añadir lista IPTV") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Nombre de la lista") },
                    singleLine = true
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = {
                        url = it
                        error = null
                    },
                    label = { Text("URL M3U / M3U8") },
                    placeholder = { Text("http://servidor:puerto/lista.m3u") },
                    singleLine = true
                )
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val cleanUrl = url.trim()
                if (!(cleanUrl.startsWith("http://", true) || cleanUrl.startsWith("https://", true))) {
                    error = "Introduce una dirección http:// o https:// válida."
                } else {
                    onAdd(name, cleanUrl)
                }
            }) {
                Text("Guardar")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancelar")
            }
        }
    )
}
