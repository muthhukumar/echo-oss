package com.muthukumar.echo.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.muthukumar.echo.designsystem.Echo

private val NOTICES = listOf(
    "English word list" to "AOSP LatinIME English (US) dictionary with frequencies and bigrams. Copyright The Android Open Source Project. Apache License 2.0. Via codeberg.org/Helium314/aosp-dictionaries (originally OpenBoard).",
    "Swipe typing" to "Echo's decoder is its own code, following the SHARK² approach also used by FlorisBoard's statistical glide typing classifier (Apache License 2.0).",
    "Emoji list" to "Unicode emoji-test.txt, Copyright © Unicode, Inc. Unicode License v3.",
    "Source Serif 4" to "Copyright Adobe. SIL Open Font License 1.1.",
    "Inter" to "Copyright The Inter Project Authors. SIL Open Font License 1.1.",
    "JetBrains Mono" to "Copyright The JetBrains Mono Project Authors. SIL Open Font License 1.1.",
)

@Composable
fun LicensesScreen(onBack: () -> Unit) {
    val c = Echo.colors
    Column(Modifier.fillMaxSize().background(c.bg).systemBarsPadding()) {
        TopBar("Open-source licences", onBack = onBack)
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            for ((title, body) in NOTICES) {
                Eyebrow(title, Modifier.padding(top = 18.dp, bottom = 4.dp))
                Text(body, style = Echo.type.body, color = c.ink2)
            }
        }
    }
}
