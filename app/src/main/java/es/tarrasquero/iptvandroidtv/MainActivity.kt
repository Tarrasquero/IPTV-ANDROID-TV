package es.tarrasquero.iptvandroidtv

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import es.tarrasquero.iptvandroidtv.data.ChannelOverride
import es.tarrasquero.iptvandroidtv.data.EpgRepository
import es.tarrasquero.iptvandroidtv.data.EpgSource
import es.tarrasquero.iptvandroidtv.data.PlaylistRepository
import es.tarrasquero.iptvandroidtv.data.PlaylistRefreshScheduler
import es.tarrasquero.iptvandroidtv.data.LogoRepository
import es.tarrasquero.iptvandroidtv.data.PlaylistSource
import es.tarrasquero.iptvandroidtv.data.TvChannel
import es.tarrasquero.iptvandroidtv.tv.IptvChannelStore
import es.tarrasquero.iptvandroidtv.tv.IptvEpgStore

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        PlaylistRefreshScheduler.ensureScheduled(this)
        setContent { IptvTheme { IptvHome() } }
    }
}

@Composable
private fun IptvHome() {
    val context = LocalContext.current
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    val sources = remember {
        mutableStateListOf<PlaylistSource>().apply { addAll(PlaylistRepository.loadSources(context)) }
    }
    val epgSources = remember {
        mutableStateListOf<EpgSource>().apply { addAll(EpgRepository.loadSources(context)) }
    }
    val channels = remember { mutableStateListOf<TvChannel>() }
    var screen by remember { mutableStateOf(0) }
    var showAddDialog by remember { mutableStateOf(false) }
    var showEpgUrlDialog by remember { mutableStateOf(false) }
    var editingChannel by remember { mutableStateOf<TvChannel?>(null) }
    var loading by remember { mutableStateOf(false) }
    var epgLoading by remember { mutableStateOf(false) }
    var epgProgress by remember { mutableStateOf(0) }
    var epgPhase by remember { mutableStateOf("") }
    var channelCount by remember { mutableStateOf(0) }
    var status by remember { mutableStateOf("Añade una lista M3U para comenzar.") }
    val cloudflareLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val fileName = result.data?.getStringExtra(CloudflareCheckActivity.EXTRA_RESULT_FILE)
            if (!fileName.isNullOrBlank()) {
                try {
                    val m3uText = context.cacheDir.resolve(fileName).readText(Charsets.UTF_8)
                    context.cacheDir.resolve(fileName).delete()
                    val imported = PlaylistRepository.parsePlaylistText(m3uText, PlaybackSettings.load(context))
                    val merged = EpgRepository.applyOverrides(
                        context, PlaylistRepository.mergeChannels(listOf(channels.toList(), imported))
                    )
                    channels.clear()
                    channels.addAll(merged)
                    channelCount = merged.size
                    status = "Importados ${imported.size} canales desde la comprobación manual y añadidos a Live Channels. Esta importación manual no sustituye la descarga normal de la fuente."
                    Thread {
                        try { IptvChannelStore.sync(context, merged, preserveExistingChannels = true) } catch (_: Exception) { }
                    }.start()
                } catch (e: Exception) {
                    status = "No se pudo importar el contenido M3U: ${e.message ?: "error de lectura"}"
                }
            }
        }
    }
    var epgStatus by remember { mutableStateOf("EPG Doble M está configurada por defecto. Pulsa «Actualizar EPG» para cargar la programación.") }

    fun persistPlaylists() {
        PlaylistRepository.saveSources(context, sources)
        if (sources.any { it.enabled }) PlaylistRefreshScheduler.requestImmediate(context)
    }
    fun persistEpg() = EpgRepository.saveSources(context, epgSources)

    fun refreshPlaylists() {
        val active = sources.filter { it.enabled }
        if (active.isEmpty()) {
            status = "No hay listas activas. Se conserva la parrilla anterior."
            return
        }
        loading = true
        status = "Descargando ${active.size} lista(s)..."
        val previousChannels = channels.toList()
        Thread {
            val groups = mutableListOf<List<TvChannel>>()
            var failedSources = 0
            active.forEach { source ->
                try {
                    groups += PlaylistRepository.downloadChannels(source, PlaybackSettings.load(context))
                } catch (_: Exception) {
                    failedSources++
                }
            }

            val imported = EpgRepository.applyOverrides(context, PlaylistRepository.mergeChannels(groups))
            val fresh = LogoRepository.enrichMissingLogos(context, imported)
            val logosAdded = fresh.count { it.logo != null } - imported.count { it.logo != null }
            // La actualización nunca descarta canales anteriores; la URL identifica duplicados.
            val merged = PlaylistRepository.mergeChannels(listOf(fresh, previousChannels))
            var published = 0
            var publishFailed = false
            if (fresh.isNotEmpty()) {
                try {
                    published = IptvChannelStore.sync(context, merged, preserveExistingChannels = true)
                } catch (_: Exception) {
                    publishFailed = true
                }
            }

            mainHandler.post {
                loading = false
                if (merged.isNotEmpty() && !publishFailed) {
                    channels.clear()
                    channels.addAll(merged)
                    channelCount = merged.size
                }
                status = when {
                    publishFailed -> "No se pudieron publicar los canales. Se conserva la parrilla anterior."
                    fresh.isEmpty() && failedSources > 0 ->
                        "No se pudo descargar ninguna fuente ($failedSources errores). Se conserva la parrilla anterior."
                    fresh.isEmpty() ->
                        "La actualización no ha devuelto canales. Se conserva la parrilla anterior."
                    failedSources > 0 ->
                        "Actualización parcial: ${fresh.size} canales recibidos; ${failedSources} fuente(s) con error. Se conservan los canales anteriores. Logotipos añadidos: $logosAdded."
                    else ->
                        "Actualizados: $published canales disponibles en Live Channels. Logotipos automáticos añadidos: $logosAdded."
                }
            }
        }.start()
    }

    fun refreshEpg() {
        if (channels.isEmpty()) {
            epgStatus = "Primero importa las listas y canales IPTV."
            return
        }
        if (epgSources.isEmpty()) {
            epgStatus = "Añade una fuente XMLTV por URL o archivo local."
            return
        }
        epgLoading = true
        epgProgress = 0
        epgPhase = "Preparando importación..."
        epgStatus = "Descargando y procesando la guía XMLTV..."
        val sourceSnapshot = epgSources.toList()
        val channelSnapshot = channels.toList()
        Thread {
            try {
                val programmes = EpgRepository.readProgrammes(context, sourceSnapshot) { phase, percent ->
                    mainHandler.post {
                        epgPhase = phase
                        epgProgress = if (percent < 0) 0 else (percent * 0.75f).toInt().coerceIn(0, 75)
                    }
                }
                mainHandler.post { epgPhase = "Publicando programas en Live Channels..." }
                val report = IptvEpgStore.sync(context, channelSnapshot, programmes) { done, total ->
                    mainHandler.post {
                        epgProgress = 75 + if (total > 0) (done * 25 / total) else 25
                        epgPhase = "Publicando en Live Channels: " + done + " de " + total + " canales"
                    }
                }
                mainHandler.post {
                    epgLoading = false
                    epgProgress = 100
                    epgPhase = "Importación terminada"
                    epgStatus = "EPG: ${report.insertedProgrammes} programas publicados en ${report.matchedChannels} canales. Sin coincidencia tvg-id: ${report.unmatchedChannels}. Comprueba los tvg-id de esos canales."
                }
            } catch (e: Exception) {
                mainHandler.post {
                    epgLoading = false
                    epgPhase = "Importación interrumpida"
                    epgStatus = "Error EPG: ${e.message ?: "no se pudo importar"}"
                }
            }
        }.start()
    }

    val localEpgPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            try {
                val name = uri.lastPathSegment?.substringAfterLast('/')?.substringBefore('?')
                    ?.ifBlank { "EPG XMLTV local" } ?: "EPG XMLTV local"
                val source = EpgRepository.createLocalSource(context, uri, name)
                epgSources.add(source)
                persistEpg()
                epgStatus = "Archivo añadido. Pulsa «Actualizar EPG» para importarlo."
            } catch (e: Exception) {
                epgStatus = "No se pudo guardar el acceso al archivo: ${e.message}"
            }
        }
    }

    Surface(modifier = Modifier.fillMaxSize().woodBackdrop(), color = androidx.compose.ui.graphics.Color.Transparent) {
        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("IPTV Android TV", style = MaterialTheme.typography.headlineLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { screen = 0 }) { Text("Listas") }
                Button(onClick = { screen = 1 }) { Text("Canales") }
                Button(onClick = { screen = 2 }) { Text("EPG") }
                Button(onClick = { context.startActivity(Intent(context, SettingsActivity::class.java)) }) { Text("Configuración") }
            }
            when (screen) {
                0 -> {
                    Text("Gestión de listas", style = MaterialTheme.typography.titleLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(onClick = { showAddDialog = true }) { Text("Añadir lista") }
                        Button(onClick = { refreshPlaylists() }, enabled = !loading && sources.any { it.enabled }) {
                            Text(if (loading) "Actualizando..." else "Actualizar listas")
                        }
                    }
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp)) {
                            Text("Canales disponibles: $channelCount")
                            Text(status, style = MaterialTheme.typography.bodySmall)
                            Text("Fuentes activas: ${sources.count { it.enabled }} de ${sources.size}",
                                style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(bottom = 20.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(sources, key = { it.id }) { source ->
                            Card(Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(12.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f)) {
                                            Text(source.name, style = MaterialTheme.typography.titleMedium)
                                            Text(source.url, style = MaterialTheme.typography.bodySmall)
                                        }
                                        Switch(source.enabled, onCheckedChange = { enabled ->
                                            val i = sources.indexOfFirst { it.id == source.id }
                                            if (i >= 0) { sources[i] = source.copy(enabled = enabled); persistPlaylists() }
                                        })
                                    }
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                        TextButton(onClick = {
                                            cloudflareLauncher.launch(
                                                Intent(context, CloudflareCheckActivity::class.java)
                                                    .putExtra(CloudflareCheckActivity.EXTRA_URL, source.url)
                                            )
                                        }) { Text("Comprobar acceso") }
                                        TextButton(onClick = {
                                            sources.removeAll { it.id == source.id }; persistPlaylists()
                                        }) { Text("Eliminar") }
                                    }
                                }
                            }
                        }
                    }
                }
                1 -> {
                    Text("Editar canales y vincular la EPG", style = MaterialTheme.typography.titleLarge)
                    Text("El nombre se muestra en la guía. El tvg-id debe coincidir exactamente con el id del canal XMLTV de Doble M.",
                        style = MaterialTheme.typography.bodySmall)
                    if (channels.isEmpty()) {
                        Text("Importa primero tus listas desde la pestaña Listas y pulsa Actualizar.")
                    } else {
                        LazyColumn(
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(bottom = 20.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(channels, key = { it.url }) { channel ->
                                Card(Modifier.fillMaxWidth().clickable { editingChannel = channel }) {
                                    Column(Modifier.padding(12.dp)) {
                                        Text(channel.name, style = MaterialTheme.typography.titleMedium)
                                        Text("tvg-id: ${channel.tvgId.orEmpty().ifBlank { "sin asignar" }}",
                                            style = MaterialTheme.typography.bodySmall)
                                        Text(channel.url, style = MaterialTheme.typography.bodySmall, maxLines = 1)
                                        TextButton(onClick = { editingChannel = channel }) { Text("Editar nombre / tvg-id") }
                                    }
                                }
                            }
                        }
                    }
                }
                else -> {
                    Text("Fuentes de guía electrónica (XMLTV)", style = MaterialTheme.typography.titleLarge)
                    Text("Puedes combinar varias fuentes. La vinculación con cada canal se realiza mediante tvg-id.",
                        style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { showEpgUrlDialog = true }) { Text("Añadir URL") }
                        Button(onClick = { localEpgPicker.launch(arrayOf("application/xml", "text/xml", "text/plain", "*/*")) }) {
                            Text("Archivo local")
                        }
                    }
                    Button(onClick = { refreshEpg() }, enabled = !epgLoading && epgSources.isNotEmpty()) {
                        Text(if (epgLoading) "Importando EPG..." else "Actualizar EPG")
                    }
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(epgStatus, style = MaterialTheme.typography.bodyMedium)
                            if (epgLoading || epgProgress > 0) {
                                if (epgLoading && epgProgress == 0) {
                                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                } else {
                                    LinearProgressIndicator(progress = epgProgress / 100f, modifier = Modifier.fillMaxWidth())
                                }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(epgPhase, style = MaterialTheme.typography.bodySmall)
                                    Text(epgProgress.toString() + "%", style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(bottom = 20.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(epgSources, key = { it.id }) { source ->
                            Card(Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(12.dp)) {
                                    Text(source.name + if (source.id == "default-doblem-epg") " · Predeterminada" else "", style = MaterialTheme.typography.titleMedium)
                                    Text(if (source.isLocal) "Archivo local" else "URL XMLTV",
                                        style = MaterialTheme.typography.labelSmall)
                                    Text(source.location, style = MaterialTheme.typography.bodySmall, maxLines = 2)
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                        if (source.id != "default-doblem-epg") {
                                            TextButton(onClick = {
                                                epgSources.removeAll { it.id == source.id }; persistEpg()
                                            }) { Text("Eliminar") }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.padding(bottom = 2.dp))
        }
    }

    if (showAddDialog) {
        AddPlaylistDialog(
            onDismiss = { showAddDialog = false },
            onAdd = { name, url ->
                if (sources.none { it.url.equals(url.trim(), true) }) {
                    sources.add(PlaylistRepository.createSource(name, url)); persistPlaylists()
                    status = "Lista añadida. Pulsa Actualizar listas."
                } else status = "Esa dirección ya está añadida."
                showAddDialog = false
            }
        )
    }

    if (showEpgUrlDialog) {
        AddEpgUrlDialog(
            onDismiss = { showEpgUrlDialog = false },
            onAdd = { name, url ->
                epgSources.add(EpgRepository.createUrlSource(name, url))
                persistEpg()
                epgStatus = "Fuente añadida. Pulsa Actualizar EPG."
                showEpgUrlDialog = false
            }
        )
    }

    editingChannel?.let { channel ->
        EditChannelDialog(
            channel = channel,
            onDismiss = { editingChannel = null },
            onSave = { name, tvgId ->
                EpgRepository.saveOverride(context, channel.url, ChannelOverride(name, tvgId))
                val index = channels.indexOfFirst { it.url == channel.url }
                if (index >= 0) {
                    val updated = channel.copy(
                        name = name.trim().ifBlank { channel.name },
                        tvgName = name.trim().ifBlank { channel.tvgName },
                        tvgId = tvgId.trim().takeIf { it.isNotBlank() }
                    )
                    channels[index] = updated
                    Thread {
                        try { IptvChannelStore.sync(context, channels.toList()) } catch (_: Exception) { }
                    }.start()
                }
                editingChannel = null
            }
        )
    }
}

@Composable
private fun AddPlaylistDialog(onDismiss: () -> Unit, onAdd: (String, String) -> Unit) {
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val firstFieldFocus = remember { FocusRequester() }
    val secondFieldFocus = remember { FocusRequester() }
    val confirmFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { firstFieldFocus.requestFocus() }
    fun submit() {
        val clean = url.trim()
        if (!(clean.startsWith("http://", true) || clean.startsWith("https://", true)))
            error = "Introduce una URL http:// o https:// válida."
        else onAdd(name, clean)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Añadir lista IPTV") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    name, { name = it }, label = { Text("Nombre de la lista") }, singleLine = true,
                    modifier = Modifier.focusRequester(firstFieldFocus),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    keyboardActions = KeyboardActions(onNext = { secondFieldFocus.requestFocus() })
                )
                OutlinedTextField(
                    url, { url = it; error = null }, label = { Text("URL M3U / M3U8") },
                    placeholder = { Text("http://servidor:puerto/lista.m3u") }, singleLine = true,
                    modifier = Modifier.focusRequester(secondFieldFocus),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    keyboardActions = KeyboardActions(onNext = { confirmFocus.requestFocus() })
                )
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(onClick = { submit() }, modifier = Modifier.focusRequester(confirmFocus)) { Text("Guardar") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } }
    )
}

@Composable
private fun AddEpgUrlDialog(onDismiss: () -> Unit, onAdd: (String, String) -> Unit) {
    var name by remember { mutableStateOf("EPG Doble M") }
    var url by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val firstFieldFocus = remember { FocusRequester() }
    val secondFieldFocus = remember { FocusRequester() }
    val confirmFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { firstFieldFocus.requestFocus() }
    fun submit() {
        val clean = url.trim()
        if (!(clean.startsWith("http://", true) || clean.startsWith("https://", true)))
            error = "Introduce una URL http:// o https:// válida."
        else onAdd(name.trim(), clean)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Añadir fuente XMLTV por URL") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    name, { name = it }, label = { Text("Nombre") }, singleLine = true,
                    modifier = Modifier.focusRequester(firstFieldFocus),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    keyboardActions = KeyboardActions(onNext = { secondFieldFocus.requestFocus() })
                )
                OutlinedTextField(
                    url, { url = it; error = null }, label = { Text("URL XMLTV") },
                    placeholder = { Text("https://servidor/epg.xml.gz o epg.xml") }, singleLine = true,
                    modifier = Modifier.focusRequester(secondFieldFocus),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    keyboardActions = KeyboardActions(onNext = { confirmFocus.requestFocus() })
                )
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(onClick = { submit() }, modifier = Modifier.focusRequester(confirmFocus)) { Text("Guardar") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } }
    )
}

