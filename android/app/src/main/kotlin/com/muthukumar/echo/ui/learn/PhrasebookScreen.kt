package com.muthukumar.echo.ui.learn

import com.muthukumar.echo.designsystem.Motion
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.muthukumar.echo.designsystem.Echo
import com.muthukumar.echo.learn.Cards
import com.muthukumar.echo.learn.Phrase
import com.muthukumar.echo.ui.Eyebrow

/** Natural phrases saved from corrections (or typed in), each reviewed as a phrase card. */
@Composable
fun PhrasebookScreen(vm: LearnViewModel, onBack: () -> Unit, onEntry: (String) -> Unit) {
    val c = Echo.colors
    val phrases by vm.phrases.collectAsStateWithLifecycle()
    val cards by vm.cards.collectAsStateWithLifecycle()
    var adding by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<Phrase?>(null) }

    Column(Modifier.fillMaxSize().background(c.bg).statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().height(56.dp).padding(start = 4.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(EchoIcons.back, "Back", onClick = onBack)
            Text("Phrasebook", style = Echo.type.title, color = c.ink, modifier = Modifier.weight(1f))
            Text("Add", style = Echo.type.label, color = c.accentInk, modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { adding = true }.padding(8.dp))
        }
        val list = phrases
        when {
            list == null -> Box(Modifier.weight(1f))
            list.isEmpty() -> Column(Modifier.padding(20.dp)) {
                Text("No phrases yet", style = Echo.type.title, color = c.ink)
                Spacer(Modifier.height(6.dp))
                Text("Open a corrected message and choose Save phrase to keep a natural way of saying it. Saved phrases come back in Review.", style = Echo.type.body, color = c.ink2)
            }
            else -> LazyColumn(Modifier.weight(1f)) {
                item { Eyebrow("${list.size} phrase${if (list.size == 1) "" else "s"}", Modifier.padding(start = 20.dp, top = 8.dp, bottom = 4.dp)) }
                items(list, key = { it.id }) { p ->
                    val card = cards?.firstOrNull { it.id == Cards.phraseCardId(p.id) }
                    Column(Modifier.animateItem(Motion.item(), Motion.itemPlacement, Motion.item()).fillMaxWidth().clickable(enabled = p.fromEntryId != null) { p.fromEntryId?.let(onEntry) }.padding(horizontal = 20.dp, vertical = 12.dp)) {
                        Text(p.text, style = Echo.type.sentence, color = c.ink)
                        if (p.note.isNotBlank()) Text(p.note, style = Echo.type.small, color = c.ink2)
                        Spacer(Modifier.height(4.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                card?.let { if (it.srs.isNew) "New card" else "Next review ${whenShort(it.srs.due).lowercase()}" } ?: "",
                                style = Echo.type.mono, color = c.ink3, modifier = Modifier.weight(1f),
                            )
                            Text("Delete", style = Echo.type.small, color = c.del, modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { deleting = p }.padding(6.dp))
                        }
                    }
                    Box(Modifier.fillMaxWidth().padding(start = 20.dp).height(1.dp).background(c.line))
                }
            }
        }
    }
    if (adding) PhraseDialog("", "Add a phrase", onSave = { t, n -> vm.savePhrase(t, null, n); adding = false }, onDismiss = { adding = false })
    deleting?.let { p ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { deleting = null }, containerColor = c.surface,
            title = { Text("Delete this phrase?", style = Echo.type.title, color = c.ink) },
            text = { Text("Its review card is deleted too.", style = Echo.type.body, color = c.ink2) },
            confirmButton = { androidx.compose.material3.TextButton(onClick = { vm.deletePhrase(p.id); deleting = null }) { Text("Delete", style = Echo.type.label, color = c.del) } },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { deleting = null }) { Text("Cancel", style = Echo.type.label, color = c.ink2) } },
        )
    }
}
