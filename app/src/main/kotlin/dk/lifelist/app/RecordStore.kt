package dk.lifelist.app

import android.content.Context
import android.graphics.Bitmap
import dk.lifelist.core.Determiner
import dk.lifelist.core.LocationSource
import dk.lifelist.core.Record
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import dk.lifelist.core.wavBytes
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Where the life list lives.
 *
 * A JSON file and a photo directory, not a database. The list is hundreds of rows on a
 * personal device, and Room would be a schema, a migration story and a DAO in exchange for
 * nothing. When it stops being hundreds of rows this is a small thing to replace.
 *
 * **This file is the one thing in the app that cannot be made again**, and until v0.21 it
 * was the least protected (§97). A list that failed to parse was read as empty, and
 * the next sighting was then written over it. Three threads could each load, change and save
 * their own copy, so the last one won. A failed write was reported as "Added". So now:
 *
 * - one instance for the process, and every change goes through [change], under a lock;
 * - a write is flushed to disk and moved into place, or it did not happen and says so;
 * - the previous version is kept beside it, and one from each of the last [DAILY] days used;
 * - a file that cannot be read is set aside, never overwritten.
 */
class RecordStore internal constructor(private val root: File) {

    /** Something went wrong reading the list, and the person whose list it is should know. */
    sealed interface Trouble {
        /** Damaged, and brought back from a copy. The damaged file is kept as [setAside]. */
        data class Recovered(val sightings: Int, val setAside: String?) : Trouble

        /** Damaged, no copy to bring back. The damaged file is kept as [setAside]. */
        data class Lost(val setAside: String) : Trouble

