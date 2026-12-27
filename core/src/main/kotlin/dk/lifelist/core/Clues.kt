package dk.lifelist.core

import kotlin.math.exp
import kotlin.math.ln

/** A shape to point at. See `training/tools/build_outlines.py` for how they were sorted. */
data class Outline(
    val key: String,
    val group: String,
    /** "Beetles". Blank in a group with too few to need headings. */
    val heading: String,
    val label: String,
    val hint: String,
    /** Family names, or a genus where one family holds two shapes. */
    val fits: Set<String>,
    /** Things that get picked for this one by mistake. */
    val mistaken: Set<String>,
    val credit: String = "",
)

/** How big, as something to compare it with rather than a number to guess. */
data class SizeStep(val label: String, val about: Float)

/**
 * Something seen, with no photograph and no name.
 *
 * Every clue moves species up or down the page and none takes one off it. People misjudge the
 * size of a bird on water and call a hoverfly a wasp, and an answer that *removes* turns one
 * small mistake into a list the right species is not on.
 */
class Clues(
    val outlines: List<Outline> = emptyList(),
    /** Records by month, January first, out of a thousand. */
    private val months: Map<Int, IntArray> = emptyMap(),
    /** Body length in millimetres, arthropods. */
    private val millimetres: Map<Int, Float> = emptyMap(),
    /** Body mass in grams, birds. */
    private val grams: Map<Int, Float> = emptyMap(),
) {
    data class Seen(
        val outlines: Set<String> = emptySet(),
        val size: Int? = null,
        /** 1 to 12. */
        val month: Int? = null,
    )

    private val byKey = outlines.associateBy { it.key }

    /** Genera with an outline of their own, which their family's outline then does not cover. */
    private val apart: Map<String, Set<String>> = outlines.groupBy { it.group }.mapValues { (_, all) ->
        all.flatMap { it.fits }.filterTo(HashSet()) { !it.endsWith("idae") }
    }

    fun outlinesFor(group: String): List<Outline> = outlines.filter { it.group == group }

    fun sizesFor(group: String): List<SizeStep> = when (group) {
        "Birds" -> BIRD_SIZES
        "Insects", "Arachnids" -> SMALL_SIZES
        else -> emptyList()
    }

    fun fits(outline: Outline, species: ChecklistSpecies, family: String?): Boolean {
        val genus = species.scientificName.substringBefore(' ')
        if (genus in outline.fits) return true
        return family in outline.fits && genus !in apart[outline.group].orEmpty()
    }

    private fun shape(seen: Seen, species: ChecklistSpecies, family: String?): Float {
        if (seen.outlines.isEmpty()) return 1f
        val picked = seen.outlines.mapNotNull { byKey[it] }
        val genus = species.scientificName.substringBefore(' ')
        return when {
            picked.any { fits(it, species, family) } -> 1f
            picked.any { genus in it.mistaken || family in it.mistaken } -> 0.05f
            else -> 0.0005f
        }
    }

    private fun size(seen: Seen, group: String, taxonId: Int): Float {
        val steps = sizesFor(group)
        val step = steps.getOrNull(seen.size ?: return 1f) ?: return 1f
        // Not knowing how big something is says nothing against it, and little for it.
        val real = (if (group == "Birds") grams[taxonId] else millimetres[taxonId]) ?: return 0.35f
        val beyond = (seen.size == 0 && real < step.about) ||
            (seen.size == steps.lastIndex && real > step.about)
        if (beyond) return 1f
        val off = ln(real / step.about) / if (group == "Birds") 0.65f else 0.42f
        return maxOf(exp(-off * off / 2), 0.02f)
    }

    /** How many Danish records it has around this time of year. */
    private fun season(seen: Seen, species: ChecklistSpecies): Float {
        val month = seen.month ?: return species.records.toFloat()
        val year = months[species.taxonId] ?: return species.records * 0.03f
        // The months either side count half: a warm April is an ordinary May.
        val near = (2 * year[month - 1] + year[(month + 10) % 12] + year[month % 12]) / 4f / 1000f
        return species.records * maxOf(near, 0.002f)
    }

    /** Likeliest first, and everything still there. */
    fun rank(
        group: String,
        seen: Seen,
        species: List<ChecklistSpecies>,
        familyOf: (ChecklistSpecies) -> String?,
    ): List<ChecklistSpecies> = species
        .map { it to season(seen, it) * size(seen, group, it.taxonId) * shape(seen, it, familyOf(it)) }
        .sortedWith(compareByDescending<Pair<ChecklistSpecies, Float>> { it.second }.thenBy { it.first.taxonId })
        .map { it.first }

    /** How many species the chosen outlines cover, for "37 like this". */
    fun covered(seen: Seen, species: List<ChecklistSpecies>, familyOf: (ChecklistSpecies) -> String?): Int =
        species.count { shape(seen, it, familyOf(it)) == 1f }

    /** The step a species belongs on, if its size is known. */
    fun stepOf(group: String, taxonId: Int): Int? {
        val real = (if (group == "Birds") grams[taxonId] else millimetres[taxonId]) ?: return null
        return sizesFor(group).indices.minByOrNull { kotlin.math.abs(ln(real / sizesFor(group)[it].about)) }
    }

    /** The month holding the [at]th of a species' thousand records. */
    internal fun monthAt(taxonId: Int, at: Int): Int? {
        var left = at
        val year = months[taxonId] ?: return null
        return (1..12).firstOrNull { left -= year[it - 1]; left < 0 } ?: (year.indices.maxBy { year[it] } + 1)
    }

    companion object {
        /** By weight. How big a bird looks is nearer that than its length, tail and all. */
        val BIRD_SIZES = listOf(
            SizeStep("Smaller than a sparrow", 11f),
            SizeStep("Sparrow", 28f),
            SizeStep("Blackbird", 95f),
            SizeStep("Crow or pigeon", 480f),
            SizeStep("Duck or big gull", 1100f),
            SizeStep("Goose or bigger", 3600f),
        )

        /** Length of the body, without legs, antennae or wings. */
        val SMALL_SIZES = listOf(
            SizeStep("3 mm", 3f),
            SizeStep("6 mm", 6f),
            SizeStep("12 mm", 12f),
            SizeStep("20 mm", 20f),
            SizeStep("35 mm or more", 35f),
        )
    }
}
