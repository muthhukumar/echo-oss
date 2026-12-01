package com.muthukumar.echo.data.capture

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import com.muthukumar.echo.capture.Deduper
import com.muthukumar.echo.capture.EntryFilter
import com.muthukumar.echo.capture.EntryFilter.Verdict
import com.muthukumar.echo.data.AppScope
import com.muthukumar.echo.data.db.CaptureDayEntity
import com.muthukumar.echo.data.db.EchoDatabase
import com.muthukumar.echo.data.db.EntryEntity
import com.muthukumar.echo.data.lexicon.LanguageModel
import com.muthukumar.echo.data.settings.SettingsRepository
import com.muthukumar.echo.data.sync.SyncScheduler
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Where the keyboard hands finished messages. Applies the filters and the dedupe on the device,
 * stores entries in Room, counts what was dropped, and asks the sync worker to upload. Nothing here
 * runs on the typing thread.
 */
@Singleton
class CaptureStore @Inject constructor(
    @ApplicationContext private val context: Context,
    private val db: EchoDatabase,
    private val languageModel: LanguageModel,
    private val settingsRepo: SettingsRepository,
    private val sync: SyncScheduler,
    @AppScope private val scope: CoroutineScope,
) {
    /** One finished message from the keyboard, with what the keyboard saw while it was typed. */
    data class Raw(
        val text: String,
        val appId: String,
        val trigger: String,
        val at: Long,
        val backspaces: Int,
        val swipedWords: Int,
        val tappedWords: Int,
        val durationMs: Long,
        val autocorrections: List<Pair<String, String>>,
    )

    private val deduper = Deduper(DEDUPE_MS) { System.currentTimeMillis() }
    private val dayLock = Mutex()

    fun submit(raw: Raw) {
        scope.launch(Dispatchers.IO) {
            try { save(raw) } catch (t: Throwable) { Log.e(TAG, "saving a captured message failed", t) }
        }
    }

    /** Returns what happened to the message (for tests and logs). */
    suspend fun save(raw: Raw): Verdict.Kind? {
        val s = settingsRepo.settings.first()
        val dict = languageModel.awaitEngine().await().dictionary
        val filter = EntryFilter(minWords = s.minWords, englishRatio = s.englishPercent / 100.0, isEnglishWord = dict::contains)
        val v = filter.check(raw.text)
        val day = dayKey(raw.at)
        if (v.kind == Verdict.Kind.SKIP) {
            Log.i(TAG, "skipped (${v.reason}) from ${raw.appId}")
            bump(day) { it.copy(filtered = it.filtered + 1) }
            return v.kind
        }
        val hash = EntryFilter.hash(v.text)
        val dao = db.entries()
        if (!deduper.firstTime(raw.appId, hash) || dao.countRecent(raw.appId, hash, raw.at - DEDUPE_MS) > 0) {
            Log.i(TAG, "duplicate from ${raw.appId} (${raw.trigger})")
            bump(day) { it.copy(duplicates = it.duplicates + 1) }
            return null
        }
        if (v.kind == Verdict.Kind.LOCAL) {
            // Mostly not English (e.g. Tanglish): counted, never stored or uploaded.
            Log.i(TAG, "not English (${"%.2f".format(v.englishScore)}) from ${raw.appId}")
            bump(day) { it.copy(notEnglish = it.notEnglish + 1) }
            return v.kind
        }
        dao.insert(
            EntryEntity(
                id = UUID.randomUUID().toString(),
                text = v.text,
                source = "android",
                appId = raw.appId,
                appName = appName(raw.appId),
                device = deviceName,
                createdAt = raw.at,
                wordCount = v.wordCount,
                englishScore = v.englishScore,
                hash = hash,
                status = "pending",
                backspaces = raw.backspaces,
                swipedWords = raw.swipedWords,
                tappedWords = raw.tappedWords,
                durationMs = raw.durationMs,
                autocorrections = buildJsonArray {
                    raw.autocorrections.forEach { (t, c) -> add(buildJsonObject { put("typed", t); put("corrected", c) }) }
                }.toString(),
                captureMethod = "field-read",
                trigger = raw.trigger,
            )
        )
        Log.i(TAG, "captured ${v.wordCount} words from ${raw.appId} (${raw.trigger})")
        bump(day) { it.copy(uploaded = it.uploaded + 1) }
        sync.requestSync()
        return v.kind
    }

    fun recent(limit: Int = 50): Flow<List<EntryEntity>> = db.entries().recent(limit)
    fun today(): Flow<CaptureDayEntity?> = db.entries().dayFlow(dayKey(System.currentTimeMillis()))
    fun unsyncedCount(): Flow<Int> = db.entries().unsyncedCount()

    private suspend fun bump(day: String, f: (CaptureDayEntity) -> CaptureDayEntity) = dayLock.withLock {
        val dao = db.entries()
        dao.upsertDay(f(dao.day(day) ?: CaptureDayEntity(day)))
    }

    private fun appName(pkg: String): String = try {
        val pm = context.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    } catch (_: PackageManager.NameNotFoundException) { pkg }

    private val deviceName: String by lazy {
        val m = Build.MODEL.orEmpty()
        if (m.startsWith(Build.MANUFACTURER.orEmpty(), ignoreCase = true)) m else "${Build.MANUFACTURER} $m"
    }

    companion object {
        private const val TAG = "EchoCapture"
        const val DEDUPE_MS = 10 * 60_000L
        fun dayKey(at: Long): String = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).toLocalDate().toString()
    }
}
