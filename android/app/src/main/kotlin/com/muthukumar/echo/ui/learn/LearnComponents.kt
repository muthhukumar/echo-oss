package com.muthukumar.echo.ui.learn

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import com.muthukumar.echo.designsystem.Motion
import com.muthukumar.echo.designsystem.reducedMotion
import androidx.compose.runtime.getValue
import com.muthukumar.echo.designsystem.animatedColor
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.muthukumar.echo.designsystem.Echo
import com.muthukumar.echo.designsystem.EchoColors
import com.muthukumar.echo.learn.Diff
import com.muthukumar.echo.learn.Severity
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/** The design's line icons (design/src/build.mjs), 24×24, 1.7 px round strokes. */
object EchoIcons {
    private fun icon(name: String, vararg paths: String): ImageVector = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
        for (d in paths) addPath(addPathNodes(d), stroke = SolidColor(Color.Black), strokeLineWidth = 1.7f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
    }.build()
    private fun dot(cx: Float, cy: Float, r: Float) = "M${cx - r} ${cy}a$r $r 0 1 0 ${2 * r} 0a$r $r 0 1 0 ${-2 * r} 0z"

    val home = icon("home", "M4 10.5 12 4l8 6.5V20h-5v-5.5H9V20H4z")
    val cards = icon("cards", "M5.5 7h9a2 2 0 0 1 2 2v9a2 2 0 0 1-2 2h-9a2 2 0 0 1-2-2v-9a2 2 0 0 1 2-2z", "M8 3.5h10.5a2 2 0 0 1 2 2V16")
    val list = icon("list", "M9 6h11M9 12h11M9 18h11", dot(4.5f, 6f, .6f), dot(4.5f, 12f, .6f), dot(4.5f, 18f, .6f))
    val chart = icon("chart", "M5 20V11M12 20V5M19 20v-6")
    val back = icon("back", "M15 5l-7 7 7 7")
    val forward = icon("forward", "M9 5l7 7-7 7")
    val more = icon("more", dot(12f, 5.5f, .8f), dot(12f, 12f, .8f), dot(12f, 18.5f, .8f))
    val star = icon("star", "m12 3.5 2.6 5.3 5.9.9-4.3 4.1 1 5.8-5.2-2.8-5.2 2.8 1-5.8-4.3-4.1 5.9-.9z")
    val trash = icon("trash", "M4 7h16M9.5 7V4.5h5V7M6.5 7l1 13h9l1-13")
    val refresh = icon("refresh", "M19.5 12a7.5 7.5 0 1 1-2.2-5.3M19.5 4.5v4.5H15")
    val book = icon("book", "M5 4.5A1.5 1.5 0 0 1 6.5 3H19v15H6.5A1.5 1.5 0 0 0 5 19.5z", "M5 19.5A1.5 1.5 0 0 0 6.5 21H19")
    val check = icon("check", "M5 12.5l4.5 4.5L19 7.5")
    val down = icon("down", "M12 5v14M6 13l6 6 6-6")
    val search = icon("search", "M4.5 11a6.5 6.5 0 1 0 13 0a6.5 6.5 0 1 0 -13 0z", "M20 20l-4.4-4.4")
    val phrase = icon("phrase", "M5 5h14v10H10l-5 4z")
    val settings = icon("settings", "M12 9a3 3 0 1 0 0 6a3 3 0 1 0 0-6z", "M19 12a7 7 0 0 0-.1-1.2l2-1.5-2-3.4-2.3.9a7 7 0 0 0-2.1-1.2L14 3h-4l-.5 2.6a7 7 0 0 0-2.1 1.2l-2.3-.9-2 3.4 2 1.5A7 7 0 0 0 5 12c0 .4 0 .8.1 1.2l-2 1.5 2 3.4 2.3-.9a7 7 0 0 0 2.1 1.2L10 21h4l.5-2.6a7 7 0 0 0 2.1-1.2l2.3.9 2-3.4-2-1.5c.1-.4.1-.8.1-1.2z")
}

@Composable
fun IconButton(icon: ImageVector, label: String, tint: Color = Echo.colors.ink2, size: Int = 20, onClick: () -> Unit) {
    Box(Modifier.size(44.dp).clip(CircleShape).clickable(onClick = onClick).semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(size.dp))
    }
}

/** Deleted text crimson and struck through on a crimson tint; inserted text green and underlined. */
fun diffString(original: String, fixed: String, c: EchoColors, showDeletions: Boolean = true): AnnotatedString = buildAnnotatedString {
    for (s in Diff.words(original, fixed)) when (s.op) {
        Diff.Op.SAME -> append(s.text)
        Diff.Op.DEL -> if (showDeletions) {
            val lead = s.text.takeWhile { it.isWhitespace() }
            append(lead)
            withStyle(SpanStyle(color = c.del, background = c.delDim, textDecoration = TextDecoration.LineThrough)) { append(s.text.drop(lead.length)) }
        }
        Diff.Op.INS -> {
            val lead = s.text.takeWhile { it.isWhitespace() }
            append(lead)
            withStyle(SpanStyle(color = c.ins, background = c.insDim, textDecoration = TextDecoration.Underline)) { append(s.text.drop(lead.length)) }
        }
    }
}

