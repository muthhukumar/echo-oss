package com.muthukumar.echo.ui.learn

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.runtime.remember
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.muthukumar.echo.designsystem.Echo
import com.muthukumar.echo.learn.Entry
import com.muthukumar.echo.learn.Insights
import com.muthukumar.echo.learn.Taxonomy
import com.muthukumar.echo.ui.EchoMark
import com.muthukumar.echo.ui.Eyebrow
import com.muthukumar.echo.ui.GhostButton
import com.muthukumar.echo.ui.PrimaryButton
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun AppHeader(capturing: Boolean, onSettings: () -> Unit) {
    val c = Echo.colors
    Row(Modifier.fillMaxWidth().height(56.dp).padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        EchoMark(22)
        Spacer(Modifier.width(8.dp))
        Text("Echo", style = Echo.type.title, color = c.ink, modifier = Modifier.weight(1f))
        Row(
            Modifier.clip(RoundedCornerShape(999.dp)).background(c.surface).padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(7.dp).clip(CircleShape).background(if (capturing) c.rec else c.ink3))
            Spacer(Modifier.width(6.dp))
            Text(if (capturing) "Capturing" else "Paused", style = Echo.type.small, color = c.ink2)
        }
        IconButton(EchoIcons.settings, "Settings", onClick = onSettings)
    }
}

@Composable
fun Block(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(modifier.fillMaxWidth().padding(top = 26.dp)) { content() }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomeLearnScreen(
    s: LearnViewModel.HomeState,
    capturing: Boolean,
    onSettings: () -> Unit,
    onReview: () -> Unit,
    onHistory: () -> Unit,
    onEntry: (String) -> Unit,
    onInsights: () -> Unit,
    extras: LearnViewModel.HomeExtras = LearnViewModel.HomeExtras(null, null),
    onPractice: () -> Unit = {},
    onReport: () -> Unit = {},
) {
    val c = Echo.colors
    Column(Modifier.fillMaxSize().background(c.bg).statusBarsPadding()) {
        AppHeader(capturing, onSettings)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            Spacer(Modifier.height(12.dp))
            Eyebrow(LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.getDefault())))
            Spacer(Modifier.height(6.dp))
            Text(
                when (s.due) { 0 -> "All caught up"; 1 -> "1 card due"; else -> "${s.due} cards due" },
                style = Echo.type.display, color = c.ink,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                if (s.due == 0) nothingDue(s) else buildString {
                    if (s.dueNew > 0) append("${s.dueNew} new · ")
                    val min = ((s.due * 30) / 60.0).roundToInt().coerceAtLeast(1)
                    append("about $min minute${if (min == 1) "" else "s"}")
                },
                style = Echo.type.body, color = c.ink2,
            )
            Spacer(Modifier.height(16.dp))
            if (s.due > 0) PrimaryButton("Start review", Modifier.fillMaxWidth(), onClick = onReview)
            else GhostButton("See your messages", Modifier.fillMaxWidth(), onClick = onHistory)
            Spacer(Modifier.height(16.dp))
            StatRow(listOf(
                "${s.streak}" to "day streak",
                "${s.newCorrections}" to "new corrections",
                "${s.messagesThisMonth}" to "messages this month",
            ))

            val p = extras.practice
            if (p != null) Block(Modifier.clickable(onClick = onPractice)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Eyebrow("Practice", Modifier.weight(1f))
                    Text(if (p.due > 0) "Start" else "${p.total} drills", style = Echo.type.label, color = if (p.due > 0) c.accentInk else c.ink3)
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    when (p.due) { 0 -> "No drills due today"; 1 -> "1 drill on your top mistakes"; else -> "${p.due} drills on your top mistakes" },
                    style = Echo.type.body, color = c.ink,
                )
                if (p.tags.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { p.tags.forEach { TagChip(it) } }
                }
            }

            val rep = extras.report
            if (rep != null) Block(Modifier.clickable(onClick = onReport)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Eyebrow("Weekly report", Modifier.weight(1f))
                    Text(weekRange(rep.weekStart), style = Echo.type.small, color = c.ink3)
                }
                Spacer(Modifier.height(6.dp))
                val first = remember(rep.markdown) {
                    com.muthukumar.echo.learn.ReportMarkdown.parse(rep.markdown)
                        .firstOrNull { it is com.muthukumar.echo.learn.ReportMarkdown.Block.Para }
                        ?.let { b -> (b as com.muthukumar.echo.learn.ReportMarkdown.Block.Para).spans.joinToString("") { it.text } }
                }
                Text(first ?: "Read last week's summary.", style = Echo.type.body, color = c.ink2, maxLines = 3, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(4.dp))
                Text("Read the report", style = Echo.type.label, color = c.accentInk)
            }

            val f = s.focus
            if (f != null) Block {
                Eyebrow("This week's focus")
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TagChip(f.tag)
                    Spacer(Modifier.width(8.dp))
                    Text("missed ${f.count} time${if (f.count == 1) "" else "s"} this week", style = Echo.type.small, color = c.ink3)
                }
                Spacer(Modifier.height(8.dp))
                val ex = s.focusExample?.correction
                if (ex != null) DiffText(s.focusExample.text, ex.minimal, modifier = Modifier.clickable { onEntry(s.focusExample.id) })
                else Text(Taxonomy.get(f.tag)?.definition ?: "", style = Echo.type.body, color = c.ink2)
            }

            Block(Modifier.clickable(onClick = onInsights)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Eyebrow("Errors per 100 words", Modifier.weight(1f))
                    Text("8 weeks", style = Echo.type.small, color = c.ink3)
                }
                Spacer(Modifier.height(6.dp))
                val current = s.weeks.lastOrNull { it.words > 0 }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(current?.let { "%.1f".format(it.per100) } ?: "–", style = Echo.type.figure.copy(fontSize = Echo.type.figure.fontSize * 1.25f), color = c.ink)
                    Spacer(Modifier.width(10.dp))
                    TrendDelta(s.trend, "")
                }
                Spacer(Modifier.height(10.dp))
                val thisWeek = Insights.weekStart(LocalDate.now())
                Bars(s.weeks.map { it.per100 }, 54, s.weeks.firstOrNull()?.let { weekLabel(it.start, thisWeek) to "This wk" })
            }

            if (s.recent.isNotEmpty()) Block {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Eyebrow("New corrections", Modifier.weight(1f))
                    Text("See all", style = Echo.type.label, color = c.accentInk, modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onHistory).padding(6.dp))
                }
                for (e in s.recent) RecentItem(e) { onEntry(e.id) }
            }
            Spacer(Modifier.height(28.dp))
        }
    }
}

