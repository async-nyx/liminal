package app.tubehaus.ui

import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.draw.drawBehind
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp

/** Liminal 3.4: the flat settings list; a switch shows its name only */
internal val LocalFlatRows = androidx.compose.runtime.staticCompositionLocalOf { false }

@Composable
internal fun Group(t: String) {
    if (LocalPlatform.current.tv) Text(t, style = MaterialTheme.typography.titleSmall, color = Blue, modifier = Modifier.padding(start = 16.dp, top = 20.dp, bottom = 4.dp))
    else SectionLabel(t)
}

/** a setting's name in bold and what it does in grey under it (the web's .sx-tx) */
@Composable
private fun Words(title: String, sub: String, modifier: Modifier) {
    Column(modifier) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        if (sub.isNotEmpty()) Text(sub, fontSize = 13.sp, lineHeight = 19.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 3.dp))
    }
}

@Composable
internal fun SItem(title: String, sub: String, onClick: () -> Unit) {
    Box(Modifier.fillMaxWidth().heightIn(min = 60.dp).clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp), contentAlignment = Alignment.CenterStart) {
        Words(title, sub, Modifier.fillMaxWidth())
    }
}

@Composable
internal fun Toggle(title: String, sub: String, on: Boolean, enabled: Boolean = true, set: (Boolean) -> Unit) {
    val tv = LocalPlatform.current.tv
    Row(Modifier.fillMaxWidth().heightIn(min = if (tv) 0.dp else if (LocalFlatRows.current) 50.dp else 60.dp).toggleable(on, enabled = enabled, role = Role.Switch) { set(it) }
        .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        val flat = LocalFlatRows.current
        Words(title, if (flat) "" else sub, Modifier.weight(1f).padding(end = 12.dp))
        AppSwitch(on, null, enabled = enabled)
    }
}

@Composable
internal fun Choice(title: String, value: String, options: List<Pair<String, String>>, pick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val menu: @Composable () -> Unit = {
        DropdownMenu(open, { open = false }) {
            for ((k, label) in options) DropdownMenuItem(text = { Text(label) }, onClick = { open = false; pick(k) })
        }
    }
    if (LocalPlatform.current.tv) {
        Box { SItem(title, value) { open = true }; menu() }
        return
    }
    val c = MaterialTheme.colorScheme
    // Liminal 3.4: iOS's way, the value in grey on the right and a small arrow, no box
    if (LocalFlatRows.current) {
        Row(Modifier.fillMaxWidth().heightIn(min = 50.dp).clickable { open = true }.padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f).padding(end = 12.dp))
            Box {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(value, style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 170.dp))
                    Icon(Sym.KeyboardArrowDown.outline, null, Modifier.padding(start = 4.dp).size(16.dp), tint = c.onSurfaceVariant)
                }
                menu()
            }
        }
        return
    }
    // the web's .sx-sel: the name on the left, the value in a box on the right with a small arrow
    BoxWithConstraints(Modifier.fillMaxWidth()) {
    val phone = LocalCompact.current || maxWidth < 560.dp
    Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).clickable { open = true }.padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f).padding(end = 12.dp))
        Box {
            val box = Round(13.dp)
            Row(
                Modifier.heightIn(min = 32.dp).widthIn(min = if (phone) 0.dp else 180.dp, max = if (phone) 170.dp else 260.dp).clip(box)
                    .background(c.onSurface.copy(alpha = 0.06f)).padding(start = 12.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(value, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = !phone))
                Icon(Sym.KeyboardArrowDown.outline, null, Modifier.padding(start = 6.dp).size(18.dp), tint = c.onSurfaceVariant)
            }
            menu()
        }
    }
    }
}

/**
 * A choice of a few, as the web's .sx-seg: the options side by side in a grey groove, the chosen
 * one raised. A phone stacks it under the name, each option sharing the width. A TV: [Choice].
 */
