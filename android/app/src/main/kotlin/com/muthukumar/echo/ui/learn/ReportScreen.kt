package com.muthukumar.echo.ui.learn

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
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
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.muthukumar.echo.designsystem.Echo
import com.muthukumar.echo.designsystem.Motion
import com.muthukumar.echo.designsystem.reducedMotion
import com.muthukumar.echo.learn.ReportMarkdown
import com.muthukumar.echo.learn.WeeklyReport
import com.muthukumar.echo.ui.Eyebrow
import com.muthukumar.echo.ui.PrimaryButton
import com.muthukumar.echo.ui.TopBar
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val RANGE = DateTimeFormatter.ofPattern("d MMM", Locale.getDefault())

/** "23 – 29 Nov" for the week starting on that Monday. */
fun weekRange(weekStart: String): String = runCatching {
    val d = LocalDate.parse(weekStart)
    val end = d.plusDays(6)
    if (d.month == end.month) "${d.dayOfMonth} – ${end.format(RANGE)}" else "${d.format(RANGE)} – ${end.format(RANGE)}"
}.getOrDefault(weekStart)

/** The weekly reports the Mac run writes every Monday, newest first, one week at a time. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReportScreen(vm: LearnViewModel, onBack: () -> Unit, onPractice: () -> Unit) {
    val c = Echo.colors
    val reports by vm.reports.collectAsStateWithLifecycle()
    val extras by vm.extras.collectAsStateWithLifecycle()
    var index by rememberSaveable { mutableStateOf(0) }
    val list = reports

    Column(Modifier.fillMaxSize().background(c.bg).statusBarsPadding()) {
        TopBar("Weekly report", onBack = onBack) {
            if (!list.isNullOrEmpty()) {
                IconButton(EchoIcons.back, "Older week", tint = if (index < list.lastIndex) c.ink2 else c.line2) { if (index < list.lastIndex) index++ }
                IconButton(EchoIcons.forward, "Newer week", tint = if (index > 0) c.ink2 else c.line2) { if (index > 0) index-- }
            }
        }
        when {
            list == null -> Box(Modifier.weight(1f))
            list.isEmpty() -> Column(Modifier.weight(1f).padding(horizontal = 20.dp)) {
                Spacer(Modifier.height(16.dp))
                Text("No report yet", style = Echo.type.title, color = c.ink)
                Spacer(Modifier.height(6.dp))
                Text("The Mac run writes one every Monday from last week's corrected messages.", style = Echo.type.body, color = c.ink2)
            }
            else -> {
                val reduced = reducedMotion()
                val r = list[index.coerceIn(0, list.lastIndex)]
                AnimatedContent(r, Modifier.weight(1f), transitionSpec = { with(Motion) { advance(reduced) } }, contentKey = { it.weekStart }, label = "report") { rep ->
                    ReportBody(rep, extras.practice?.due ?: 0, onPractice)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReportBody(r: WeeklyReport, practiceDue: Int, onPractice: () -> Unit) {
    val c = Echo.colors
    val blocks = remember(r.markdown) { ReportMarkdown.parse(r.markdown) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
        Spacer(Modifier.height(4.dp))
        Eyebrow("Week of ${weekRange(r.weekStart)}")
        if (r.focusTags.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { r.focusTags.forEach { TagChip(it) } }
        }
        for ((i, b) in blocks.withIndex()) when (b) {
            is ReportMarkdown.Block.Heading -> {
                Spacer(Modifier.height(if (b.level <= 2) 26.dp else 16.dp))
                if (b.level <= 2) Text(rich(b.spans), style = Echo.type.title, color = c.ink)
                else Text(rich(b.spans), style = Echo.type.label.copy(fontSize = Echo.type.body.fontSize), color = c.ink)
                Spacer(Modifier.height(6.dp))
            }
            is ReportMarkdown.Block.Bullet -> Row(Modifier.padding(vertical = 3.dp)) {
                Text(b.marker, style = Echo.type.body, color = c.ink3, modifier = Modifier.width(22.dp))
                Text(rich(b.spans), style = Echo.type.body, color = c.ink2)
            }
            is ReportMarkdown.Block.Para -> {
                if (i > 0 && blocks[i - 1] !is ReportMarkdown.Block.Heading) Spacer(Modifier.height(8.dp))
                Text(rich(b.spans), style = Echo.type.body, color = c.ink2)
            }
        }
        if (practiceDue > 0) {
            Spacer(Modifier.height(24.dp))
            PrimaryButton("Practise your top mistakes · $practiceDue drill${if (practiceDue == 1) "" else "s"}", Modifier.fillMaxWidth(), onClick = onPractice)
        }
        Spacer(Modifier.height(28.dp))
    }
}

@Composable
private fun rich(spans: List<ReportMarkdown.Span>): AnnotatedString {
    val c = Echo.colors
    return buildAnnotatedString {
        for (s in spans) if (s.bold) withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = c.ink)) { append(s.text) } else append(s.text)
    }
}