private fun nothingDue(s: LearnViewModel.HomeState): String = when {
    s.waiting > 0 -> "${s.waiting} message${if (s.waiting == 1) "" else "s"} waiting for tonight's correction run."
    else -> "Nothing to review today. Keep typing as usual."
}

/** "↓ 40%" in green when errors went down, "↑ 12%" in crimson when they went up. */
@Composable
fun TrendDelta(trend: Double?, suffix: String) {
    val c = Echo.colors
    if (trend == null) return
    val pct = (abs(trend) * 100).roundToInt()
    val down = trend <= 0
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(EchoIcons.down, null, tint = if (down) c.good else c.del, modifier = Modifier.size(13.dp).rotate(if (down) 0f else 180f))
        Text(" $pct%$suffix", style = Echo.type.label.copy(fontSize = Echo.type.small.fontSize), color = if (down) c.good else c.del)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RecentItem(e: Entry, onClick: () -> Unit) {
    val c = Echo.colors
    val corr = e.correction
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 12.dp)) {
        Text("${e.appName} · ${whenShort(e.createdAt)}", style = Echo.type.small, color = c.ink3)
        Spacer(Modifier.height(4.dp))
        if (corr != null) DiffText(e.text, corr.minimal, Echo.type.sentence.copy(fontSize = Echo.type.sentence.fontSize * 0.94f))
        else Text(e.text, style = Echo.type.sentence, color = c.ink)
        if (corr != null && corr.tags.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { corr.tags.forEach { TagChip(it) } }
        }
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(c.line))
}
