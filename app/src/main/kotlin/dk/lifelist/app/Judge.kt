package dk.lifelist.app

import dk.lifelist.core.Answer
import dk.lifelist.core.Certainties
import dk.lifelist.core.CertaintyTable
import dk.lifelist.core.Characters
import dk.lifelist.core.LifeList
import dk.lifelist.core.Presentation
import dk.lifelist.core.TargetedRollup
import dk.lifelist.core.Taxonomy

/** The model's numbers, with whatever you have answered folded in. */
class Judged(
    private val taxonomy: Taxonomy,
    /** What the model said by itself. Kept, because an answer of yours makes the outcome yours. */
    val first: TargetedRollup,
    val rolled: TargetedRollup,
    private val probabilities: FloatArray,
    val guide: Narrow.RawGuide?,
    private val answered: Boolean,
) {
    val answer: Answer = Presentation.present(taxonomy, rolled.result)

    fun outcome(stillThere: Boolean): Outcome {
        val hedged = LifeList.choices(taxonomy, probabilities, answer.taxonId, limit = 6)
            .map { it.taxonId to Presentation.confidence(it.probability).percent }
        return Outcome(
            answer,
            candidates = hedged.ifEmpty {
                answer.candidates.filter { it.taxonId > 0 }.map { it.taxonId to it.confidence.percent }
            }.take(6),
            needed = rolled.certainty.threshold,
            view = guide?.view?.takeIf {
                stillThere && it.isNotBlank() && !taxonomy.node(answer.taxonId).isLeaf
            },
            helped = answered && answer.taxonId != first.result.taxonId,
        )
    }
}

/**
 * From numbers to an answer.
 *
 * Apart from the screen so it can be tested without a model. The answers used to be collected on
 * the screen and passed to nothing: `Characters.narrow` was written, matched against Python by a
 * golden file, and never once called by the app.
 */
fun judge(
    taxonomy: Taxonomy,
    probabilities: FloatArray,
    table: CertaintyTable,
    target: Float,
    guideFor: (List<Int>) -> Narrow.RawGuide?,
    answers: Map<String, String>,
): Judged {
    val first = Certainties.rollup(taxonomy, probabilities, table, target)
    val at = first.result.taxonId
    val guide = if (at == 0) null else guideFor(taxonomy.lineage(at))
    val narrowed =
        if (guide == null || answers.isEmpty()) probabilities
        else Characters.narrowAll(taxonomy, probabilities, Narrow.guideOf(guide, at), answers)
    val rolled =
        if (narrowed === probabilities) first
        else Certainties.rollup(taxonomy, narrowed, table, target)
    return Judged(taxonomy, first, rolled, narrowed, guide, answers.isNotEmpty())
}
