package com.muthukumar.echo.ui

import com.muthukumar.echo.designsystem.Motion
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.muthukumar.echo.designsystem.Echo

/** Personal words (not in the dictionary) that Echo learned or you added. */
@Composable
fun LearnedWordsScreen(vm: AppViewModel, onBack: () -> Unit) {
    val c = Echo.colors
    val words by vm.words.collectAsStateWithLifecycle()
    var query by remember { mutableStateOf("") }
    val shown = words.filter { query.isBlank() || it.spelling.contains(query.trim(), ignoreCase = true) }
    val exact = words.any { it.spelling.equals(query.trim(), ignoreCase = true) }

    Column(Modifier.fillMaxSize().background(c.bg).systemBarsPadding().imePadding()) {
        TopBar("Learned words", onBack = onBack)
        BasicTextField(
            value = query, onValueChange = { query = it }, singleLine = true,
            textStyle = Echo.type.body.copy(color = c.ink), cursorBrush = SolidColor(c.accent),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { if (query.isNotBlank() && !exact) { vm.addWord(query.trim()); query = "" } }),
            modifier = Modifier.padding(horizontal = 20.dp).fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp))
                .background(c.surface).border(1.dp, c.line2, RoundedCornerShape(12.dp)).padding(horizontal = 14.dp, vertical = 13.dp),
            decorationBox = { inner -> if (query.isEmpty()) Text("Search or add a word", style = Echo.type.body, color = c.ink3); inner() },
        )
        if (query.isNotBlank() && !exact) {
            Text("Add “${query.trim()}”", style = Echo.type.label, color = c.accentInk,
                modifier = Modifier.padding(start = 20.dp, top = 10.dp).clip(RoundedCornerShape(8.dp))
                    .clickable { vm.addWord(query.trim()); query = "" }.padding(6.dp))
        }
        if (words.isEmpty()) {
            Text(
                "No words yet. A word Echo doesn't know is learned after you type it twice — names, Tanglish like “da” or “illa”, and work terms.",
                style = Echo.type.body, color = c.ink3, modifier = Modifier.padding(20.dp),
            )
        }
        LazyColumn(Modifier.weight(1f).padding(top = 8.dp)) {
            items(shown, key = { it.key }) { row ->
                Row(Modifier.animateItem(Motion.item(), Motion.itemPlacement, Motion.item()).fillMaxWidth().padding(start = 20.dp, end = 8.dp).heightIn(min = 54.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(row.spelling, style = Echo.type.sentence, color = c.ink, modifier = Modifier.weight(1f))
                    Text(if (row.count < 0) "added" else "×${row.count}", style = Echo.type.mono, color = c.ink3)
                    Spacer(Modifier.width(4.dp))
                    Box(Modifier.size(44.dp).clip(CircleShape).clickable { vm.forget(row.spelling) }, contentAlignment = Alignment.Center) {
                        Text("✕", style = Echo.type.body, color = c.ink3)
                    }
                }
                Hairline(Modifier.padding(start = 20.dp))
            }
        }
    }
}
