package dk.lifelist.core

/**
 * The step between a group and its families.
 *
 * Insects are 5,409 species in several hundred families, and a list of those is a phone book.
 * Nobody thinks "Curculionidae" first; they think "beetle". Four groups are big enough to need
 * the step, and "Other" needs it for the opposite reason: jellyfish, springtails and starfish
 * have nothing in common except having nowhere else to go.
 */
data class Section(
    val key: String,
    val label: String,
    /** The scientific name under it. Blank for a leftover bin, which has none. */
    val latin: String,
    /** Any of these in a family's lineage puts it here. */
    val taxa: Set<Int>,
)

object Sections {

    private fun s(label: String, latin: String, vararg taxa: Int) =
        Section(label, label, latin, taxa.toSet())

    /** First match wins, so the grasses are tested before the class they belong to. */
    private val byGroup: Map<String, List<Section>> = mapOf(
        "Insects" to listOf(
            s("Butterflies and moths", "Lepidoptera", 797),
            s("Beetles", "Coleoptera", 1470),
            s("Flies", "Diptera", 811),
            s("Bees, wasps and ants", "Hymenoptera", 1457),
            s("Bugs", "Hemiptera", 809),
            s("Dragonflies and damselflies", "Odonata", 789),
            s("Caddisflies", "Trichoptera", 1003),
            s("Grasshoppers and crickets", "Orthoptera", 1458),
            s("Other insects", ""),
        ),
        "Plants" to listOf(
            s("Broadleaved flowering plants", "Magnoliopsida", 220),
            s("Grasses, sedges and rushes", "Poales", 1369),
            s("Orchids, lilies and relatives", "Liliopsida", 196),
            s("Conifers", "Pinopsida", 194),
            s("Ferns, horsetails and clubmosses", "Polypodiopsida, Lycopodiopsida", 7228684, 245),
            s("Mosses", "Bryophyta", 35),
            s("Liverworts", "Marchantiophyta", 9),
            s("Algae and others", ""),
        ),
        "Fungi" to listOf(
            s("Gilled mushrooms", "Agaricales", 1499),
            s("Boletes", "Boletales", 1063),
            s("Brittlegills and milkcaps", "Russulales", 1144),
            s("Brackets", "Polyporales, Hymenochaetales", 1145, 1304),
            s("Lichens", "Lecanoromycetes", 180),
            s("Cup fungi", "Leotiomycetes, Pezizomycetes", 179, 316),
            s("Flask fungi", "Sordariomycetes", 320),
            s("Rusts and smuts", "Pucciniomycetes and others", 270, 151, 148),
            s("Other fungi", ""),
        ),
        "Arachnids" to listOf(
            s("Spiders", "Araneae", 1496),
            s("Harvestmen, mites and others", ""),
        ),
        UNGROUPED to listOf(
            s("Springtails", "Collembola", 10713444),
            s("Millipedes and centipedes", "Myriapoda", 361, 360),
            s("Jellyfish, anemones and hydroids", "Cnidaria", 43),
            s("Starfish and sea urchins", "Echinodermata", 50),
            s("Water fleas, barnacles and copepods", "Small crustaceans", 11545536, 281, 203, 353),
            s("Everything else", ""),
        ),
    )

    fun of(group: String): List<Section> = byGroup[group].orEmpty()

    fun find(group: String, key: String?): Section? = of(group).firstOrNull { it.key == key }

    /** Where a family goes, or null in a group that has no such step. */
    fun sectionOf(group: String, lineage: List<Int>): Section? {
        val sections = of(group)
        return sections.firstOrNull { section -> section.taxa.any { it in lineage } }
            ?: sections.lastOrNull { it.taxa.isEmpty() }
    }

    /** The section or group whose own node this is: "Beetles" for Coleoptera. */
    fun at(taxonId: Int, groups: List<Group> = DEFAULT_GROUPS): Pair<String, Section?>? {
        groups.firstOrNull { it.taxonId == taxonId }?.let { return it.label to null }
        for ((group, sections) in byGroup) {
            sections.firstOrNull { taxonId in it.taxa }?.let { return group to it }
        }
        return null
    }
}

/**
 * What the tree screens draw: Denmark's species under one node, against yours.
 *
 * Built once per checklist and kept. Counting 14,541 species for thirteen groups on every
 * frame is a scroll you can feel.
 */
class Tree(val checklist: Checklist, private val groups: List<Group> = DEFAULT_GROUPS) {

    data class Branch(
        val group: String,
        val section: Section?,
        val families: List<ChecklistFamily>,
        val total: Int,
    )

    private val placed: Map<Int, Pair<String, Section?>> = checklist.families.values.associate {
        val group = checklist.groupOf(it, groups)
        it.taxonId to (group to Sections.sectionOf(group, it.lineage))
    }

