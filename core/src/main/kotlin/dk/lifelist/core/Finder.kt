package dk.lifelist.core

import java.text.Normalizer

/** Names people use that are not the one the app shows. See `shared/model/names.json`. */
data class OtherNames(
    /** A better English name than the source had. Replaces it wherever it is shown. */
    val english: Map<Int, String> = emptyMap(),
    /** Danish, the first one shown. */
    val danish: Map<Int, List<String>> = emptyMap(),
    /** Only ever typed, never shown. */
    val also: Map<Int, List<String>> = emptyMap(),
)

/** The same tree under better English names. */
fun Taxonomy.renamed(english: Map<Int, String>): Taxonomy =
    if (english.isEmpty()) this
    else Taxonomy(nodes.values.map { n -> english[n.taxonId]?.let { n.copy(vernacularEn = it) } ?: n })

/**
 * Finding a name as it is being typed.
 *
 * Three things the old search did not do, each from watching somebody use it. It starts at the
 * second letter and every further letter narrows it: a word half typed matches the word it is
 * the start of. It forgives spelling, once nothing matches exactly. And it knows that *solsort*,
 * *blackbird* and *Turdus merula* are one bird.
 */
class Finder(taxonomy: Taxonomy, checklist: Checklist, names: OtherNames = OtherNames()) {

    data class Hit(
        val taxonId: Int,
        val rank: String,
        /** What was typed, when it is a name the app never shows for this. */
        val matched: String? = null,
    )

    /** [guess] when nothing matched as typed and these are the nearest spellings. */
    data class Found(val hits: List<Hit>, val guess: Boolean)

    private class Name(val text: String, val penalty: Int) {
        val whole = fold(text)
        val words = whole.split(' ').filter { it.isNotEmpty() }
        val joined = whole.replace(" ", "")
    }

    private class Entry(val hit: Hit, val names: List<Name>, val weight: Long, val broad: Boolean)

    /** The entry with its best score, and the name that earned it if that one is never shown. */
    private inline fun Entry.best(score: (Name) -> Int): Pair<Entry, Int>? {
        var least = NONE
        var by: Name? = null
        for (name in names) score(name).let { if (it < least) { least = it; by = name } }
        val name = by ?: return null
        return (if (name.penalty == 0) this else Entry(hit.copy(matched = name.text), names, weight, broad)) to least
    }

    private val entries: List<Entry>

    init {
        val weights = HashMap<Int, Long>()
        val children = HashMap<Int, Int>()
        for (species in checklist.species.values) {
            if (species.taxonId !in taxonomy) continue
            for (id in taxonomy.lineage(species.taxonId)) {
                weights[id] = (weights[id] ?: 0L) + species.records
                children[id] = (children[id] ?: 0) + 1
            }
        }
        val groups = DEFAULT_GROUPS.associate { it.taxonId to it.label }
        entries = taxonomy.nodes.values.mapNotNull { node ->
            val id = node.taxonId
            // `Carabus sp.` is a class a model has, not a thing to look up.
            if (id <= 0) return@mapNotNull null
            val species = node.rank == "species"
            // Offered only if Denmark has something in it, and a genus of one is just its species.
            if (!species && (children[id] ?: 0) < (if (node.rank == "genus") 2 else 1)) {
                return@mapNotNull null
            }
            val section = Sections.at(id)?.second
            Entry(
                hit = Hit(id, node.rank),
                names = buildList {
                    listOfNotNull(node.vernacularEn, node.scientificName, groups[id], section?.label)
                        .forEach { add(Name(it, 0)) }
                    names.danish[id].orEmpty().forEach { add(Name(it, 0)) }
                    names.also[id].orEmpty().forEach { add(Name(it, 1)) }
                }.filter { it.whole.isNotEmpty() },
                weight = weights[id] ?: 0L,
                broad = !species,
            )
        }
    }

    fun find(query: String, limit: Int = 40): Found {
        val typed = fold(query)
        if (typed.length < 2) return Found(emptyList(), false)
        val words = typed.split(' ')
        val joined = typed.replace(" ", "")

        val exact = entries.mapNotNull { entry ->
            entry.best { score(it, typed, words, joined) }
        }
        if (exact.isNotEmpty()) {
            return Found(
                exact.sortedWith(
                    compareBy<Pair<Entry, Int>> { (entry, score) ->
                        // "Warbler" is a question about warblers, so the groups come first, unless
                        // somebody typed a species' name out in full.
                        score * 2 - if (entry.broad && score / 2 == WORDS) 1 else 0
                    }.thenByDescending { it.first.weight }.thenBy { it.first.hit.taxonId }
                ).take(limit).map { it.first.hit },
                guess = false,
            )
        }
        if (joined.length < 4) return Found(emptyList(), false)
        val near = entries.mapNotNull { entry ->
            entry.best { slips(it, words, joined) }
        }
        return Found(
            near.sortedWith(
                compareBy<Pair<Entry, Int>> { it.second }.thenByDescending { it.first.weight }
            ).take(limit).map { it.first.hit },
            guess = true,
        )
    }

