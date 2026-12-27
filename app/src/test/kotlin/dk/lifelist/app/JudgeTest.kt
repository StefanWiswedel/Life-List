package dk.lifelist.app

import androidx.test.core.app.ApplicationProvider
import dk.lifelist.core.CertaintyTable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A wasp the camera can only take to genus, with the taxonomy and the question the app ships. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class JudgeTest {

    private val context = ApplicationProvider.getApplicationContext<android.app.Application>()
    private val taxonomy = TaxonomyAssets.loadTaxonomy(context)
    private val characters = CharacterAssets(context)
    private fun id(latin: String) = taxonomy.nodes.values.first { it.scientificName == latin }.taxonId
    private val common = id("Vespula vulgaris")
    private val german = id("Vespula germanica")

    private val numbers = FloatArray(taxonomy.nodes.values.count { it.leafIndex != null }).also {
        it[taxonomy.node(common).leafIndex!!] = 0.52f
        it[taxonomy.node(german).leafIndex!!] = 0.42f
        it[taxonomy.node(id("Aglais io")).leafIndex!!] = 0.06f
    }

    private fun judge(answers: Map<String, String> = emptyMap()) =
        judge(taxonomy, numbers, CertaintyTable.EMPTY, 0.95f, characters::forLineage, answers)

    private val question = characters.forLineage(taxonomy.lineage(id("Vespula")))!!.characters.first()
    private fun option(of: Int) = question.options.first { of in it.taxa }.label

    @Test fun `with nothing answered it stops at the genus and says where to look`() {
        val judged = judge()
        assertEquals(id("Vespula"), judged.answer.taxonId)
        val outcome = judged.outcome(stillThere = true)
        assertEquals(listOf(common, german), outcome.candidates.map { it.first })
        assertNotNull(outcome.view)
        assertNull("a photo from last week", judged.outcome(stillThere = false).view)
    }

    /** Tapping an answer used to do nothing at all. */
    @Test fun `an answer moves the numbers, and changing it replaces it`() {
        val dots = judge(mapOf(question.key to option(german)))
        assertEquals(german, dots.outcome(false).candidates.first().first)
        assertEquals("what the model said by itself is kept", id("Vespula"), dots.first.result.taxonId)
        val anchor = judge(mapOf(question.key to option(common)))
        assertEquals(common, anchor.outcome(false).candidates.first().first)
        assertTrue(dots.answer.taxonId != 0 && anchor.answer.taxonId != 0)
    }

    @Test fun `an answer that settles it says the answer helped`() {
        val judged = judge(mapOf(question.key to option(german)))
        assertEquals(german, judged.answer.taxonId)
        assertTrue(judged.outcome(false).helped)
    }
}
