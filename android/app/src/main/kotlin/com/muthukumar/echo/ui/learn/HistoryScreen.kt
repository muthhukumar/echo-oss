package com.muthukumar.echo.ui.learn

import androidx.compose.animation.AnimatedVisibility
import com.muthukumar.echo.designsystem.Motion
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.muthukumar.echo.designsystem.Echo
import com.muthukumar.echo.learn.Entry
import com.muthukumar.echo.learn.EntryStatus
import com.muthukumar.echo.learn.Taxonomy
import com.muthukumar.echo.ui.Eyebrow

enum class StatusFilter(val label: String, val matches: (Entry) -> Boolean) {
    ALL("All", { true }),
    CORRECTED("Corrected", { it.status == EntryStatus.CORRECTED }),
    WAITING("Waiting", { it.status == EntryStatus.PENDING || it.status == EntryStatus.PROCESSING || it.status == EntryStatus.LOCAL }),
    SKIPPED("Skipped", { it.status == EntryStatus.SKIPPED }),
    ERROR("Failed", { it.status == EntryStatus.ERROR }),
    STARRED("Starred", { it.starred }),
}

enum class DateFilter(val label: String, val days: Int?) { ANY("Any date", null), TODAY("Today", 1), WEEK("7 days", 7), MONTH("30 days", 30) }

fun statusLabel(e: Entry): String = when (e.status) {
    EntryStatus.LOCAL -> "On this phone"
    EntryStatus.PENDING -> "Waiting"
    EntryStatus.PROCESSING -> "Correcting"
    EntryStatus.CORRECTED -> when (val n = e.correction?.issues?.size ?: 0) { 0 -> "Clean"; 1 -> "1 issue"; else -> "$n issues" }
    EntryStatus.SKIPPED -> "Skipped"
    EntryStatus.ERROR -> "Failed"
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HistoryScreen(vm: LearnViewModel, onEntry: (String) -> Unit, onPhrasebook: () -> Unit) {
    val c = Echo.colors
    val all by vm.entries.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var status by rememberSaveable { mutableStateOf(StatusFilter.ALL) }
    var date by rememberSaveable { mutableStateOf(DateFilter.ANY) }
    var app by rememberSaveable { mutableStateOf<String?>(null) }
    var tag by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf<Entry?>(null) }

    val entries = all.orEmpty()
    val apps = remember(entries) { entries.map { it.appName }.filter { it.isNotBlank() }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key } }
    val tags = remember(entries) { entries.flatMap { it.correction?.tags.orEmpty() }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key } }
    val shown = remember(entries, query, status, date, app, tag) {
        val now = System.currentTimeMillis()
        val q = query.trim().lowercase()
        val days = date.days
        entries.filter { e ->
            status.matches(e) &&
                (days == null || now - e.createdAt < days * 86_400_000L) &&
                (app == null || e.appName == app) &&
                (tag == null || e.correction?.tags?.contains(tag) == true) &&
                (q.isEmpty() || e.text.lowercase().contains(q) || e.correction?.minimal?.lowercase()?.contains(q) == true || e.correction?.natural?.lowercase()?.contains(q) == true)
        }
    }

    Column(Modifier.fillMaxSize().background(c.bg).statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().height(56.dp).padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("History", style = Echo.type.title, color = c.ink, modifier = Modifier.weight(1f))
            IconButton(EchoIcons.book, "Phrasebook", onClick = onPhrasebook)
        }
        Row(
            Modifier.padding(horizontal = 20.dp).fillMaxWidth().height(44.dp).clip(RoundedCornerShape(12.dp)).background(c.surface)
                .border(1.dp, c.line2, RoundedCornerShape(12.dp)).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(EchoIcons.search, null, tint = c.ink3, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            BasicTextField(query, { query = it }, singleLine = true, textStyle = Echo.type.body.copy(color = c.ink), cursorBrush = SolidColor(c.accent),
                modifier = Modifier.weight(1f), decorationBox = { inner -> if (query.isEmpty()) Text("Search your messages", style = Echo.type.body, color = c.ink3); inner() })
            AnimatedVisibility(query.isNotEmpty(), enter = Motion.glyphIn, exit = Motion.glyphOut) {
                Text("✕", style = Echo.type.body, color = c.ink3, modifier = Modifier.clip(RoundedCornerShape(8.dp)).combinedClickable(onClick = { query = "" }).padding(6.dp))
            }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (f in StatusFilter.entries) TagChip(f.label, on = status == f, onClick = { status = f })
            MenuChip(date.label, date != DateFilter.ANY, DateFilter.entries.map { it.label to { date = it } })
            MenuChip(app ?: "App", app != null, listOf<Pair<String, () -> Unit>>("All apps" to { app = null }) + apps.map { a -> a to { app = a } })
            MenuChip(tag ?: "Tag", tag != null, listOf<Pair<String, () -> Unit>>("All tags" to { tag = null }) + tags.map { t -> "$t · ${Taxonomy.name(t)}" to { tag = t } })
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.line))
        when {
            all == null -> Box(Modifier.weight(1f))
            shown.isEmpty() -> Column(Modifier.weight(1f).padding(20.dp)) {
                Text(if (entries.isEmpty()) "No messages yet" else "Nothing matches", style = Echo.type.title, color = c.ink)
                Spacer(Modifier.height(6.dp))
                Text(if (entries.isEmpty()) "Messages you send with Echo show up here." else "Try another filter or search.", style = Echo.type.body, color = c.ink2)
            }
            else -> LazyColumn(Modifier.weight(1f)) {
                item { Eyebrow("${shown.size} message${if (shown.size == 1) "" else "s"}", Modifier.padding(start = 20.dp, top = 12.dp, bottom = 4.dp)) }
                items(shown, key = { it.id }) { e ->
                    SwipeDelete(onDelete = { confirmDelete = e }, modifier = Modifier.animateItem(Motion.item(), Motion.itemPlacement, Motion.item())) {
                        HistoryItem(e, onClick = { onEntry(e.id) }, onDontCorrect = { vm.dontCorrect(e) }, onDelete = { confirmDelete = e })
                    }
                }
            }
        }
    }
    confirmDelete?.let { e -> DeleteDialog(onConfirm = { vm.delete(e); confirmDelete = null }, onDismiss = { confirmDelete = null }) }
}

