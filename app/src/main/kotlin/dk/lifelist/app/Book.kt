package dk.lifelist.app

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import dk.lifelist.core.Checklist
import dk.lifelist.core.Clues
import dk.lifelist.core.Finder
import dk.lifelist.core.LifeList
import dk.lifelist.core.OtherNames
import dk.lifelist.core.Outline
import dk.lifelist.core.Presentation
import dk.lifelist.core.ROOT_ID
import dk.lifelist.core.Record
import dk.lifelist.core.Sections
import dk.lifelist.core.Taxonomy
import dk.lifelist.core.Tree
import dk.lifelist.core.UNGROUPED
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Everything the screens look up about a name: what it is called, where it belongs, what
 * colour that is.
 *
 * One object, made once off the main thread. The home screen, the search and a sighting used
 * to work out names for themselves, and a wasp could be called three things on three screens.
 */
class Book(
    val taxonomy: Taxonomy,
    val checklist: Checklist,
    val names: OtherNames = OtherNames(),
    /** What the microphone can name. */
    private val hears: Set<Int> = emptySet(),
    val clues: Clues = Clues(),
) {
    val tree = Tree(checklist)

    /** A second's work on a phone, and the home screen does not need it. */
    val finder by lazy { Finder(taxonomy, checklist, names) }

    fun common(taxonId: Int): String? =
        Sections.at(taxonId)?.let { (group, section) -> section?.label ?: group }
            ?: taxonomy.nodeOrNull(taxonId)?.vernacularEn
            ?: checklist.species[taxonId]?.vernacularEn

    fun scientific(taxonId: Int): String? =
        taxonomy.nodeOrNull(taxonId)?.scientificName ?: checklist.nameOf(taxonId)

    fun latin(taxonId: Int): AnnotatedString =
        scientific(taxonId)?.let { Presentation.styleName(it, rank(taxonId)).annotated() }
            ?: AnnotatedString("")

    /** The one line that stands for it. */
    fun title(taxonId: Int): String = when (taxonId) {
        ROOT_ID -> "Not sure what it is"
        ANIMAL -> "An animal"
        // The list outlives the model that made it, and a name can go missing between them.
        else -> common(taxonId) ?: scientific(taxonId) ?: "A name this version does not know"
    }

    /** For the middle of a sentence: "crows, magpies and jays", "an animal". */
    fun kind(taxonId: Int): String = if (taxonId == ANIMAL) "an animal" else title(taxonId).lowercase()

    fun rank(taxonId: Int): String =
        if (taxonId < 0) "genus" else taxonomy.nodeOrNull(taxonId)?.rank ?: "species"

    fun isSpecies(taxonId: Int): Boolean =
        taxonId > 0 && (taxonomy.nodeOrNull(taxonId)?.rank == "species" || taxonId in checklist.species)

    fun danish(taxonId: Int): String? = names.danish[taxonId]?.firstOrNull()

    fun group(taxonId: Int): String =
        tree.placeOfSpecies(taxonId)?.first
            ?: if (taxonId in taxonomy) LifeList.groupOf(taxonomy, taxonId) else UNGROUPED

    fun colour(taxonId: Int): Color = if (taxonId == ROOT_ID) Look.Unsure else Look.group(group(taxonId))

    fun canHear(taxonId: Int) = taxonId in hears

    /**
     * The narrowest thing with a name that holds every family some shapes stand for: "Hoverflies"
     * for one shape, "Bees, wasps and ants" for a wasp. What a sighting is kept as when the
     * shape is all somebody is sure of.
     */
    fun holding(group: String, shapes: Set<String>): Int {
        val whole = groupTaxon(this, group)
        val chosen = clues.outlinesFor(group).filter { it.key in shapes }
        if (chosen.isEmpty()) return whole
        val lines = tree.branch(group).families
            .filter { f -> tree.species(f.taxonId).any { s -> chosen.any { clues.fits(it, s, f.scientificName) } } }
            .map { it.lineage }
        val shared = lines.reduceOrNull { a, b -> a.zip(b).takeWhile { (x, y) -> x == y }.map { it.first } }.orEmpty()
        return shared.lastOrNull { it in taxonomy && common(it) != null && shared.indexOf(it) >= shared.indexOf(whole) } ?: whole
    }

    fun seen(records: List<Record>): Set<Int> =
        records.mapNotNullTo(HashSet()) { r -> r.taxonId.takeIf { it in checklist.species } }

    companion object {
        /** Animalia. "Something else, and alive" is still worth a line on the list. */
        const val ANIMAL = 1
    }
}

/** `names.json`. Missing is a state: the app then shows the names its other files carry. */
fun loadNames(context: Context): OtherNames = runCatching {
    val text = context.assets.open("names.json").use { it.readBytes().decodeToString() }
    val file = Json { ignoreUnknownKeys = true }.decodeFromString<NamesFile>(text)
    OtherNames(file.en.byId(), file.da.byId(), file.also.byId())
}.getOrDefault(OtherNames())

/** `clues.json` and `outlines.json`. Without them the photographs still come, commonest first. */
fun loadClues(context: Context): Clues = runCatching {
    val json = Json { ignoreUnknownKeys = true }
    fun text(name: String) = context.assets.open(name).use { it.readBytes().decodeToString() }
    val file = json.decodeFromString<CluesFile>(text("clues.json"))
    val outlines = json.decodeFromString<List<OutlineRow>>(text("outlines.json")).map {
        Outline(it.key, it.group, it.heading, it.label, it.hint, it.fits.toSet(), it.mistaken.toSet(), it.credit)
    }
    Clues(outlines, file.months.byId(), file.mm.byId(), file.grams.byId())
}.getOrDefault(Clues())

@Serializable
private data class CluesFile(
    val months: Map<String, IntArray> = emptyMap(),
    val mm: Map<String, Float> = emptyMap(),
    val grams: Map<String, Float> = emptyMap(),
)

@Serializable
private data class OutlineRow(
    val key: String, val group: String, val heading: String, val label: String, val hint: String,
    val fits: List<String>, val mistaken: List<String> = emptyList(), val credit: String = "",
)

@Serializable
private data class NamesFile(
    val en: Map<String, String> = emptyMap(),
    val da: Map<String, List<String>> = emptyMap(),
    val also: Map<String, List<String>> = emptyMap(),
)

private fun <T> Map<String, T>.byId(): Map<Int, T> =
    entries.mapNotNull { (key, value) -> key.toIntOrNull()?.let { it to value } }.toMap()

/**
 * Where pictures come from.
 *
 * [ready] answers at once or not at all and [load] is for a background thread. A list of
 * beetles used to decode every photograph on the thread that was drawing the scroll.
 */
interface Pictures {
    fun has(taxonId: Int): Boolean = false
    fun credit(taxonId: Int): ReferencePhotos.Credit? = null
    fun ready(what: Any, pixels: Int): Bitmap? = null
    fun load(what: Any, pixels: Int): Bitmap? = null

    object None : Pictures
}

val LocalPictures = staticCompositionLocalOf<Pictures> { Pictures.None }
