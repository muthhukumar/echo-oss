package com.muthukumar.echo.ui

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import com.muthukumar.echo.designsystem.animatedColor
import com.muthukumar.echo.designsystem.pressScale
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.muthukumar.echo.designsystem.Echo

/** The Echo mark: an italic "e" with a crimson red-pen underline, on an ink square. */
@Composable
fun EchoMark(size: Int = 24) {
    val c = Echo.colors
    Box(
        Modifier.size(size.dp).clip(RoundedCornerShape((size * 0.28f).dp)).background(c.ink),
        contentAlignment = Alignment.Center,
    ) {
        Text("e", style = Echo.type.title.copy(fontSize = (size * 0.62f).sp, fontStyle = FontStyle.Italic, color = c.bg),
            modifier = Modifier.padding(bottom = (size * 0.12f).dp))
        Canvas(Modifier.size(size.dp)) {
            val w = this.size.width
            val h = this.size.height
            drawLine(c.accent, Offset(w * 0.25f, h * 0.8f), Offset(w * 0.75f, h * 0.78f), strokeWidth = w * 0.065f, cap = StrokeCap.Round)
        }
    }
}

@Composable
fun Eyebrow(text: String, modifier: Modifier = Modifier) =
    Text(text.uppercase(), style = Echo.type.eyebrow, color = Echo.colors.ink3, modifier = modifier)

@Composable
fun Hairline(modifier: Modifier = Modifier) =
    Box(modifier.fillMaxWidth().height(1.dp).background(Echo.colors.line))

@Composable
fun TopBar(title: String, onBack: (() -> Unit)? = null, actions: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) {
            Box(Modifier.size(44.dp).clip(CircleShape).clickable(onClick = onBack), contentAlignment = Alignment.Center) {
                Text("‹", style = Echo.type.title, color = Echo.colors.ink2)
            }
        } else Spacer(Modifier.width(12.dp))
        Text(title, style = Echo.type.title, color = Echo.colors.ink, modifier = Modifier.weight(1f).padding(start = 4.dp))
        actions()
    }
}

@Composable
fun PrimaryButton(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val press = remember { MutableInteractionSource() }
    Box(
        modifier.pressScale(press).heightIn(min = 46.dp).clip(RoundedCornerShape(12.dp)).background(Echo.colors.accent)
            .clickable(press, LocalIndication.current, onClick = onClick)
            .padding(horizontal = 18.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, style = Echo.type.label, color = Echo.colors.onAccent) }
}

@Composable
fun GhostButton(text: String, modifier: Modifier = Modifier, color: Color = Echo.colors.ink2, onClick: () -> Unit) {
    val press = remember { MutableInteractionSource() }
    Box(
        modifier.pressScale(press).heightIn(min = 42.dp).clip(RoundedCornerShape(12.dp)).border(1.dp, Echo.colors.line2, RoundedCornerShape(12.dp))
            .clickable(press, LocalIndication.current, onClick = onClick).padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, style = Echo.type.label, color = color) }
}

/** Section of settings rows with an eyebrow title and hairlines between rows. */
@Composable
fun Section(title: String, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 22.dp)) {
        Eyebrow(title, Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
        content()
    }
}

@Composable
fun SettingRow(title: String, subtitle: String? = null, onClick: (() -> Unit)? = null, trailing: @Composable () -> Unit = {}) {
    Column {
        Row(
            Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
                .heightIn(min = 56.dp).padding(horizontal = 20.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, style = Echo.type.body, color = Echo.colors.ink)
                if (subtitle != null) Text(subtitle, style = Echo.type.small, color = Echo.colors.ink3)
            }
            Spacer(Modifier.width(12.dp))
            trailing()
        }
        Hairline(Modifier.padding(start = 20.dp))
    }
}

@Composable
fun ToggleRow(title: String, subtitle: String? = null, checked: Boolean, onChange: (Boolean) -> Unit) {
    val c = Echo.colors
    SettingRow(title, subtitle, onClick = { onChange(!checked) }) {
        Switch(
            checked = checked, onCheckedChange = onChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = c.onAccent, checkedTrackColor = c.accent, checkedBorderColor = c.accent,
                uncheckedThumbColor = c.ink3, uncheckedTrackColor = c.surface2, uncheckedBorderColor = c.line2,
            ),
        )
    }
}

@Composable
fun <T> SegmentedRow(title: String, subtitle: String? = null, options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    val c = Echo.colors
    Column {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
            Text(title, style = Echo.type.body, color = c.ink)
            if (subtitle != null) Text(subtitle, style = Echo.type.small, color = c.ink3)
            Row(
                Modifier.padding(top = 10.dp).fillMaxWidth().clip(RoundedCornerShape(999.dp)).background(c.surface).padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                for ((value, label) in options) {
                    val on = value == selected
                    val bg by animatedColor(if (on) c.surface3 else c.surface3.copy(alpha = 0f))
                    val ink by animatedColor(if (on) c.ink else c.ink3)
                    Box(
                        Modifier.weight(1f).height(36.dp).clip(RoundedCornerShape(999.dp))
                            .background(bg).clickable { onSelect(value) },
                        contentAlignment = Alignment.Center,
                    ) { Text(label, style = Echo.type.small, color = ink, textAlign = TextAlign.Center) }
                }
            }
        }
        Hairline(Modifier.padding(start = 20.dp))
    }
}

@Composable
fun SliderRow(title: String, value: Int, range: IntRange, label: String, onChange: (Int) -> Unit) {
    val c = Echo.colors
    Column {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = Echo.type.body, color = c.ink, modifier = Modifier.weight(1f))
                Text(label, style = Echo.type.mono, color = c.ink2)
            }
            Slider(
                value = value.toFloat(), onValueChange = { onChange(it.toInt()) },
                valueRange = range.first.toFloat()..range.last.toFloat(),
                colors = SliderDefaults.colors(thumbColor = c.accent, activeTrackColor = c.accent, inactiveTrackColor = c.surface2),
            )
        }
        Hairline(Modifier.padding(start = 20.dp))
    }
}

/** Setup checklist item: done (check), live (red dot), todo (ring), with an optional action. */
@Composable
fun CheckItem(state: String, title: String, detail: String? = null, action: String? = null, onAction: (() -> Unit)? = null) {
    val c = Echo.colors
    Column {
        Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.Top) {
            Box(Modifier.padding(top = 3.dp).size(18.dp), contentAlignment = Alignment.Center) {
                when (state) {
                    "done" -> Text("✓", style = Echo.type.label, color = c.good)
                    "live" -> Box(Modifier.size(8.dp).clip(CircleShape).background(c.rec))
                    "warn" -> Box(Modifier.size(14.dp).border(1.5.dp, c.amber, CircleShape))
                    else -> Box(Modifier.size(14.dp).border(1.5.dp, c.ink3, CircleShape))
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = Echo.type.body, color = c.ink)
                if (detail != null) Text(detail, style = Echo.type.small, color = c.ink3)
            }
            if (action != null && onAction != null) {
                Spacer(Modifier.width(8.dp))
                Text(action, style = Echo.type.label, color = c.accentInk, modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onAction).padding(8.dp))
            }
        }
        Hairline()
    }
}