@Composable
fun DeleteDialog(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val c = Echo.colors
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = c.surface,
        title = { Text("Delete this message?", style = Echo.type.title, color = c.ink) },
        text = { Text("It is removed from this phone and from your account, with its correction and review cards.", style = Echo.type.body, color = c.ink2) },
        confirmButton = { TextButton(onClick = onConfirm) { Text("Delete", style = Echo.type.label, color = c.del) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", style = Echo.type.label, color = c.ink2) } },
    )
}

@Composable
private fun MenuChip(label: String, on: Boolean, options: List<Pair<String, () -> Unit>>) {
    val c = Echo.colors
    var open by remember { mutableStateOf(false) }
    Box {
        TagChip("$label ▾", on = on, onClick = { open = true })
        DropdownMenu(open, { open = false }, containerColor = c.surface2) {
            for ((text, action) in options) DropdownMenuItem({ Text(text, style = Echo.type.body, color = c.ink) }, onClick = { action(); open = false })
        }
    }
}

@Composable
private fun SwipeDelete(onDelete: () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val c = Echo.colors
    val state = rememberSwipeToDismissBoxState()
    LaunchedEffect(state.currentValue) {
        if (state.currentValue == SwipeToDismissBoxValue.EndToStart) { onDelete(); state.reset() }
    }
    SwipeToDismissBox(
        state, modifier = modifier, enableDismissFromStartToEnd = false,
        backgroundContent = {
            Row(Modifier.fillMaxSize().background(c.delDim).padding(horizontal = 24.dp), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                Icon(EchoIcons.trash, null, tint = c.del, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("Delete", style = Echo.type.label, color = c.del)
            }
        },
    ) { content() }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
private fun HistoryItem(e: Entry, onClick: () -> Unit, onDontCorrect: () -> Unit, onDelete: () -> Unit) {
    val c = Echo.colors
    var menu by remember { mutableStateOf(false) }
    val corr = e.correction
    Box {
        Column(Modifier.fillMaxWidth().background(c.bg).combinedClickable(onClick = onClick, onLongClick = { menu = true }).padding(horizontal = 20.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${e.appName} · ${whenShort(e.createdAt)}", style = Echo.type.small, color = c.ink3, modifier = Modifier.weight(1f))
                if (e.starred) Icon(EchoIcons.star, "Starred", tint = c.amber, modifier = Modifier.size(14.dp).padding(end = 2.dp))
                Spacer(Modifier.width(6.dp))
                Text(statusLabel(e), style = Echo.type.mono.copy(fontSize = Echo.type.mono.fontSize * 0.9f),
                    color = when (e.status) { EntryStatus.CORRECTED -> if (corr?.issues.isNullOrEmpty()) c.good else c.ink2; EntryStatus.ERROR -> c.del; else -> c.ink3 })
            }
            Spacer(Modifier.height(4.dp))
            if (corr != null) DiffText(e.text, corr.minimal, Echo.type.sentence.copy(fontSize = Echo.type.sentence.fontSize * 0.94f), Modifier)
            else Text(e.text, style = Echo.type.sentence.copy(fontSize = Echo.type.sentence.fontSize * 0.94f), color = if (e.status == EntryStatus.SKIPPED) c.ink3 else c.ink, maxLines = 4)
            if (!corr?.tags.isNullOrEmpty()) {
                Spacer(Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { corr!!.tags.forEach { TagChip(it) } }
            }
        }
        DropdownMenu(menu, { menu = false }, containerColor = c.surface2) {
            if (e.status == EntryStatus.PENDING || e.status == EntryStatus.ERROR)
                DropdownMenuItem({ Text("Don't correct", style = Echo.type.body, color = c.ink) }, onClick = { onDontCorrect(); menu = false })
            DropdownMenuItem({ Text("Delete", style = Echo.type.body, color = c.del) }, onClick = { onDelete(); menu = false })
        }
    }
    Box(Modifier.fillMaxWidth().padding(start = 20.dp).height(1.dp).background(c.line))
}
