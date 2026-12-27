package dk.lifelist.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FoldHeardTest {
    private fun heard(id: Int, score: Float, at: Float, saved: Boolean = false) = Heard(
        taxonId = id, name = "$id", rank = "species", confidence = score, probability = score,
        detected = score, atSeconds = at, alsoConsidered = emptyList(), threshold = 0.5f, saved = saved,
    )

    @Test fun `the best window of each bird, best first`() {
        val out = foldHeard(listOf(heard(1, 0.6f, 0f)), listOf(heard(1, 0.9f, 5f), heard(2, 0.95f, 5f)))
        assertEquals(listOf(2 to 5f, 1 to 5f), out.map { it.taxonId to it.atSeconds })
    }

    @Test fun `a bird already added stays added when it sings louder`() {
        val out = foldHeard(listOf(heard(1, 0.6f, 0f, saved = true)), listOf(heard(1, 0.9f, 5f)))
        assertTrue(out.single().saved)
    }
}
