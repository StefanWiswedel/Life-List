package dk.lifelist.app

import android.content.Context
import android.net.Uri
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import dk.lifelist.core.Record
import dk.lifelist.core.Taxonomy
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Getting the list off the phone, and back on to one. The format is [RecordStore.export]'s. */
object Backup {

    fun fileName(): String = "life-list-${LocalDate.now()}.zip"

    /** Both run for as long as copying every photograph takes. Not for the main thread. */
    fun write(context: Context, store: RecordStore, names: Taxonomy, to: Uri): String {
        val done = context.contentResolver.openOutputStream(to, "wt").use { out ->
            checkNotNull(out) { "that file could not be opened" }
            store.export(out) { describe(names, it) }
        }
        Prefs.setBackedUp(context, System.currentTimeMillis())
        return buildString {
            append("Backed up ${count(done.sightings, "sighting")}")
            if (done.files > 0) append(" and ${count(done.files, "photo or recording", "photos and recordings")}")
            append(".")
            if (done.missing > 0) {
                append(" ${count(done.missing, "file was", "files were")} already missing.")
            }
        }
    }

    fun read(context: Context, store: RecordStore, from: Uri): String {
        val done = context.contentResolver.openInputStream(from).use { input ->
            checkNotNull(input) { "that file could not be opened" }
            store.restore(input)
        }
        return buildString {
            append("Restored ${count(done.added, "sighting")}.")
            if (done.already > 0) append(" ${done.already} already here, left as they are.")
            if (done.missing > 0) append(" ${count(done.missing, "photo or recording was", "photos or recordings were")} not in the backup.")
        }
    }

    fun last(context: Context): String = Prefs.backedUp(context)?.let {
        "Last backup " + DateTimeFormatter.ofPattern("d MMM yyyy", Locale.UK)
            .withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(it))
    } ?: "Never backed up"

    private fun describe(names: Taxonomy, record: Record): RecordStore.Described {
        val node = names.nodeOrNull(record.taxonId)
        return RecordStore.Described(
            name = node?.vernacularEn ?: node?.scientificName ?: "unknown",
            scientific = node?.scientificName.orEmpty(),
            rank = node?.rank.orEmpty(),
        )
    }

    private fun count(n: Int, one: String, many: String = one + "s") = "$n ${if (n == 1) one else many}"
}

/** Said once, at launch, when the list had to be rescued or could not be. */
@Composable
fun TroubleDialog(trouble: RecordStore.Trouble, onDismiss: () -> Unit) {
    val (title, text) = when (trouble) {
        is RecordStore.Trouble.Recovered -> "Your list was repaired" to
            "The list file was damaged. ${trouble.sightings} sightings are here, brought back " +
            "from the automatic copies. Check that your latest ones are among them." +
            (trouble.setAside?.let { " The damaged file has been kept." } ?: "")
        is RecordStore.Trouble.Lost -> "Your list could not be read" to
            "The list file was damaged and there was no copy to bring back. The damaged file " +
            "has been kept, so please do not uninstall the app. If you have a backup, " +
            "restore it from the menu."
        RecordStore.Trouble.Locked -> "Your list could not be opened" to
            "The list is on the phone but would not open. Nothing will be saved until it does, " +
            "so nothing can be written over it. Free some space, close the app and open it again."
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { TextButton(onClick = onDismiss) { Text("OK") } },
    )
}
