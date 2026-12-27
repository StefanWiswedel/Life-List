package dk.lifelist.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Typed the way people type, against every name the app ships. */
class FinderTest {

    private fun top(query: String, n: Int = 1) = RealAssets.finder.find(query).hits.take(n)
        .map { RealAssets.everything.node(it.taxonId).scientificName }

    private fun assertFinds(query: String, latin: String, within: Int = 1) =
        assertTrue(latin in top(query, within), "\"$query\" found ${top(query, 8)}, not $latin")

    /** "seven" found nothing until there was a space after it. */
    @Test fun `the list is there from the second letter and narrows`() {
        val whole = "seven spot ladybird"
        for (n in 2..whole.length) {
            val typed = whole.take(n)
            assertTrue(RealAssets.finder.find(typed).hits.isNotEmpty(), "nothing for \"$typed\"")
            if (n >= 3) assertFinds(typed, "Coccinella septempunctata", within = 5)
        }
        assertEquals(top("seven", 10), top("seven ", 10))
        assertFinds("7 spot", "Coccinella septempunctata")
        assertFinds("7-spot ladybird", "Coccinella septempunctata")
    }

    @Test fun `every common bird is found from four letters of its name, in either language`() {
        val birds = RealAssets.tree.species(RealAssets.tree.branch("Birds")).take(60)
        val missed = birds.flatMap { bird ->
            (listOfNotNull(bird.vernacularEn) + RealAssets.names.danish[bird.taxonId].orEmpty().take(1))
                .filter { name ->
                    val word = name.split(' ', '-').maxBy { it.length }
                    word.length >= 4 && RealAssets.finder.find(word.take(4), limit = 400).hits
                        .none { it.taxonId == bird.taxonId }
                }
        }
        assertEquals(emptyList(), missed)
    }

    @Test fun `ordinary names find ordinary things`() {
        assertFinds("solsort", "Turdus merula")
        assertFinds("blackbird", "Turdus merula")
        assertFinds("musvåge", "Buteo buteo")
        assertFinds("musvage", "Buteo buteo")
        assertFinds("rød fluesvamp", "Amanita muscaria")
        assertFinds("gråkrage", "Corvus cornix")
        assertFinds("stær", "Sturnus vulgaris")
        assertFinds("common gull", "Larus canus")
        assertFinds("roe deer", "Capreolus capreolus")
        assertFinds("shore crab", "Carcinus maenas", within = 2)
        assertFinds("stinging nettle", "Urtica dioica")
        assertFinds("l. argentatus", "Larus argentatus")
        assertFinds("turdus mer", "Turdus merula")
        assertFinds("robin", "Erithacus rubecula")
        assertFinds("cep", "Boletus edulis")
    }

    /** One of these two kills people. */
    @Test fun `death cap is the death cap`() {
        assertFinds("death cap", "Amanita phalloides")
        assertFinds("deathcap", "Amanita phalloides")
        assertFinds("grøn fluesvamp", "Amanita phalloides")
    }

    @Test fun `spelling need not be exact`() {
        assertFinds("fly agric", "Amanita muscaria")
        assertFinds("chantrelle", "Cantharellus cibarius", within = 3)
        assertFinds("nitingale", "Luscinia luscinia", within = 3)
        assertFinds("amanita phaloides", "Amanita phalloides")
        assertTrue(RealAssets.finder.find("fly agric").guess)
        assertTrue(!RealAssets.finder.find("fly agaric").guess)
    }

    @Test fun `groups come before the species in them`() {
        assertTrue(RealAssets.everything.node(RealAssets.finder.find("warbler").hits.first().taxonId).rank != "species")
        assertFinds("beetles", "Coleoptera")
        assertFinds("butterflies", "Lepidoptera")
        assertFinds("birds", "Aves")
        assertFinds("bumblebee", "Bombus", within = 2)
    }

    /** A rose came up for "seve" with no seven on it anywhere. */
    @Test fun `a match on a name that is not shown says which`() {
        val hits = RealAssets.finder.find("seve").hits.associateBy { RealAssets.checklist.species[it.taxonId]?.scientificName }
        assertEquals("Seven-sisters Rose", hits.getValue("Rosa multiflora").matched)
        assertEquals(null, hits.getValue("Coccinella septempunctata").matched)
    }

    @Test fun `nonsense is not given an answer`() {
        assertEquals(emptyList(), RealAssets.finder.find("x").hits)
        assertEquals(emptyList(), RealAssets.finder.find("qqzzvvkk").hits)
    }

    @Test fun `fast enough to run on every letter`() {
        RealAssets.finder.find("warm up")
        val started = System.nanoTime()
        listOf("se", "sev", "seve", "seven", "seven s", "chantrele").forEach { RealAssets.finder.find(it) }
        assertTrue((System.nanoTime() - started) / 6e6 < 400, "too slow")
    }
}
