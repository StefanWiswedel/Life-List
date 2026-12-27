package dk.lifelist.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Against the shipped files, because the question is whether *these* three trees agree. */
class NamesTest {

    private fun shared(name: String): File =
        generateSequence(File("").absoluteFile) { it.parentFile }
            .map { File(it, "shared/model/$name") }.first { it.exists() }

    private fun tree(name: String) = Taxonomy(
        Json.parseToJsonElement(shared(name).readText()).jsonArray.map { element ->
            val o = element.jsonObject
            fun text(key: String) = o[key]?.takeIf { it !is JsonNull }?.jsonPrimitive?.content
            Taxon(
                text("taxon_id")!!.toInt(), text("parent_id")?.toInt(), text("rank")!!,
                text("scientific_name")!!, null, text("vernacular_en"),
                text("leaf_index")?.toInt(),
            )
        }
    )

    private val vision = tree("taxonomy.json")
    private val audio = tree("audio_taxonomy.json")
    private val checklist = Json.parseToJsonElement(shared("checklist.json").readText())
        .jsonObject.let { root ->
            Checklist(
                root["families"]!!.jsonObject.map { (key, value) ->
                    val o = value.jsonObject
                    key.toInt() to ChecklistFamily(
                        key.toInt(), o["name"]!!.jsonPrimitive.content,
                        o["vernacular_en"]?.takeIf { it !is JsonNull }?.jsonPrimitive?.content,
                        o["lineage"]!!.jsonArray.map { it.jsonPrimitive.content.toInt() }, 0, 0,
                    )
                }.toMap(),
                root["species"]!!.jsonObject.map { (key, value) ->
                    val o = value.jsonObject
                    key.toInt() to ChecklistSpecies(
                        key.toInt(), o["name"]!!.jsonPrimitive.content,
                        o["vernacular_en"]?.takeIf { it !is JsonNull }?.jsonPrimitive?.content,
                        o["family"]?.takeIf { it !is JsonNull }?.jsonPrimitive?.content?.toInt(),
                        0, false,
                    )
                }.toMap(),
            )
        }
    private val names = Names.merge(listOf(vision, audio), checklist)

    @Test
    fun `everything the camera, the microphone or Denmark knows has a name`() {
        val every = vision.nodes.keys + audio.nodes.keys + checklist.species.keys
        assertEquals(emptyList(), every.filter { names.nodeOrNull(it) == null })
    }

    @Test
    fun `a buzzard you heard is a bird, not other`() {
        for (latin in listOf("Buteo buteo", "Corvus cornix")) {
            val heard = audio.nodes.values.single { it.scientificName == latin }
            assertEquals(null, vision.nodeOrNull(heard.taxonId), "premise: camera lacks $latin")
            assertEquals("Birds", LifeList.groupOf(names, heard.taxonId))
            assertNotNull(names.node(heard.taxonId).vernacularEn)
        }
    }

    @Test
    fun `any species on the Danish list can be found by its scientific name`() {
        // Every fiftieth: the search is linear and the property does not depend on which.
        checklist.species.values.filterIndexed { at, _ -> at % 50 == 0 }.forEach { species ->
            val found = LifeList.search(names, species.scientificName)
            assertTrue(found.any { it.taxonId == species.taxonId }, species.scientificName)
        }
    }

    @Test
    fun `a species lands in the group its own family says`() {
        val wrong = checklist.species.values.filter { species ->
            val family = species.familyId?.let { checklist.families[it] } ?: return@filter false
            LifeList.groupOf(names, species.taxonId) != checklist.groupOf(family)
        }
        assertEquals(emptyList(), wrong.map { it.scientificName }.take(10))
    }

    @Test
    fun `only species are leaves, so nothing broader is counted as one`() {
        val wrong = names.nodes.values.filter { it.isLeaf && it.taxonId > 0 && it.rank !in
            setOf("species", "species_aggregate", "subspecies") }
        assertEquals(emptyList(), wrong.map { it.scientificName })
    }

    @Test
    fun `with nothing identified there is still somewhere to start`() {
        val offered = LifeList.startingPoints(names).map { it.scientificName }
        assertTrue("Aves" in offered && "Insecta" in offered, offered.toString())
    }
}
