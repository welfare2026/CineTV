package com.cinetv.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.*
import com.cinetv.data.CustomSourceEntity
import com.cinetv.locator
import com.cinetv.sources.SourceType
import com.cinetv.ui.theme.CineBackground
import com.cinetv.ui.theme.CineMuted
import com.cinetv.ui.theme.CineSurface
import kotlinx.coroutines.launch
import com.cinetv.ui.components.Button

@Composable
fun MySourcesScreen() {
    val loc = LocalContext.current.locator
    val scope = rememberCoroutineScope()
    val sources by loc.sources.sources.collectAsStateWithLifecycle(emptyList())

    var editing by remember { mutableStateOf<CustomSourceEntity?>(null) }
    var formOpen by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var key by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf<Long?>(null) }

    fun openForm(e: CustomSourceEntity?) {
        editing = e; name = e?.name.orEmpty(); url = e?.url.orEmpty(); key = e?.apiKey.orEmpty(); error = null; formOpen = true
    }

    LazyColumn(
        Modifier.fillMaxSize().background(CineBackground),
        contentPadding = PaddingValues(horizontal = 56.dp, vertical = 32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text("My Sources", style = MaterialTheme.typography.headlineMedium)
            Text(
                "Supported: Jellyfin servers (with an API key), CineTV JSON catalogue feeds and publicdomaintorrents.info. " +
                    "Other websites can be saved, but they will be marked unsupported and are never scraped.",
                color = CineMuted, modifier = Modifier.padding(top = 6.dp, bottom = 10.dp).widthIn(max = 760.dp).fillMaxWidth(),
            )
            if (!formOpen) Button(onClick = { openForm(null) }) { Text("+  Add source") }
        }
        if (formOpen) item {
            Column(
                Modifier.widthIn(max = 760.dp).fillMaxWidth().background(CineSurface, RoundedCornerShape(10.dp)).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(if (editing == null) "Add source" else "Edit source", style = MaterialTheme.typography.titleLarge)
                TvTextField("Name (optional)", name) { name = it }
                TvTextField("URL, e.g. http://192.168.1.20:8096", url, KeyboardType.Uri) { url = it; error = null }
                TvTextField("API key / token (optional)", key, secret = true) { key = it }
                error?.let { Text(it, color = Color(0xFFFF8A80)) }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(onClick = {
                        loc.sources.validate(url)?.let { error = it; return@Button }
                        scope.launch {
                            val r = editing?.let { loc.sources.edit(it, name, url, key).map { 0L } } ?: loc.sources.add(name, url, key)
                            r.onSuccess { formOpen = false }.onFailure { error = it.message }
                        }
                    }) { Text("Save & test") }
                    Button(onClick = { formOpen = false }) { Text("Cancel") }
                }
            }
        }
        if (sources.isEmpty() && !formOpen) item { Text("No sources saved yet.", color = CineMuted) }
        items(sources, key = { it.id }) { s ->
            val type = runCatching { SourceType.valueOf(s.type) }.getOrDefault(SourceType.UNKNOWN)
            Column(
                Modifier.widthIn(max = 760.dp).fillMaxWidth().background(CineSurface, RoundedCornerShape(10.dp)).padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(s.name, style = MaterialTheme.typography.titleLarge)
                    if (s.isDefault) Text("DEFAULT", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 5.dp))
                    Text(if (s.enabled) "Enabled" else "Disabled", color = if (s.enabled) Color(0xFF81C784) else CineMuted, modifier = Modifier.padding(top = 4.dp))
                }
                Text(s.url, color = CineMuted)
                Text("${type.label} · ${if (busy == s.id) "Testing…" else s.status}",
                    color = if (type.searchable && s.status.startsWith("Connected")) Color(0xFF81C784) else CineMuted)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 6.dp).horizontalScroll(rememberScrollState())) {
                    Button(onClick = { scope.launch { busy = s.id; loc.sources.testAndStore(s); busy = null } }) { Text("Test connection") }
                    Button(onClick = { scope.launch { loc.sources.setEnabled(s, !s.enabled) } }) { Text(if (s.enabled) "Disable" else "Enable") }
                    if (!s.isDefault) Button(onClick = { scope.launch { loc.sources.setDefault(s) } }) { Text("Set default") }
                    Button(onClick = { openForm(s) }) { Text("Edit") }
                    Button(onClick = { scope.launch { loc.sources.delete(s) } }) { Text("Delete") }
                }
            }
        }
    }
}

@Composable
fun TvTextField(
    placeholder: String,
    value: String,
    keyboardType: KeyboardType = KeyboardType.Text,
    secret: Boolean = false,
    onChange: (String) -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    BasicTextField(
        value = value,
        onValueChange = onChange,
        singleLine = true,
        textStyle = MaterialTheme.typography.titleMedium.copy(color = Color.White),
        cursorBrush = SolidColor(Color.White),
        keyboardOptions = KeyboardOptions(keyboardType = if (secret) KeyboardType.Password else keyboardType),
        visualTransformation = if (secret && !focused) PasswordVisualTransformation() else VisualTransformation.None,
        modifier = Modifier
            .fillMaxWidth()
            .onFocusChanged { focused = it.isFocused }
            .background(Color(0xFF26262E), RoundedCornerShape(8.dp))
            .border(2.dp, if (focused) Color.White else Color.Transparent, RoundedCornerShape(8.dp))
            .padding(14.dp),
        decorationBox = { inner ->
            if (value.isEmpty()) Text(placeholder, color = CineMuted, style = MaterialTheme.typography.titleMedium)
            inner()
        },
    )
}
