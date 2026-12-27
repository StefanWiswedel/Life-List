package dk.lifelist.app

import android.content.Context
import dk.lifelist.core.Characters
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Going deeper than the photograph could — spec §5, VERIFICATION.md §95.
 *
 * Shown when the answer stopped above species and the app knows what it was choosing between.
 * **Which half is offered depends on whether the animal might still be there**, and that is the
 * whole design rather than a detail:
 *
 * - A record made from the camera a moment ago gets *"photograph the face, from the front"* —
 *   because the app already fuses several photographs of one individual (§3.2), and a picture
 *   is evidence where a memory is a guess wearing evidence's clothes.
 * - A record made from the camera roll, or revisited later, gets the question instead, because
 *   asking is all that is left and a weaker answer beats none.
 *
 * Asked for exactly this way: *"I want both 'photograph the face' and an interactive key if I'm
 * working on older photos or something I can't photograph."*
 */
object Narrow {

    @Serializable
    data class RawOption(val label: String, val taxa: List<Int>, val reliability: Float = Characters.DEFAULT_RELIABILITY)

    @Serializable
    data class RawCharacter(
        val key: String,
        val prompt: String,
        val options: List<RawOption>,
        val source: String = "",
        val note: String = "",
    )

    @Serializable
    data class RawDifference(
        val taxon_id: Int,
        val name: String,
        val says: List<String>,
        val source: String = "",
    )

    @Serializable
    data class RawGuide(
        val genus: String = "",
        val view: String = "",
        val characters: List<RawCharacter> = emptyList(),
        val differences: List<RawDifference> = emptyList(),
    )

    fun guideOf(raw: RawGuide, taxonId: Int) = Characters.Guide(
        taxonId = taxonId,
        view = raw.view,
        characters = raw.characters.map { character ->
            Characters.Character(
                key = character.key,
                prompt = character.prompt,
                options = character.options.map {
                    Characters.Option(it.label, it.taxa, it.reliability)
                },
                source = character.source,
                note = character.note,
            )
        },
    )
}

/** The bundled guides, parsed once and only when a determination actually stops short. */
class CharacterAssets(private val context: Context) {

    private val json = Json { ignoreUnknownKeys = true }

    private val guides: Map<Int, Narrow.RawGuide> by lazy {
        runCatching {
            context.assets.open(ASSET).use { input ->
                json.decodeFromString<Map<String, Narrow.RawGuide>>(
                    input.readBytes().decodeToString()
                ).mapKeys { it.key.toInt() }
            }
        }.getOrDefault(emptyMap())
    }

    /** The guide for a node, if one was written. Looked up on the node itself, then its parents. */
    fun forLineage(lineage: List<Int>): Narrow.RawGuide? =
        lineage.asReversed().firstNotNullOfOrNull { guides[it] }

    val available: Boolean get() = guides.isNotEmpty()

    companion object {
        const val ASSET = "characters.json"
    }
}