@Composable
internal fun Seg(title: String, sel: String, options: List<Pair<String, String>>, pick: (String) -> Unit) {
    if (LocalPlatform.current.tv) { Choice(title, options.firstOrNull { it.first == sel }?.second ?: options[0].second, options, pick); return }
    val c = MaterialTheme.colorScheme
    val dark = c.background.luminance() < 0.5f
    BoxWithConstraints(Modifier.fillMaxWidth()) {
    // stacked under the name when there is little room (a phone, a narrow window)
    val flat = LocalFlatRows.current
    // Liminal 3.4: flat rows keep the choice beside the name (two or three short options fit)
    val phone = (LocalCompact.current || maxWidth < 560.dp) && !flat
    val groove: @Composable (Modifier) -> Unit = { m ->
        Row(m.height(IntrinsicSize.Min).clip(Round(15.dp)).background(c.onSurface.copy(alpha = 0.06f)).padding(2.dp)) {
            options.forEachIndexed { i, (k, label) ->
                val on = k == sel
                val seg = Round(12.dp)
                val bg by animateColorAsState(if (!on) Color.Transparent else if (dark) Color.White.copy(alpha = 0.16f) else Color.White,
                    tween(if (Access.reduceMotion) 0 else Motion.SHORT))
                // the hairline before a piece, hidden beside the chosen one
                if (i > 0) Box(Modifier.width(1.dp).height(14.dp).align(Alignment.CenterVertically)
                    .background(c.onSurface.copy(alpha = if (on || options[i - 1].first == sel) 0f else 0.12f)))
                Box(
                    (if (phone) Modifier.weight(1f) else Modifier).fillMaxHeight().heightIn(min = 26.dp)
                        .then(if (on && !dark) Modifier.shadow(1.dp, seg) else Modifier)
                        .tvClickable(seg, sink = 0.96f) { pick(k) }.clip(seg).background(bg)
                        .padding(horizontal = if (phone) 4.dp else 11.dp, vertical = 3.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(label, fontSize = if (phone) 12.sp else 13.sp, lineHeight = 15.sp, textAlign = TextAlign.Center,
                        fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 2, overflow = TextOverflow.Ellipsis, color = c.onSurface)
                }
            }
        }
    }
    if (phone) Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        groove(Modifier.padding(top = 10.dp).fillMaxWidth())
    } else androidx.compose.foundation.layout.FlowRow(
        // the choice beside the name; with large text, when both don't fit, under it (the name was squeezed to a letter a line)
        Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween, verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(end = 12.dp))
        groove(Modifier)
    }
    }
}

/** a grey explanation under a setting */
@Composable
internal fun Note(text: String) {
    if (LocalPlatform.current.tv) {
        Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
        return
    }
    // the web's .sx-note: a lighter box inside the card
    Text(text, fontSize = 13.sp, lineHeight = 19.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp).clip(Round(14.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(horizontal = 14.dp, vertical = 12.dp))
}

/**
 * The app's one switch, drawn as iOS's (Material's is bigger, with a small knob in a wide track): a knob
 * that nearly fills its track, the accent when on. A TV keeps Material's, outlined when off.
 */
@Composable
internal fun AppSwitch(on: Boolean, set: ((Boolean) -> Unit)?, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val c = MaterialTheme.colorScheme
    if (LocalPlatform.current.tv) {
        Switch(on, set, modifier, enabled = enabled, colors = SwitchDefaults.colors(
            uncheckedThumbColor = c.onSurfaceVariant, uncheckedBorderColor = c.onSurfaceVariant, uncheckedTrackColor = c.surfaceVariant,
        ))
        return
    }
    val dark = c.background.luminance() < 0.5f
    // one blue for both themes: the dark theme's pale accent left the white knob hard to see
    val onColor = if (LocalLook.current == LIMINAL) LiminalBlue else accent
    val offColor = c.onSurface.copy(alpha = if (dark) 0.22f else 0.14f)
    // read while drawing only
    val at = animateFloatAsState(if (on) 1f else 0f, tween(if (Access.reduceMotion) 0 else 160))
    Box(
        modifier
            // on its own (not in a row that toggles): a finger's size to hit, and a switch to VoiceOver
            .then(if (set != null) Modifier.minimumInteractiveComponentSize().toggleable(on, enabled = enabled, role = Role.Switch, onValueChange = set) else Modifier)
            .size(width = 40.dp, height = 24.dp)
            .graphicsLayer { alpha = if (enabled) 1f else 0.4f }
            .drawBehind {
                val k = at.value
                val r = size.height / 2
                drawRoundRect(lerp(offColor, onColor, k), cornerRadius = CornerRadius(r))
                val knob = r - 2.dp.toPx()
                val centre = Offset(r + (size.width - size.height) * k, r)
                drawCircle(Color.Black.copy(alpha = 0.12f), knob, centre.copy(y = r + 1.dp.toPx()))
                drawCircle(Color.White, knob, centre)
            },
    )
}
