package app.tubehaus.ui

import app.liminal.core.LiminalProject

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Liminal (Phase 3.1): About → Licenses and source. What GPL-3.0 and the MIT, ISC, OFL and Apache
 * notices of the included parts ask for: the license, where the source is, the credit to the project
 * Liminal is forked from, and every notice in full (THIRD-PARTY-NOTICES.txt, built into the app by
 * tools/notices.py).
 */
@Composable
fun LicensesDialog(app: AppState, close: () -> Unit) {
    var full by remember { mutableStateOf(false) }
    val notices = remember { app.platform.bundledText("THIRD-PARTY-NOTICES.txt") }
    CompactDialog(
        onDismissRequest = close,
        title = { Text(tr("Licenses and source")) },
        text = {
            Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState())) {
                Text(
                    "${LiminalProject.NAME} $VERSION · ${LiminalProject.LICENSE}\n\n" +
                        tr("Liminal is free software under the GNU General Public License version 3, with no warranty.") + "\n\n" +
                        tr("Based on {upstream} by {author} ({url}), GPL-3.0, commit {commit}.")
                            .replace("{upstream}", LiminalProject.UPSTREAM_NAME).replace("{author}", LiminalProject.UPSTREAM_AUTHOR)
                            .replace("{url}", LiminalProject.UPSTREAM_URL).replace("{commit}", LiminalProject.UPSTREAM_COMMIT.take(8)) + "\n\n" +
                        (if (LiminalProject.SOURCE_URL.isNotEmpty()) tr("Source code: {url}").replace("{url}", LiminalProject.SOURCE_URL)
                        else tr("Source code: available from whoever gave you this app; Liminal's own repository is not published yet.")) + "\n\n" +
                        tr("Not affiliated with YouTube or Google.") + "\n\n" +
                        tr("Includes: googlevideo and bgutils-js (MIT), yt-dlp EJS (Unlicense) with meriyah (ISC) and astring (MIT), Pretendard (OFL 1.1), Kotlin, Compose Multiplatform, Ktor, Coil and Okio (Apache 2.0), Material Symbols (Apache 2.0)."),
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (full && notices != null) {
                    Spacer(Modifier.height(12.dp))
                    Text(notices, fontFamily = FontFamily.Monospace, fontSize = 10.sp, lineHeight = 13.sp)
                }
            }
        },
        confirmButton = { DialogButton(onClick = close) { Text(tr("Close")) } },
        dismissButton = {
            if (!full && notices != null) DialogButton(onClick = { full = true }) { Text(tr("Full license texts")) }
        },
    )
}