    private fun score(name: Name, typed: String, words: List<String>, joined: String): Int {
        val base = when {
            // "deathcap" and "death cap" are the same thing typed by two people.
            name.whole == typed || name.joined == joined -> WHOLE
            words.all { it in name.words } -> WORDS
            words.all { w -> name.words.any { it.startsWith(w) } } -> STARTS
            name.joined.startsWith(joined) -> STARTS
            // Inside a word, for "sanger" in *løvsanger*. Three letters, or everything matches.
            joined.length >= 3 && words.all { it in name.whole } -> INSIDE
            else -> return NONE
        }
        return base * 2 + name.penalty
    }

    /** How many letters are wrong, or [NONE] when it is a different word. */
    private fun slips(name: Name, words: List<String>, joined: String): Int {
        val whole = distance(joined, name.joined, allowed(joined))
        val each = if (words.size > name.words.size) NONE else words.sumOf { w ->
            name.words.minOf { candidate ->
                // Half a word typed wrong is still half a word.
                minOf(
                    distance(w, candidate, allowed(w)),
                    if (candidate.length > w.length) distance(w, candidate.take(w.length), allowed(w)) else NONE,
                )
            }.coerceAtMost(NONE)
        }
        return minOf(whole, each, NONE) + name.penalty * (if (minOf(whole, each) < NONE) 1 else 0)
    }

    private fun allowed(word: String) = when {
        word.length >= 8 -> 3
        word.length >= 6 -> 2
        word.length >= 4 -> 1
        else -> 0
    }

    companion object {
        private const val WHOLE = 0
        private const val WORDS = 1
        private const val STARTS = 2
        private const val INSIDE = 3
        private const val NONE = 1000

        private val NUMBERS = mapOf(
            "2" to "two", "4" to "four", "5" to "five", "6" to "six", "7" to "seven",
            "10" to "ten", "11" to "eleven", "14" to "fourteen", "22" to "twentytwo", "24" to "twentyfour",
        )

        /**
         * One spelling for everything that sounds or looks the same.
         *
         * *Solsort*, *musvåge* and *stær* have to be findable from a keyboard without å, and
         * from one with it. Numbers become words, not the other way round: turning "seven" into
         * "7" made it one letter long, and too short to search for.
         */
        fun fold(text: String): String {
            val lower = text.lowercase()
                .replace("æ", "ae").replace("ø", "o").replace("å", "a").replace("aa", "a")
                .replace("ß", "ss").replace("'", "").replace("’", "")
            val plain = Normalizer.normalize(lower, Normalizer.Form.NFD)
                .replace(MARKS, "").replace(OTHER, " ").trim()
            return plain.split(' ').joinToString(" ") { word ->
                NUMBERS[word] ?: word.replace("gray", "grey")
                    .let { if (it.length > 4 && it.endsWith("s") && !it.endsWith("ss") && !it.endsWith("us") && !it.endsWith("is")) it.dropLast(1) else it }
            }
        }

        private val MARKS = Regex("\\p{Mn}+")
        private val OTHER = Regex("[^a-z0-9]+")

        /** Letters to change, up to [most]; more than that is [NONE] and not worked out. */
        internal fun distance(a: String, b: String, most: Int): Int {
            if (kotlin.math.abs(a.length - b.length) > most) return NONE
            if (most == 0) return if (a == b) 0 else NONE
            var before = IntArray(b.length + 1) { it }
            var row = IntArray(b.length + 1)
            for (i in 1..a.length) {
                row[0] = i
                var least = i
                for (j in 1..b.length) {
                    row[j] = minOf(
                        before[j] + 1, row[j - 1] + 1,
                        before[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1,
                    )
                    least = minOf(least, row[j])
                }
                if (least > most) return NONE
                val swap = before; before = row; row = swap
            }
            return before[b.length].takeIf { it <= most } ?: NONE
        }
    }
}
