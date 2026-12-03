package com.cinetv.data

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.cinetv.library.FilterSpec
import com.cinetv.model.ResolutionClass
import com.cinetv.ranking.RankingPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json

private val Context.dataStore by preferencesDataStore("user_prefs")

data class UserPreferences(
    val preferredResolution: ResolutionClass = ResolutionClass.FHD_1080,
    val preferSurround: Boolean = true,
    val preferredAudioLanguage: String? = null,
    val subtitlesEnabled: Boolean = false,
    val preferredSubtitleLanguage: String? = null,
    val autoSourceSelection: Boolean = true,
    val resumePlayback: Boolean = true,
    val lastFilter: FilterSpec = FilterSpec(),
) {
    val ranking get() = RankingPreferences(preferredResolution, preferSurround, preferredAudioLanguage)
}

class UserPreferencesManager(private val context: Context, private val json: Json) {

    private object K {
        val resolution = stringPreferencesKey("preferred_resolution")
        val surround = booleanPreferencesKey("prefer_surround")
        val audioLang = stringPreferencesKey("audio_language")
        val subsOn = booleanPreferencesKey("subtitles_enabled")
        val subLang = stringPreferencesKey("subtitle_language")
        val autoSource = booleanPreferencesKey("auto_source")
        val resume = booleanPreferencesKey("resume_playback")
        val lastFilter = stringPreferencesKey("last_filter")
    }

    val preferences: Flow<UserPreferences> = context.dataStore.data.map { p -> p.toModel() }

    private fun Preferences.toModel() = UserPreferences(
        preferredResolution = this[K.resolution]?.let { runCatching { ResolutionClass.valueOf(it) }.getOrNull() }
            ?: ResolutionClass.FHD_1080,
        preferSurround = this[K.surround] ?: true,
        preferredAudioLanguage = this[K.audioLang],
        subtitlesEnabled = this[K.subsOn] ?: false,
        preferredSubtitleLanguage = this[K.subLang],
        autoSourceSelection = this[K.autoSource] ?: true,
        resumePlayback = this[K.resume] ?: true,
        lastFilter = this[K.lastFilter]?.let { runCatching { json.decodeFromString(FilterSpec.serializer(), it) }.getOrNull() } ?: FilterSpec(),
    )

    suspend fun setPreferredResolution(r: ResolutionClass) = context.dataStore.edit { it[K.resolution] = r.name }
    suspend fun setPreferSurround(v: Boolean) = context.dataStore.edit { it[K.surround] = v }
    suspend fun setAudioLanguage(code: String?) = context.dataStore.edit { if (code == null) it.remove(K.audioLang) else it[K.audioLang] = code }
    suspend fun setSubtitlesEnabled(v: Boolean) = context.dataStore.edit { it[K.subsOn] = v }
    suspend fun setSubtitleLanguage(code: String?) = context.dataStore.edit { if (code == null) it.remove(K.subLang) else it[K.subLang] = code }
    suspend fun setAutoSource(v: Boolean) = context.dataStore.edit { it[K.autoSource] = v }
    suspend fun setResume(v: Boolean) = context.dataStore.edit { it[K.resume] = v }
    suspend fun setLastFilter(spec: FilterSpec) = context.dataStore.edit { it[K.lastFilter] = json.encodeToString(FilterSpec.serializer(), spec) }
}
