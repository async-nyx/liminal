package app.liminal.playground

import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tubehaus.ui.App
import app.tubehaus.ui.AppState

/** iPhone 14 in points: the screen, and the safe area iOS keeps clear (status bar with the notch, home indicator) */
object Iphone14 {
    val width = 390.dp
    val height = 844.dp
    val safeTop = 47.dp
    val safeBottom = 34.dp
}

/**
 * The app as on an iPhone 14: a status bar with the notch over the top and the home indicator over the bottom,
 * which the app runs under (edge to edge). A computer has no safe area to give Compose, so the top is padded
 * here and the home indicator's 34 pt aren't simulated: the bar sits lower than on the phone. Only a frame:
 * what is inside is the real App(state) the iOS build compiles.
 */
@Composable
fun PhoneFrame(state: AppState, systemDark: Boolean = isSystemInDarkTheme()) {
    val settings by state.store.settings.state.collectAsState()
    val dark = when (settings.dark) { 1 -> false; 2, 3 -> true; else -> systemDark }
    val edge = when { settings.dark == 3 -> Color.Black; dark -> Color(0xFF0F0F0F); else -> Color.White }
    val ink = if (dark) Color.White else Color.Black
    Box(Modifier.size(Iphone14.width, Iphone14.height).clip(RoundedCornerShape(47.dp)).background(edge)) {
        Box(Modifier.fillMaxSize().padding(top = if (state.fullscreen) 0.dp else Iphone14.safeTop)) {
            App(state)
        }
        if (!state.fullscreen) {
            // status bar: the time on the left, the notch in the middle, the usual marks on the right
            Row(Modifier.fillMaxWidth().height(Iphone14.safeTop).padding(horizontal = 32.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("9:41", color = ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Box(Modifier.weight(1f))
                Text("▂▄▆ ◗ ▭", color = ink, fontSize = 11.sp, modifier = Modifier.weight(1f).padding(start = 40.dp))
            }
            Box(Modifier.align(Alignment.TopCenter).width(162.dp).height(34.dp).clip(RoundedCornerShape(bottomStart = 20.dp, bottomEnd = 20.dp)).background(Color.Black))
            Box(Modifier.align(Alignment.BottomCenter).offset(y = (-8).dp).width(134.dp).height(5.dp).clip(RoundedCornerShape(3.dp)).background(ink))
        }
    }
}
