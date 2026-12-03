package com.cinetv.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.*
import com.cinetv.data.UserPreferences
import com.cinetv.locator
import com.cinetv.model.LibraryLanguage
import com.cinetv.model.ResolutionClass
import com.cinetv.ui.theme.CineBackground
import com.cinetv.ui.theme.CineMuted
import kotlinx.coroutines.launch
import com.cinetv.ui.components.ListItem

@Composable
fun SettingsScreen(onMySources: () -> Unit) {
    val loc = LocalContext.current.locator
    val scope = rememberCoroutineScope()
    val p by loc.prefs.preferences.collectAsStateWithLifecycle(UserPreferences())
    val statuses by loc.library.providerStatuses.collectAsStateWithLifecycle()
    var note by remember { mutableStateOf<String?>(null) }

    // null = "no preference" (follow the movie's default track)
    val languages: List<String?> = listOf(null) + LibraryLanguage.named.map { it.iso1 }
    fun langLabel(code: String?) = code?.let { LibraryLanguage.fromCode(it).displayName } ?: "Movie default"
    fun next(code: String?) = languages[(languages.indexOf(code) + 1) % languages.size]

    LazyColumn(
        Modifier.fillMaxSize().background(CineBackground),
        contentPadding = PaddingValues(horizontal = 56.dp, vertical = 32.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        item { Text("Settings", style = MaterialTheme.typography.headlineMedium) }

        item { Section("Playback") }
        item {
            Setting("Default resolution", p.preferredResolution.label + if (p.preferredResolution == ResolutionClass.FHD_1080) " (recommended)" else "") {
                scope.launch {
                    loc.prefs.setPreferredResolution(
                        if (p.preferredResolution == ResolutionClass.FHD_1080) ResolutionClass.UHD_2160 else ResolutionClass.FHD_1080,
                    )
                }
            }
        }
        item {
            Setting("Preferred audio", if (p.preferSurround) "5.1 surround (Dolby Digital Plus first)" else "Stereo") {
                scope.launch { loc.prefs.setPreferSurround(!p.preferSurround) }
            }
        }
        item { Setting("Preferred audio language", langLabel(p.preferredAudioLanguage)) { scope.launch { loc.prefs.setAudioLanguage(next(p.preferredAudioLanguage)) } } }
        item { Setting("Automatic source selection", onOff(p.autoSourceSelection)) { scope.launch { loc.prefs.setAutoSource(!p.autoSourceSelection) } } }
        item { Setting("Subtitles", onOff(p.subtitlesEnabled)) { scope.launch { loc.prefs.setSubtitlesEnabled(!p.subtitlesEnabled) } } }
        item { Setting("Subtitle language", langLabel(p.preferredSubtitleLanguage)) { scope.launch { loc.prefs.setSubtitleLanguage(next(p.preferredSubtitleLanguage)) } } }
        item { Setting("Resume where you left off", onOff(p.resumePlayback)) { scope.launch { loc.prefs.setResume(!p.resumePlayback) } } }

        item { Section("Library") }
        item { Setting("Clear watch history", "Removes Continue Watching and resume points") { scope.launch { loc.library.clearWatchHistory(); note = "Watch history cleared" } } }
        item { Setting("Clear search history", "") { scope.launch { loc.search.clearHistory(); note = "Search history cleared" } } }

        item { Section("Sources & providers") }
        item { Setting("My Sources", "Add, edit, test, enable and set the default source", onMySources) }
        item {
            Column(Modifier.padding(start = 4.dp, top = 4.dp)) {
                if (statuses.isEmpty()) Text("No active providers.", color = CineMuted)
                statuses.forEach { Text("${it.name}: ${if (it.ok) "OK" else "Unavailable"} – ${it.message}", color = CineMuted) }
                Text("Provider priority follows the order in My Sources; the default source is queried first.", color = CineMuted)
            }
        }
        note?.let { item { Text(it, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 12.dp)) } }
    }
}

private fun onOff(b: Boolean) = if (b) "On" else "Off"

@Composable
private fun Section(title: String) {
    Text(title, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 22.dp, bottom = 4.dp))
}

@Composable
private fun Setting(title: String, value: String, onClick: () -> Unit) {
    ListItem(
        selected = false,
        onClick = onClick,
        headlineContent = { Text(title) },
        supportingContent = { if (value.isNotEmpty()) Text(value, color = CineMuted) },
        modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth(),
    )
}