/** A short wrong → right pair, e.g. for issues and repeated mistakes. */
fun pairString(wrong: String, right: String, c: EchoColors): AnnotatedString = buildAnnotatedString {
    if (wrong.isNotBlank()) withStyle(SpanStyle(color = c.del, background = c.delDim, textDecoration = TextDecoration.LineThrough)) { append(wrong) }
    if (wrong.isNotBlank() && right.isNotBlank()) append(" ")
    if (right.isNotBlank()) withStyle(SpanStyle(color = c.ins, background = c.insDim, textDecoration = TextDecoration.Underline)) { append(right) }
}

@Composable
fun DiffText(original: String, fixed: String, style: TextStyle = Echo.type.sentence, modifier: Modifier = Modifier) {
    val c = Echo.colors
    Text(diffString(original, fixed, c), style = style.copy(color = c.ink), modifier = modifier)
}

@Composable
fun TagChip(text: String, modifier: Modifier = Modifier, on: Boolean = false, onClick: (() -> Unit)? = null) {
    val c = Echo.colors
    val ink by animatedColor(if (on) c.onAccent else c.ink2)
    val bg by animatedColor(if (on) c.accent else c.surface2)
    Text(
        text, style = Echo.type.mono.copy(fontSize = Echo.type.mono.fontSize * 0.92f), color = ink,
        modifier = modifier.clip(RoundedCornerShape(999.dp)).background(bg)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(horizontal = 9.dp, vertical = 4.dp),
    )
}

@Composable
fun SeverityDot(s: Severity) {
    val c = Echo.colors
    when (s) {
        Severity.MAJOR -> Box(Modifier.size(8.dp).clip(CircleShape).background(c.del))
        Severity.MINOR -> Box(Modifier.size(8.dp).clip(CircleShape).background(c.amber))
        Severity.STYLE -> Box(Modifier.size(8.dp).border(1.5.dp, c.ink3, CircleShape))
    }
}

@Composable
fun ScorePill(score: Int) {
    val c = Echo.colors
    val (bg, fg) = when {
        score >= 85 -> c.insDim to c.insInk
        score >= 60 -> c.amberDim to c.amberInk
        else -> c.delDim to c.del
    }
    Text("Score $score", style = Echo.type.mono.copy(fontSize = Echo.type.mono.fontSize * 0.92f), color = fg,
        modifier = Modifier.clip(RoundedCornerShape(999.dp)).background(bg).padding(horizontal = 8.dp, vertical = 3.dp))
}

/** Vertical bars with rounded tops; the highlighted bar (default: the last) is crimson. */
@Composable
fun Bars(values: List<Double>, height: Int, labels: Pair<String, String>? = null, highlight: Int = values.lastIndex, modifier: Modifier = Modifier) {
    val c = Echo.colors
    val desc = values.joinToString(", ") { "%.1f".format(it) }
    // Bars rise once when the data changes (first show, range switch). No loop.
    val reduced = reducedMotion()
    val grow = remember(values) { Animatable(if (reduced) 1f else 0f) }
    LaunchedEffect(values) { grow.animateTo(1f, Motion.enter(Motion.SLOW)) }
    Column(modifier.semantics { contentDescription = "Bar chart: $desc" }) {
        Canvas(Modifier.fillMaxWidth().height(height.dp)) {
            if (values.isEmpty()) return@Canvas
            val max = (values.maxOrNull() ?: 0.0).coerceAtLeast(0.0001) * 1.1
            val n = values.size
            val gap = if (n > 12) 3.dp.toPx() else 8.dp.toPx()
            val bw = (size.width - gap * (n - 1)) / n
            values.forEachIndexed { i, v ->
                val h = (v / max * size.height).toFloat().coerceAtLeast(if (v > 0) 3.dp.toPx() else 0f) * grow.value
                val x = i * (bw + gap)
                drawRoundRect(if (i == highlight) c.accent else c.bar, Offset(x, size.height - h), Size(bw, h), CornerRadius(minOf(4.dp.toPx(), bw / 2)))
            }
            drawLine(c.line2, Offset(0f, size.height - 0.5f), Offset(size.width, size.height - 0.5f), 1f)
        }
        if (labels != null) Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
            Text(labels.first, style = Echo.type.mono.copy(fontSize = Echo.type.mono.fontSize * 0.85f), color = c.ink3, modifier = Modifier.weight(1f))
            Text(labels.second, style = Echo.type.mono.copy(fontSize = Echo.type.mono.fontSize * 0.85f), color = c.ink3)
        }
    }
}

