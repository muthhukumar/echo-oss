package com.muthukumar.echo.ui.learn

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.muthukumar.echo.designsystem.Echo
import com.muthukumar.echo.learn.Entry
import com.muthukumar.echo.learn.EntryStatus
import com.muthukumar.echo.ui.Eyebrow

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EntryDetailScreen(vm: LearnViewModel, id: String, onBack: () -> Unit, onPhrasebook: () -> Unit) {
    val c = Echo.colors
    val context = LocalContext.current
    val list by vm.entries.collectAsStateWithLifecycle()
    val live by remember(id) { vm.entry(id) }.collectAsState(null)
    val e: Entry? = live ?: list?.firstOrNull { it.id == id }
    var menu by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var phraseDraft by remember { mutableStateOf<String?>(null) }

    Column(Modifier.fillMaxSize().background(c.bg).statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(EchoIcons.back, "Back", onClick = onBack)
            Column(Modifier.weight(1f)) {
                Text(e?.appName ?: "", style = Echo.type.label, color = c.ink, maxLines = 1)
                if (e != null) Text(whenLong(e.createdAt), style = Echo.type.small, color = c.ink3)
            }
            if (e != null && e.status != EntryStatus.LOCAL) {
                IconButton(EchoIcons.star, if (e.starred) "Unstar" else "Star", tint = if (e.starred) c.amber else c.ink2) { vm.setStarred(e, !e.starred) }
                Box {
                    IconButton(EchoIcons.more, "More") { menu = true }
                    DropdownMenu(menu, { menu = false }, containerColor = c.surface2) {
                        if (e.status == EntryStatus.PENDING || e.status == EntryStatus.ERROR)
                            DropdownMenuItem({ Text("Don't correct", style = Echo.type.body, color = c.ink) }, onClick = { vm.dontCorrect(e); menu = false })
                        DropdownMenuItem({ Text("Phrasebook", style = Echo.type.body, color = c.ink) }, onClick = { menu = false; onPhrasebook() })
                    }
                }
            }
        }
        if (e == null) {
            Box(Modifier.weight(1f).padding(20.dp)) { if (list != null) Text("This message was deleted.", style = Echo.type.body, color = c.ink2) }
            return@Column
        }
        val corr = e.correction
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Eyebrow("Original", Modifier.weight(1f))
                if (corr != null) ScorePill(corr.score)
            }
            Spacer(Modifier.height(6.dp))
            Text(e.text, style = Echo.type.sentence, color = c.ink2)
            if (corr == null) {
                Spacer(Modifier.height(18.dp))
                Text(
                    when (e.status) {
                        EntryStatus.LOCAL -> "Still on this phone. It uploads once you're signed in and online."
                        EntryStatus.PENDING, EntryStatus.PROCESSING -> "Waiting for the next correction run on your Mac."
                        EntryStatus.SKIPPED -> "Skipped: ${e.skipReason ?: "not corrected"}."
                        EntryStatus.ERROR -> "The correction failed: ${e.errorMessage ?: "unknown error"}. Re-run to try again."
                        else -> ""
                    },
                    style = Echo.type.body, color = if (e.status == EntryStatus.ERROR) c.del else c.ink3,
                )
            } else {
                Spacer(Modifier.height(20.dp))
                Eyebrow("Minimal fix")
                Spacer(Modifier.height(6.dp))
                if (corr.issues.isEmpty() && corr.minimal.trim() == e.text.trim()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(EchoIcons.check, null, tint = c.good, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Clean. Nothing to fix.", style = Echo.type.body, color = c.good)
                    }
                } else DiffText(e.text, corr.minimal, Echo.type.sentence.copy(fontSize = Echo.type.sentence.fontSize * 1.1f))
                if (corr.natural.isNotBlank() && corr.natural != corr.minimal) {
                    Spacer(Modifier.height(18.dp))
                    Eyebrow("Natural")
                    Spacer(Modifier.height(6.dp))
                    Text(corr.natural, style = Echo.type.sentence, color = c.ink)
                }
                if (corr.issues.isNotEmpty()) {
                    Spacer(Modifier.height(18.dp))
                    Eyebrow("${corr.issues.size} issue${if (corr.issues.size == 1) "" else "s"}")
                    for (i in corr.issues) IssueRow(i)
                }
            }
            if (e.autocorrections.isNotEmpty()) {
                Spacer(Modifier.height(18.dp))
                Eyebrow("Autocorrect caught")
                Spacer(Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    e.autocorrections.forEach { Text(pairString(it.typed, it.corrected, c), style = Echo.type.mono.copy(color = c.ink)) }
                }
            }
            Spacer(Modifier.height(18.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val stats = listOfNotNull(
                    "${e.wordCount} words",
                    if (e.backspaces > 0) "${e.backspaces} ⌫" else null,
                    if (e.swipedWords > 0) "${e.swipedWords} swiped" else null,
                    if (e.durationMs > 0) "${(e.durationMs / 1000).coerceAtLeast(1)} s" else null,
                    corr?.model?.let { "by $it" },
                )
                stats.forEach { Text(it, style = Echo.type.mono, color = c.ink3, maxLines = 1) }
            }
            Spacer(Modifier.height(24.dp))
        }
        Column(Modifier.fillMaxWidth().background(c.bg).navigationBarsPadding()) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(c.line))
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
                if (corr != null) Action(EchoIcons.phrase, "Save phrase", c.ink) { phraseDraft = corr.natural.ifBlank { corr.minimal } }
                if (e.status != EntryStatus.LOCAL && e.status != EntryStatus.PROCESSING && e.status != EntryStatus.PENDING)
                    Action(EchoIcons.refresh, "Re-run", c.ink) {
                        vm.rerun(e)
                        android.widget.Toast.makeText(context, "It will be corrected again on the next run", android.widget.Toast.LENGTH_SHORT).show()
                    }
                Action(EchoIcons.trash, "Delete", c.del) { confirmDelete = true }
            }
        }
    }
    if (confirmDelete && e != null) DeleteDialog(onConfirm = { confirmDelete = false; vm.delete(e); onBack() }, onDismiss = { confirmDelete = false })
    phraseDraft?.let { draft ->
        PhraseDialog(initial = draft, title = "Save to phrasebook", onSave = { text, note ->
            vm.savePhrase(text, e, note); phraseDraft = null
            android.widget.Toast.makeText(context, "Saved to your phrasebook", android.widget.Toast.LENGTH_SHORT).show()
        }, onDismiss = { phraseDraft = null })
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.Action(icon: ImageVector, label: String, tint: androidx.compose.ui.graphics.Color, onClick: () -> Unit) {
    val c = Echo.colors
    Row(
        Modifier.weight(1f).height(48.dp).clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(label, style = Echo.type.label.copy(fontSize = Echo.type.small.fontSize * 1.08f), color = if (tint == c.del) c.del else c.ink)
    }
}

/** Edit the phrase before saving (keep only the part worth learning), with an optional note. */
@Composable
fun PhraseDialog(initial: String, title: String, onSave: (String, String) -> Unit, onDismiss: () -> Unit) {
    val c = Echo.colors
    var text by remember { mutableStateOf(initial) }
    var note by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = c.surface,
        title = { Text(title, style = Echo.type.title, color = c.ink) },
        text = {
            Column {
                Field(text, { text = it }, "The phrase", serif = true)
                Spacer(Modifier.height(10.dp))
                Field(note, { note = it }, "Note (optional), e.g. when to use it")
            }
        },
        confirmButton = { TextButton(onClick = { if (text.isNotBlank()) onSave(text, note) }) { Text("Save", style = Echo.type.label, color = c.accentInk) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", style = Echo.type.label, color = c.ink2) } },
    )
}

@Composable
fun Field(value: String, onChange: (String) -> Unit, placeholder: String, serif: Boolean = false) {
    val c = Echo.colors
    val style = (if (serif) Echo.type.sentence else Echo.type.body).copy(color = c.ink)
    BasicTextField(
        value, onChange, textStyle = style, cursorBrush = SolidColor(c.accent),
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(10.dp)).background(c.bg)
            .border(1.dp, c.line2, RoundedCornerShape(10.dp)).padding(12.dp),
        decorationBox = { inner -> if (value.isEmpty()) Text(placeholder, style = style.copy(color = c.ink3)); inner() },
    )
}
