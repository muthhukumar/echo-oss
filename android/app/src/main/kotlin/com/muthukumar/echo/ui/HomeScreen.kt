package com.muthukumar.echo.ui

import android.content.Intent
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.muthukumar.echo.designsystem.Echo

/**
 * The "first day" home from the design (frame 08): setup status and a place to try the keyboard.
 * Shown until the first correction arrives; then Home is the learning page (HomeLearnScreen).
 */
@Composable
fun HomeScreen(vm: AppViewModel, cvm: CaptureViewModel, waiting: Int?, onSettings: () -> Unit, onCaptured: () -> Unit) {
    val c = Echo.colors
    val context = LocalContext.current
    val status by vm.status.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val words by vm.words.collectAsStateWithLifecycle()
    val capturing = settings.captureActive(System.currentTimeMillis())
    val user by cvm.user.collectAsStateWithLifecycle()
    val today by cvm.today.collectAsStateWithLifecycle()
    val unsynced by cvm.unsynced.collectAsStateWithLifecycle()
    val busy by cvm.busy.collectAsStateWithLifecycle()
    val signInMessage by cvm.message.collectAsStateWithLifecycle()
    androidx.compose.runtime.LaunchedEffect(signInMessage) {
        signInMessage?.let { android.widget.Toast.makeText(context, it, android.widget.Toast.LENGTH_SHORT).show(); cvm.consumeMessage() }
    }
    var draft by remember { mutableStateOf("") }

    Column(Modifier.fillMaxSize().background(c.bg).statusBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            EchoMark(22)
            Spacer(Modifier.width(8.dp))
            Text("Echo", style = Echo.type.title.copy(fontSize = Echo.type.title.fontSize), color = c.ink, modifier = Modifier.weight(1f))
            Row(
                Modifier.clip(RoundedCornerShape(999.dp)).background(c.surface).padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(7.dp).clip(CircleShape).background(if (capturing) c.rec else c.ink3))
                Spacer(Modifier.width(6.dp))
                Text(if (capturing) "Capturing" else "Paused", style = Echo.type.small, color = c.ink2)
            }
            Spacer(Modifier.width(4.dp))
            Box(Modifier.size(44.dp).clip(CircleShape).clickable(onClick = onSettings), contentAlignment = Alignment.Center) {
                Text("⚙", style = Echo.type.title, color = c.ink2)
            }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            Spacer(Modifier.height(28.dp))
            EchoMark(48)
            Spacer(Modifier.height(18.dp))
            Text("Nothing to review yet", style = Echo.type.display.copy(fontSize = Echo.type.title.fontSize * 1.2f), color = c.ink)
            Spacer(Modifier.height(8.dp))
            Text(
                "Use Echo as your keyboard and keep typing as usual. The model on your Mac corrects what you sent, and your first corrections and review cards show up here.",
                style = Echo.type.body, color = c.ink2,
            )
            Spacer(Modifier.height(24.dp))
            Eyebrow("Setup")
            Spacer(Modifier.height(4.dp))
            CheckItem(
                if (status.enabled) "done" else "todo", "Echo is turned on",
                if (status.enabled) null else "Allow Echo in your phone's keyboard list.",
                action = if (status.enabled) null else "Turn on",
                onAction = { context.startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) },
            )
            CheckItem(
                if (status.selected) "done" else "todo", "Echo is your keyboard",
                if (status.selected) null else "Pick Echo as the keyboard you type with.",
                action = if (status.selected || !status.enabled) null else "Choose",
                onAction = { context.getSystemService(InputMethodManager::class.java).showInputMethodPicker() },
            )
            CheckItem(
                if (words.isNotEmpty()) "live" else "todo",
                if (words.isEmpty()) "Learning your words" else "Learned ${words.size} words of your own",
                "Names, Tanglish and work words are learned after you use them twice.",
            )
            CheckItem(
                if (user != null) "done" else "todo",
                if (user != null) "Signed in as ${user?.email ?: "you"}" else "Sign in to sync",
                if (user != null) null else "Captured messages wait on this phone until you sign in.",
                action = if (user != null) null else if (busy) "…" else "Sign in",
                onAction = { (context as? android.app.Activity)?.let(cvm::signIn) },
            )
            val t = today
            CheckItem(
                if (!capturing) "todo" else if ((t?.uploaded ?: 0) > 0) "live" else "todo",
                when {
                    !capturing -> "Capture is paused"
                    t == null || t.uploaded == 0 -> "Capturing: nothing saved today"
                    else -> "Saved ${t.uploaded} message${if (t.uploaded == 1) "" else "s"} today"
                },
                if (unsynced > 0) "$unsynced waiting to sync." else "Messages of four words or more, from apps that aren't switched off.",
                action = "View", onAction = onCaptured,
            )
            CheckItem(
                if ((waiting ?: 0) > 0) "live" else "todo",
                if ((waiting ?: 0) > 0) "$waiting message${if (waiting == 1) "" else "s"} waiting to be corrected" else "No correction run yet",
                "Runs on your Mac (the echo MCP server). Corrections and review cards appear here afterwards.",
            )
            Spacer(Modifier.height(24.dp))
            Eyebrow("Try the keyboard")
            Spacer(Modifier.height(8.dp))
            BasicTextField(
                value = draft, onValueChange = { draft = it },
                textStyle = Echo.type.sentence.copy(color = c.ink),
                cursorBrush = SolidColor(c.accent),
                modifier = Modifier.fillMaxWidth().heightIn(min = 96.dp).clip(RoundedCornerShape(12.dp)).background(c.surface)
                    .border(1.dp, c.line2, RoundedCornerShape(12.dp)).padding(14.dp),
                decorationBox = { inner ->
                    if (draft.isEmpty()) Text("Type or swipe here…", style = Echo.type.sentence, color = c.ink3)
                    inner()
                },
            )
            Spacer(Modifier.height(32.dp))
        }
    }
}
