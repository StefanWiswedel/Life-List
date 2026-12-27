package dk.lifelist.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dk.lifelist.core.Finder
import dk.lifelist.core.LifeList
import dk.lifelist.core.ROOT_ID
import dk.lifelist.core.Record
import dk.lifelist.core.UNGROUPED
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** What to offer before anything has been typed, when a sighting is being given a name. */
data class Suggestions(
    /** The model's own guesses, with its numbers. */
    val guesses: List<Pair<Int, String>> = emptyList(),
    /** What it could still turn out to be. */
    val within: List<Int> = emptyList(),
    val withinTitle: String = "",
    /** The honest retreat, deepest first. */
    val broader: List<Int> = emptyList(),
    /** What the app said to begin with, if that has been changed. */
    val original: Int? = null,
)

/**
 * Looking for a name, for whatever reason.
 *
 * One screen for reading, adding, naming and correcting. They were four sheets over the same
 * list, each with a slightly different search under it.
 */
@Composable
fun FindScreen(
    book: Book,
    why: Why,
    records: List<Record>,
    suggestions: Suggestions,
    onPick: (Int) -> Unit,
    /** Straight on to the list, from the "+" on a row. Reading only. */
    onAdd: (Int) -> Unit,
    onNoName: (String) -> Unit,
    onBack: () -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val seen = remember(records, book) { book.seen(records) }
    val yours = remember(records) { yourPhotos(records) }
    val typed = query.trim()
    // Off the main thread, and only for the last thing typed: the keyboard must never wait.
    val found by produceState<Pair<String, Finder.Found>?>(null, query, book) {
        if (typed.length < 2) { value = null; return@produceState }
        value = typed to withContext(Dispatchers.Default) { book.finder.find(typed) }
    }
    val reading = why == Why.Read
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        // After the page has arrived, or the keyboard comes up under the one that is leaving.
        if (query.isEmpty() && suggestions == Suggestions()) { delay(250); runCatching { focus.requestFocus() } }
    }

    Column(Modifier.fillMaxSize().background(Color.White).imePadding()) {
        Top(
            when (why) {
                Why.Read -> "Find a species"
                Why.Add -> "What did you see?"
                Why.Photo -> "What is it?"
                is Why.Heard -> "What did you hear?"
                is Why.Rename -> "What is it?"
            },
            onBack, close = !reading,
        )
        SearchBox(
            query, { query = it }, "English, Danish or Latin name",
            Modifier.padding(horizontal = 16.dp).focusRequester(focus),
        )
        Spacer(Modifier.height(10.dp))
        HorizontalDivider(color = Look.Line)
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 32.dp)) {
            val result = found?.second
            if (typed.length < 2) {
                before(book, why, records, seen, yours, suggestions, onPick) { onNoName("") }
            } else if (result != null) {
                // First when they typed a kind of thing, last when they typed a species.
                val vague = result.hits.firstOrNull()?.let { it.rank != "species" } ?: true
                fun unsure() {
                    if (!reading && why !is Why.Rename) item(key = "unsure") {
                        Press(
                            "Not sure which? Keep it as a group, noted “$typed”", { onNoName(typed) },
                            Modifier.fillMaxWidth().padding(16.dp, 12.dp, 16.dp, 4.dp), small = true,
                        )
                    }
                }
                if (vague) unsure()
                if (result.guess && result.hits.isNotEmpty()) item(key = "guess") {
                    Text("Did you mean", color = Look.Soft, modifier = Modifier.padding(16.dp, 14.dp, 16.dp, 4.dp))
                }
                items(result.hits, key = { it.taxonId }) { hit ->
                    TaxonLine(
                        book, hit.taxonId, hit.taxonId in seen, yours[hit.taxonId],
                        note = book.danish(hit.taxonId)?.takeIf { danishHit(it, typed) },
                        end = {
                            if (reading) IconButton(onClick = { onAdd(hit.taxonId) }, Modifier.size(56.dp)) {
                                Icon(Icons.Filled.Add, contentDescription = "Add ${book.title(hit.taxonId)} to your list")
                            }
                        },
                    ) { onPick(hit.taxonId) }
                }
                if (!vague) unsure()
                if (result.hits.isEmpty() && found?.first == typed) item(key = "none") {
                    Text(
                        "Nothing on the Danish list matches that. Check the spelling, or try the group it belongs to.",
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
        }
    }
}

/** Show the Danish name only when that is the one being typed. */
private fun danishHit(danish: String, typed: String): Boolean =
    Finder.fold(typed).split(' ').first().let { word -> Finder.fold(danish).split(' ').any { it.startsWith(word) } }

private fun androidx.compose.foundation.lazy.LazyListScope.before(
    book: Book,
    why: Why,
    records: List<Record>,
    seen: Set<Int>,
    yours: Map<Int, String>,
    suggestions: Suggestions,
    onPick: (Int) -> Unit,
    onNoName: () -> Unit,
) {
    fun title(text: String) = item(key = text) { Heading(text, Modifier.padding(16.dp, 18.dp, 16.dp, 4.dp)) }

    if (why == Why.Read) {
        item {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Tap a name to read about it. Tap + to add it to your list.", color = Look.Soft)
                Text("Spelling need not be exact. Try “seven”, “musvit” or “fly agric”.", color = Look.Soft)
            }
        }
        return
    }
    suggestions.original?.let { id ->
        item(key = "original") {
            Press(
                "Back to what the app said: ${book.title(id)}", { onPick(id) },
                Modifier.fillMaxWidth().padding(16.dp, 14.dp, 16.dp, 0.dp),
            )
        }
    }
    if (why !is Why.Rename) item(key = "noname") {
        Press("I don't know the name", onNoName, Modifier.fillMaxWidth().padding(16.dp, 14.dp, 16.dp, 0.dp))
    }
    if (suggestions.guesses.isNotEmpty()) {
        title("The app's guesses")
        items(suggestions.guesses, key = { "g${it.first}" }) { (id, note) ->
            TaxonLine(book, id, id in seen, yours[id], note = note) { onPick(id) }
        }
    }
    if (suggestions.within.isNotEmpty()) {
        title(suggestions.withinTitle)
        items(suggestions.within, key = { "w$it" }) { id ->
            TaxonLine(book, id, id in seen, yours[id]) { onPick(id) }
        }
    }
    if (suggestions.broader.isNotEmpty()) {
        title("Or keep it broader")
        items(suggestions.broader, key = { "b$it" }) { id ->
            TaxonLine(book, id, found = false) { onPick(id) }
        }
    }
    if (why == Why.Add) {
        val lately = LifeList.recent(records, 40).filter { it.taxonId in seen }.take(6)
        if (lately.isNotEmpty()) {
            title("Seen lately")
            items(lately, key = { "l${it.id}" }) { record ->
                TaxonLine(book, record.taxonId, true, yours[record.taxonId]) { onPick(record.taxonId) }
            }
        }
    }
}

