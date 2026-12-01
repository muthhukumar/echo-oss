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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.muthukumar.echo.designsystem.Echo
import com.muthukumar.echo.learn.Insights
import com.muthukumar.echo.learn.Insights.Range
import com.muthukumar.echo.ui.Eyebrow
import java.time.LocalDate
import java.time.ZoneId

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun InsightsScreen(vm: LearnViewModel, onReports: () -> Unit = {}) {
    val c = Echo.colors
    val stats by vm.stats.collectAsStateWithLifecycle()
    val entries by vm.entries.collectAsStateWithLifecycle()
    var range by rememberSaveable { mutableStateOf(Range.WEEKS_8) }
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)

    Column(Modifier.fillMaxSize().background(c.bg).statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Insights", style = Echo.type.title, color = c.ink, modifier = Modifier.weight(1f))
            Row(Modifier.clip(RoundedCornerShape(999.dp)).background(c.surface).padding(3.dp)) {
                for (r in Range.entries) Text(
                    r.label, style = Echo.type.small, color = if (r == range) c.ink else c.ink3, textAlign = TextAlign.Center,
                    modifier = Modifier.clip(RoundedCornerShape(999.dp)).background(if (r == range) c.surface3 else Color.Transparent)
                        .clickable { range = r }.padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }
        val st = stats
        val es = entries
        if (st == null || es == null) { Box(Modifier.weight(1f)); return@Column }
        val weeks = remember(st, range) { Insights.weekly(st, today, range) }
        val from = weeks.first().start
        val tags = remember(st, from) { Insights.tagTotals(st, from) }
        val repeated = remember(es, from) { Insights.repeated(es, from, zone) }
        val misspelled = remember(es, from) { Insights.misspelled(es, from, zone) }
        val unique = remember(es, weeks) { Insights.uniqueWordsPerWeek(es, weeks.map { it.start }, zone) }
        val apps = remember(es, from) { Insights.perApp(es, from, zone) }
        val thisWeek = Insights.weekStart(today)
        val labels = weekLabel(from, thisWeek) to "This wk"

        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            if (st.isEmpty()) {
                Spacer(Modifier.height(16.dp))
                Text("No corrections yet", style = Echo.type.title, color = c.ink)
                Spacer(Modifier.height(6.dp))
                Text("Insights fill in after the first correction run on your Mac.", style = Echo.type.body, color = c.ink2)
            }
            Block(Modifier.padding(top = 0.dp)) {
                Spacer(Modifier.height(8.dp))
                Eyebrow("Errors per 100 words")
                Spacer(Modifier.height(4.dp))
                val current = weeks.lastOrNull { it.words > 0 }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(current?.let { "%.1f".format(it.per100) } ?: "–", style = Echo.type.figure.copy(fontSize = Echo.type.figure.fontSize * 1.7f), color = c.ink)
                    Spacer(Modifier.width(10.dp))
                    TrendDelta(Insights.trend(weeks), weeks.firstOrNull { it.words > 0 }?.let { " since ${weekLabel(it.start, thisWeek)}" } ?: "")
                }
                Spacer(Modifier.height(10.dp))
                Bars(weeks.map { it.per100 }, 92, labels)
                Spacer(Modifier.height(6.dp))
                Text("${weeks.sumOf { it.entries }} messages · ${weeks.sumOf { it.words }} words · ${weeks.sumOf { it.errors }} errors", style = Echo.type.small, color = c.ink3)
            }
            if (tags.isNotEmpty()) Block {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Eyebrow("Mistakes by tag", Modifier.weight(1f))
                    Text("${tags.sumOf { it.second }} total", style = Echo.type.small, color = c.ink3)
                }
                Spacer(Modifier.height(8.dp))
                val max = tags.first().second
                tags.forEachIndexed { i, (t, n) -> HBar(t, n, max, i == 0) }
            }
            if (repeated.isNotEmpty()) Block {
                Eyebrow("Repeated most")
                Spacer(Modifier.height(4.dp))
                for (r in repeated) {
                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(pairString(r.original, r.fix, c), style = Echo.type.sentence.copy(color = c.ink), modifier = Modifier.weight(1f))
                        Text("×${r.count}", style = Echo.type.mono, color = c.ink2)
                    }
                    Box(Modifier.fillMaxWidth().height(1.dp).background(c.line))
                }
            }
            if (misspelled.isNotEmpty()) Block {
                Eyebrow("Most misspelled")
                Spacer(Modifier.height(4.dp))
                Text("Words autocorrect fixed for you", style = Echo.type.small, color = c.ink3)
                Spacer(Modifier.height(8.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    misspelled.forEach { TagChip("${it.word} ×${it.count}") }
                }
            }
            if (unique.any { it > 0 }) Block {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Eyebrow("Unique words per week", Modifier.weight(1f))
                    Text("${unique.last()} this week", style = Echo.type.small, color = c.ink3)
                }
                Spacer(Modifier.height(10.dp))
                Bars(unique.map { it.toDouble() }, 54, labels)
            }
            Block(Modifier.clickable(onClick = onReports)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Eyebrow("Weekly reports", Modifier.weight(1f))
                    Text("Open", style = Echo.type.label, color = c.accentInk)
                }
                Spacer(Modifier.height(4.dp))
                Text("A summary of each week, written every Monday.", style = Echo.type.small, color = c.ink3)
            }
            if (apps.isNotEmpty()) Block {
                Eyebrow("By app")
                Spacer(Modifier.height(4.dp))
                for (a in apps) {
                    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(a.appName, style = Echo.type.body, color = c.ink, modifier = Modifier.weight(1f))
                        Text("${a.entries} msg", style = Echo.type.mono, color = c.ink3)
                        Spacer(Modifier.width(14.dp))
                        Text(if (a.words > 0) "%.1f/100".format(a.per100) else "–", style = Echo.type.mono, color = c.ink2, maxLines = 1, modifier = Modifier.width(84.dp), textAlign = TextAlign.End)
                    }
                    Box(Modifier.fillMaxWidth().height(1.dp).background(c.line))
                }
            }
            Spacer(Modifier.height(28.dp))
        }
    }
}
