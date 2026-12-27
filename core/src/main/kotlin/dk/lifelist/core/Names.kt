package dk.lifelist.core

/**
 * One tree for everything that can be *on the list*.
 *
 * The app holds three: what the camera can name, what the microphone can name, and what
 * Denmark has. The list was read against the first alone, so a Common Buzzard you heard — 180
 * species on Denmark's own list are in the audio tree and not the camera's — was saved
 * correctly and then shown as "Not in this model", under Other. And 11,170 of Denmark's
 * 14,541 species could not be written down by name at all (§97).
 *
 * Only for looking things up. Identification keeps its own tree: the leaf indices here are
 * renumbered and mean nothing to a model.
 */
object Names {

    /** Earlier trees win on structure; a later one may supply a common name an earlier lacks. */
    fun merge(trees: List<Taxonomy>, checklist: Checklist): Taxonomy {
        val nodes = LinkedHashMap<Int, Taxon>()
        for (tree in trees) for (node in tree.nodes.values) {
            val held = nodes[node.taxonId]
            nodes[node.taxonId] = when {
                held == null -> node
                held.vernacularEn == null -> held.copy(vernacularEn = node.vernacularEn)
                else -> held
            }
        }

        fun depth(taxonId: Int): Int = nodes[taxonId]?.let { RANK_ORDER[it.rank] } ?: Int.MAX_VALUE
        val family = RANK_ORDER.getValue("family")

        val populated = checklist.species.values.mapNotNull { it.familyId }.toSet()
        for (entry in checklist.families.values) {
            if (entry.taxonId in nodes || entry.taxonId !in populated) continue
            // The deepest ancestor any tree knows. Its order may be one nobody modelled, and
            // the checklist carries keys for those but no names, so they are skipped over
            // rather than invented.
            val parent = entry.lineage.lastOrNull {
                it != entry.taxonId && depth(it) < family
            } ?: ROOT_ID
            nodes[entry.taxonId] = Taxon(
                taxonId = entry.taxonId,
                parentId = parent,
                rank = "family",
                scientificName = entry.scientificName,
                vernacularEn = entry.vernacularEn,
            )
        }

        val genera = nodes.values.filter { it.rank == "genus" }.groupBy { it.scientificName }
        fun isUnder(taxonId: Int, ancestor: Int): Boolean =
            generateSequence(taxonId) { nodes[it]?.parentId }.any { it == ancestor }

        for (entry in checklist.species.values) {
            val held = nodes[entry.taxonId]
            if (held != null) {
                if (held.vernacularEn == null && entry.vernacularEn != null) {
                    nodes[entry.taxonId] = held.copy(vernacularEn = entry.vernacularEn)
                }
                continue
            }
            val familyId = entry.familyId?.takeIf { it in nodes }
            // A genus only when it sits in this species' own family. Genus names are reused
            // across kingdoms, and matching on the name alone files a beetle as a plant.
            val genus = familyId?.let { home ->
                genera[entry.scientificName.substringBefore(' ')]
                    ?.firstOrNull { isUnder(it.taxonId, home) }
            }
            nodes[entry.taxonId] = Taxon(
                taxonId = entry.taxonId,
                parentId = genus?.taxonId ?: familyId ?: ROOT_ID,
                rank = "species",
                scientificName = entry.scientificName,
                vernacularEn = entry.vernacularEn,
            )
        }

        val parents = nodes.values.mapNotNullTo(HashSet()) { it.parentId }
        var next = 0
        return Taxonomy(
            nodes.values.map {
                it.copy(leafIndex = if (it.taxonId in parents) null else next++)
            }
        )
    }
}
