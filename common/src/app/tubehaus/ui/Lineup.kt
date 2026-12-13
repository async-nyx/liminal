package app.tubehaus.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * Liminal 3.4: the Playlist tab. Videos you add (a video's ⋮ → Add to my playlist) play one after
 * another, in the order you added them. It is the list kept on this device as "wl" (saved, exported and
 * imported as before), shown oldest first: the order it plays in.
 */
@Composable
fun LineupScreen(app: AppState) {
    val lib by app.store.lib.state.collectAsState()
    val list = remember(lib.wl) { lib.wl.asReversed().map { it.video() } }
    val c = MaterialTheme.colorScheme
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item("head") {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp, top = 4.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(tr("Playlist"), style = MaterialTheme.typography.headlineSmall)
                    if (list.isNotEmpty()) Text(tr("{n} videos").replace("{n}", "${list.size}"), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                }
                if (list.isNotEmpty()) Button(
                    onClick = { app.watch(list[0], list.drop(1), title = tr("Playlist")) },
                    shape = Round(8.dp), contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = androidx.compose.ui.graphics.Color.White),
                ) {
                    Icon(Sym.PlayArrow.fill, null, Modifier.size(18.dp))
                    Text(tr("Play all"), Modifier.padding(start = 6.dp), style = MaterialTheme.typography.labelLarge)
                }
            }
        }
        if (list.isEmpty()) item("empty") { Empty(tr("Your playlist is empty. Add videos from a video's ⋮ menu.")) }
        itemsIndexed(list, key = { _, v -> v.id }) { i, v ->
            // its ⋮ has "Remove from my playlist"
            VideoRow(v, app, queue = list.drop(i + 1), thumbWidth = 140.dp)
        }
    }
}
