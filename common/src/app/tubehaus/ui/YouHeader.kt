package app.tubehaus.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okio.FileSystem
import app.tubehaus.engine.Sys

/** the "You" picture's file: a small square JPEG, kept on the device only */
private fun youFile(app: AppState) = app.platform.dataDir / "you.jpg"

/**
 * Liminal 3.4: the top of the "You" page. Your picture (or your initial on a soft tint) with a small camera
 * badge, your name, and the way to what Liminal learned. A tap on the picture or the name offers to change
 * the photo, remove it, or change the name. Nothing here leaves the device.
 */
@Composable
internal fun YouHeader(app: AppState) {
    val set by app.store.settings.state.collectAsState()
    val c = MaterialTheme.colorScheme
    val name = set.youName.ifEmpty { set.profile.ifEmpty { tr("You") } }
    // read and decoded off the main thread, once per change of the picture
    val pic by produceState<ImageBitmap?>(null, set.youPhoto) {
        value = if (set.youPhoto == 0L) null else withContext(Dispatchers.Default) {
            runCatching {
                val bytes = FileSystem.SYSTEM.read(youFile(app)) { readByteArray() }
                org.jetbrains.skia.Image.makeFromEncoded(bytes).toComposeImageBitmap()
            }.getOrNull()
        }
    }
    var menu by remember { mutableStateOf(false) }
    var naming by remember { mutableStateOf(false) }
    fun pickPhoto() = app.platform.openImage(256) { bytes ->
        if (bytes == null || bytes.isEmpty()) return@openImage
        runCatching { FileSystem.SYSTEM.write(youFile(app)) { write(bytes) } }
            .onSuccess { app.store.settings.update { it.copy(youPhoto = Sys.nowMs()) } }
            .onFailure { app.toast(tr("Couldn't save the photo")) }
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Box {
            Box(Modifier.size(64.dp).clip(CircleShape).background(accentSoft).clickable { menu = true }, contentAlignment = Alignment.Center) {
                val p = pic
                if (p != null) Image(p, tr("Your photo"), Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                else Text(name.take(1).uppercase(), color = accent, fontSize = 26.sp, fontWeight = FontWeight.SemiBold)
            }
            // the camera badge: says the picture can be changed
            Box(Modifier.align(Alignment.BottomEnd).size(22.dp).clip(CircleShape).background(c.surfaceContainerHigh)
                .border(1.dp, c.background, CircleShape), contentAlignment = Alignment.Center) {
                Icon(Sym.PhotoCamera.outline, null, Modifier.size(13.dp), tint = c.onSurfaceVariant)
            }
            DropdownMenu(menu, onDismissRequest = { menu = false }, shape = Round(12.dp), containerColor = c.surfaceContainerHigh) {
                DropdownMenuItem(text = { Text(tr(if (set.youPhoto != 0L) "Change photo" else "Add a photo")) }, onClick = { menu = false; pickPhoto() })
                if (set.youPhoto != 0L) DropdownMenuItem(text = { Text(tr("Remove photo")) }, onClick = {
                    menu = false
                    runCatching { FileSystem.SYSTEM.delete(youFile(app)) }
                    app.store.settings.update { it.copy(youPhoto = 0L) }
                })
                DropdownMenuItem(text = { Text(tr("Change name")) }, onClick = { menu = false; naming = true })
            }
        }
        Column(Modifier.weight(1f).padding(start = 14.dp)) {
            Text(name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.clip(Round(6.dp)).clickable { naming = true })
            Text(tr("What Liminal learned about you") + " ›", style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, maxLines = 1,
                modifier = Modifier.padding(top = 2.dp).clip(Round(6.dp)).clickable { app.go(Screen.Learned) })
        }
    }
    if (naming) NameDialog(tr("Your name"), set.youName.ifEmpty { name.takeIf { it != tr("You") } ?: "" }, { naming = false }) { n ->
        naming = false
        app.store.settings.update { it.copy(youName = n.trim().take(40)) }
    }
}