/** A tag with a horizontal bar and its count; the top row is crimson. */
@Composable
fun HBar(label: String, value: Int, max: Int, top: Boolean) {
    val c = Echo.colors
    val fraction by animateFloatAsState(value.toFloat() / max.coerceAtLeast(1), Motion.enter(Motion.SLOW), label = "hbar")
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = Echo.type.mono, color = c.ink2, modifier = Modifier.width(118.dp), maxLines = 1)
        Box(Modifier.weight(1f).height(8.dp).clip(RoundedCornerShape(999.dp)).background(c.surface2)) {
            Box(Modifier.fillMaxWidth(fraction).height(8.dp).clip(RoundedCornerShape(999.dp)).background(if (top) c.accent else c.barStrong))
        }
        Text("$value", style = Echo.type.mono, color = c.ink2, modifier = Modifier.width(34.dp).padding(start = 8.dp))
    }
}

/** Three numbers in a row, separated by hairlines. */
@Composable
fun StatRow(items: List<Pair<String, String>>) {
    val c = Echo.colors
    Column {
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.line))
        Row(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
            items.forEachIndexed { i, (n, label) ->
                if (i > 0) Box(Modifier.width(1.dp).height(40.dp).background(c.line))
                Column(Modifier.weight(1f).padding(start = if (i == 0) 0.dp else 12.dp)) {
                    Text(n, style = Echo.type.figure.copy(fontSize = Echo.type.figure.fontSize * 0.9f), color = c.ink)
                    Text(label, style = Echo.type.small.copy(fontSize = Echo.type.small.fontSize * 0.9f), color = c.ink3)
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.line))
    }
}

enum class Tab(val route: String, val label: String) { HOME("home", "Home"), REVIEW("review", "Review"), HISTORY("history", "History"), INSIGHTS("insights", "Insights") }

@Composable
fun TabBar(active: Tab, due: Int, onSelect: (Tab) -> Unit) {
    val c = Echo.colors
    Column(Modifier.fillMaxWidth().background(c.bg).navigationBarsPadding()) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.line))
        Row(Modifier.fillMaxWidth().height(64.dp)) {
            for (t in Tab.entries) {
                val on = t == active
                val tint by animatedColor(if (on) c.accent else c.ink3)
                val ink by animatedColor(if (on) c.ink else c.ink3)
                Column(
                    Modifier.weight(1f).fillMaxWidth().height(64.dp).clickable { onSelect(t) }
                        .semantics { contentDescription = if (t == Tab.REVIEW && due > 0) "Review, $due due" else t.label },
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                ) {
                    Box {
                        Icon(when (t) { Tab.HOME -> EchoIcons.home; Tab.REVIEW -> EchoIcons.cards; Tab.HISTORY -> EchoIcons.list; Tab.INSIGHTS -> EchoIcons.chart },
                            null, tint = tint, modifier = Modifier.size(21.dp))
                        if (t == Tab.REVIEW && due > 0) Text(
                            if (due > 99) "99+" else "$due", style = Echo.type.mono.copy(fontSize = Echo.type.mono.fontSize * 0.8f), color = c.onAccent,
                            modifier = Modifier.offset(x = 13.dp, y = (-6).dp).clip(RoundedCornerShape(999.dp)).background(c.accent).padding(horizontal = 5.dp, vertical = 1.dp),
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(t.label, style = Echo.type.small.copy(fontSize = Echo.type.small.fontSize * 0.85f), color = ink)
                }
            }
        }
    }
}

// ---- dates ----

private val TIME = DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault())
private val DAY = DateTimeFormatter.ofPattern("EEE d MMM", Locale.getDefault())
private val SHORT = DateTimeFormatter.ofPattern("MMM d", Locale.getDefault())

/** "9:42 PM", "Yesterday", "Tue", "26 Nov". */
fun whenShort(at: Long, now: Long = System.currentTimeMillis()): String {
    val zone = ZoneId.systemDefault()
    val d = Instant.ofEpochMilli(at).atZone(zone)
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val days = ChronoUnit.DAYS.between(d.toLocalDate(), today)
    return when {
        days == 0L -> d.format(TIME)
        days == 1L -> "Yesterday"
        days in 2..6 -> d.format(DateTimeFormatter.ofPattern("EEE", Locale.getDefault()))
        else -> d.format(DateTimeFormatter.ofPattern("d MMM", Locale.getDefault()))
    }
}

fun whenLong(at: Long): String = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).let { "${it.format(DAY)}, ${it.format(TIME)}" }
fun weekLabel(d: LocalDate, thisWeek: LocalDate) = if (d == thisWeek) "This wk" else d.format(SHORT)
