package com.cinetv

import android.app.Application
import android.content.Context
import com.cinetv.data.AppDatabase
import com.cinetv.data.UserPreferencesManager
import com.cinetv.library.MovieLibraryManager
import com.cinetv.media.DeviceCapabilities
import com.cinetv.providers.ContentProviderManager
import com.cinetv.ranking.DeviceProfile
import com.cinetv.search.SearchManager
import com.cinetv.sources.CustomSourceManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class CineTvApp : Application() {
    lateinit var locator: ServiceLocator
        private set

    override fun onCreate() {
        super.onCreate()
        locator = ServiceLocator(this)
    }
}

/** Manual dependency wiring – small enough that a DI framework isn't worth it. */
class ServiceLocator(app: Application) {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val json = Json { ignoreUnknownKeys = true; explicitNulls = false; encodeDefaults = true; coerceInputValues = true }
    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()
    val db = AppDatabase.create(app)
    val prefs = UserPreferencesManager(app, json)
    val sources = CustomSourceManager(db.customSources(), http, json)
    val providers = ContentProviderManager(sources, http, json, appScope)
    val library = MovieLibraryManager(db, json, providers, appScope)
    val search = SearchManager(library, providers, db.searchHistory())
    val device: DeviceProfile by lazy { DeviceCapabilities.profile(app) }
}

val Context.locator: ServiceLocator get() = (applicationContext as CineTvApp).locator
