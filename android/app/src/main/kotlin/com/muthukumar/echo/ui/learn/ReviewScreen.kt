package com.muthukumar.echo.ui.learn

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.muthukumar.echo.designsystem.Echo
import com.muthukumar.echo.learn.Attempt
import com.muthukumar.echo.learn.Card
import com.muthukumar.echo.learn.CardType
import com.muthukumar.echo.learn.Cards
import com.muthukumar.echo.learn.Drill
import com.muthukumar.echo.learn.Drills
import com.muthukumar.echo.learn.Entry
import com.muthukumar.echo.learn.Taxonomy
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import com.muthukumar.echo.learn.Issue
import com.muthukumar.echo.learn.Rating
import com.muthukumar.echo.ui.Eyebrow
import com.muthukumar.echo.ui.GhostButton
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.animation.core.animateFloatAsState
import com.muthukumar.echo.designsystem.Motion
import com.muthukumar.echo.designsystem.reducedMotion
import com.muthukumar.echo.ui.PrimaryButton

@Composable
fun ReviewScreen(vm: LearnViewModel, onClose: () -> Unit, practice: Boolean = false) {
    val c = Echo.colors
    val cards by vm.cards.collectAsStateWithLifecycle()
    val session by vm.session.collectAsStateWithLifecycle()
    // Drills carry their explanation in drills/{id}; keep that listener warm while practising.
    val drills by vm.drills.collectAsStateWithLifecycle()
    LaunchedEffect(cards != null) { if (cards != null) vm.startSession(practice) }
    // Closing with the close button starts over next time, but only once the screen has slid away:
    // ending the session first would swap the card out while the screen is still leaving.
    val closing = remember { mutableStateOf(false) }
    DisposableEffect(Unit) { onDispose { if (closing.value) vm.endSession() } }
    // The keyboard goes down together with the screen, not after it.
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    val close = { closing.value = true; focus.clearFocus(); keyboard?.hide(); onClose() }
    val leave = { focus.clearFocus(); keyboard?.hide(); onClose() }

    Column(Modifier.fillMaxSize().background(c.bg).statusBarsPadding().imePadding()) {
        val s = session
        val total = s?.ids?.size ?: 0
        Row(Modifier.fillMaxWidth().height(56.dp).padding(start = 4.dp, end = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(EchoIcons.back, "Close review", onClick = close)
            Box(Modifier.weight(1f).height(4.dp).clip(RoundedCornerShape(999.dp)).background(c.surface2)) {
                val progress by animateFloatAsState(if (total > 0) ((s?.index ?: 0).toFloat() / total).coerceIn(0f, 1f) else 0f, Motion.spring(), label = "progress")
                if (total > 0) Box(Modifier.fillMaxWidth(progress).height(4.dp).clip(RoundedCornerShape(999.dp)).background(c.accent))
            }
            Spacer(Modifier.width(12.dp))
            Text(if (total > 0) "${minOf((s?.index ?: 0) + 1, total)} / $total" else "", style = Echo.type.mono, color = c.ink3)
        }
        // One key per card and phase, so each step eases in instead of snapping. The leaving step
        // keeps its own snapshot of the session (contentKey), so it never flashes the next card's state.
        val reduced = reducedMotion()
        AnimatedContent(
            cards to s, Modifier.weight(1f), label = "review",
            // The first card arrives with the screen itself, so only card-to-card changes move.
            transitionSpec = { if (initialState.first == null || initialState.second == null) EnterTransition.None togetherWith ExitTransition.None else with(Motion) { advance(reduced) } },
            contentKey = { (cs, ss) -> when { cs == null || ss == null -> "loading"; ss.ids.isEmpty() -> "empty"; ss.finished -> "finished"; else -> "${ss.ids[ss.index]}:${ss.phase}" } },
        ) { (cs, ss) ->
            Column(Modifier.fillMaxSize()) {
                when {
                    cs == null || ss == null -> Box(Modifier.weight(1f))
                    ss.ids.isEmpty() -> if (practice) Finished("No drills due", "A new set on your top mistakes arrives each week after the Mac run. Drills you have done come back when they are due.", null, leave)
                        else Finished("Nothing due right now", "New cards appear here after the correction run on your Mac. Come back tomorrow.", null, leave)
                    ss.finished -> Finished("Done for today", summary(ss.done), ss.done, leave)
                    else -> {
                        val card = cs.firstOrNull { it.id == ss.ids[ss.index] }
                        if (card == null) { if (ss === s) LaunchedEffect(ss.ids[ss.index]) { vm.skip() }; return@Column }
                        val entry by remember(card.entryId) { card.entryId?.let(vm::entry) ?: kotlinx.coroutines.flow.flowOf(null) }.collectAsState(null)
                        val drill = if (card.type == CardType.DRILL) drills?.firstOrNull { it.id == Drills.drillId(card.id) } else null
                        if (ss.phase == LearnViewModel.Phase.TRY) TryCard(vm, card, entry, ss.attempt)
                        else CompareCard(vm, card, entry, ss.attempt, drill)
                    }
                }
            }
        }
    }
}

private fun summary(done: Map<Rating, Int>): String {
    val n = done.values.sum()
    return "$n card${if (n == 1) "" else "s"} reviewed. " +
        Rating.entries.filter { (done[it] ?: 0) > 0 }.joinToString(" · ") { "${it.label} ${done[it]}" }
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.Finished(title: String, body: String, done: Map<Rating, Int>?, onClose: () -> Unit) {
    val c = Echo.colors
    Column(Modifier.weight(1f).padding(horizontal = 20.dp), verticalArrangement = Arrangement.Center) {
        if (done != null) Icon(EchoIcons.check, null, tint = c.good, modifier = Modifier.size(36.dp))
        Spacer(Modifier.height(12.dp))
        Text(title, style = Echo.type.display.copy(fontSize = Echo.type.title.fontSize * 1.2f), color = c.ink)
        Spacer(Modifier.height(8.dp))
        Text(body, style = Echo.type.body, color = c.ink2)
        Spacer(Modifier.height(20.dp))
        PrimaryButton("Back to Home", Modifier.fillMaxWidth(), onClick = onClose)
    }
}

private fun source(card: Card, entry: Entry?): String = when (card.type) {
    CardType.SENTENCE -> "You wrote" + (entry?.let { " · ${it.appName} · ${whenShort(it.createdAt)}" } ?: "")
    CardType.SPELLING -> if (card.entryId == null) "A word autocorrect keeps fixing" else "A word you misspell"
    CardType.PHRASE -> "From your phrasebook" + (entry?.let { " · ${it.appName}" } ?: "")
    CardType.DRILL -> "Practice · " + card.tags.joinToString(", ") { Taxonomy.name(it) }
}

/** What to type for a card; drills say whether to fill the gap or fix the sentence. */
private fun ask(card: Card) = when {
    card.type != CardType.DRILL -> Cards.prompt(card.type)
    Drills.isGap(card.front) -> "Fill the gap"
    else -> "Fix the sentence"
}

/** A fill-in prompt with its gap drawn as a short accent rule-like blank. */
private fun gapString(prompt: String, c: com.muthukumar.echo.designsystem.EchoColors) = buildAnnotatedString {
    val i = prompt.indexOf(Drills.GAP)
    if (i < 0) { append(prompt); return@buildAnnotatedString }
    append(prompt.substring(0, i))
    withStyle(SpanStyle(color = c.accentInk, background = c.surface2)) { append("\u2002\u2002\u2002\u2002\u2002") }
    append(prompt.substring(i + Drills.GAP.length))
}

/** The prompt with the answer in the gap, the answer marked as an insertion. */
private fun filledString(prompt: String, answer: String, c: com.muthukumar.echo.designsystem.EchoColors) = buildAnnotatedString {
    val (text, range) = Drills.filled(prompt, answer)
    if (range == null) { append(text); return@buildAnnotatedString }
    append(text.substring(0, range.first))
    withStyle(SpanStyle(color = c.ins, background = c.insDim, textDecoration = TextDecoration.Underline)) { append(text.substring(range.first, range.last + 1)) }
    append(text.substring(range.last + 1))
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.TryCard(vm: LearnViewModel, card: Card, entry: Entry?, attempt: String) {
    val c = Echo.colors
    // A sentence (or a fix drill) starts from what is written, so fixing it means editing, not retyping.
    val editable = card.type == CardType.SENTENCE || (card.type == CardType.DRILL && !Drills.isGap(card.front))
    val start = if (editable && attempt.isEmpty()) card.front else attempt
    var field by remember(card.id) { mutableStateOf(TextFieldValue(start, TextRange(start.length))) }
    LaunchedEffect(card.id) { if (start != attempt) vm.setAttempt(start) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(card.id) { runCatching { focus.requestFocus() } }

    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
        Spacer(Modifier.height(8.dp))
        Eyebrow(source(card, entry))
        Spacer(Modifier.height(8.dp))
        Text(gapString(card.front, c), style = Echo.type.sentence.copy(fontSize = Echo.type.sentence.fontSize * 1.15f, lineHeight = Echo.type.sentence.lineHeight * 1.1f), color = c.ink)
        Spacer(Modifier.height(22.dp))
        Eyebrow(ask(card))
        Spacer(Modifier.height(8.dp))
        BasicTextField(
            value = field, onValueChange = { field = it; vm.setAttempt(it.text) },
            textStyle = Echo.type.sentence.copy(color = c.ink),
            cursorBrush = SolidColor(c.accent),
            modifier = Modifier.fillMaxWidth().heightIn(min = 96.dp).focusRequester(focus).clip(RoundedCornerShape(12.dp)).background(c.surface)
                .border(1.5.dp, c.accent.copy(alpha = 0.55f), RoundedCornerShape(12.dp)).padding(14.dp)
                .semantics { contentDescription = ask(card) },
        )
        Spacer(Modifier.height(8.dp))
        Text(if (card.type == CardType.DRILL && Drills.isGap(card.front)) "Type only the missing words." else "Fix it yourself first, then compare.", style = Echo.type.small, color = c.ink3)
        Spacer(Modifier.height(18.dp))
        Row(Modifier.fillMaxWidth()) {
            GhostButton("Skip", onClick = vm::skip)
            Spacer(Modifier.weight(1f))
            PrimaryButton("Compare", onClick = vm::compare)
        }
        Spacer(Modifier.height(20.dp))
    }
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.CompareCard(vm: LearnViewModel, card: Card, entry: Entry?, attempt: String, drill: Drill? = null) {
    val c = Echo.colors
    val corr = entry?.correction
    val issues: List<Issue> = when (card.type) {
        CardType.SENTENCE -> corr?.issues.orEmpty()
        CardType.SPELLING -> corr?.issues.orEmpty().filter { it.tag == "spelling" && it.original.equals(card.front, true) }.take(1)
        else -> emptyList()
    }
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
        Spacer(Modifier.height(8.dp))
        Eyebrow(if (card.type == CardType.DRILL) "Your answer" else "Your fix")
        Spacer(Modifier.height(6.dp))
        Text(attempt.ifBlank { "(no attempt)" }, style = Echo.type.sentence, color = c.ink2)
        if (card.type == CardType.SENTENCE && issues.isNotEmpty() && attempt.isNotBlank()) {
            val r = Attempt.check(card.front, attempt, issues)
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(EchoIcons.check, null, tint = if (r.caught.isEmpty()) c.ink3 else c.good, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(6.dp))
                Text("You caught ${r.caught.size} of ${r.total}", style = Echo.type.label.copy(fontSize = Echo.type.small.fontSize), color = if (r.caught.isEmpty()) c.ink3 else c.good)
            }
        }
        when (card.type) {
            CardType.SENTENCE -> {
                Spacer(Modifier.height(20.dp))
                Eyebrow("Minimal fix")
                Spacer(Modifier.height(6.dp))
                DiffText(card.front, corr?.minimal ?: card.back, Echo.type.sentence.copy(fontSize = Echo.type.sentence.fontSize * 1.1f))
                val natural = corr?.natural
                if (!natural.isNullOrBlank() && natural != corr.minimal) {
                    Spacer(Modifier.height(18.dp))
                    Eyebrow("Natural")
                    Spacer(Modifier.height(6.dp))
                    Text(natural, style = Echo.type.sentence, color = c.ink)
                }
            }
            CardType.SPELLING -> {
                Spacer(Modifier.height(20.dp))
                Eyebrow("Correct spelling")
                Spacer(Modifier.height(6.dp))
                Text(pairString(card.front, card.back, c), style = Echo.type.sentence.copy(fontSize = Echo.type.sentence.fontSize * 1.2f))
                val right = attempt.trim().equals(card.back.trim(), ignoreCase = true)
                Spacer(Modifier.height(8.dp))
                Text(if (right) "You spelled it right." else "Not quite.", style = Echo.type.small, color = if (right) c.good else c.ink3)
            }
            CardType.DRILL -> {
                Spacer(Modifier.height(20.dp))
                Eyebrow("Answer")
                Spacer(Modifier.height(6.dp))
                val gap = Drills.isGap(card.front)
                if (gap) Text(filledString(card.front, card.back, c), style = Echo.type.sentence.copy(fontSize = Echo.type.sentence.fontSize * 1.1f, color = c.ink))
                else DiffText(card.front, card.back, Echo.type.sentence.copy(fontSize = Echo.type.sentence.fontSize * 1.1f))
                val right = Drills.isRight(card.front, card.back, attempt)
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (right) { Icon(EchoIcons.check, null, tint = c.good, modifier = Modifier.size(14.dp)); Spacer(Modifier.width(6.dp)) }
                    Text(if (right) "Right." else if (attempt.isBlank()) "No answer given." else "Not quite.", style = Echo.type.small, color = if (right) c.good else c.ink3)
                }
                val why = drill?.explanation
                Spacer(Modifier.height(18.dp))
                Row(verticalAlignment = Alignment.CenterVertically) { card.tags.forEach { TagChip(it) } }
                if (!why.isNullOrBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(why, style = Echo.type.body, color = c.ink2)
                }
            }
            else -> {
                Spacer(Modifier.height(20.dp))
                Eyebrow("Natural phrase")
                Spacer(Modifier.height(6.dp))
                Text(card.back, style = Echo.type.sentence.copy(fontSize = Echo.type.sentence.fontSize * 1.1f), color = c.ink)
            }
        }
        if (issues.isNotEmpty()) {
            Spacer(Modifier.height(18.dp))
            for (i in issues) IssueRow(i, withPair = card.type != CardType.SENTENCE)
        }
        Spacer(Modifier.height(20.dp))
    }
    RateBar(vm, card)
}

@Composable
fun IssueRow(i: Issue, withPair: Boolean = true) {
    val c = Echo.colors
    Column(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SeverityDot(i.severity)
            Spacer(Modifier.width(8.dp))
            if (withPair) {
                Text(pairString(i.original, i.fix, c), style = Echo.type.sentence.copy(fontSize = Echo.type.small.fontSize * 1.1f, color = c.ink), modifier = Modifier.weight(1f, fill = false))
                Spacer(Modifier.width(8.dp))
            }
            TagChip(i.tag)
            Spacer(Modifier.width(6.dp))
            Text(i.severity.name.lowercase(), style = Echo.type.small, color = c.ink3)
        }
        if (i.why.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(i.why, style = Echo.type.body, color = c.ink2)
        }
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(c.line))
}

private fun days(n: Int) = when (n) { 1 -> "tomorrow"; else -> "$n days" }

@Composable
private fun RateBar(vm: LearnViewModel, card: Card) {
    val c = Echo.colors
    val p = remember(card.id, card.srs) { vm.preview(card) }
    Column(Modifier.fillMaxWidth().background(c.bg).navigationBarsPadding()) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.line))
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (r in Rating.entries) {
                val best = r == Rating.GOT_IT
                Column(
                    Modifier.weight(1f).height(56.dp).clip(RoundedCornerShape(12.dp))
                        .then(if (best) Modifier.background(c.accent) else Modifier.border(1.dp, c.line2, RoundedCornerShape(12.dp)))
                        .clickable { vm.rate(card, r) }.semantics { contentDescription = "${r.label}, next review ${days(p.getValue(r))}" },
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                ) {
                    Text(r.label, style = Echo.type.label.copy(fontSize = Echo.type.small.fontSize * 1.08f), color = if (best) c.onAccent else c.ink)
                    Text(days(p.getValue(r)), style = Echo.type.mono.copy(fontSize = Echo.type.mono.fontSize * 0.92f), color = if (best) c.onAccent.copy(alpha = 0.75f) else c.ink3)
                }
            }
        }
    }
}
