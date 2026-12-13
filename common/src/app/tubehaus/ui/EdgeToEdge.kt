package app.tubehaus.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset

/*
 * Liminal (Phase 3.5), edge to edge: pages reach the bottom of the screen and scroll under the floating
 * tab bar and the home indicator. What scrolls leaves this much room after its last item instead of the
 * whole page being cut short above the bar. The height is read while laying out, so the bar sliding away
 * re-measures a list without recomposing it.
 */

/** the height the bottom bar (with the home indicator) covers at the foot of the page */
class BottomRoom {
    var height by mutableStateOf(0.dp)
}

val LocalBottomRoom = compositionLocalOf<BottomRoom?> { null }

private class Roomed(private val base: PaddingValues, private val room: BottomRoom) : PaddingValues {
    override fun calculateLeftPadding(layoutDirection: LayoutDirection): Dp = base.calculateLeftPadding(layoutDirection)
    override fun calculateRightPadding(layoutDirection: LayoutDirection): Dp = base.calculateRightPadding(layoutDirection)
    override fun calculateTopPadding(): Dp = base.calculateTopPadding()
    override fun calculateBottomPadding(): Dp = base.calculateBottomPadding() + room.height
}

/** a list's content padding, with the bar's room added at the bottom */
@Composable
fun PaddingValues.roomed(): PaddingValues {
    val room = LocalBottomRoom.current ?: return this
    return remember(this, room) { Roomed(this, room) }
}

/** for what isn't a lazy list (put it inside the scroll), and for what sits on the bottom edge */
@Composable
fun Modifier.bottomRoom(): Modifier {
    val room = LocalBottomRoom.current ?: return this
    return layout { m, c ->
        val b = room.height.roundToPx()
        val p = m.measure(c.offset(vertical = -b))
        layout(p.width, c.constrainHeight(p.height + b)) { p.place(0, 0) }
    }
}

/** dialogs, sheets and lists that don't reach the bottom of the screen */
@Composable
fun NoBottomRoom(content: @Composable () -> Unit) = CompositionLocalProvider(LocalBottomRoom provides null, content = content)

/** [base] without its bottom: the Scaffold's padding for a page that runs under the bar */
internal class NoBottom(private val base: PaddingValues) : PaddingValues {
    override fun calculateLeftPadding(layoutDirection: LayoutDirection): Dp = base.calculateLeftPadding(layoutDirection)
    override fun calculateRightPadding(layoutDirection: LayoutDirection): Dp = base.calculateRightPadding(layoutDirection)
    override fun calculateTopPadding(): Dp = base.calculateTopPadding()
    override fun calculateBottomPadding(): Dp = 0.dp
}
