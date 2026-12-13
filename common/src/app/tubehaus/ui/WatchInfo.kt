package app.tubehaus.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tubehaus.engine.Dislikes
import app.tubehaus.engine.Video

/**
 * Liminal 3.4 (phones): what sits under the video. The title in two lines (a tap shows all of it), one grey
 * line with the views and the date (a tap opens the description), the channel and a small subscribe button
 * on one row, then like, dislike, save, share and download as five even buttons with no boxes round them.
 */
@Composable
internal fun LiminalInfo(app: AppState, v: Video, has: (String) -> Boolean, openDescription: () -> Unit) {
    val d = app.playback.details
    val c = MaterialTheme.colorScheme
    val calm = app.store.settings.value.calm
    var whole by remember(v.id) { mutableStateOf(false) }
    // short counts ("1.2M views"), the date as YouTube words it
    val views = v.views.takeIf { it > 0 }?.let { tr("{n} views").replace("{n}", compact(it)) } ?: d?.viewsText.orEmpty()
    val line = listOfNotNull(views.takeIf { !calm && has("views") }, d?.publishedText?.takeIf { has("date") })
        .filter { it.isNotEmpty() }.joinToString(" · ")
    val hasDesc = !app.playback.stream?.description.isNullOrEmpty() && has("description")
    Column(Modifier.fillMaxWidth().padding(top = 10.dp)) {
        if (has("title")) Text(
            titleOf(v, app), style = MaterialTheme.typography.titleMedium, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold,
            maxLines = if (whole) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth().clickable(interactionSource = null, indication = null) { whole = !whole }.padding(horizontal = 12.dp),
        )
        if (line.isNotEmpty() || hasDesc) Row(
            Modifier.fillMaxWidth().clickable(interactionSource = null, indication = null, onClick = openDescription).padding(start = 12.dp, end = 12.dp, top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(line, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false))
            if (hasDesc) Text(tr("...more"), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium, modifier = Modifier.padding(start = 6.dp))
        }
        val showSub = v.channelId.isNotEmpty() && has("subscribe")
        if (has("channel") || showSub) Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            val lib by app.store.lib.state.collectAsState()
            val thumb = d?.avatar?.ifEmpty { null } ?: v.avatar.ifEmpty { null } ?: lib.subs[v.channelId]?.thumb ?: ""
            if (has("channel")) {
                val open = { if (v.channelId.isNotEmpty()) app.go(Screen.Channel(v.channelId, v.author)) }
                Row(Modifier.weight(1f).clip(Round(8.dp)).clickable { open() }.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Avatar(thumb, 28)
                    Text(v.author, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 8.dp).weight(1f, fill = false))
                    if (!calm && has("subscribers") && !d?.subsText.isNullOrEmpty())
                        Text(d!!.subsText, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, maxLines = 1, modifier = Modifier.padding(start = 6.dp))
                }
            } else Spacer(Modifier.weight(1f))
            if (showSub) SubscribeButton(v.channelId, v.author, thumb, app, small = true)
        }
        LiminalActions(app, v, has)
        HorizontalDivider(thickness = 0.5.dp, color = c.outlineVariant)
    }
}

/** like (with its count), dislike, save, share, download: even cells, an icon over a short word */
@Composable
private fun LiminalActions(app: AppState, v: Video, has: (String) -> Boolean) {
    val pb = app.playback
    val lib by app.store.lib.state.collectAsState()
    val liked = lib.likes.any { it.id == v.id }
    val disliked = v.id in lib.dislikes
    val calm = app.store.settings.value.calm
    var pick by remember { mutableStateOf(false) }
    var votes by remember(v.id) { mutableStateOf<Dislikes.Votes?>(null) }
    val showVotes = app.store.settings.value.showDislikes && !calm
    if (showVotes) LaunchedEffect(v.id) { votes = Dislikes.votes(v.id) }
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
        if (has("likes")) {
            val n = pb.details?.likesText?.takeIf { !calm && it.any(Char::isDigit) }
                ?: votes?.likes?.takeIf { showVotes && it > 0 }?.let(::compact)
            Cell(if (liked) Sym.ThumbUp.fill else Sym.ThumbUp.outline, n ?: tr("Like"), tr("Like")) { vote(app.store, v, like = true) }
            Cell(if (disliked) Sym.ThumbDown.fill else Sym.ThumbDown.outline, votes?.dislikes?.takeIf { showVotes }?.let(::compact) ?: tr("Dislike"), tr("Dislike")) {
                vote(app.store, v, like = false)
            }
        }
        if (has("save")) Cell(Sym.LibraryAdd.outline, tr("Save")) { pick = true }
        if (has("share")) Cell(Sym.Share.outline, tr("Share")) { app.share(v.title, app.videoLink(v.id)) }
        if (has("download") && !v.live && app.platform.canDownload) {
            val saved by app.offline.saved.collectAsState()
            val p = app.offline.progress[v.id]
            when {
                v.id in saved.items -> Cell(Sym.DownloadDone.fill, tr("Downloaded")) { app.go(Screen.Downloads) }
                p != null -> Cell(Sym.Downloading.outline, "${(p * 100).toInt()}%", tr("Download")) { app.go(Screen.Downloads) }
                else -> Cell(Sym.Download.outline, tr("Download")) { app.offline.asking = v }
            }
        }
    }
    if (pick) PlaylistPicker(v, app) { pick = false }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.Cell(icon: ImageVector, label: String, said: String = label, onClick: () -> Unit) {
    Column(
        Modifier.weight(1f).height(54.dp).clip(Round(10.dp)).clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, said, Modifier.size(22.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
    }
}
