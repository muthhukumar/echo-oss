package com.muthukumar.echo.data.db

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/**
 * A captured message, kept on the phone forever (only the user deletes entries) and uploaded to
 * `users/{uid}/entries/{id}` by the sync worker. Field names follow the Firestore data model.
 */
@Entity(tableName = "entry", indices = [Index("hash"), Index("synced"), Index("createdAt")])
data class EntryEntity(
    @PrimaryKey val id: String,
    val text: String,
    val source: String,
    val appId: String,
    val appName: String,
    val device: String,
    val createdAt: Long,
    val wordCount: Int,
    val englishScore: Double,
    val hash: String,
    /** pending, processing, corrected, skipped, error (set by the MCP server after upload). */
    val status: String,
    val backspaces: Int,
    val swipedWords: Int,
    val tappedWords: Int,
    val durationMs: Long,
    /** JSON array of {typed, corrected}. */
    val autocorrections: String,
    /** field-read (Android) or reconstructed (Mac fallback). */
    val captureMethod: String,
    /** What finished the message: action, cleared, focus-lost. Local only, for debugging capture. */
    val trigger: String,
    val synced: Boolean = false,
    val syncedAt: Long = 0L,
)

/** Per-day counts, including messages that are never stored or uploaded (filtered, not English). */
@Entity(tableName = "capture_day")
data class CaptureDayEntity(
    @PrimaryKey val day: String,
    val uploaded: Int = 0,
    val notEnglish: Int = 0,
    val filtered: Int = 0,
    val duplicates: Int = 0,
)

@Dao
interface EntryDao {
    @Insert
    suspend fun insert(entry: EntryEntity)

    @Query("SELECT COUNT(*) FROM entry WHERE appId = :appId AND hash = :hash AND createdAt >= :since")
    suspend fun countRecent(appId: String, hash: String, since: Long): Int

    @Query("SELECT * FROM entry WHERE synced = 0 ORDER BY createdAt LIMIT :limit")
    suspend fun unsynced(limit: Int): List<EntryEntity>

    @Query("UPDATE entry SET synced = 1, syncedAt = :at WHERE id = :id")
    suspend fun markSynced(id: String, at: Long)

    @Query("SELECT COUNT(*) FROM entry WHERE synced = 0")
    fun unsyncedCount(): Flow<Int>

    @Query("SELECT * FROM entry ORDER BY createdAt DESC LIMIT :limit")
    fun recent(limit: Int): Flow<List<EntryEntity>>

    @Query("SELECT COUNT(*) FROM entry")
    fun count(): Flow<Int>

    @Query("DELETE FROM entry WHERE id = :id")
    suspend fun delete(id: String)

    @Query("SELECT * FROM capture_day WHERE day = :day")
    suspend fun day(day: String): CaptureDayEntity?

    @Query("SELECT * FROM capture_day WHERE day = :day")
    fun dayFlow(day: String): Flow<CaptureDayEntity?>

    @Upsert
    suspend fun upsertDay(day: CaptureDayEntity)
}