    private val members: Map<Int, List<ChecklistSpecies>> =
        (checklist.species.values.groupBy { home(it) })
            .mapValues { (_, all) -> all.sortedWith(BY_RECORDS) }

    /** Recorded most first: the order somebody meets things in. */
    private val families: List<ChecklistFamily> =
        (checklist.families.values + listOfNotNull(UNPLACED.takeIf { NO_FAMILY in members }))
            .filter { it.taxonId in members }
            .sortedWith(
                compareByDescending<ChecklistFamily> { f -> members.getValue(f.taxonId).sumOf { it.records } }
                    .thenBy { it.scientificName }
            )

    /** What people look for first, first. Fixed, so the page keeps the order you learned. */
    val order: List<String> = (USUAL.filter { u -> groups.any { it.label == u } } +
        groups.map { it.label } + UNGROUPED).distinct()

    private fun home(species: ChecklistSpecies): Int =
        species.familyId?.takeIf { it in checklist.families } ?: NO_FAMILY

    fun family(id: Int): ChecklistFamily? =
        if (id == NO_FAMILY) UNPLACED else checklist.families[id]

    fun species(familyId: Int): List<ChecklistSpecies> = members[familyId].orEmpty()

    fun placeOf(familyId: Int): Pair<String, Section?> =
        placed[familyId] ?: (UNGROUPED to Sections.sectionOf(UNGROUPED, emptyList()))

    fun placeOfSpecies(taxonId: Int): Pair<String, Section?>? =
        checklist.species[taxonId]?.let { placeOf(home(it)) }

    fun familyOf(taxonId: Int): ChecklistFamily? = checklist.species[taxonId]?.let { family(home(it)) }

    private val branches = HashMap<Pair<String, String?>, Branch>()

    @Synchronized
    fun branch(group: String, section: String? = null): Branch = branches.getOrPut(group to section) {
        val inside = families.filter { f ->
            val (g, s) = placeOf(f.taxonId)
            g == group && (section == null || s?.key == section)
        }
        Branch(group, Sections.find(group, section), inside, inside.sumOf { species(it.taxonId).size })
    }

    /** Sections that hold anything, biggest first and the leftover bin last. */
    fun sections(group: String): List<Branch> =
        Sections.of(group).map { branch(group, it.key) }.filter { it.total > 0 }
            .sortedWith(compareBy<Branch> { it.section!!.taxa.isEmpty() }.thenByDescending { it.total })

    fun species(branch: Branch): List<ChecklistSpecies> =
        branch.families.flatMap { species(it.taxonId) }.sortedWith(BY_RECORDS)

    fun found(branch: Branch, seen: Set<Int>): Int =
        branch.families.sumOf { f -> species(f.taxonId).count { it.taxonId in seen } }

    /** "2nd most recorded of 37": where a species stands in its own family. */
    fun standing(taxonId: Int): Pair<Int, Int>? {
        val family = familyOf(taxonId)?.taxonId?.takeIf { it != NO_FAMILY } ?: return null
        val all = species(family)
        return (all.indexOfFirst { it.taxonId == taxonId } + 1) to all.size
    }

    /** The other Danish species of a genus. */
    fun relatives(taxonId: Int): List<ChecklistSpecies> {
        val it = checklist.species[taxonId] ?: return emptyList()
        val genus = it.scientificName.substringBefore(' ')
        return species(home(it)).filter { o ->
            o.taxonId != taxonId && o.scientificName.substringBefore(' ') == genus
        }
    }

    /**
     * What a sighting kept above species could still turn out to be, likeliest first.
     *
     * Danish species only: a list that offers wasps nobody has ever seen here is not a help.
     */
    fun possible(taxonomy: Taxonomy, taxonId: Int, limit: Int = 60): List<ChecklistSpecies> {
        // `Vespula sp.` is a leaf that stands for its genus, and has nothing under it.
        val node = if (taxonId < 0) taxonomy.nodeOrNull(taxonId)?.parentId ?: return emptyList() else taxonId
        if (node !in taxonomy) return emptyList()
        return taxonomy.subtreeLeafIndices(node).asSequence()
            .map { taxonomy.leafId(it) }
            .filter { it != taxonId }
            .mapNotNull { checklist.species[it] }
            .sortedWith(BY_RECORDS).take(limit).toList()
    }

    companion object {
        private val USUAL = listOf("Birds", "Insects", "Plants", "Fungi", "Mammals", "Arachnids")

        /** 88 Danish species whose family nobody has recorded. They still need a door. */
        const val NO_FAMILY = -1

        private val UNPLACED = ChecklistFamily(
            taxonId = NO_FAMILY, scientificName = "Family not known", vernacularEn = null,
            lineage = emptyList(), species = 0, identifiable = 0,
        )

        private val BY_RECORDS =
            compareByDescending<ChecklistSpecies> { it.records }.thenBy { it.scientificName }
    }
}
