package com.muthukumar.echo.ui

import com.muthukumar.echo.designsystem.Motion
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.muthukumar.echo.capture.CaptureMode
import com.muthukumar.echo.designsystem.Echo
import java.text.DateFormat
import java.util.Date

/** Which apps Echo captures from: the denylist (default) or, in allowlist mode, the chosen apps. */
@Composable
fun CaptureAppsScreen(vm: AppViewModel, cvm: CaptureViewModel, onBack: () -> Unit) {
    val c = Echo.colors
    val s by vm.settings.collectAsStateWithLifecycle()
    val apps by cvm.apps.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { cvm.loadApps() }
    val policy = s.appPolicy(emptySet())
    val allowlist = s.captureMode == CaptureMode.ALLOWLIST

    Column(Modifier.fillMaxSize().background(c.bg).systemBarsPadding()) {
        TopBar("Apps", onBack = onBack)
        LazyColumn(Modifier.fillMaxSize()) {
            item {
                SegmentedRow(
                    "Capture from", if (allowlist) "Only the apps you switch on below" else "Every app except the ones switched off below",
                    options = listOf(CaptureMode.DENYLIST to "All but these", CaptureMode.ALLOWLIST to "Only these"),
                    selected = s.captureMode,
                ) { m -> vm.update { it.copy(captureMode = m) } }
                Text(
                    "Banking, UPI, wallet, authenticator and password apps are off by default, including ones you install later. " +
                        "Password fields are never captured in any app.",
                    style = Echo.type.small, color = c.ink3, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                )
                Hairline()
            }
            if (apps.isEmpty()) item { Text("Loading apps…", style = Echo.type.body, color = c.ink3, modifier = Modifier.padding(20.dp)) }
            items(apps, key = { it.pkg }) { a ->
                val captured = policy.allows(a.pkg)
                AppRow(a, captured) { on ->
                    vm.update { cur ->
                        if (cur.captureMode == CaptureMode.ALLOWLIST) {
                            // Allowlisting a default-denied app also takes it off the default denylist.
                            if (on) cur.copy(allowedApps = cur.allowedApps + a.pkg, deniedApps = cur.deniedApps - a.pkg,
                                undeniedApps = if (a.deniedByDefault) cur.undeniedApps + a.pkg else cur.undeniedApps)
                            else cur.copy(allowedApps = cur.allowedApps - a.pkg)
                        } else {
                            if (on) cur.copy(deniedApps = cur.deniedApps - a.pkg,
                                undeniedApps = if (a.deniedByDefault) cur.undeniedApps + a.pkg else cur.undeniedApps)
                            else cur.copy(deniedApps = if (a.deniedByDefault) cur.deniedApps else cur.deniedApps + a.pkg,
                                undeniedApps = cur.undeniedApps - a.pkg)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AppRow(a: InstalledApp, captured: Boolean, onChange: (Boolean) -> Unit) {
    val c = Echo.colors
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!captured) }.padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(a.label, style = Echo.type.body, color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(if (a.deniedByDefault) "${a.pkg} · off by default" else a.pkg, style = Echo.type.small, color = c.ink3, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = captured, onCheckedChange = onChange,
            colors = SwitchDefaults.colors(checkedTrackColor = c.accent, checkedThumbColor = c.bg, uncheckedTrackColor = c.surface, uncheckedBorderColor = c.line2, uncheckedThumbColor = c.ink3),
        )
    }
}

/** The messages captured on this phone, newest first, with their upload state. */
@Composable
fun CapturedScreen(cvm: CaptureViewModel, onBack: () -> Unit) {
    val c = Echo.colors
    val entries by cvm.recent.collectAsStateWithLifecycle()
    val fmt = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)

    Column(Modifier.fillMaxSize().background(c.bg).systemBarsPadding()) {
        TopBar("Captured messages", onBack = onBack)
        if (entries.isEmpty()) {
            Text(
                "Nothing captured yet. Send a message of four words or more with Echo, in any app that isn't switched off.",
                style = Echo.type.body, color = c.ink2, modifier = Modifier.padding(20.dp),
            )
        }
        LazyColumn(Modifier.fillMaxSize()) {
            items(entries, key = { it.id }) { e ->
                Column(Modifier.animateItem(Motion.item(), Motion.itemPlacement, Motion.item()).fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
                    Text(e.text, style = Echo.type.sentence, color = c.ink)
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.size(6.dp).clip(CircleShape).background(if (e.synced) c.accent else c.ink3))
                        Text(
                            "${e.appName} · ${fmt.format(Date(e.createdAt))} · ${if (e.synced) "synced" else "waiting to sync"}",
                            style = Echo.type.small, color = c.ink3, modifier = Modifier.weight(1f),
                        )
                        Text("Delete", style = Echo.type.small, color = c.del, modifier = Modifier.clickable { cvm.delete(e.id) }.padding(4.dp))
                    }
                }
                Hairline()
            }
        }
    }
}