@Composable
private fun EditChannelDialog(
    channel: TvChannel,
    onDismiss: () -> Unit,
    onSave: (String, String) -> Unit
) {
    var name by remember(channel.url) { mutableStateOf(channel.name) }
    var tvgId by remember(channel.url) { mutableStateOf(channel.tvgId.orEmpty()) }
    val firstFieldFocus = remember { FocusRequester() }
    val secondFieldFocus = remember { FocusRequester() }
    val confirmFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { firstFieldFocus.requestFocus() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Editar canal") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    name, { name = it }, label = { Text("Nombre del canal") }, singleLine = true,
                    modifier = Modifier.focusRequester(firstFieldFocus),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    keyboardActions = KeyboardActions(onNext = { secondFieldFocus.requestFocus() })
                )
                OutlinedTextField(
                    tvgId, { tvgId = it }, label = { Text("tvg-id para la EPG") }, singleLine = true,
                    modifier = Modifier.focusRequester(secondFieldFocus),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    keyboardActions = KeyboardActions(onNext = { confirmFocus.requestFocus() })
                )
                Text("Introduce el identificador exacto que aparece como id= en el XMLTV de Doble M.",
                    style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(name, tvgId) }, modifier = Modifier.focusRequester(confirmFocus)) { Text("Guardar") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } }
    )
}