/**
 * For somebody with a picture in their head and no name to type.
 *
 * Tapping a photograph used to be enough to file a species in the first version of this. A
 * thumb slipping while scrolling put a Hooded Crow on the list, so now it asks.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LookalikesScreen(book: Book, note: String, onKeep: (taxonId: Int, note: String?) -> Unit, onBack: () -> Unit) {
    var group by rememberSaveable { mutableStateOf<String?>(null) }
    var section by rememberSaveable { mutableStateOf<String?>(null) }
    var asking by remember { mutableStateOf<Int?>(null) }
    val pictures = LocalPictures.current
    val faces = remember(book) { faces(book) }
    val chosen = group
    val typed = note.takeIf { it.isNotBlank() }

    if (chosen == null) {
        Column(Modifier.fillMaxSize().background(Color.White)) {
            Top("What kind of thing was it?", onBack)
            LazyColumn(Modifier.weight(1f)) {
                items(book.tree.order, key = { it }) {
                    Drawer(if (it == UNGROUPED) "Something else" else it, null, faces[it], null) { group = it }
                }
                item { Spacer(Modifier.navigationBarsPadding()) }
            }
        }
        return
    }
    androidx.activity.compose.BackHandler { group = null; section = null }
    val broad = groupTaxon(book, chosen)
    val name = if (chosen == UNGROUPED) "an animal" else chosen.lowercase()
    val shown = remember(book, chosen, section, pictures) {
        book.tree.species(book.tree.branch(chosen, section)).asSequence()
            .filter { pictures.has(it.taxonId) }.take(80).toList()
    }
    Column(Modifier.fillMaxSize().background(Color.White)) {
        Top("Does one of these look right?", { group = null; section = null })
        val sections = book.tree.sections(chosen)
        if (sections.isNotEmpty()) {
            Choose(
                listOf("All") + sections.map { it.section!!.label }, section ?: "All",
                { section = it.takeIf { it != "All" } }, Modifier.padding(16.dp, 0.dp, 16.dp, 10.dp),
            )
        }
        LazyVerticalGrid(
            GridCells.Adaptive(150.dp), Modifier.weight(1f),
            contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 20.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Quiet("Most recorded in Denmark first. Looking alike is a start, not an identification.")
            }
            items(shown, key = { it.taxonId }) { species ->
                Column(Modifier.clickable(role = Role.Button) { asking = species.taxonId }) {
                    Thumb(null, species.taxonId, 164.dp)
                    Spacer(Modifier.height(5.dp))
                    val common = book.common(species.taxonId)
                    Text(common?.let { AnnotatedString(it) } ?: book.latin(species.taxonId), fontWeight = FontWeight.SemiBold, lineHeight = 19.sp)
                    if (common != null) Text(book.latin(species.taxonId), color = Look.Soft, lineHeight = 19.sp)
                }
            }
            if (shown.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                Text("There are no photos of these in the app.", color = Look.Soft)
            }
        }
        Actions {
            Press(
                "Keep it as $name" + (typed?.let { ", noted “$it”" } ?: ""), { onKeep(broad, typed) },
                Modifier.fillMaxWidth(),
            )
        }
    }
    asking?.let { id ->
        ModalBottomSheet(
            onDismissRequest = { asking = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                BigPicture(
                    rememberPicture(id, 700), "Reference photo",
                    pictures.credit(id)?.let { "Reference photo by ${it.credit}" }, 230.dp,
                )
                Text(book.title(id), style = MaterialTheme.typography.headlineSmall)
                if (book.common(id) != null) Text(book.latin(id), fontSize = 18.sp)
                Text("Looking alike is not an identification. Keep the name only if you are sure.", color = Look.Soft)
                Press("Keep ${book.title(id)}", { asking = null; onKeep(id, typed) }, Modifier.fillMaxWidth(), main = true)
                Press(
                    "Keep as $name, noted “looked like ${book.title(id)}”",
                    { asking = null; onKeep(broad, "Looked like ${book.title(id)}") }, Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

/** The taxon a whole group is kept as. */
fun groupTaxon(book: Book, group: String): Int =
    dk.lifelist.core.DEFAULT_GROUPS.firstOrNull { it.label == group && it.taxonId in book.taxonomy }?.taxonId ?: Book.ANIMAL

