package dk.lifelist.app

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import dk.lifelist.core.wavBytes
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * The last minute of microphone, sent to somebody who can look at it.
 *
 * §94 added this and it could not work: the file went into the app's private storage, where
 * nothing else can read it, and the message saying where printed its own source code. Now it
 * goes through the share sheet, with a page of notes, because the recording says what arrived
 * and only the notes say how.
 */
object SoundSample {

    fun share(context: Context, samples: FloatArray, sampleRate: Int, notes: String) {
        val folder = File(context.cacheDir, "shared").apply { deleteRecursively(); mkdirs() }
        val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))
        val files = listOf(
            File(folder, "lifelist-sound-$stamp.wav").apply { writeBytes(wavBytes(samples, sampleRate)) },
            File(folder, "lifelist-sound-$stamp.txt").apply { writeText(notes) },
        )
        val uris = ArrayList<Uri>(
            files.map { FileProvider.getUriForFile(context, "${context.packageName}.files", it) }
        )
        val send = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "*/*"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            putExtra(Intent.EXTRA_SUBJECT, "Life List sound $stamp")
            // Said out loud rather than left to Android, which is about to stop implying it.
            clipData = ClipData.newRawUri(null, uris[0]).apply {
                addItem(ClipData.Item(uris[1]))
            }
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(
            Intent.createChooser(send, "Send the recording").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    fun notes(facts: Map<String, String>, heard: List<Heard>, nearest: List<Nearest>): String =
        buildString {
            appendLine("Life List ${BuildConfig.VERSION_NAME}")
            appendLine("${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}")
            appendLine()
            appendLine("Microphone")
            facts.forEach { (what, value) -> appendLine("  $what: $value") }
            appendLine()
            appendLine("On the list")
            heard.forEach {
                appendLine("  ${it.name}: BirdNET %.3f at %.0f s".format(it.detected, it.atSeconds))
            }
            if (heard.isEmpty()) appendLine("  nothing")
            appendLine()
            appendLine("Closest it came, below the floor")
            nearest.forEach { appendLine("  ${it.name}: %.3f".format(it.score)) }
        }
}
