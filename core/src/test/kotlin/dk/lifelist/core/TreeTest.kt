package dk.lifelist.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class TreeTest {

    private val tree = RealAssets.tree
    private val list = RealAssets.checklist

    @Test fun `every Danish species can be reached from the home screen, once`() {
        val reached = tree.order.flatMap { group ->
            val sections = tree.sections(group)
            if (sections.isEmpty()) tree.species(tree.branch(group))
            else sections.flatMap { tree.species(it) }
        }.map { it.taxonId }
        assertEquals(list.species.size, reached.size)
        assertEquals(list.species.keys, reached.toSet())
    }

    @Test fun `the big groups are split where people would split them`() {
        fun home(latin: String) =
            tree.placeOfSpecies(list.species.values.first { it.scientificName == latin }.taxonId)
                ?.let { (g, s) -> g to s?.label }
        assertEquals("Insects" to "Beetles", home("Coccinella septempunctata"))
        assertEquals("Fungi" to "Boletes", home("Boletus edulis"))
        assertEquals("Plants" to "Mosses", home("Polytrichum commune"))
        assertEquals("Birds" to null, home("Turdus merula"))
        assertEquals("Beetles", Sections.at(1470)?.second?.label)
        assertEquals("Birds" to null, Sections.at(212))
    }

    @Test fun `counts are of species found, not sightings`() {
        val beetle = list.species.values.first { it.scientificName == "Coccinella septempunctata" }
        val branch = tree.branch("Insects", "Beetles")
        assertEquals(1, tree.found(branch, setOf(beetle.taxonId, 212)))
        assertEquals(1443, branch.total)
        val (at, of) = assertNotNull(tree.standing(beetle.taxonId))
        assertEquals(1, at)
        assertTrue(of > 30)
    }

    @Test fun `a genus can still be settled, and so can its sp leaf`() {
        val wasps = RealAssets.everything.nodes.values.first { it.scientificName == "Vespula" }
        val names = tree.possible(RealAssets.everything, wasps.taxonId).map { it.scientificName }
        assertTrue("Vespula vulgaris" in names && "Vespula germanica" in names)
        val leaf = RealAssets.everything.nodes.values.first { it.taxonId < 0 && it.parentId!! > 0 }
        assertTrue(tree.possible(RealAssets.everything, leaf.taxonId).isNotEmpty(), leaf.scientificName)
    }
}
