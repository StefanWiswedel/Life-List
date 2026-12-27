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
    val line: String,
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
                Text(notice.line, style = MaterialTheme.typography.bodySmall)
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
    val size = megabytes(missing.sumOf { it.size })
    val names = missing.map { it.name }
    val what = when {
        Packs.PHOTO_MODEL in names && Packs.SOUND_MODEL in names -> "Life List needs its data"
        Packs.PHOTO_MODEL in names -> "Naming photos needs a download"
        Packs.SOUND_MODEL in names -> "Naming sounds needs a download"
        else -> "Species photos and sounds need a download"
    }
    return when {
        state.running -> Notice(
            "data", "Downloading, ${state.arrived / 1_000_000} of ${megabytes(state.toCome)}",
            "Keep the app open. If it stops, it carries on from the same place.",
            "Pause", (state.arrived.toFloat() / state.toCome).coerceIn(0f, 1f), onPause,
        )
        state.trouble != null -> Notice("data", "The download stopped", state.trouble, "Carry on", onAction = onFetch)
        state.toCome > 0 -> Notice("data", "Download paused", "What arrived is kept.", "Carry on", onAction = onFetch)
        else -> Notice("data", what, "$size, once. After that it works without signal.", "Download", onAction = onFetch)
    }
}
