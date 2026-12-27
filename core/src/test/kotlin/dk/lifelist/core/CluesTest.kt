package dk.lifelist.core

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Against the real list, months, sizes and outlines. */
class CluesTest {

    private val clues = RealAssets.clues
    private val tree = RealAssets.tree
    private val list = RealAssets.checklist
    private fun family(s: ChecklistSpecies) = tree.familyOf(s.taxonId)?.scientificName
    private fun of(group: String) = tree.species(tree.branch(group))
    private fun id(latin: String) = list.species.values.first { it.scientificName == latin }.taxonId

    private fun place(latin: String, seen: Clues.Seen): Int {
        val group = tree.placeOfSpecies(id(latin))!!.first
        return clues.rank(group, seen, of(group), ::family).indexOfFirst { it.scientificName == latin } + 1
    }

    @Test fun `every bird, insect and spider has a shape to be found under`() {
        for (group in listOf("Birds", "Insects", "Arachnids")) {
            val outlines = clues.outlinesFor(group)
            val none = of(group).filter { s -> outlines.none { clues.fits(it, s, family(s)) } }
            assertTrue(none.size <= 5, "$group: ${none.map { it.scientificName }}")
        }
    }

    @Test fun `ordinary sightings come out near the top`() {
        assertTrue(place("Erithacus rubecula", Clues.Seen(setOf("slim"), 1, 12)) <= 3)
        assertTrue(place("Apus apus", Clues.Seen(setOf("swallow"), 1, 6)) <= 5)
        assertTrue(place("Coccinella septempunctata", Clues.Seen(setOf("ladybird"), 1, 6)) <= 3)
        assertTrue(place("Araneus diadematus", Clues.Seen(setOf("orb"), 2, 9)) <= 3)
        assertTrue(place("Bombus terrestris", Clues.Seen(setOf("bumblebee"), 3, 5)) <= 8)
        assertTrue(place("Cygnus olor", Clues.Seen(setOf("goose"), 5, 1)) <= 3)
    }

    @Test fun `a bumblebee is not under the other bees`() {
        val bee = clues.outlines.first { it.key == "bee" }
        val bombus = list.species.getValue(id("Bombus terrestris"))
        assertTrue(!clues.fits(bee, bombus, family(bombus)))
    }

    /** Swifts are gone by November, and a swallow in January is worth a second look. */
    @Test fun `the month moves things`() {
        val swallows = setOf("swallow")
        assertTrue(place("Apus apus", Clues.Seen(swallows, null, 6)) < 5)
        val winter = clues.rank("Birds", Clues.Seen(month = 1), of("Birds"), ::family).map { it.scientificName }
        assertTrue(winter.indexOf("Bombycilla garrulus") < winter.indexOf("Apus apus"))
    }

    @Test fun `nothing is ever taken off the page`() {
        val wrong = Clues.Seen(setOf("owl"), 0, 2)
        for (group in listOf("Birds", "Insects", "Plants")) {
            assertEquals(of(group).size, clues.rank(group, wrong, of(group), ::family).size)
        }
    }

    @Test fun `a hoverfly taken for a wasp is still within reach`() {
        assertTrue(place("Episyrphus balteatus", Clues.Seen(setOf("wasp"), 2, 7)) <= 20)
    }

    /**
     * The number that says whether this is any use: of sightings drawn the way Danes report
     * them, how often is the right species among the first twenty photographs?
     *
     * Once with every answer right and once with a size one step out, because that is what
     * people do.
     */
    @Test fun `most sightings are in the first twenty`() {
        val random = Random(7)
        val report = StringBuilder()
        for (group in listOf("Birds", "Insects", "Arachnids")) {
            val all = of(group)
            val total = all.sumOf { it.records.toLong() }
            fun draw(): ChecklistSpecies {
                var at = random.nextLong(total)
                return all.first { at -= it.records; at < 0 }
            }
            val steps = clues.sizesFor(group)
            fun share(slip: Boolean): Int {
                var hits = 0
                repeat(300) {
                    val s = draw()
                    val month = clues.likelyMonth(s.taxonId, random.nextInt(1000)) ?: 6
                    val step = clues.stepOf(group, s.taxonId)
                        ?.let { if (slip) (it + if (random.nextBoolean()) 1 else -1).coerceIn(steps.indices) else it }
                    val outline = clues.outlinesFor(group).firstOrNull { clues.fits(it, s, family(s)) }?.key
                    val at = clues.rank(group, Clues.Seen(setOfNotNull(outline), step, month), all, ::family).indexOf(s)
                    if (at < 20) hits++
                }
                return hits * 100 / 300
            }
            val right = share(false)
            val slipped = share(true)
            report.append("$group: $right% with every answer right, $slipped% with the size a step out\n")
            // Measured 99 and 72 to 93; these are what would mean something had broken.
            assertTrue(right >= 65 && slipped >= 55, report.toString())
        }
        println(report)
        java.io.File("build/clues.txt").writeText(report.toString())
    }

    private fun Clues.likelyMonth(id: Int, at: Int): Int? = monthAt(id, at)
}
