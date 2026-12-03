package com.cinetv.data

import android.content.Context
import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "custom_sources")
data class CustomSourceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val url: String,
    /** Jellyfin API key or feed token. Stored locally only. */
    val apiKey: String? = null,
    val enabled: Boolean = true,
    val isDefault: Boolean = false,
    val priority: Int = 0,
    /** SourceType name: JELLYFIN, JSON_FEED, UNSUPPORTED, UNREACHABLE, UNKNOWN */
    val type: String = "UNKNOWN",
    val status: String = "Not tested",
    val lastCheckedMs: Long = 0,
)

@Entity(tableName = "favorites")
data class FavoriteEntity(@PrimaryKey val movieId: String, val addedMs: Long = System.currentTimeMillis())

@Entity(tableName = "playback_progress")
data class PlaybackProgressEntity(
    @PrimaryKey val movieId: String,
    val sourceId: String,
    val positionMs: Long,
    val durationMs: Long,
    val updatedMs: Long = System.currentTimeMillis(),
)

@Entity(tableName = "saved_filters")
data class SavedFilterEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val specJson: String,
    val createdMs: Long = System.currentTimeMillis(),
)

@Entity(tableName = "search_history")
data class SearchHistoryEntity(@PrimaryKey val query: String, val lastUsedMs: Long = System.currentTimeMillis())

/** Cached catalogue so the home screen works offline and starts instantly. */
@Entity(tableName = "movie_cache")
data class CachedMovieEntity(@PrimaryKey val id: String, val json: String, val addedMs: Long, val cachedMs: Long = System.currentTimeMillis())

@Dao
interface CustomSourceDao {
    @Query("SELECT * FROM custom_sources ORDER BY isDefault DESC, priority ASC, name COLLATE NOCASE")
    fun observeAll(): Flow<List<CustomSourceEntity>>

    @Query("SELECT * FROM custom_sources WHERE id = :id")
    suspend fun get(id: Long): CustomSourceEntity?

    @Query("SELECT COUNT(*) FROM custom_sources WHERE url = :url AND id != :exceptId")
    suspend fun countWithUrl(url: String, exceptId: Long = 0): Int

    @Insert suspend fun insert(e: CustomSourceEntity): Long
    @Update suspend fun update(e: CustomSourceEntity)
    @Delete suspend fun delete(e: CustomSourceEntity)

    @Query("UPDATE custom_sources SET isDefault = (id = :id)")
    suspend fun setDefault(id: Long)
}

@Dao
interface FavoriteDao {
    @Query("SELECT movieId FROM favorites ORDER BY addedMs DESC") fun observeIds(): Flow<List<String>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun add(e: FavoriteEntity)
    @Query("DELETE FROM favorites WHERE movieId = :id") suspend fun remove(id: String)
}

@Dao
interface ProgressDao {
    @Query("SELECT * FROM playback_progress ORDER BY updatedMs DESC") fun observeAll(): Flow<List<PlaybackProgressEntity>>
    @Query("SELECT * FROM playback_progress WHERE movieId = :id") suspend fun get(id: String): PlaybackProgressEntity?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsert(e: PlaybackProgressEntity)
    @Query("DELETE FROM playback_progress") suspend fun clear()
}

@Dao
interface SavedFilterDao {
    @Query("SELECT * FROM saved_filters ORDER BY createdMs DESC") fun observeAll(): Flow<List<SavedFilterEntity>>
    @Insert suspend fun insert(e: SavedFilterEntity): Long
    @Delete suspend fun delete(e: SavedFilterEntity)
}

@Dao
interface SearchHistoryDao {
    @Query("SELECT * FROM search_history ORDER BY lastUsedMs DESC LIMIT 20") fun observeRecent(): Flow<List<SearchHistoryEntity>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun record(e: SearchHistoryEntity)
    @Query("DELETE FROM search_history") suspend fun clear()
}

@Dao
interface MovieCacheDao {
    @Query("SELECT * FROM movie_cache ORDER BY addedMs DESC") suspend fun all(): List<CachedMovieEntity>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertAll(items: List<CachedMovieEntity>)
    @Query("DELETE FROM movie_cache WHERE cachedMs < :olderThan") suspend fun prune(olderThan: Long)
}

@Database(
    entities = [
        CustomSourceEntity::class, FavoriteEntity::class, PlaybackProgressEntity::class,
        SavedFilterEntity::class, SearchHistoryEntity::class, CachedMovieEntity::class,
    ],
    version = 1,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun customSources(): CustomSourceDao
    abstract fun favorites(): FavoriteDao
    abstract fun progress(): ProgressDao
    abstract fun savedFilters(): SavedFilterDao
    abstract fun searchHistory(): SearchHistoryDao
    abstract fun movieCache(): MovieCacheDao

    companion object {
        fun create(context: Context) =
            Room.databaseBuilder(context, AppDatabase::class.java, "cinetv.db").build()
    }
}
