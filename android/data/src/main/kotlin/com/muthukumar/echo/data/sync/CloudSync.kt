package com.muthukumar.echo.data.sync

import android.content.Context
import android.util.Log
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import com.muthukumar.echo.capture.CaptureMode
import com.muthukumar.echo.data.db.EchoDatabase
import com.muthukumar.echo.data.db.EntryEntity
import com.muthukumar.echo.data.lexicon.LanguageModel
import com.muthukumar.echo.data.settings.KeyboardSettings
import com.muthukumar.echo.data.settings.SettingsRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.Date
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Everything that talks to Firestore, all under `users/{uid}`:
 * - uploads captured entries (`entries/{id}`, status `pending`), never overwriting one that exists,
 *   because the MCP server may already have corrected it;
 * - keeps `settings/app` (filters, denylist) in sync;
 * - backs up learned words and n-grams in `lexicon/{chunkId}` and restores them after a reinstall.
 *
 * Only the sync worker and sign-in call this, never the typing path.
 */
@Singleton
class CloudSync @Inject constructor(
    @ApplicationContext context: Context,
    private val db: EchoDatabase,
    private val settingsRepo: SettingsRepository,
    private val languageModel: LanguageModel,
) {
    data class Status(val lastSyncAt: Long = 0L, val lastBackupAt: Long = 0L, val lastError: String? = null)

    private val prefs = context.getSharedPreferences("echo_sync", Context.MODE_PRIVATE)
    private val _status = MutableStateFlow(readStatus())
    val status: StateFlow<Status> = _status
    private val lock = Mutex()

    private val firestore get() = FirebaseFirestore.getInstance()
    private fun user(uid: String) = firestore.collection("users").document(uid)

    suspend fun run(forceBackup: Boolean) = lock.withLock {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: run {
            Log.i(TAG, "not signed in; entries wait on the phone")
            return@withLock
        }
        val uploaded = uploadEntries(uid)
        val s = settingsRepo.settings.first()
        if (s.captureRulesChangedAt > prefs.getLong(K_SETTINGS_PUSHED, 0L)) pushSettings(uid, s)
        val now = System.currentTimeMillis()
        if (s.backupLexicon && (forceBackup || now - prefs.getLong(K_BACKUP, 0L) > BACKUP_EVERY_MS)) backupLexicon(uid)
        prefs.edit().putLong(K_SYNC, now).remove(K_ERROR).apply()
        _status.value = readStatus()
        Log.i(TAG, "sync done: $uploaded entries uploaded")
    }

    fun recordError(t: Throwable) {
        prefs.edit().putString(K_ERROR, t.message ?: t.javaClass.simpleName).apply()
        _status.value = readStatus()
    }

    // ---- entries ----

    private suspend fun uploadEntries(uid: String): Int {
        val dao = db.entries()
        var total = 0
        while (true) {
            val batch = dao.unsynced(BATCH)
            if (batch.isEmpty()) return total
            for (e in batch) {
                val ref = user(uid).collection("entries").document(e.id)
                createIfMissing(ref, e.toFirestore())
                dao.markSynced(e.id, System.currentTimeMillis())
                total++
            }
        }
    }

    /** A retry after a lost acknowledgement must not reset an entry the server already corrected. */
    private suspend fun createIfMissing(ref: DocumentReference, data: Map<String, Any?>) {
        firestore.runTransaction { tx ->
            if (!tx.get(ref).exists()) tx.set(ref, data)
        }.await()
    }

    private fun EntryEntity.toFirestore(): Map<String, Any?> = mapOf(
        "text" to text,
        "source" to source,
        "appId" to appId,
        "appName" to appName,
        "device" to device,
        "createdAt" to Timestamp(Date(createdAt)),
        "wordCount" to wordCount,
        "englishScore" to englishScore,
        "hash" to hash,
        "status" to "pending",
        "typingStats" to mapOf(
            "backspaces" to backspaces,
            "swipedWords" to swipedWords,
            "tappedWords" to tappedWords,
            "durationMs" to durationMs,
        ),
        "autocorrections" to Json.parseToJsonElement(autocorrections).let { arr ->
            (arr as kotlinx.serialization.json.JsonArray).map { o ->
                mapOf("typed" to o.jsonObject["typed"]?.jsonPrimitive?.content, "corrected" to o.jsonObject["corrected"]?.jsonPrimitive?.content)
            }
        },
        "captureMethod" to captureMethod,
    )

    /** Remove an entry from Firestore too. Firestore queues the delete while offline. */
    fun deleteEntry(id: String) {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        user(uid).collection("entries").document(id).delete()
    }

    // ---- settings/app ----

    private suspend fun pushSettings(uid: String, s: KeyboardSettings) {
        user(uid).collection("settings").document("app").set(mapOf(
            "minWords" to s.minWords,
            "englishRatio" to s.englishPercent / 100.0,
            "captureMode" to s.captureMode.name.lowercase(),
            "denylist" to s.deniedApps.sorted(),
            "undenied" to s.undeniedApps.sorted(),
            "allowlist" to s.allowedApps.sorted(),
            "changedAt" to s.captureRulesChangedAt,
            "updatedAt" to FieldValue.serverTimestamp(),
        ), SetOptions.merge()).await()
        prefs.edit().putLong(K_SETTINGS_PUSHED, s.captureRulesChangedAt).apply()
    }

    /** After sign-in on a fresh install: take the synced filters and denylist if none were set here. */
    suspend fun pullSettings(uid: String) {
        val local = settingsRepo.settings.first()
        val doc = user(uid).collection("settings").document("app").get().await()
        if (!doc.exists()) return
        val remoteChanged = doc.getLong("changedAt") ?: 0L
        if (local.captureRulesChangedAt >= remoteChanged) return
        @Suppress("UNCHECKED_CAST")
        fun set(name: String) = (doc.get(name) as? List<String>)?.toSet() ?: emptySet()
        settingsRepo.update {
            it.copy(
                minWords = doc.getLong("minWords")?.toInt() ?: it.minWords,
                englishPercent = doc.getDouble("englishRatio")?.let { r -> (r * 100).toInt() } ?: it.englishPercent,
                captureMode = if (doc.getString("captureMode") == "allowlist") CaptureMode.ALLOWLIST else CaptureMode.DENYLIST,
                deniedApps = set("denylist"),
                undeniedApps = set("undenied"),
                allowedApps = set("allowlist"),
                captureRulesChangedAt = remoteChanged,
            )
        }
        prefs.edit().putLong(K_SETTINGS_PUSHED, remoteChanged).apply()
    }

    // ---- lexicon backup ----

    /**
     * Writes the learned data as JSON in chunks under one generation stamp, then removes chunks of
     * older generations. A restore only uses a generation whose chunks are all present.
     */
    suspend fun backupLexicon(uid: String) {
        val json = languageModel.exportJson()
        val chunks = json.chunked(CHUNK_CHARS)
        val generation = System.currentTimeMillis()
        val col = user(uid).collection("lexicon")
        val batch = firestore.batch()
        chunks.forEachIndexed { i, c ->
            batch.set(col.document("g$generation-%03d".format(i)), mapOf(
                "generation" to generation, "index" to i, "total" to chunks.size,
                "format" to LanguageModel.FORMAT, "data" to c, "createdAt" to FieldValue.serverTimestamp(),
            ))
        }
        batch.commit().await()
        val old = col.whereNotEqualTo("generation", generation).get().await()
        if (!old.isEmpty) firestore.batch().apply { old.documents.forEach { delete(it.reference) } }.commit().await()
        prefs.edit().putLong(K_BACKUP, System.currentTimeMillis()).apply()
        _status.value = readStatus()
        Log.i(TAG, "learned data backed up: ${json.length} chars in ${chunks.size} chunks")
    }

    /** After sign-in: bring learned data back if this phone has none (a reinstall). */
    suspend fun restoreLexiconIfEmpty(uid: String): Int {
        val engine = languageModel.awaitEngine().await()
        if (engine.history.rows().isNotEmpty()) return 0
        val docs = user(uid).collection("lexicon").get().await().documents
        val latest = docs.groupBy { it.getLong("generation") ?: 0L }.maxByOrNull { it.key }?.value ?: return 0
        val total = latest.first().getLong("total")?.toInt() ?: return 0
        if (latest.size != total) return 0
        val json = latest.sortedBy { it.getLong("index") ?: 0L }.joinToString("") { it.getString("data").orEmpty() }
        return languageModel.importJson(json).also { Log.i(TAG, "restored $it learned rows") }
    }

    private fun readStatus() = Status(prefs.getLong(K_SYNC, 0L), prefs.getLong(K_BACKUP, 0L), prefs.getString(K_ERROR, null))

    companion object {
        private const val TAG = "EchoSync"
        private const val BATCH = 50
        /** Well under Firestore's 1 MiB document limit. */
        private const val CHUNK_CHARS = 400_000
        private const val BACKUP_EVERY_MS = 24 * 3_600_000L
        private const val K_SYNC = "last_sync"
        private const val K_BACKUP = "last_backup"
        private const val K_ERROR = "last_error"
        private const val K_SETTINGS_PUSHED = "settings_pushed"
    }
}