/** Every sighting: yours, in one list, with what is still open easy to get at. */
@Composable
fun MineScreen(
    book: Book,
    records: List<Record>,
    deleted: List<RecordStore.Put>,
    go: (Place) -> Unit,
    onRestore: (String) -> Unit,
    onBack: () -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var sort by rememberSaveable { mutableStateOf("Date") }
    var only by rememberSaveable { mutableStateOf(emptyList<String>()) }
    val typed = Finder.fold(query)
    val shown = remember(records, typed, sort, only) {
        records.filter { r ->
            only.all {
                when (it) {
                    OPEN -> !book.isSpecies(r.taxonId)
                    HEARD -> r.heard
                    else -> r.photoPath == null
                }
            } && (typed.isEmpty() || listOfNotNull(
                book.title(r.taxonId), book.scientific(r.taxonId), book.danish(r.taxonId), r.place, r.notes, r.reason,
            ).any { typed in Finder.fold(it) })
        }.sortedByDescending { it.observedAt }
    }
    val sections: List<Pair<String, List<Record>>> = remember(shown, sort) {
        when (sort) {
            "Place" -> shown.groupBy { it.place ?: "No place" }.toList().sortedByDescending { it.second.size }
            "Species" -> shown.groupBy { book.title(it.taxonId) }.toList().sortedBy { it.first.lowercase() }
            else -> shown.groupBy { month(it.observedAt) }.toList()
        }
    }
    Column(Modifier.fillMaxSize().background(Color.White)) {
        Top("My sightings", onBack) {
            Quiet(
                if (shown.size < records.size) "${shown.size} of ${records.size}"
                else "${records.size} ${if (records.size == 1) "sighting" else "sightings"}",
                Modifier.padding(end = 16.dp),
            )
        }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 40.dp)) {
            item(key = "tools") {
                Column(Modifier.padding(bottom = 6.dp)) {
                    SearchBox(query, { query = it }, "Name, place or note", Modifier.padding(horizontal = 16.dp))
                    Row(Modifier.padding(start = 16.dp, top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Quiet("Sort", Modifier.width(44.dp))
                        Choose(listOf("Date", "Place", "Species"), sort, { sort = it })
                    }
                    Row(Modifier.padding(start = 16.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Quiet("Only", Modifier.width(44.dp))
                        Row(
                            Modifier.then(Modifier.padding(end = 8.dp)),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            listOf(OPEN, HEARD, NO_PHOTO).forEach { f ->
                                Pill(f, f in only) { only = if (f in only) only - f else only + f }
                            }
                        }
                    }
                }
            }
            if (shown.isEmpty()) item(key = "none") {
                Text(
                    if (records.isEmpty()) "Nothing on your list yet." else "No sightings match.",
                    color = Look.Soft, modifier = Modifier.padding(16.dp),
                )
            }
            for ((title, rows) in sections) {
                item(key = "h$title") { Heading(title, Modifier.padding(16.dp, 18.dp, 16.dp, 4.dp)) }
                items(rows, key = { it.id }) { record ->
                    SightingLine(
                        book, record, note = "Species still open".takeIf { !book.isSpecies(record.taxonId) },
                    ) { go(Place.Sighting(record.id)) }
                }
            }
            if (deleted.isNotEmpty()) {
                item(key = "deleted") {
                    Column(Modifier.padding(16.dp, 28.dp, 16.dp, 4.dp)) {
                        Heading("Recently deleted")
                        Quiet("Kept for ${RecordStore.KEEP_DELETED_DAYS} days.")
                    }
                }
                items(deleted.sortedByDescending { it.at }, key = { "d${it.record.id}" }) { put ->
                    Line(
                        title = AnnotatedString(book.title(put.record.taxonId)),
                        second = AnnotatedString(day(put.record.observedAt)),
                        strong = false,
                        start = { Thumb(put.record.photoPath, put.record.taxonId, 56.dp) },
                        end = { Press("Bring back", { onRestore(put.record.id) }, Modifier.padding(end = 12.dp), small = true) },
                    ) { onRestore(put.record.id) }
                }
            }
        }
    }
}

