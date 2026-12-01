package com.muthukumar.echo.data.learn

import android.content.Context
import android.util.Log
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.Source
import com.muthukumar.echo.data.AppScope
import com.muthukumar.echo.data.db.EchoDatabase
import com.muthukumar.echo.data.db.EntryEntity
import com.muthukumar.echo.data.sync.Account
import com.muthukumar.echo.learn.Autocorrection
import com.muthukumar.echo.learn.Card
import com.muthukumar.echo.learn.CardType
import com.muthukumar.echo.learn.Cards
import com.muthukumar.echo.learn.Correction
import com.muthukumar.echo.learn.DayStats
import com.muthukumar.echo.learn.Drill
import com.muthukumar.echo.learn.WeeklyReport
import com.muthukumar.echo.learn.Entry
import com.muthukumar.echo.learn.EntryStatus
import com.muthukumar.echo.learn.Fsrs
import com.muthukumar.echo.learn.Issue
import com.muthukumar.echo.learn.Phrase
import com.muthukumar.echo.learn.PhraseOfTheDay
import com.muthukumar.echo.learn.Rating
import com.muthukumar.echo.learn.Review
import com.muthukumar.echo.learn.ReviewQueue
import com.muthukumar.echo.learn.Severity
import com.muthukumar.echo.learn.Srs
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.ZoneId
import java.util.Date
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The learning data under `users/{uid}`: entries with their corrections, cards, stats, phrases and
 * the review log. Reads are Firestore snapshot listeners, so screens work offline from the local
 * cache and update when the MCP server writes. Writes are not awaited: Firestore applies them to the
 * cache at once and sends them when online (awaiting would hang offline).
 *
 * Captured messages still on the phone (not signed in, or not uploaded yet) come from Room and are
 * shown with status LOCAL.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@Singleton
class LearningRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val account: Account,
    private val db: EchoDatabase,
    @AppScope private val scope: CoroutineScope,
) {
    private val firestore get() = FirebaseFirestore.getInstance()
    private fun user(uid: String) = firestore.collection("users").document(uid)
    private fun uid() = account.user.value?.uid
    val fsrs = Fsrs()

    /** A shared listener per signed-in user; stops 5 s after the last screen stops watching. */
    private fun <T> listen(query: (DocumentReference) -> Query, map: (DocumentSnapshot) -> T?): Flow<List<T>> =
        account.user.flatMapLatest { u ->
            if (u == null) flowOf(emptyList()) else callbackFlow {
                val reg = query(user(u.uid)).addSnapshotListener { snap, err ->
                    if (err != null) { Log.w(TAG, "listener failed", err); return@addSnapshotListener }
                    if (snap != null) trySend(snap.documents.mapNotNull { d -> runCatching { map(d) }.onFailure { Log.w(TAG, "bad doc ${d.reference.path}", it) }.getOrNull() })
                }
                awaitClose { reg.remove() }
            }
        }.shareIn(scope, SharingStarted.WhileSubscribed(5_000), replay = 1)

    val cards: Flow<List<Card>> = listen({ it.collection("cards") }, ::toCard)
    val stats: Flow<List<DayStats>> = listen({ it.collection("stats") }, ::toStats)
    val phrases: Flow<List<Phrase>> = listen({ it.collection("phrases").orderBy("createdAt", Query.Direction.DESCENDING) }, ::toPhrase)

    val drills: Flow<List<Drill>> = listen({ it.collection("drills").orderBy("createdAt", Query.Direction.DESCENDING).limit(200) }, ::toDrill)

    /** Weekly reports, newest week first (the document id is the Monday). */
    val reports: Flow<List<WeeklyReport>> = listen({ it.collection("reports").orderBy("createdAt", Query.Direction.DESCENDING).limit(52) }, ::toReport)
        .map { list -> list.sortedByDescending { it.weekStart } }

    /** Reviews since yesterday: enough to count new cards started today in any time zone. */
    val recentReviews: Flow<List<Review>> = listen({
        it.collection("reviews").whereGreaterThanOrEqualTo("reviewedAt", Timestamp(Date(System.currentTimeMillis() - 2 * Fsrs.DAY_MS)))
    }, ::toReview)

    private val remoteEntries: Flow<List<Entry>> =
        listen({ it.collection("entries").orderBy("createdAt", Query.Direction.DESCENDING).limit(ENTRY_WINDOW.toLong()) }, ::toEntry)

    /** Newest first: Firestore entries, plus messages still on the phone. */
    val entries: Flow<List<Entry>> = combine(account.user, remoteEntries, db.entries().recent(ENTRY_WINDOW)) { u, remote, local ->
        val ids = remote.mapTo(HashSet()) { it.id }
        val onPhone = local.filter { (u == null || !it.synced) && it.id !in ids }.map { it.toEntry() }
        (remote + onPhone).sortedByDescending { it.createdAt }
    }.shareIn(scope, SharingStarted.WhileSubscribed(5_000), replay = 1)

    /** One entry, also when it is older than the loaded window. */
    fun entry(id: String): Flow<Entry?> = account.user.flatMapLatest { u ->
        if (u == null) flowOf(null) else callbackFlow {
            val reg = user(u.uid).collection("entries").document(id).addSnapshotListener { snap, err ->
                if (err != null) { Log.w(TAG, "entry listener failed", err); return@addSnapshotListener }
                trySend(snap?.takeIf { it.exists() }?.let { runCatching { toEntry(it) }.getOrNull() })
            }
            awaitClose { reg.remove() }
        }
    }

    // ---- writes ----

    /** Rate a card: new FSRS state on the card, a review log row, and today's `reviewsDone`. */
    fun rate(card: Card, rating: Rating, attempt: String, now: Long = System.currentTimeMillis()): Srs {
        val next = fsrs.review(card.srs, rating, now)
        val uid = uid() ?: return next
        val u = user(uid)
        val day = ReviewQueue.today(now, ZoneId.systemDefault()).toString()
        firestore.batch().apply {
            update(u.collection("cards").document(card.id), "srs", srsMap(next))
            set(u.collection("reviews").document(), mapOf(
                "cardId" to card.id, "rating" to rating.name.lowercase(), "myAttempt" to attempt.take(2000),
                "reviewedAt" to Timestamp(Date(now)), "wasNew" to card.srs.isNew,
            ))
            set(u.collection("stats").document(day), mapOf("reviewsDone" to FieldValue.increment(1)), SetOptions.merge())
        }.commit().addOnFailureListener { Log.w(TAG, "saving review failed", it) }
        return next
    }

    /** Save a natural phrase to the phrasebook; it becomes a phrase card due today. */
    fun savePhrase(text: String, entry: Entry?, note: String = "") {
        val uid = uid() ?: return
        val u = user(uid)
        val ref = u.collection("phrases").document()
        val now = System.currentTimeMillis()
        val phrase = Phrase(ref.id, text.trim(), entry?.id, note.trim(), now)
        val card = Cards.phraseCard(phrase, entry, now)
        firestore.batch().apply {
            set(ref, mapOf("text" to phrase.text, "fromEntryId" to phrase.fromEntryId, "note" to phrase.note, "createdAt" to Timestamp(Date(now))))
            set(u.collection("cards").document(card.id), cardMap(card))
        }.commit().addOnFailureListener { Log.w(TAG, "saving phrase failed", it) }
    }

    /** Create cards made on the phone (spelling cards from the autocorrect log). Existing ids are left alone by the caller. */
    fun addCards(cards: List<Card>) {
        if (cards.isEmpty()) return
        val u = user(uid() ?: return)
        firestore.batch().apply { cards.forEach { set(u.collection("cards").document(it.id), cardMap(it)) } }
            .commit().addOnFailureListener { Log.w(TAG, "saving cards failed", it) }
    }

    fun deletePhrase(id: String) {
        val u = user(uid() ?: return)
        firestore.batch().apply {
            delete(u.collection("phrases").document(id))
            delete(u.collection("cards").document(Cards.phraseCardId(id)))
        }.commit()
    }

    fun setStarred(entryId: String, starred: Boolean) {
        user(uid() ?: return).collection("entries").document(entryId).update("starred", starred)
    }

    /** Keep a waiting message out of correction. */
    fun dontCorrect(entry: Entry) {
        if (entry.status !in setOf(EntryStatus.PENDING, EntryStatus.ERROR)) return
        user(uid() ?: return).collection("entries").document(entry.id)
            .update(mapOf("status" to "skipped", "skipReason" to DONT_CORRECT, "lease" to FieldValue.delete()))
    }

    /**
     * Correct again on the next run. The old correction stays until then; the MCP server replaces it
     * in the stats instead of counting the entry twice.
     */
    fun rerun(entry: Entry) {
        if (entry.status == EntryStatus.LOCAL || entry.status == EntryStatus.PROCESSING) return
        user(uid() ?: return).collection("entries").document(entry.id)
            .update(mapOf("status" to "pending", "skipReason" to FieldValue.delete(), "error" to FieldValue.delete(), "lease" to FieldValue.delete()))
    }

    /** Delete a message from the phone and Firestore, with the cards made from it. */
    suspend fun deleteEntry(entry: Entry, cardsNow: List<Card>) {
        db.entries().delete(entry.id)
        val uid = uid() ?: return
        val u = user(uid)
        firestore.batch().apply {
            delete(u.collection("entries").document(entry.id))
            cardsNow.filter { it.entryId == entry.id && it.type != CardType.PHRASE }.forEach { delete(u.collection("cards").document(it.id)) }
            delete(u.collection("cards").document(Cards.sentenceCardId(entry.id)))
        }.commit()
    }

    // ---- one-shot read for the reminder and the widget ----

    data class Summary(val due: Int, val phrase: String?, val phraseFrom: String?)

    /** Due count and phrase of the day, from the server if it answers quickly, else the cache. */
    suspend fun summary(newLimit: Int, now: Long = System.currentTimeMillis()): Summary? {
        val uid = uid() ?: return null
        val u = user(uid)
        suspend fun q(query: Query) = withTimeoutOrNull(10_000) { runCatching { query.get(Source.DEFAULT).await() }.getOrNull() }
            ?: runCatching { query.get(Source.CACHE).await() }.getOrNull()
        val cards = q(u.collection("cards"))?.documents?.mapNotNull { runCatching { toCard(it) }.getOrNull() } ?: return null
        val reviews = q(u.collection("reviews").whereGreaterThanOrEqualTo("reviewedAt", Timestamp(Date(now - 2 * Fsrs.DAY_MS))))
            ?.documents?.mapNotNull { runCatching { toReview(it) }.getOrNull() }.orEmpty()
        val phrases = q(u.collection("phrases").orderBy("createdAt", Query.Direction.DESCENDING).limit(200))
            ?.documents?.mapNotNull { runCatching { toPhrase(it) }.getOrNull() }.orEmpty()
        val recent = if (phrases.isNotEmpty()) emptyList() else
            q(u.collection("entries").whereEqualTo("status", "corrected").orderBy("createdAt", Query.Direction.DESCENDING).limit(20))
                ?.documents?.mapNotNull { runCatching { toEntry(it) }.getOrNull() }.orEmpty()
        val zone = ZoneId.systemDefault()
        val due = ReviewQueue.build(cards, now, zone, newLimit, ReviewQueue.newStartedToday(reviews, now, zone)).size + ReviewQueue.practice(cards, now, zone).size
        val p = PhraseOfTheDay.pick(phrases, recent, ReviewQueue.today(now, zone))
        return Summary(due, p?.first, p?.second)
    }

    // ---- mapping ----

    private fun ms(v: Any?): Long? = when (v) {
        is Timestamp -> v.toDate().time
        is Date -> v.time
        is Number -> v.toLong()
        else -> null
    }

    @Suppress("UNCHECKED_CAST")
    private fun toEntry(d: DocumentSnapshot): Entry {
        val c = d.get("correction") as? Map<String, Any?>
        val ts = d.get("typingStats") as? Map<String, Any?>
        val ac = (d.get("autocorrections") as? List<Map<String, Any?>>).orEmpty()
            .mapNotNull { m -> (m["typed"] as? String)?.let { Autocorrection(it, m["corrected"] as? String ?: "") } }
        val text = d.getString("text").orEmpty()
        return Entry(
            id = d.id,
            text = text,
            source = d.getString("source") ?: "android",
            appId = d.getString("appId").orEmpty(),
            appName = d.getString("appName") ?: d.getString("appId").orEmpty(),
            createdAt = ms(d.get("createdAt")) ?: 0L,
            wordCount = d.getLong("wordCount")?.toInt() ?: text.split(Regex("\\s+")).count { it.isNotBlank() },
            status = EntryStatus.of(d.getString("status")),
            correction = c?.let(::toCorrection),
            autocorrections = ac,
            backspaces = (ts?.get("backspaces") as? Number)?.toInt() ?: 0,
            swipedWords = (ts?.get("swipedWords") as? Number)?.toInt() ?: 0,
            durationMs = (ts?.get("durationMs") as? Number)?.toLong() ?: 0L,
            starred = d.getBoolean("starred") ?: false,
            skipReason = d.getString("skipReason"),
            errorMessage = (d.get("error") as? Map<String, Any?>)?.get("message") as? String,
        )
    }

    @Suppress("UNCHECKED_CAST")
    private fun toCorrection(c: Map<String, Any?>) = Correction(
        minimal = c["minimal"] as? String ?: "",
        natural = c["natural"] as? String ?: "",
        tags = (c["tags"] as? List<String>).orEmpty(),
        issues = (c["issues"] as? List<Map<String, Any?>>).orEmpty().map { i ->
            Issue(i["original"] as? String ?: "", i["fix"] as? String ?: "", i["tag"] as? String ?: "", Severity.of(i["severity"] as? String), i["why"] as? String ?: "")
        },
        score = (c["score"] as? Number)?.toInt() ?: 0,
        model = c["model"] as? String,
        correctedAt = ms(c["correctedAt"]) ?: 0L,
    )

    @Suppress("UNCHECKED_CAST")
    private fun toCard(d: DocumentSnapshot): Card {
        val s = d.get("srs") as? Map<String, Any?> ?: emptyMap()
        val created = ms(d.get("createdAt")) ?: 0L
        return Card(
            id = d.id,
            type = CardType.of(d.getString("type")),
            entryId = d.getString("entryId"),
            front = d.getString("front").orEmpty(),
            back = d.getString("back").orEmpty(),
            tags = (d.get("tags") as? List<String>).orEmpty(),
            srs = Srs(
                due = ms(s["due"]) ?: created,
                stability = (s["stability"] as? Number)?.toDouble() ?: 0.0,
                difficulty = (s["difficulty"] as? Number)?.toDouble() ?: 0.0,
                reps = (s["reps"] as? Number)?.toInt() ?: 0,
                lapses = (s["lapses"] as? Number)?.toInt() ?: 0,
                lastReviewedAt = ms(s["lastReviewedAt"]),
            ),
            createdAt = created,
        )
    }

    @Suppress("UNCHECKED_CAST")
    private fun toStats(d: DocumentSnapshot) = DayStats(
        day = d.id,
        entries = d.getLong("entries")?.toInt() ?: 0,
        words = d.getLong("words")?.toInt() ?: 0,
        errorsByTag = (d.get("errorsByTag") as? Map<String, Any?>).orEmpty().mapValues { (it.value as? Number)?.toInt() ?: 0 },
        errorsPer100Words = d.getDouble("errorsPer100Words") ?: 0.0,
        reviewsDone = d.getLong("reviewsDone")?.toInt() ?: 0,
    )

    private fun toPhrase(d: DocumentSnapshot) = Phrase(d.id, d.getString("text").orEmpty(), d.getString("fromEntryId"), d.getString("note").orEmpty(), ms(d.get("createdAt")) ?: 0L)

    private fun toDrill(d: DocumentSnapshot) = Drill(
        d.id, d.getString("tag").orEmpty(), d.getString("prompt").orEmpty(), d.getString("answer").orEmpty(),
        d.getString("explanation").orEmpty(), ms(d.get("createdAt")) ?: 0L,
    )

    @Suppress("UNCHECKED_CAST")
    private fun toReport(d: DocumentSnapshot) = WeeklyReport(
        d.id, d.getString("markdown").orEmpty(), (d.get("focusTags") as? List<String>).orEmpty(), ms(d.get("createdAt")) ?: 0L,
    )

    private fun toReview(d: DocumentSnapshot) = Review(d.getString("cardId").orEmpty(), Rating.of(d.getString("rating")), ms(d.get("reviewedAt")) ?: 0L, d.getBoolean("wasNew") ?: false)

    private fun EntryEntity.toEntry(): Entry {
        val ac = runCatching {
            (Json.parseToJsonElement(autocorrections) as JsonArray).map { o ->
                Autocorrection(o.jsonObject["typed"]?.jsonPrimitive?.content.orEmpty(), o.jsonObject["corrected"]?.jsonPrimitive?.content.orEmpty())
            }
        }.getOrDefault(emptyList())
        return Entry(id, text, source, appId, appName, createdAt, wordCount, EntryStatus.LOCAL, null, ac, backspaces, swipedWords, durationMs)
    }

    private fun srsMap(s: Srs) = mapOf(
        "due" to Timestamp(Date(s.due)), "stability" to s.stability, "difficulty" to s.difficulty,
        "reps" to s.reps, "lapses" to s.lapses, "lastReviewedAt" to s.lastReviewedAt?.let { Timestamp(Date(it)) },
    )

    private fun cardMap(c: Card) = mapOf(
        "type" to c.type.name.lowercase(), "entryId" to c.entryId, "front" to c.front, "back" to c.back,
        "tags" to c.tags, "srs" to srsMap(c.srs), "createdAt" to Timestamp(Date(c.createdAt)),
    )

    companion object {
        private const val TAG = "EchoLearn"
        const val ENTRY_WINDOW = 1000
        const val DONT_CORRECT = "You chose not to correct this one"
    }
}
