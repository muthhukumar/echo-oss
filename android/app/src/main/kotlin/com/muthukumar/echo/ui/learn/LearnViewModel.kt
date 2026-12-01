package com.muthukumar.echo.ui.learn

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.muthukumar.echo.PhraseWidget
import com.muthukumar.echo.data.learn.LearningRepository
import com.muthukumar.echo.data.settings.SettingsRepository
import com.muthukumar.echo.learn.Card
import com.muthukumar.echo.learn.CardType
import com.muthukumar.echo.learn.DayStats
import com.muthukumar.echo.learn.Drill
import com.muthukumar.echo.learn.Drills
import com.muthukumar.echo.learn.SpellingCards
import com.muthukumar.echo.learn.WeeklyReport
import com.muthukumar.echo.learn.Entry
import com.muthukumar.echo.learn.EntryStatus
import com.muthukumar.echo.learn.Insights
import com.muthukumar.echo.learn.Phrase
import com.muthukumar.echo.learn.PhraseOfTheDay
import com.muthukumar.echo.learn.Rating
import com.muthukumar.echo.learn.Review
import com.muthukumar.echo.learn.ReviewQueue
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject

@HiltViewModel
class LearnViewModel @Inject constructor(
    private val app: Application,
    private val repo: LearningRepository,
    settingsRepo: SettingsRepository,
) : AndroidViewModel(app) {
    private val zone: ZoneId get() = ZoneId.systemDefault()

    /** null until the first snapshot arrives (shown as loading, not as "empty"). */
    val cards: StateFlow<List<Card>?> = repo.cards.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val entries: StateFlow<List<Entry>?> = repo.entries.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val stats: StateFlow<List<DayStats>?> = repo.stats.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val phrases: StateFlow<List<Phrase>?> = repo.phrases.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val drills: StateFlow<List<Drill>?> = repo.drills.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val reports: StateFlow<List<WeeklyReport>?> = repo.reports.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    private val reviews: StateFlow<List<Review>> = repo.recentReviews.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    private val newLimit = settingsRepo.settings.map { it.newCardsPerDay }.distinctUntilChanged()

    /** Today's queue, recomputed whenever a card, the review log or the limit changes. */
    val queue: StateFlow<List<Card>> = combine(cards, reviews, newLimit) { cs, rs, limit ->
        val now = System.currentTimeMillis()
        ReviewQueue.build(cs.orEmpty(), now, zone, limit, ReviewQueue.newStartedToday(rs, now, zone))
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Drills due today (the Practice screen). */
    val practiceQueue: StateFlow<List<Card>> = cards.map { ReviewQueue.practice(it.orEmpty(), System.currentTimeMillis(), zone) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun drill(card: Card): Drill? = drills.value?.firstOrNull { it.id == Drills.drillId(card.id) }

    data class PracticeState(val due: Int, val total: Int, val tags: List<String>)
    data class HomeExtras(val practice: PracticeState?, val report: WeeklyReport?)

    /** Practice and the latest weekly report for Home: the report shows for the two weeks after it. */
    val extras: StateFlow<HomeExtras> = combine(practiceQueue, cards, reports) { pq, cs, rs ->
        val drillCards = cs.orEmpty().filter { it.type == CardType.DRILL }
        val practice = if (drillCards.isEmpty()) null else PracticeState(
            due = pq.size, total = drillCards.size,
            tags = (pq.ifEmpty { drillCards.sortedByDescending { it.createdAt } }).flatMap { it.tags }.distinct().take(3),
        )
        val since = Insights.weekStart(LocalDate.now(zone)).minusWeeks(2).toString()
        HomeExtras(practice, rs?.firstOrNull()?.takeIf { it.weekStart >= since })
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeExtras(null, null))

    data class HomeState(
        val due: Int,
        val dueNew: Int,
        val streak: Int,
        val newCorrections: Int,
        val messagesThisMonth: Int,
        val weeks: List<Insights.Week>,
        val trend: Double?,
        val focus: Insights.Focus?,
        val focusExample: Entry?,
        val recent: List<Entry>,
        val corrected: Int,
        val waiting: Int,
        val onPhone: Int,
        val lastCorrectedAt: Long?,
    )

    val home: StateFlow<HomeState?> = combine(queue, entries, stats) { q, es, st ->
        if (es == null || st == null) return@combine null
        val now = System.currentTimeMillis()
        val today = ReviewQueue.today(now, zone)
        val weeks = Insights.weekly(st, today, Insights.Range.WEEKS_8)
        val focus = Insights.focus(st, today)
        val corrected = es.filter { it.correction != null }
        val month = today.withDayOfMonth(1)
        HomeState(
            due = q.size,
            dueNew = q.count { it.srs.isNew },
            streak = Insights.streak(st, today),
            newCorrections = corrected.count { now - it.correction!!.correctedAt < 24 * 3_600_000L },
            messagesThisMonth = es.count { !Insights.day(it.createdAt, zone).isBefore(month) },
            weeks = weeks,
            trend = Insights.trend(weeks),
            focus = focus,
            focusExample = focus?.let { f -> corrected.firstOrNull { e -> e.correction!!.issues.any { it.tag == f.tag && it.countsAsError } } },
            recent = corrected.sortedByDescending { it.correction!!.correctedAt }.take(3),
            corrected = corrected.size,
            waiting = es.count { it.status == EntryStatus.PENDING || it.status == EntryStatus.PROCESSING },
            onPhone = es.count { it.status == EntryStatus.LOCAL },
            lastCorrectedAt = corrected.maxOfOrNull { it.correction!!.correctedAt },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Spelling-card ids already sent this run, so a slow snapshot never makes us write twice. */
    private val sentSpelling = HashSet<String>()

    init {
        // Words autocorrect keeps fixing become spelling cards (the autocorrect log is on each entry).
        viewModelScope.launch {
            combine(cards, entries) { cs, es -> cs to es }.collect { (cs, es) ->
                if (cs == null || es == null) return@collect
                val now = System.currentTimeMillis()
                val fresh = SpellingCards.candidates(es, cs, now).map { SpellingCards.card(it, now) }.filter { sentSpelling.add(it.id) }
                repo.addCards(fresh)
            }
        }
        // Keep the widget current while the app is open.
        viewModelScope.launch {
            combine(queue, phrases, entries) { q, ps, es -> Triple(q.size, ps, es) }.collect { (due, ps, es) ->
                if (ps == null || es == null) return@collect
                val p = PhraseOfTheDay.pick(ps, es, LocalDate.now(zone))
                PhraseWidget.save(app, due, p?.first, p?.second)
            }
        }
    }

    // ---- review session ----

    enum class Phase { TRY, COMPARE }
    data class Session(val ids: List<String>, val practice: Boolean = false, val index: Int = 0, val phase: Phase = Phase.TRY, val attempt: String = "", val done: Map<Rating, Int> = emptyMap()) {
        val finished get() = index >= ids.size
    }

    private val _session = MutableStateFlow<Session?>(null)
    val session: StateFlow<Session?> = _session

    /** Start a session from today's queue (or today's drills), unless one of that kind is under way. */
    fun startSession(practice: Boolean = false) {
        val s = _session.value
        if (s != null && !s.finished && s.practice == practice) return
        val ids = if (practice) ReviewQueue.practice(cards.value.orEmpty(), System.currentTimeMillis(), zone) else queue.value
        _session.value = Session(ids.map { it.id }, practice)
    }

    fun endSession() { _session.value = null }
    fun setAttempt(text: String) { _session.value = _session.value?.copy(attempt = text) }
    fun compare() { _session.value = _session.value?.copy(phase = Phase.COMPARE) }

    /** Skip: move the card to the end of this session without rating it. */
    fun skip() {
        val s = _session.value ?: return
        if (s.finished) return
        // The last card left is skipped for today (it stays due); otherwise it goes to the back.
        _session.value = if (s.ids.size - s.index <= 1) s.copy(index = s.index + 1, phase = Phase.TRY, attempt = "")
        else s.copy(ids = s.ids.toMutableList().apply { add(removeAt(s.index)) }, phase = Phase.TRY, attempt = "")
    }

    fun rate(card: Card, rating: Rating) {
        val s = _session.value ?: return
        repo.rate(card, rating, s.attempt)
        _session.value = s.copy(index = s.index + 1, phase = Phase.TRY, attempt = "", done = s.done + (rating to (s.done[rating] ?: 0) + 1))
    }

    fun preview(card: Card): Map<Rating, Int> = repo.fsrs.preview(card.srs, System.currentTimeMillis())

    // ---- entries and phrases ----

    fun entry(id: String): Flow<Entry?> = repo.entry(id)
    fun setStarred(e: Entry, on: Boolean) = repo.setStarred(e.id, on)
    fun dontCorrect(e: Entry) = repo.dontCorrect(e)
    fun rerun(e: Entry) = repo.rerun(e)
    fun delete(e: Entry) = viewModelScope.launch { repo.deleteEntry(e, cards.value.orEmpty()) }
    fun savePhrase(text: String, e: Entry?, note: String = "") = repo.savePhrase(text, e, note)
    fun deletePhrase(id: String) = repo.deletePhrase(id)
}
