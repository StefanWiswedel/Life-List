package dk.lifelist.app

import android.content.Context
import android.net.ConnectivityManager
import dk.lifelist.core.Download
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** One file of data that a version of the app needs, down to the byte. */
@Serializable
data class Pack(val name: String, val file: String, val url: String, val size: Long, val sha256: String)

/**
 * The models, the photographs and the recordings: 736 MB that changes a few times a year.
 *
 * They used to be inside the app, so every fix to a button was an 860 MB download, and each
 * model lay on the phone twice, once in the app and once beside it where it could be opened.
 *
 * `packs.json` is inside the app and names the exact files, so an app and its data cannot get
 * out of step: a model beside another model's taxonomy would name everything wrongly and look
 * well doing it. A pack this version does not name is deleted, and is never opened first.
 *
 * In `noBackupFilesDir`, because Google's backup takes 25 MB or nothing (§97).
 */
class Packs(
    private val folder: File,
    /** Where versions up to 0.23 kept the models they unpacked. */
    private val before: List<File>,
    val wanted: List<Pack>,
) {
    data class State(
        /** False until the first look at what is on the phone. */
        val looked: Boolean = false,
        val here: Set<String> = emptySet(),
        val running: Boolean = false,
        /** Bytes, of [toCome]. */
        val arrived: Long = 0,
        val toCome: Long = 0,
        /** In words, for the person holding the phone. */
        val trouble: String? = null,
    )

    private val mutable = MutableStateFlow(State())
    val state: StateFlow<State> = mutable.asStateFlow()

    /** Outlives the screen: turning to another app for a moment must not end it. */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    @Volatile private var stop = false

    private fun fileOf(pack: Pack) = File(folder, pack.file)

    /** The file, if it is here and whole. */
    fun file(name: String): File? = wanted.firstOrNull { it.name == name && it.name in state.value.here }?.let(::fileOf)

    fun missing(): List<Pack> = wanted.filter { it.name !in state.value.here }

    /** Blocking. Keeps what an older version already unpacked, and clears out what no version needs. */
    @Synchronized
    fun look() {
        if (state.value.looked) return
        folder.mkdirs()
        for (old in before.filter { it.exists() }) {
            // The size first, because checking half a gigabyte takes a few seconds.
            val same = wanted.firstOrNull { it.size == old.length() && !fileOf(it).exists() && Download.sha256Of(old) == it.sha256 }
            if (same == null || !old.renameTo(fileOf(same))) old.delete()
        }
        val names = wanted.flatMap { listOf(it.file, "${it.file}.part") }.toSet()
        folder.listFiles()?.filter { it.name !in names }?.forEach { it.delete() }
        mutable.update { it.copy(looked = true, here = present()) }
    }

    private fun present() = wanted.filter { fileOf(it).length() == it.size }.map { it.name }.toSet()

    @Synchronized
    fun fetch() {
        if (job?.isActive == true) return
        stop = false
        val todo = missing()
        if (todo.isEmpty()) return
        val toCome = todo.sumOf { it.size }
        fun download(pack: Pack) = Download(pack.url, fileOf(pack), pack.size, pack.sha256, LargePhotos.USER_AGENT)
        val had = todo.sumOf { download(it).arrived }
        mutable.update { it.copy(running = true, trouble = null, arrived = had, toCome = toCome) }
        job = scope.launch {
            val trouble = runCatching {
                if (folder.usableSpace < toCome - had + SPARE) throw NoRoom(toCome - had + SPARE - folder.usableSpace)
                var done = 0L
                for (pack in todo) {
                    var shown = 0L
                    download(pack).run { bytes ->
                        // Four times a second is a moving bar. Every buffer would be a slow phone.
                        val now = System.nanoTime()
                        if (now - shown > 250_000_000L) {
                            shown = now
                            mutable.update { it.copy(arrived = done + bytes) }
                        }
                        !stop
                    }
                    done += pack.size
                    mutable.update { it.copy(here = present(), arrived = done) }
                }
            }.exceptionOrNull()
            mutable.update { it.copy(running = false, here = present(), trouble = words(trouble)) }
        }
    }

    fun pause() { stop = true }

    class NoRoom(val short: Long) : IOException()

    private fun words(e: Throwable?): String? = when (e) {
        null, is Download.Stopped -> null
        is NoRoom -> "The phone is ${megabytes(e.short)} short of space. Make some room and carry on."
        is Download.Wrong -> "A file did not arrive as it should. Try once more, and if it happens again, look for a new version."
        else -> "The connection dropped. What arrived is kept."
    }

    companion object {
        const val PHOTOS = "photos"
        const val PHOTO_MODEL = "photo-model"
        const val SOUND_MODEL = "sound-model"
        const val SOUNDS = "sounds"

        /** What a phone needs left over to go on being a phone. */
        private const val SPARE = 200_000_000L

        @Serializable
        private data class Manifest(val packs: List<Pack>)

        fun read(text: String): List<Pack> = Json { ignoreUnknownKeys = true }.decodeFromString<Manifest>(text).packs

        @Volatile private var instance: Packs? = null

        fun of(context: Context): Packs = instance ?: synchronized(this) {
            instance ?: run {
                val app = context.applicationContext
                Packs(
                    File(app.noBackupFilesDir, "packs"),
                    listOf("lifelist.onnx", "birdnet.onnx")
                        .flatMap { listOf(File(app.noBackupFilesDir, it), File(app.filesDir, it), File(app.noBackupFilesDir, "$it.tmp")) },
                    // Not guarded. An app that does not know which data is its own must not start.
                    read(app.assets.open("packs.json").use { it.readBytes().decodeToString() }),
                ).also { instance = it }
            }
        }

        /** Paid for by the megabyte, as far as Android knows. */
        fun metered(context: Context): Boolean =
            runCatching { context.getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered }.getOrDefault(false)
    }
}

fun megabytes(bytes: Long): String = "${(bytes + 999_999) / 1_000_000} MB"