private const val OPEN = "Species open"
private const val HEARD = "Heard"
private const val NO_PHOTO = "No photo"

/** Photographed or heard and not decided about. Nothing here is on the list, and nothing is lost. */
@Composable
fun DraftsScreen(
    book: Book,
    drafts: List<RecordStore.Put>,
    onOpen: (Record) -> Unit,
    onDiscard: (Record) -> Unit,
    onBack: () -> Unit,
) {
    Column(Modifier.fillMaxSize().background(Color.White)) {
        Top("Not kept yet", onBack)
        Text(
            "Kept safe, but not on your list. Open one to decide.",
            color = Look.Soft, modifier = Modifier.padding(16.dp, 0.dp, 16.dp, 10.dp),
        )
        LazyColumn(Modifier.weight(1f)) {
            if (drafts.isEmpty()) item { Text("Nothing waiting.", Modifier.padding(16.dp)) }
            items(drafts.sortedByDescending { it.at }, key = { it.record.id }) { (record, _) ->
                Line(
                    title = AnnotatedString(
                        if (record.taxonId == ROOT_ID) "Not named yet" else "Maybe ${book.title(record.taxonId)}"
                    ),
                    second = AnnotatedString(
                        listOfNotNull(day(record.observedAt), time(record.observedAt), "heard".takeIf { record.heard }).joinToString(", ")
                    ),
                    start = { Thumb(record.photoPath, record.taxonId, 56.dp) },
                    end = { Press("Discard", { onDiscard(record) }, Modifier.padding(end = 8.dp), small = true, plain = true) },
                ) { onOpen(record) }
            }
        }
    }
}
