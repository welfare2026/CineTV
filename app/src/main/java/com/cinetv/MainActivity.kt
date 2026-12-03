package com.cinetv

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.cinetv.library.SavedFilter
import com.cinetv.ui.detail.DetailScreen
import com.cinetv.ui.filters.FilterScreen
import com.cinetv.ui.home.HomeScreen
import com.cinetv.ui.player.PlayerScreen
import com.cinetv.ui.search.SearchScreen
import com.cinetv.ui.settings.MySourcesScreen
import com.cinetv.ui.settings.SettingsScreen
import com.cinetv.ui.theme.CineBackground
import com.cinetv.ui.theme.CineTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            CineTheme {
                Box(Modifier.fillMaxSize().background(CineBackground)) { AppNavigation() }
            }
        }
    }
}

@androidx.compose.runtime.Composable
private fun AppNavigation() {
    val nav = rememberNavController()
    // Saved filter handed from Home to the Filters screen (kept in memory; specs aren't URL-friendly).
    val pendingFilter = remember { arrayOfNulls<SavedFilter>(1) }
    fun enc(s: String) = Uri.encode(s)

    NavHost(nav, startDestination = "home") {
        composable("home") {
            HomeScreen(
                onOpenMovie = { nav.navigate("detail/${enc(it.id)}") },
                onSearch = { nav.navigate("search") },
                onFilters = { pendingFilter[0] = it; nav.navigate("filters") },
                onSettings = { nav.navigate("settings") },
                onSources = { nav.navigate("sources") },
            )
        }
        composable("search") { SearchScreen(onOpenMovie = { nav.navigate("detail/${enc(it.id)}") }) }
        composable("filters") {
            val initial = remember { pendingFilter[0].also { pendingFilter[0] = null } }
            FilterScreen(initial, onOpenMovie = { nav.navigate("detail/${enc(it.id)}") })
        }
        composable("detail/{id}") { entry ->
            val id = Uri.decode(entry.arguments?.getString("id").orEmpty())
            DetailScreen(
                movieId = id,
                onPlay = { movie, source -> nav.navigate("player/${enc(movie.id)}/${enc(source.id)}") },
                onBack = { nav.popBackStack() },
            )
        }
        composable("player/{movieId}/{sourceId}") { entry ->
            PlayerScreen(
                movieId = Uri.decode(entry.arguments?.getString("movieId").orEmpty()),
                sourceId = Uri.decode(entry.arguments?.getString("sourceId").orEmpty()),
                onExit = { nav.popBackStack() },
            )
        }
        composable("settings") { SettingsScreen(onMySources = { nav.navigate("sources") }) }
        composable("sources") { MySourcesScreen() }
    }
}
