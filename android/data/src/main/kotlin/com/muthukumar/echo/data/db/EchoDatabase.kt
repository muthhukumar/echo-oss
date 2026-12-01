package com.muthukumar.echo.data.db

import androidx.room.AutoMigration
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/** One personal n-gram. [order] 1 = word, 2 = word pair, 3 = three words; [key] is normalized. */
@Entity(tableName = "ngram", primaryKeys = ["order", "key"])
data class NgramEntity(
    val order: Int,
    val key: String,
    val spelling: String,
    /** Negative for words added by hand in the learned-words editor. */
    val count: Int,
    val lastUsed: Long,
)

@Dao
interface NgramDao {
    @Query("SELECT * FROM ngram")
    suspend fun all(): List<NgramEntity>

    @Upsert
    suspend fun upsert(rows: List<NgramEntity>)

    @Query("DELETE FROM ngram WHERE `order` = :order AND `key` = :key")
    suspend fun delete(order: Int, key: String)

    @Query("DELETE FROM ngram")
    suspend fun clear()
}

/** One opening: what was typed first in an empty field of [app], at [minute] of the local day. */
@Entity(tableName = "opener", indices = [androidx.room.Index("at")])
data class OpenerEntity(
    @androidx.room.PrimaryKey(autoGenerate = true) val id: Long = 0,
    val app: String,
    val text: String,
    val minute: Int,
    val at: Long,
)

@Dao
interface OpenerDao {
    @Query("SELECT * FROM opener ORDER BY at DESC LIMIT :limit")
    suspend fun recent(limit: Int): List<OpenerEntity>

    @androidx.room.Insert
    suspend fun insert(row: OpenerEntity)

    @Query("DELETE FROM opener WHERE at < :before")
    suspend fun deleteOlderThan(before: Long)

    @Query("DELETE FROM opener")
    suspend fun clear()
}

/** Clipboard history item. Unpinned items expire after an hour. */
@Entity(tableName = "clip")
data class ClipEntity(
    @androidx.room.PrimaryKey(autoGenerate = true) val id: Long = 0,
    val text: String,
    val createdAt: Long,
    val pinned: Boolean = false,
)

@Dao
interface ClipDao {
    @Query("SELECT * FROM clip WHERE pinned = 1 OR createdAt >= :since ORDER BY pinned DESC, createdAt DESC LIMIT 40")
    fun recent(since: Long): Flow<List<ClipEntity>>

    @Query("SELECT * FROM clip WHERE text = :text LIMIT 1")
    suspend fun find(text: String): ClipEntity?

    @Upsert
    suspend fun upsert(clip: ClipEntity): Long

    @Query("UPDATE clip SET pinned = :pinned WHERE id = :id")
    suspend fun setPinned(id: Long, pinned: Boolean)

    @Query("DELETE FROM clip WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM clip WHERE pinned = 0 AND createdAt < :before")
    suspend fun deleteExpired(before: Long)

    @Query("DELETE FROM clip WHERE pinned = 0")
    suspend fun clearUnpinned()
}

@Database(
    entities = [NgramEntity::class, ClipEntity::class, EntryEntity::class, CaptureDayEntity::class, OpenerEntity::class],
    version = 3,
    exportSchema = true,
    autoMigrations = [AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3)],
)
abstract class EchoDatabase : RoomDatabase() {
    abstract fun ngrams(): NgramDao
    abstract fun clips(): ClipDao
    abstract fun entries(): EntryDao
    abstract fun openers(): OpenerDao
}
