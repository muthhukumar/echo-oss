package com.muthukumar.echo.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.muthukumar.echo.data.settings.OneHanded
import com.muthukumar.echo.data.settings.ThemeMode
import com.muthukumar.echo.designsystem.Echo
import com.muthukumar.echo.engine.AutocorrectStrength
import com.muthukumar.echo.engine.OpenerMode

@Composable
fun SettingsScreen(
    vm: AppViewModel, cvm: CaptureViewModel, onBack: () -> Unit, onLearnedWords: () -> Unit, onLicenses: () -> Unit,
    onApps: () -> Unit, onCaptured: () -> Unit,
) {
    val c = Echo.colors
    val s by vm.settings.collectAsStateWithLifecycle()
    val words by vm.words.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var confirmClear by remember { mutableStateOf(false) }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri -> uri?.let(vm::export) }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(vm::import) }
    val notifyPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) vm.update { it.copy(reminderEnabled = true) }
        else android.widget.Toast.makeText(context, "Allow notifications for Echo to get the reminder", android.widget.Toast.LENGTH_LONG).show()
    }

    val user by cvm.user.collectAsStateWithLifecycle()
    val sync by cvm.syncStatus.collectAsStateWithLifecycle()
    val unsynced by cvm.unsynced.collectAsStateWithLifecycle()
    val today by cvm.today.collectAsStateWithLifecycle()
    val busy by cvm.busy.collectAsStateWithLifecycle()
    val captureMessage by cvm.message.collectAsStateWithLifecycle()

    LaunchedEffect(message) {
        message?.let { android.widget.Toast.makeText(context, it, android.widget.Toast.LENGTH_SHORT).show(); vm.consumeMessage() }
    }
    LaunchedEffect(captureMessage) {
        captureMessage?.let { android.widget.Toast.makeText(context, it, android.widget.Toast.LENGTH_SHORT).show(); cvm.consumeMessage() }
    }
    val time = java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT)
    val dateTime = java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT)

    Column(Modifier.fillMaxSize().background(c.bg).systemBarsPadding()) {
        TopBar("Settings", onBack = onBack)
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Section("Capture") {
                val now = System.currentTimeMillis()
                val on = s.captureActive(now)
                val state = when {
                    on -> "Capturing the messages you send"
                    s.captureEnabled && s.capturePausedUntil > now -> "Paused until ${dateTime.format(java.util.Date(s.capturePausedUntil))}"
                    else -> "Paused until you resume"
                }
                ToggleRow("Capture messages", state, on) { v -> if (v) cvm.resume() else cvm.pause(null) }
                if (on) {
                    SettingRow("Pause for 1 hour", null, onClick = { cvm.pauseOneHour() })
                    SettingRow("Pause until tomorrow", "Until 6 am", onClick = { cvm.pauseUntilTomorrow() })
                }
                val t = today
                SettingRow(
                    "Captured messages",
                    if (t == null) "None today" else "Today: ${t.uploaded} saved, ${t.notEnglish} kept off (not English), ${t.filtered} too short or not a message",
                    onClick = onCaptured,
                ) { Text("›", style = Echo.type.title, color = c.ink3) }
                SettingRow(
                    "Apps",
                    if (s.captureMode == com.muthukumar.echo.capture.CaptureMode.ALLOWLIST) "Only ${s.allowedApps.size} chosen apps"
                    else "All apps except banking, UPI, wallets, authenticators, password managers" + if (s.deniedApps.isNotEmpty()) " and ${s.deniedApps.size} more" else "",
                    onClick = onApps,
                ) { Text("›", style = Echo.type.title, color = c.ink3) }
                SliderRow("Shortest message", s.minWords, 1..12, "${s.minWords} words") { v -> vm.update { it.copy(minWords = v) } }
                SliderRow("English words needed", s.englishPercent, 0..100, "${s.englishPercent}%") { v -> vm.update { it.copy(englishPercent = v) } }
                Text(
                    "A message is saved when you press Send, when the app clears the box after you tap its send button, or when you leave the box. " +
                        "Messages with fewer English words than this (like most Tanglish) are counted but never leave the phone. " +
                        "Links, emails, numbers, OTPs and code are skipped. Password, number and phone fields are never captured.",
                    style = Echo.type.small, color = c.ink3,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                )
            }
            Section("Account and sync") {
                val u = user
                if (u == null) {
                    SettingRow(if (busy) "Signing in…" else "Sign in with Google",
                        "Captured messages wait on this phone until you sign in", onClick = { if (!busy) (context as? android.app.Activity)?.let(cvm::signIn) })
                } else {
                    SettingRow(u.email ?: u.name ?: "Signed in", "Signed in with Google")
                    SettingRow(
                        "Sync now",
                        buildString {
                            append(if (sync.lastSyncAt > 0) "Last synced ${dateTime.format(java.util.Date(sync.lastSyncAt))}" else "Not synced yet")
                            append(if (unsynced > 0) " · $unsynced waiting" else " · all uploaded")
                            sync.lastError?.let { append(" · last error: $it") }
                        },
                        onClick = { cvm.syncNow() },
                    )
                    ToggleRow(
                        "Back up learned words",
                        if (sync.lastBackupAt > 0) "Last backup ${dateTime.format(java.util.Date(sync.lastBackupAt))}" else "Daily, so they come back after a reinstall",
                        s.backupLexicon,
                    ) { v -> vm.update { it.copy(backupLexicon = v) } }
                    SettingRow("Sign out", "New messages stay on this phone until you sign in again", onClick = { cvm.signOut() })
                }
            }
            Section("Review") {
                SliderRow("New cards per day", s.newCardsPerDay, 0..30, "${s.newCardsPerDay}") { v -> vm.update { it.copy(newCardsPerDay = v) } }
                ToggleRow(
                    "Daily reminder",
                    if (s.reminderEnabled) "At ${reminderTime(s.reminderMinutes)}, only when cards are due" else "A notification with the number of cards due",
                    s.reminderEnabled,
                ) { v ->
                    if (v && !com.muthukumar.echo.Reminders.canNotify(context) && android.os.Build.VERSION.SDK_INT >= 33) {
                        notifyPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                    } else vm.update { it.copy(reminderEnabled = v) }
                }
                if (s.reminderEnabled) SettingRow("Reminder time", reminderTime(s.reminderMinutes), onClick = {
                    android.app.TimePickerDialog(context, { _, h, m -> vm.update { it.copy(reminderMinutes = h * 60 + m) } },
                        s.reminderMinutes / 60, s.reminderMinutes % 60, android.text.format.DateFormat.is24HourFormat(context)).show()
                })
            }
            Section("Look") {
                SegmentedRow("Theme", options = listOf(ThemeMode.SYSTEM to "System", ThemeMode.LIGHT to "Light", ThemeMode.DARK to "Dark"),
                    selected = s.theme) { v -> vm.update { it.copy(theme = v) } }
                ToggleRow("Material You colours", "Take the keyboard's colours from your wallpaper", s.materialYou) { v -> vm.update { it.copy(materialYou = v) } }
                ToggleRow("Key borders", null, s.keyBorders) { v -> vm.update { it.copy(keyBorders = v) } }
                ToggleRow("Number row", "Digits above the letters", s.numberRow) { v -> vm.update { it.copy(numberRow = v) } }
                SliderRow("Keyboard height", s.heightPercent, 80..130, "${s.heightPercent}%") { v -> vm.update { it.copy(heightPercent = v) } }
                SegmentedRow("One-handed mode", options = listOf(OneHanded.OFF to "Off", OneHanded.LEFT to "Left", OneHanded.RIGHT to "Right"),
                    selected = s.oneHanded) { v -> vm.update { it.copy(oneHanded = v) } }
                ToggleRow("Pop-up on key press", null, s.keyPopup) { v -> vm.update { it.copy(keyPopup = v) } }
            }
            Section("Feel") {
                SliderRow("Vibration", s.hapticStrength, 0..100, if (s.hapticStrength == 0) "Off" else "${s.hapticStrength}%") { v -> vm.update { it.copy(hapticStrength = v) } }
                SliderRow("Key sound", s.soundVolume, 0..100, if (s.soundVolume == 0) "Off" else "${s.soundVolume}%") { v -> vm.update { it.copy(soundVolume = v) } }
            }
            Section("Typing") {
                SegmentedRow("Autocorrect", "Words you use often are never corrected away",
                    options = listOf(AutocorrectStrength.OFF to "Off", AutocorrectStrength.MODEST to "Modest", AutocorrectStrength.AGGRESSIVE to "Aggressive"),
                    selected = s.autocorrect) { v -> vm.update { it.copy(autocorrect = v) } }
                ToggleRow("Capitalise sentences", null, s.autoCapitalize) { v -> vm.update { it.copy(autoCapitalize = v) } }
                ToggleRow("Double space types a full stop", null, s.doubleSpacePeriod) { v -> vm.update { it.copy(doubleSpacePeriod = v) } }
                ToggleRow("Swipe typing", "Slide across the letters to type a word", s.swipeTyping) { v -> vm.update { it.copy(swipeTyping = v) } }
                ToggleRow("Show swipe trail", null, s.swipeTrail) { v -> vm.update { it.copy(swipeTrail = v) } }
                ToggleRow("Move cursor with the space bar", "Slide left or right on space", s.spaceCursor) { v -> vm.update { it.copy(spaceCursor = v) } }
                SegmentedRow("Empty box suggestions", "What you usually type first in that app around this time of day",
                    options = listOf(OpenerMode.OFF to "Off", OpenerMode.WORD to "Word", OpenerMode.PHRASE to "Phrase"),
                    selected = s.openers) { v -> vm.update { it.copy(openers = v) } }
            }
            Section("Learning") {
                ToggleRow("Incognito", "Don't learn anything you type until you turn this off", s.incognito) { v -> vm.update { it.copy(incognito = v) } }
                SettingRow("Learned words", "${words.size} words of your own. View, add or remove them.", onClick = onLearnedWords) {
                    Text("›", style = Echo.type.title, color = c.ink3)
                }
                SettingRow("Export learned data", "Save words and phrases as a JSON file", onClick = { exporter.launch("echo-learned.json") })
                SettingRow("Import learned data", "Add words and phrases from an export", onClick = { importer.launch(arrayOf("application/json", "text/plain")) })
                SettingRow("Clear learned data", "Forget every word and phrase Echo learned", onClick = { confirmClear = true })
                Text(
                    "Echo never learns words from password fields, number and phone fields, or fields that ask keyboards not to learn. " +
                        "Empty box suggestions learn the first words you type in every text field except passwords, in every app, and stay on this phone.",
                    style = Echo.type.small, color = c.ink3,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                )
            }
            Section("About") {
                SettingRow("Open-source licences", "Word list, fonts and emoji data", onClick = onLicenses)
            }
            Spacer(Modifier.height(40.dp))
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Clear learned data?", style = Echo.type.title) },
            text = { Text("Echo forgets every word and phrase it learned from you. This can't be undone unless you exported them.", style = Echo.type.body) },
            confirmButton = { TextButton(onClick = { confirmClear = false; vm.clearLearned() }) { Text("Clear", color = c.del) } },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel", color = c.ink2) } },
            containerColor = c.surface,
        )
    }
}

private fun reminderTime(minutes: Int): String =
    java.time.LocalTime.of(minutes / 60, minutes % 60).format(java.time.format.DateTimeFormatter.ofLocalizedTime(java.time.format.FormatStyle.SHORT))
