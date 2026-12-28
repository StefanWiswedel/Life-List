package dk.lifelist.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** Something the app needs or has for you, with the one thing to press. */
data class Notice(
    val key: String,
    val title: String,
    val line: String? = null,
    val action: String? = null,
    /** 0 to 1 while something is arriving. */
    val progress: Float? = null,
    val onAction: () -> Unit = {},
)

@Composable
fun NoticeRow(notice: Notice, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().background(Look.Note)) {
        Row(Modifier.padding(16.dp, 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(notice.title, fontWeight = FontWeight.SemiBold)
                notice.line?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                notice.progress?.let {
                    LinearProgressIndicator(
                        progress = { it }, Modifier.fillMaxWidth().padding(top = 6.dp).height(6.dp),
                        color = Look.Ink, trackColor = Look.Line,
                    )
                }
            }
            notice.action?.let { Press(it, notice.onAction, small = true) }
        }
        HorizontalDivider(color = Look.Line)
    }
}

/** What the data has to say for itself, or null when it is all here. */
fun packNotice(state: Packs.State, missing: List<Pack>, onFetch: () -> Unit, onPause: () -> Unit): Notice? {
    if (!state.looked || missing.isEmpty()) return null
    val far = "${state.arrived / 1_000_000} of ${megabytes(state.toCome)}"
    return when {
        state.running -> Notice(
            "data", "Downloading", far, "Pause", (state.arrived.toFloat() / state.toCome).coerceIn(0f, 1f), onPause,
        )
        state.trouble != null -> Notice("data", "Download stopped", state.trouble, "Resume", onAction = onFetch)
        state.toCome > 0 -> Notice("data", "Download paused", far, "Resume", onAction = onFetch)
        else -> Notice("data", contents(missing.map { it.name }), megabytes(missing.sumOf { it.size }), "Download", onAction = onFetch)
    }
}

/** "Photos, sounds and map". */
internal fun contents(names: List<String>): String {
    val parts = listOfNotNull(
        "photos".takeIf { Packs.PHOTOS in names }, "sounds".takeIf { Packs.SOUNDS in names },
        "models".takeIf { Packs.PHOTO_MODEL in names || Packs.SOUND_MODEL in names },
        "map".takeIf { Packs.MAP in names || Packs.WORLD in names },
    )
    val text = if (parts.size < 2) parts.joinToString() else parts.dropLast(1).joinToString(", ") + " and " + parts.last()
    return text.replaceFirstChar { it.uppercase() }
}