        /** The file is there and could not be read or copied. Nothing will be written over it. */
        data object Locked : Trouble
    }

    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true }
    private val file = File(root, "life-list.json")
    private val previous = File(root, "life-list.previous.json")
    private val daily = File(root, "backups").apply { mkdirs() }
    private val photos = File(root, "photos").apply { mkdirs() }
    private val clips = File(root, "clips").apply { mkdirs() }
    private val lock = Any()

    @Serializable
    private data class Stored(
        val id: String,
        val taxonId: Int,
        val observedAt: Long,
        // `photoPath` is the pre-0.8 field. Read, never written: a list on disk that
        // silently loses the reader's old single photograph is the one bug a store must not
        // have. `photoPaths` is what everything writes now.
        val photoPath: String? = null,
        val photoPaths: List<String> = emptyList(),
        val place: String? = null,
        val threshold: Float = 0.70f,
        val modelVersion: String = "unknown",
        val determinedBy: String = "MODEL",
        val refinedFrom: Int? = null,
        val confidence: Float? = null,
        val latitude: Double? = null,
        val longitude: Double? = null,
        // Both default to null so a list written by an older build reads back unchanged, which
        // is the whole reason `ignoreUnknownKeys` and defaults are not optional here.
        val locationSource: String? = null,
        val notes: String? = null,
        val clipPath: String? = null,
        val reason: String? = null,
    )

    private fun Stored.toRecord() = Record(
        id = id,
        taxonId = taxonId,
        observedAt = observedAt,
        photoPaths = (if (photoPaths.isNotEmpty()) photoPaths else listOfNotNull(photoPath))
            .map { settle(it, photos) },
        threshold = threshold,
        modelVersion = modelVersion,
        determinedBy = runCatching { Determiner.valueOf(determinedBy) }
            .getOrDefault(Determiner.MODEL),
        refinedFrom = refinedFrom,
        confidence = confidence,
        latitude = latitude,
        longitude = longitude,
        place = place,
        locationSource = locationSource?.let {
            runCatching { LocationSource.valueOf(it) }.getOrNull()
        },
        notes = notes,
        clipPath = clipPath?.let { settle(it, clips) },
        reason = reason,
    )

    /** A list moved to another phone may name a directory that is spelled differently there. */
    private fun settle(path: String, home: File): String {
        if (File(path).exists()) return path
        val here = File(home, File(path).name)
        return if (here.exists()) here.absolutePath else path
    }

    private fun Record.toStored() = Stored(
        id = id,
        taxonId = taxonId,
        observedAt = observedAt,
        photoPath = null,
        photoPaths = photoPaths,
        place = place,
        threshold = threshold,
        modelVersion = modelVersion,
        determinedBy = determinedBy.name,
        refinedFrom = refinedFrom,
        confidence = confidence,
        latitude = latitude,
        longitude = longitude,
        locationSource = locationSource?.name,
        notes = notes,
        clipPath = clipPath,
        reason = reason,
    )

    private var locked = false

    /** Set when opening the list went badly. Read once at launch; see [Trouble]. */
    var trouble: Trouble? = null
        private set

    private val _records = MutableStateFlow(open())

    /** The list, as it is on disk. The only copy anything should read. */
    val records: StateFlow<List<Record>> = _records.asStateFlow()

    /** What a file held: every row that could be read, and whether that was all of them. */
    private data class Parsed(val rows: List<Record>, val whole: Boolean)

    private fun parse(text: String): Parsed {
        val array = runCatching { json.parseToJsonElement(text) as JsonArray }.getOrNull()
            ?: return Parsed(emptyList(), whole = false)
        // Row by row, so one bad sighting costs that sighting and not the list.
        val rows = array.map { element ->
            runCatching { json.decodeFromJsonElement(Stored.serializer(), element).toRecord() }
                .getOrNull()
        }
        return Parsed(rows.filterNotNull(), whole = rows.none { it == null })
    }

    /** Copies of the list, best first: the last version, then a day's worth at a time. */
    private fun copies(): List<File> =
        listOf(previous).filter { it.exists() } +
            daily.listFiles { f -> f.name.endsWith(".json") }.orEmpty().sortedByDescending { it.name }

    private fun open(): List<Record> {
        if (!file.exists()) {
            val best = bestCopy() ?: return emptyList()
            trouble = Trouble.Recovered(best.size, null)
            write(best)
            return best
        }
        val text = try {
            file.readText()
        } catch (_: Exception) {
            // Unreadable is not the same as corrupt. It may read perfectly in a minute, so the
            // one thing that must not happen is anything being written over it.
            locked = true
            trouble = Trouble.Locked
            return emptyList()
        }
        val parsed = parse(text)
        if (parsed.whole) return parsed.rows

        val aside = File(root, "life-list.damaged-${System.currentTimeMillis()}.json")
        val kept = runCatching { file.copyTo(aside) }.isSuccess
        if (!kept) {
            locked = true
            trouble = Trouble.Locked
            return parsed.rows
        }
        // Whatever could still be read is newer than any copy, so it wins; the copy fills in
        // the rest.
        val readable = parsed.rows.map { it.id }.toSet()
        val rescued = bestCopy().orEmpty().filter { it.id !in readable } + parsed.rows
        trouble = if (rescued.isEmpty()) Trouble.Lost(aside.name)
        else Trouble.Recovered(rescued.size, aside.name)
        write(rescued, keepPrevious = false)
        return rescued
    }

    private fun bestCopy(): List<Record>? =
        copies().firstNotNullOfOrNull { copy ->
            runCatching { parse(copy.readText()) }.getOrNull()?.takeIf { it.whole }?.rows
        }

    /** Written, flushed and moved into place — or false, with the old file untouched. */
    private fun write(records: List<Record>, keepPrevious: Boolean = true): Boolean = runCatching {
        val payload = json.encodeToString(ListSerializer(Stored.serializer()), records.map { it.toStored() })
        val temporary = File(root, "life-list.json.tmp")
        FileOutputStream(temporary).use { out ->
            out.write(payload.toByteArray())
            out.fd.sync()
        }
        // Best effort: failing to keep a copy is no reason to refuse the sighting itself.
        if (keepPrevious && file.exists()) runCatching { keepCopies() }
        Files.move(
            temporary.toPath(), file.toPath(),
            StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING,
        )
    }.isSuccess

    private fun keepCopies() {
        fun copy(to: File) {
            val half = File(to.path + ".tmp")
            file.copyTo(half, overwrite = true)
            Files.move(
                half.toPath(), to.toPath(),
                StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING,
            )
        }
        copy(previous)
        val today = File(daily, "life-list-${LocalDate.now()}.json")
        if (!today.exists()) copy(today)
        daily.listFiles { f -> f.name.endsWith(".json") }.orEmpty()
            .sortedByDescending { it.name }.drop(DAILY).forEach { it.delete() }
    }

    /**
     * The only way the list changes.
     *
     * Reads, changes and writes as one step, so a location arriving on a background thread
     * cannot put back a version of the list from before the sighting that came after it.
     * Returns false, with [records] untouched, if it could not be written: a sighting shown on
     * screen and missing from the disk is worse than one refused out loud.
     */
    fun change(transform: (List<Record>) -> List<Record>): Boolean = synchronized(lock) {
        if (locked) return false
        val next = transform(_records.value)
        if (next == _records.value) return true
        write(next).also { if (it) _records.value = next }
    }

    /** The five seconds behind an audio determination, beside the record like a photograph. */
    fun saveClip(samples: FloatArray, sampleRate: Int): String {
        val destination = File(clips, "${UUID.randomUUID()}.wav")
        destination.writeBytes(wavBytes(samples, sampleRate))
        return destination.absolutePath
    }

    /** Photographs that failed to write are dropped, not raised — the record still lands. */
    fun savePhotos(bitmaps: List<Bitmap>): List<String> =
        bitmaps.mapNotNull { runCatching { savePhoto(it) }.getOrNull() }

    /** Store the photograph beside the record; a life list without its photos is a spreadsheet. */
    fun savePhoto(bitmap: Bitmap): String {
        val destination = File(photos, "${UUID.randomUUID()}.jpg")
        val written = runCatching {
            destination.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 88, it) }
        }.getOrDefault(false)
        // Half a JPEG on a full disk opens as a grey rectangle for ever.
        if (!written) {
            destination.delete()
            error("the photograph could not be written")
        }
        return destination.absolutePath
    }

    fun add(record: Record): Boolean = change { it + record }

    /**
     * Change one record in place, keeping its position.
     *
     * Takes a function rather than a record. A record handed in was read some time ago, and
     * writing it back undoes whatever happened since — which is how opening "edit" before the
     * place name had arrived used to erase it.
     */
    fun edit(id: String, how: (Record) -> Record): Boolean =
        change { all -> all.map { if (it.id == id) how(it) else it } }

    // -- beside the list ------------------------------------------------------------------

    /** Something put by, and when. [draft] if it had never been on the list. */
    data class Put(val record: Record, val at: Long, val draft: Boolean = false)

    @Serializable
    private data class StoredPut(val record: Stored, val at: Long, val draft: Boolean = false)

    /**
     * A second, smaller file for things that are not sightings.
     *
     * Kept out of the list's own file on purpose. That one holds what somebody has seen and is
     * the one file here that cannot be made again, so nothing optional is ever written into it.
     */
    inner class Shelf internal constructor(name: String) {
        private val at = File(root, name)
        private val _items = MutableStateFlow(read())
        val items: StateFlow<List<Put>> = _items.asStateFlow()

        private fun read(): List<Put> {
            if (!at.exists()) return emptyList()
            return runCatching {
                json.decodeFromString(ListSerializer(StoredPut.serializer()), at.readText())
                    .map { Put(it.record.toRecord(), it.at, it.draft) }
            }.getOrElse {
                runCatching { at.copyTo(File(root, "$name.damaged"), overwrite = true) }
                emptyList()
            }
        }

        private val name: String get() = at.name

        fun change(transform: (List<Put>) -> List<Put>): Boolean = synchronized(lock) {
            val next = transform(_items.value)
            if (next == _items.value) return true
            runCatching {
                val payload = json.encodeToString(
                    ListSerializer(StoredPut.serializer()),
                    next.map { StoredPut(it.record.toStored(), it.at, it.draft) },
                )
                val temporary = File(root, "${at.name}.tmp")
                FileOutputStream(temporary).use { it.write(payload.toByteArray()); it.fd.sync() }
                Files.move(
                    temporary.toPath(), at.toPath(),
                    StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING,
                )
            }.isSuccess.also { if (it) _items.value = next }
        }

        fun put(
            record: Record,
            now: Long = System.currentTimeMillis(),
            draft: Boolean = false,
        ): Boolean = change { all -> all.filterNot { it.record.id == record.id } + Put(record, now, draft) }

        fun edit(id: String, how: (Record) -> Record): Boolean =
            change { all -> all.map { if (it.record.id == id) it.copy(record = how(it.record)) else it } }

        fun take(id: String): Boolean = change { all -> all.filterNot { it.record.id == id } }

        fun find(id: String): Record? = items.value.firstOrNull { it.record.id == id }?.record
    }

    /**
     * Photographed or heard, and not decided about.
     *
     * Written the moment there is a photograph, before the model has looked at it. Leaving a
     * screen used to be how a sighting was lost.
     */
    val drafts = Shelf("not-kept-yet.json")

    /** Deleted, and still here for [KEEP_DELETED_DAYS]. */
    val deleted = Shelf("recently-deleted.json")

    init {
        val cutoff = System.currentTimeMillis() - KEEP_DELETED_DAYS * 24L * 3_600_000L
        val gone = deleted.items.value.filter { it.at < cutoff }.map { it.record }
        if (gone.isNotEmpty() && deleted.change { all -> all.filter { it.at >= cutoff } }) forget(gone)
    }

    /** Off the list and into [deleted]. In that order: the copy exists before the original goes. */
    fun delete(id: String): Boolean {
        val record = records.value.firstOrNull { it.id == id } ?: return true
        if (!deleted.put(record)) return false
        return change { all -> all.filterNot { it.id == id } }.also { if (!it) deleted.take(id) }
    }

    /** Back to where it was deleted from. */
    fun restoreDeleted(id: String): Boolean {
        val (record, _, draft) = deleted.items.value.firstOrNull { it.record.id == id } ?: return false
        if (draft) return drafts.put(record) && deleted.take(id)
        return change { all -> if (all.any { it.id == id }) all else all + record } && deleted.take(id)
    }

    /** From "not added yet" on to the list. On the list first, for the same reason. */
    fun keep(record: Record): Boolean = add(record).also { if (it) drafts.take(record.id) }

    /** Back again, for "Undo". */
    fun unkeep(id: String): Boolean {
        val record = records.value.firstOrNull { it.id == id } ?: return false
        return drafts.put(record) && change { all -> all.filterNot { it.id == id } }
    }

    /** Discarding can be taken back too, for as long as deleting can. */
    fun discardDraft(id: String): Boolean {
        val record = drafts.find(id) ?: return true
        return deleted.put(record, draft = true) && drafts.take(id)
    }

    fun find(id: String): Record? = records.value.firstOrNull { it.id == id } ?: drafts.find(id)

    /** Change it wherever it is. A location can arrive after the sighting has been kept. */
    fun editAnywhere(id: String, how: (Record) -> Record): Boolean =
        if (drafts.find(id) != null) drafts.edit(id, how) else edit(id, how)

    /** Every file some sighting, draft or deleted sighting still points at. */
    private fun inUse(): Set<String> =
        (records.value + drafts.items.value.map { it.record } + deleted.items.value.map { it.record })
            .flatMap { it.photoPaths + listOfNotNull(it.clipPath) }.toSet()

    private fun forget(gone: List<Record>) {
        val used = inUse()
        deleteFiles(gone.flatMap { it.photoPaths + listOfNotNull(it.clipPath) }.filter { it !in used })
    }

    /**
     * The photographs behind a deleted record, once the undo window has closed.
     *
     * Separate from `delete` on purpose. Removing the row is instant and reversible; removing
     * the files is neither, so it waits until the snackbar does. Only files in this app's own
     * directories are touched — a path that points anywhere else is left alone, because
     * the camera roll is not ours to tidy.
     */
    fun deleteFiles(paths: List<String>) {
        paths.forEach { path ->
            runCatching {
                val file = File(path)
                val home = file.parentFile?.absolutePath
                if (home == photos.absolutePath || home == clips.absolutePath) file.delete()
            }
        }
    }

    /** Clips from a listening session that no sighting ended up using. */
    fun discardClips(paths: Collection<String>) {
        val used = inUse()
        deleteFiles(paths.filter { it !in used })
    }

    fun newId(): String = UUID.randomUUID().toString()

    // -- taking the list somewhere else --------------------------------------------------

    /** How a sighting reads to a person, for the spreadsheet in the backup. */
    data class Described(val name: String, val scientific: String, val rank: String)

    data class Exported(val sightings: Int, val files: Int, val missing: Int)

    /**
     * Everything, in one zip: the list, its photographs and recordings, and a CSV.
     *
     * The JSON is what [restore] reads. The CSV is there because a backup only this app can
     * open is a backup of nothing the day the app is gone.
     */
    fun export(out: OutputStream, describe: (Record) -> Described): Exported {
        check(!locked) { "the list could not be read, so there is nothing safe to back up" }
        val all = records.value
        var files = 0
        var missing = 0
        ZipOutputStream(out.buffered()).use { zip ->
            // Already-compressed photographs: squeezing them again costs minutes for nothing.
            zip.setLevel(Deflater.BEST_SPEED)
            fun text(name: String, content: String) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray())
                zip.closeEntry()
            }
            fun relative(path: String, folder: String) = "$folder/${File(path).name}"
            val portable = all.map { record ->
                record.toStored().copy(
                    photoPaths = record.photoPaths.map { relative(it, "photos") },
                    clipPath = record.clipPath?.let { relative(it, "clips") },
                )
            }
            text(LIST, json.encodeToString(ListSerializer(Stored.serializer()), portable))
            text("life-list.csv", csv(all, describe))
            val wanted = all.flatMap { record ->
                record.photoPaths.map { it to relative(it, "photos") } +
                    listOfNotNull(record.clipPath?.let { it to relative(it, "clips") })
            }.distinctBy { it.second }
            for ((path, name) in wanted) {
                val source = File(path)
                if (!source.exists()) { missing++; continue }
                zip.putNextEntry(ZipEntry(name))
                source.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
                files++
            }
        }
        return Exported(all.size, files, missing)
    }

    private fun csv(all: List<Record>, describe: (Record) -> Described): String {
        fun cell(value: Any?): String {
            val text = value?.toString().orEmpty()
            return if (text.any { it in ",\"\n\r" }) "\"${text.replace("\"", "\"\"")}\"" else text
        }
        val when_ = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault())
        val head = "date,name,scientific_name,rank,place,latitude,longitude,notes,determined_by,confidence,gbif_id,what_settled_it"
        return (listOf(head) + all.sortedBy { it.observedAt }.map { record ->
            val named = describe(record)
            listOf(
                when_.format(Instant.ofEpochMilli(record.observedAt)), named.name, named.scientific,
                named.rank, record.place, record.latitude, record.longitude, record.notes,
                if (record.determinedBy == Determiner.USER) "you" else record.modelVersion,
                record.confidence, record.taxonId, record.reason,
            ).joinToString(",") { cell(it) }
        }).joinToString("\r\n", postfix = "\r\n")
    }

    data class Restored(val added: Int, val already: Int, val missing: Int)

    /**
     * Put a backup's sightings back, beside whatever is here.
     *
     * Adds and never replaces: a sighting already on this phone may have been edited since the
     * backup was made, and the newer one is the one to keep. Files land in a holding directory
     * first, so a truncated zip changes nothing.
     */
    fun restore(input: InputStream): Restored {
        check(!locked) { "the list on this phone could not be read" }
        val holding = File(root, "restoring").apply { deleteRecursively(); mkdirs() }
        try {
            var list: String? = null
            ZipInputStream(input.buffered()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    when {
                        entry.name == LIST -> list = zip.readBytes().decodeToString()
                        // A zip can name any path it likes. Only these two folders, and only a
                        // plain file name inside them.
                        INSIDE.matches(entry.name) -> {
                            val to = File(holding, entry.name)
                            to.parentFile?.mkdirs()
                            to.outputStream().use { zip.copyTo(it) }
                        }
                    }
                }
            }
            val parsed = list?.let { parse(it) }
            require(parsed != null && parsed.whole) { "this is not a Life List backup" }

            val here = records.value.map { it.id }.toSet()
            val (already, fresh) = parsed.rows.partition { it.id in here }
            var missing = 0
            val landed = mutableListOf<File>()
            fun land(path: String, home: File): String? {
                val to = File(home, File(path).name)
                if (to.exists()) return to.absolutePath
                val from = File(holding, "${home.name}/${to.name}")
                if (!from.exists()) { missing++; return null }
                from.copyTo(to)
                landed += to
                return to.absolutePath
            }
            val incoming = try {
                fresh.map { record ->
                    record.copy(
                        photoPaths = record.photoPaths.mapNotNull { land(it, photos) },
                        clipPath = record.clipPath?.let { land(it, clips) },
                    )
                }.distinctBy { it.id }
            } catch (e: Exception) {
                landed.forEach { it.delete() }
                throw e
            }
            if (!change { it + incoming }) {
                landed.forEach { it.delete() }
                error("there is not enough space on the phone")
            }
            return Restored(incoming.size, already.size, missing)
        } finally {
            holding.deleteRecursively()
        }
    }

    companion object {
        /** How long a deleted sighting can be brought back. */
        const val KEEP_DELETED_DAYS = 30

        /** How many days' copies to keep. */
        const val DAILY = 14
        private const val LIST = "life-list.json"
        private val INSIDE = Regex("(photos|clips)/[A-Za-z0-9_-]+\\.(jpg|wav)")

        @Volatile private var instance: RecordStore? = null

        /**
         * The one store. A second would hold a second idea of what the list is, and the lock
         * between two of them protects nothing.
         */
        fun of(context: Context): RecordStore = instance ?: synchronized(this) {
            instance ?: RecordStore(context.applicationContext.filesDir).also { instance = it }
        }
    }
}
