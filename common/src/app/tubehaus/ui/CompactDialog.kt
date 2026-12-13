package app.tubehaus.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties

/** what a button at the foot of a [CompactDialog] does: steps back, goes ahead, or destroys something */
enum class DialogRole { Neutral, Primary, Danger }

/** set by [CompactDialog] around its two button slots; null outside one (a [DialogButton] there is a plain TextButton) */
private val LocalDialogRole = compositionLocalOf<DialogRole?> { null }

/** the Liminal look on a phone or a computer: the compact frame. TV and the other looks keep Material's own dialog. */
@Composable
internal fun compact() = LocalLook.current == LIMINAL && !LocalPlatform.current.tv

/**
 * Liminal 3.4: the one dialog of the app, in place of Material's AlertDialog (same slots, so a call site only
 * changes its name). Compact: 16 dp inside, 12 dp between parts, a title of 18 sp, as tall as what it holds, the
 * buttons side by side in equal widths at 44 dp, Cancel on a neutral fill and the action on the brand's pastel —
 * or on the warning colour with [danger]. Corners 12 dp, buttons 8 dp; a hairline edge and no heavy shadow, no
 * gradient. Light and dark follow the colour scheme.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CompactDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    icon: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
    danger: Boolean = false,
    properties: DialogProperties = DialogProperties(),
) {
    // a list in a dialog doesn't reach the bottom of the screen
    @Suppress("NAME_SHADOWING") val text: (@Composable () -> Unit)? = text?.let { body -> { NoBottomRoom(body) } }
    if (!compact()) {
        AlertDialog(
            onDismissRequest = onDismissRequest, confirmButton = confirmButton, modifier = modifier,
            dismissButton = dismissButton, icon = icon, title = title, text = text, properties = properties,
        )
        return
    }
    val c = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(12.dp)
    BasicAlertDialog(onDismissRequest, modifier, properties) {
        Column(
            Modifier.widthIn(min = 280.dp, max = 400.dp).clip(shape).background(c.surfaceContainerHigh)
                .border(0.5.dp, c.outlineVariant.copy(alpha = 0.6f), shape).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (icon != null) CompositionLocalProvider(LocalContentColor provides c.onSurfaceVariant) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { icon() }
            }
            if (title != null) CompositionLocalProvider(
                LocalContentColor provides c.onSurface,
                LocalTextStyle provides MaterialTheme.typography.titleLarge.copy(fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold,
                    textAlign = if (icon != null) TextAlign.Center else TextAlign.Start),
            ) { Box(Modifier.fillMaxWidth()) { title() } }
            // the body takes what is left: a long list inside scrolls instead of pushing the buttons off the window
            if (text != null) CompositionLocalProvider(
                LocalContentColor provides c.onSurfaceVariant,
                LocalTextStyle provides MaterialTheme.typography.bodyMedium.copy(fontSize = 15.sp, lineHeight = 21.sp),
            ) { Box(Modifier.fillMaxWidth().weight(1f, fill = false)) { text() } }
            DialogButtons {
                if (dismissButton != null) CompositionLocalProvider(LocalDialogRole provides DialogRole.Neutral) { dismissButton() }
                CompositionLocalProvider(LocalDialogRole provides if (danger) DialogRole.Danger else DialogRole.Primary) { confirmButton() }
            }
        }
    }
}

/** the buttons in equal widths on one row; stacked, each the full width, when a label would not fit its share */
@Composable
private fun DialogButtons(content: @Composable () -> Unit) {
    Layout(content, Modifier.fillMaxWidth()) { list, cons ->
        val gap = 8.dp.roundToPx()
        val w = cons.maxWidth
        if (list.isEmpty()) return@Layout layout(w, 0) {}
        val share = (w - gap * (list.size - 1)) / list.size
        val row = list.all { it.maxIntrinsicWidth(44.dp.roundToPx()) <= share }
        if (row) {
            val ps = list.map { it.measure(Constraints.fixedWidth(share.coerceAtLeast(0))) }
            val h = ps.maxOf { it.height }
            layout(w, h) { var x = 0; ps.forEach { it.place(x, (h - it.height) / 2); x += share + gap } }
        } else {
            val ps = list.map { it.measure(Constraints.fixedWidth(w)) }
            layout(w, ps.sumOf { it.height } + gap * (ps.size - 1)) { var y = 0; ps.forEach { it.place(0, y); y += it.height + gap } }
        }
    }
}

/**
 * A button for a [CompactDialog]'s slots, in place of TextButton: in the compact frame a 44 dp block with 8 dp
 * corners, neutral in the dismiss slot, the brand's pastel in the confirm slot ([role] overrides, e.g. a Delete
 * kept beside Cancel); anywhere else exactly the TextButton it replaced.
 */
@Composable
fun DialogButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    role: DialogRole? = null,
    content: @Composable () -> Unit,
) {
    val slot = LocalDialogRole.current
    if (slot == null || !compact()) {
        val c = MaterialTheme.colorScheme
        TextButton(onClick, modifier, enabled) {
            if (role == DialogRole.Danger) CompositionLocalProvider(LocalContentColor provides c.error) { content() } else content()
        }
        return
    }
    val c = MaterialTheme.colorScheme
    val (bg, fg) = when (role ?: slot) {
        DialogRole.Neutral -> c.surfaceVariant to c.onSurface
        DialogRole.Primary -> accentSoft to accent
        DialogRole.Danger -> c.errorContainer to c.onErrorContainer
    }
    val press = remember { MutableInteractionSource() }
    val pressed by press.collectIsPressedAsState()
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier.height(44.dp).graphicsLayer { val s = if (pressed) 0.97f else 1f; scaleX = s; scaleY = s }
            .graphicsLayer { alpha = if (enabled) 1f else 0.45f }
            .clip(shape).background(bg)
            .clickable(press, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        CompositionLocalProvider(
            LocalContentColor provides fg,
            LocalTextStyle provides MaterialTheme.typography.labelLarge.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center),
        ) { content() }
    }
}

