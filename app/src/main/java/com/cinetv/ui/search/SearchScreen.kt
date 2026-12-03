package com.cinetv.ui.search

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.*
import com.cinetv.locator
import com.cinetv.model.Movie
import com.cinetv.search.SearchResults
import com.cinetv.ui.components.MovieCard
import com.cinetv.ui.theme.CineBackground
import com.cinetv.ui.theme.CineMuted
import com.cinetv.ui.theme.CineSurface
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.cinetv.ui.components.Button
import com.cinetv.ui.components.FilterChip

private enum class Sort(val label: String) { RELEVANCE("Relevance"), NEWEST("Newest"), TITLE("A–Z") }

@Composable
fun SearchScreen(onOpenMovie: (Movie) -> Unit) {
    val loc = LocalContext.current.locator
    val scope = rememberCoroutineScope()
    val recent by loc.search.recentSearches.collectAsStateWithLifecycle(emptyList())
    var text by rememberSaveable { mutableStateOf("") }
    var results by remember { mutableStateOf<SearchResults?>(null) }
    var loading by remember { mutableStateOf(false) }
    var sort by remember { mutableStateOf(Sort.RELEVANCE) }
    var fieldFocused by remember { mutableStateOf(false) }
    val fieldFocus = remember { FocusRequester() }

    fun run(q: String) {
        text = q
        if (q.isBlank()) return
        scope.launch {
            loading = true
            results = runCatching { loc.search.search(q) }.getOrNull()
            loading = false
        }
    }

    // Instant local results while typing (debounced); full multi-provider search on "Search"/IME action.
    var instant by remember { mutableStateOf<List<Movie>>(emptyList()) }
    LaunchedEffect(text) {
        delay(250)
        instant = if (text.length >= 2) loc.search.localMatches(loc.search.parse(text)) else emptyList()
    }
    LaunchedEffect(Unit) { runCatching { fieldFocus.requestFocus() } }

    val shown = (results?.movies ?: instant).let { list ->
        when (sort) {
            Sort.RELEVANCE -> list
            Sort.NEWEST -> list.sortedByDescending { it.year ?: 0 }
            Sort.TITLE -> list.sortedBy { it.title.lowercase() }
        }
    }

    Column(Modifier.fillMaxSize().background(CineBackground).padding(horizontal = 48.dp, vertical = 28.dp)) {
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            BasicTextField(
                value = text,
                onValueChange = { text = it; results = null },
                singleLine = true,
                textStyle = MaterialTheme.typography.titleLarge.copy(color = Color.White),
                cursorBrush = SolidColor(Color.White),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { run(text) }),
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(fieldFocus)
                    .onFocusChanged { fieldFocused = it.isFocused }
                    .background(CineSurface, RoundedCornerShape(8.dp))
                    .border(2.dp, if (fieldFocused) Color.White else Color.Transparent, RoundedCornerShape(8.dp))
                    .padding(16.dp),
                decorationBox = { inner ->
                    if (text.isEmpty()) Text("Title, year, language or genre — e.g. \"malayalam 2023 thriller\"", color = CineMuted, style = MaterialTheme.typography.titleMedium)
                    inner()
                },
            )
            Button(onClick = { run(text) }) { Text(if (loading) "Searching…" else "Search") }
            Button(onClick = { sort = Sort.entries[(sort.ordinal + 1) % Sort.entries.size] }) { Text("Sort: ${sort.label}") }
        }

        val suggestions = loc.search.suggestions(text, recent)
        if (results == null && suggestions.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            Text(if (text.isBlank()) "Recent searches" else "Suggestions", color = CineMuted)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(vertical = 8.dp)) {
                items(suggestions) { s -> FilterChip(selected = false, onClick = { run(s) }) { Text(s) } }
            }
        }

        results?.let { r ->
            val parsed = listOfNotNull(r.query.language?.displayName, r.query.year?.toString(), r.query.genre).joinToString(" · ")
            Text(
                "${r.movies.size} results" + (if (parsed.isNotEmpty()) " · filtered by $parsed" else "") +
                    r.statuses.filter { !it.ok }.joinToString("") { " · ${it.name}: ${it.message}" },
                color = CineMuted, modifier = Modifier.padding(vertical = 10.dp),
            )
            if (r.statuses.isEmpty()) Text("No searchable sources are enabled – only cached titles were searched.", color = CineMuted)
        }

        LazyVerticalGrid(
            columns = GridCells.Adaptive(160.dp),
            contentPadding = PaddingValues(vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
            verticalArrangement = Arrangement.spacedBy(22.dp),
        ) {
            items(shown, key = { it.id }) { m -> MovieCard(m, onClick = { onOpenMovie(m) }) }
        }
    }
}
