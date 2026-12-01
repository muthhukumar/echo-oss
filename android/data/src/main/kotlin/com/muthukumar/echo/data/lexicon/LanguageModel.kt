package com.muthukumar.echo.data.lexicon

import android.content.Context
import android.os.SystemClock
import android.util.Log
import com.muthukumar.echo.data.AppScope
import com.muthukumar.echo.data.db.EchoDatabase
import com.muthukumar.echo.data.db.NgramEntity
import com.muthukumar.echo.data.db.OpenerEntity
import com.muthukumar.echo.engine.Dictionary
import com.muthukumar.echo.engine.GestureDecoder
import com.muthukumar.echo.engine.Openers
import com.muthukumar.echo.engine.Predictor
import com.muthukumar.echo.engine.UserHistory
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The on-device language model shared by the keyboard and the app (same process): the bundled
 * dictionary, the personal n-gram history, and the predictor and gesture decoder built on them.
 *
 * Loading happens once in the background. The history is kept in memory for the typing path and
 * every change is written to Room in small batches, never on the typing thread.
 */
@Singleton
class LanguageModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val db: EchoDatabase,
    @AppScope private val scope: CoroutineScope,
) {
    class Engine(val dictionary: Dictionary, val history: UserHistory, val predictor: Predictor, val gestures: GestureDecoder, val openers: Openers)

    private val ready = CompletableDeferred<Engine>()
    private val _version = MutableStateFlow(0)

    /** Bumps whenever learned data changes from outside the typing path (editor, import, clear). */
    val version: StateFlow<Int> = _version

    /** Null until loaded (usually ~0.5 s after the process starts). */
    @Volatile var engine: Engine? = null
        private set

    private sealed interface Op {
        data class Put(val row: UserHistory.Row) : Op
        data class Remove(val order: UserHistory.Order, val key: String) : Op
        data object Clear : Op
    }
    private val writes = Channel<Op>(Channel.UNLIMITED)

    init {
        scope.launch(Dispatchers.IO) { load() }
        scope.launch(Dispatchers.IO) { writeLoop() }
    }

    fun awaitEngine(): Deferred<Engine> = ready

    private suspend fun load() {
        try {
            val t0 = SystemClock.elapsedRealtime()
            val dict = context.assets.open(DICT_ASSET).use { Dictionary.load(it) }
            val t1 = SystemClock.elapsedRealtime()
            val history = UserHistory()
            history.load(db.ngrams().all().map { it.toRow() })
            history.listener = object : UserHistory.Listener {
                override fun onChanged(row: UserHistory.Row) { writes.trySend(Op.Put(row)) }
                override fun onRemoved(order: UserHistory.Order, key: String) { writes.trySend(Op.Remove(order, key)) }
                override fun onCleared() { writes.trySend(Op.Clear) }
            }
            val gestures = GestureDecoder(dict, minFreq = 1)
            val openers = loadOpeners()
            val e = Engine(dict, history, Predictor(dict, history), gestures, openers)
            engine = e
            ready.complete(e)
            Log.i(TAG, "dictionary ${dict.size} words in ${t1 - t0} ms, ready in ${SystemClock.elapsedRealtime() - t0} ms, ${history.wordCount} personal words")
        } catch (t: Throwable) {
            Log.e(TAG, "language model failed to load", t)
            ready.completeExceptionally(t)
        }
    }

    private suspend fun loadOpeners(): Openers {
        val dao = db.openers()
        dao.deleteOlderThan(System.currentTimeMillis() - OPENER_KEEP_MS)
        val openers = Openers()
        openers.load(dao.recent(Openers.MAX_EVENTS).map { Openers.Event(it.app, it.text, it.minute, it.at) })
        openers.listener = Openers.Listener { ev ->
            scope.launch(Dispatchers.IO) {
                try { dao.insert(OpenerEntity(app = ev.app, text = ev.text, minute = ev.minute, at = ev.at)) }
                catch (t: Throwable) { Log.e(TAG, "saving an opener failed", t) }
            }
        }
        return openers
    }

    /** Coalesce changes for a moment, then write them in one transaction. */
    private suspend fun writeLoop() {
        val pending = LinkedHashMap<Pair<Int, String>, NgramEntity?>()
        while (true) {
            val first = writes.receive()
            apply(first, pending)
            delay(1_500)
            while (true) apply(writes.tryReceive().getOrNull() ?: break, pending)
            val dao = db.ngrams()
            val upserts = pending.values.filterNotNull()
            val removes = pending.filterValues { it == null }.keys
            pending.clear()
            try {
                if (upserts.isNotEmpty()) dao.upsert(upserts)
                removes.forEach { dao.delete(it.first, it.second) }
            } catch (t: Throwable) {
                Log.e(TAG, "saving learned words failed", t)
            }
        }
    }

    private suspend fun apply(op: Op, pending: MutableMap<Pair<Int, String>, NgramEntity?>) {
        when (op) {
            is Op.Put -> pending[op.row.order.ordinal + 1 to op.row.key] = op.row.toEntity()
            is Op.Remove -> pending[op.order.ordinal + 1 to op.key] = null
            Op.Clear -> { pending.clear(); db.ngrams().clear() }
        }
    }

    // ---- learned-data management (app side) ----

    suspend fun clear() {
        val e = ready.await()
        e.history.clear()
        e.openers.clear()
        withContext(Dispatchers.IO) { db.openers().clear() }
        _version.value++
    }

    suspend fun forget(word: String) {
        ready.await().history.forget(word)
        _version.value++
    }

    suspend fun addWord(word: String) {
        ready.await().history.addManual(word.trim())
        _version.value++
    }

    suspend fun personalWords(): List<UserHistory.Row> {
        val e = ready.await()
        return e.history.personalWords(e.dictionary)
    }

    suspend fun exportJson(): String = withContext(Dispatchers.Default) {
        val rows = ready.await().history.rows()
        json.encodeToString(LexiconExport.serializer(), LexiconExport(
            format = FORMAT,
            exportedAt = System.currentTimeMillis(),
            ngrams = rows.map { ExportRow(it.order.ordinal + 1, it.key, it.spelling, it.count, it.lastUsed) },
        ))
    }

    /** Merge an export into the current data; returns the number of rows read. */
    suspend fun importJson(text: String): Int = withContext(Dispatchers.Default) {
        val data = json.decodeFromString(LexiconExport.serializer(), text)
        require(data.format == FORMAT) { "Not an Echo learned-data file" }
        val rows = data.ngrams.mapNotNull { r ->
            val order = UserHistory.Order.entries.getOrNull(r.order - 1) ?: return@mapNotNull null
            UserHistory.Row(order, r.key, r.spelling, r.count, r.lastUsed)
        }
        ready.await().history.load(rows, merge = true)
        _version.value++
        rows.size
    }

    @Serializable
    data class LexiconExport(val format: String, val exportedAt: Long, val ngrams: List<ExportRow>)

    @Serializable
    data class ExportRow(val order: Int, val key: String, val spelling: String, val count: Int, val lastUsed: Long)

    private fun NgramEntity.toRow() = UserHistory.Row(UserHistory.Order.entries[order - 1], key, spelling, count, lastUsed)
    private fun UserHistory.Row.toEntity() = NgramEntity(order.ordinal + 1, key, spelling, count, lastUsed)

    companion object {
        private const val TAG = "EchoLM"
        const val DICT_ASSET = "dict/en_main.ecd"
        const val FORMAT = "echo-lexicon-v1"
        /** Openers older than a year are dropped; recency has faded them to almost nothing by then. */
        const val OPENER_KEEP_MS = 365L * 86_400_000
        private val json = Json { ignoreUnknownKeys = true; prettyPrint = false }
    }
}
