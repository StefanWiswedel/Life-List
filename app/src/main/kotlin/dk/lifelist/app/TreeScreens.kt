package dk.lifelist.app

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dk.lifelist.core.ChecklistSpecies
import dk.lifelist.core.Finder
import dk.lifelist.core.LifeList
import dk.lifelist.core.Record

/** Your newest photograph of each species, for rows that would otherwise show the book's. */
fun yourPhotos(records: List<Record>): Map<Int, String> =
    records.sortedBy { it.observedAt }.mapNotNull { r -> r.photoPath?.let { r.taxonId to it } }.toMap()

/**
 * Home: all life in Denmark, in thirteen drawers.
 *
 * The list used to come first and the country second. But "what have I not found yet" is asked
 * at least as often as "what did I find", and only a tree answers both. What keeps it *your*
 * list is what sits above the drawers — your last few finds, anything still waiting for a
 * decision — and the three ways to add something, which never scroll away.
 */
@Composable
fun HomeScreen(
    book: Book,
    records: List<Record>,
    waiting: Int,
    open: Set<String>,
    onOpen: (String) -> Unit,
    go: (Place) -> Unit,
    onSettings: () -> Unit,
) {
    val seen = remember(records, book) { book.seen(records) }
    val recent = remember(records) { LifeList.recent(records, limit = 10) }
    val faces = remember(book) { faces(book) }

    Column(Modifier.fillMaxSize().background(Color.White)) {
        LazyColumn(Modifier.weight(1f).fillMaxWidth().statusBarsPadding()) {
            item(key = "top") {
                Row(
                    Modifier.padding(start = 16.dp, end = 4.dp, top = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "Life List", style = MaterialTheme.typography.headlineLarge,
                            modifier = Modifier.semantics { heading() },
                        )
                        Quiet("${thousands(seen.size)} species found")
                    }
                    Press(
                        "My sightings", { go(Place.Mine) }, small = true,
                        icon = Icons.AutoMirrored.Filled.List,
                    )
                    IconButton(onClick = onSettings, Modifier.size(48.dp)) {
                        Icon(Icons.Filled.Tune, contentDescription = "Settings and backup")
                    }
                }
            }
            item(key = "find") {
                Row(
                    Modifier
                        .padding(16.dp, 12.dp)
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .clip(MaterialTheme.shapes.large)
                        .background(Look.Sunk)
                        .clickable(role = Role.Button) { go(Place.Find(Why.Read)) }
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Filled.Search, contentDescription = null, Modifier.size(22.dp), tint = Look.Soft)
                    Spacer(Modifier.width(10.dp))
                    Text("Find any species", color = Look.Soft)
                }
            }
            if (waiting > 0) item(key = "waiting") {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(Look.Note)
                        .clickable(role = Role.Button) { go(Place.Drafts) }
                        .heightIn(min = 56.dp)
                        .padding(start = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("$waiting not kept yet", fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    Text("Decide when you have time", style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.width(6.dp))
                    Onwards()
                }
            }
            if (recent.isNotEmpty()) item(key = "recent") {
                LazyRow(
                    contentPadding = PaddingValues(16.dp, if (waiting > 0) 14.dp else 2.dp, 16.dp, 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(recent, key = { it.id }) { record ->
                        Column(
                            Modifier.width(88.dp).clickable(role = Role.Button) { go(Place.Sighting(record.id)) }
                        ) {
                            Thumb(record.photoPath, record.taxonId, 88.dp)
                            Text(
                                book.title(record.taxonId),
                                style = MaterialTheme.typography.labelMedium, lineHeight = 17.sp,
                                maxLines = 2, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 6.dp),
                            )
                        }
                    }
                }
            } else item(key = "welcome") {
                Column(Modifier.padding(16.dp, if (waiting > 0) 16.dp else 4.dp, 16.dp, 20.dp)) {
                    Heading("Start with anything alive")
                    Text(
                        "Take a photo, record a sound, or add a name you already know. " +
                            "If the app can only tell the genus, that counts too.",
                    )
                }
            }
            for (group in book.tree.order) {
                val branch = book.tree.branch(group)
                if (branch.total == 0) continue
                val sections = book.tree.sections(group)
                val isOpen = group in open
                item(key = group) {
                    Drawer(
                        label = group,
                        line = "${thousands(book.tree.found(branch, seen))} of ${thousands(branch.total)} found",
                        face = faces[group],
                        open = isOpen.takeIf { sections.isNotEmpty() },
                    ) { if (sections.isEmpty()) go(Place.Branch(group)) else onOpen(group) }
                }
                if (isOpen) items(sections, key = { "$group/${it.section!!.key}" }) { inside ->
                    val tint = Look.group(group).copy(alpha = 0.09f).compositeOver(Color.White)
                    Column(Modifier.background(tint)) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable(role = Role.Button) { go(Place.Branch(group, inside.section!!.key)) }
                                .heightIn(min = 60.dp)
                                .padding(start = 16.dp, top = 6.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(inside.section!!.label, fontWeight = FontWeight.SemiBold)
                                inside.section!!.latin.takeIf { it.isNotEmpty() }?.let { Quiet(it) }
                            }
                            Text(
                                "${book.tree.found(inside, seen)} of ${thousands(inside.total)}",
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(horizontal = 8.dp),
                            )
                            Onwards()
                        }
                        HorizontalDivider(color = Look.group(group).copy(alpha = 0.22f).compositeOver(Color.White))
                    }
                }
            }
        }
        AddBar(go)
    }
}

/** The three ways in, always there. */
@Composable
private fun AddBar(go: (Place) -> Unit) {
    Row(Modifier.fillMaxWidth().background(Look.Ink).navigationBarsPadding()) {
        listOf(
            Triple("Photo", Icons.Filled.PhotoCamera, Place.Capture()),
            Triple("Sound", Icons.Filled.GraphicEq, Place.Listen()),
            Triple("Name", Icons.Filled.Edit, Place.Find(Why.Add)),
        ).forEach { (label, icon, place) ->
            Column(
                Modifier
                    .weight(1f)
                    .clickable(role = Role.Button, onClickLabel = "Add a sighting") { go(place) }
                    .padding(vertical = 11.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(icon, contentDescription = null, Modifier.size(26.dp), tint = Color.White)
                Text(label, style = MaterialTheme.typography.labelLarge, color = Color.White)
            }
        }
    }
}

/** The slanted edge between a drawer's colour and its photograph. */
private object Slant : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density) =
        Outline.Generic(Path().apply {
            moveTo(with(density) { 22.dp.toPx() }, 0f)
            lineTo(size.width, 0f); lineTo(size.width, size.height); lineTo(0f, size.height); close()
        })
}

@Composable
fun Drawer(label: String, line: String?, face: Int?, open: Boolean?, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(Look.group(label))
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { open?.let { stateDescription = if (it) "Open" else "Closed" } }
            .heightIn(min = 70.dp)
            .padding(start = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
            Text(label, style = MaterialTheme.typography.titleLarge, color = Color.White)
            line?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Color.White) }
        }
        Icon(
            if (open == null) Icons.AutoMirrored.Filled.KeyboardArrowRight else Icons.Filled.KeyboardArrowDown,
            contentDescription = null, tint = Color.White,
            modifier = Modifier.rotate(if (open == true) 180f else 0f),
        )
        Spacer(Modifier.width(12.dp))
        val picture = rememberPicture(face, 330)
        Box(Modifier.width(122.dp).height(70.dp)) {
            picture?.let {
                Image(
                    it.asImageBitmap(), contentDescription = null,
                    modifier = Modifier.fillMaxSize().clip(Slant), contentScale = ContentScale.Crop,
                )
            }
        }
    }
}

/** One recognisable animal per drawer. The same one every time, or the page cannot be learned. */
fun faces(book: Book): Map<String, Int> = book.tree.order.mapNotNull { group ->
    val named = FACES[group]?.takeIf { it in book.checklist.species }
    (named ?: book.tree.species(book.tree.branch(group)).firstOrNull { it.identifiable }?.taxonId)
        ?.let { group to it }
}.toMap()

private val FACES = mapOf(
    "Birds" to 2487879, "Insects" to 4535827, "Plants" to 2810155, "Fungi" to 8168319,
    "Mammals" to 8211070, "Arachnids" to 2160133, "Molluscs" to 2294280, "Reptiles" to 9702100, "Amphibians" to 5217160,
)

/** How many rows of species to make at once. 5,409 insects is not a page. */
private const val PAGE = 200

/** Everything in a group, or in one part of a big one. */
@Composable
fun BranchScreen(
    book: Book,
    place: Place.Branch,
    records: List<Record>,
    go: (Place) -> Unit,
    onHome: () -> Unit,
    onBack: () -> Unit,
) {
    val branch = remember(book, place) { book.tree.branch(place.group, place.section) }
    val seen = remember(records, book) { book.seen(records) }
    val yours = remember(records) { yourPhotos(records) }
    var tab by rememberSaveable { mutableStateOf("Families") }
    var filter by rememberSaveable { mutableStateOf("") }
    var many by rememberSaveable { mutableStateOf(PAGE) }
    val typed = remember(filter) { Finder.fold(filter) }

    val families = remember(branch, typed) {
        branch.families.filter { f -> matches(book, f.taxonId, typed) }
    }
    val species = remember(branch, tab, seen, typed) {
        if (tab == "Families") emptyList()
        else book.tree.species(branch).filter {
            (it.taxonId in seen) == (tab == "Found") && matches(book, it.taxonId, typed)
        }
    }

    Column(Modifier.fillMaxSize().background(Color.White)) {
        Head(
            colour = Look.group(place.group),
            title = AnnotatedString(branch.section?.label ?: place.group),
            line = AnnotatedString("${book.tree.found(branch, seen)} of ${thousands(branch.total)} found"),
            onBack = onBack,
            crumbs = listOfNotNull("All life" to onHome, (place.group to onHome).takeIf { branch.section != null }),
        )
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 40.dp)) {
            item(key = "tabs") {
                Choose(
                    listOf("Families", "Found", "Missing"), tab, { tab = it; many = PAGE },
                    Modifier.padding(16.dp, 12.dp),
                )
            }
            if (branch.families.size > 20) item(key = "filter") {
                SearchBox(filter, { filter = it }, "Find in here", Modifier.padding(horizontal = 16.dp))
            }
            item(key = "order") {
                Quiet("Most recorded in Denmark first", Modifier.padding(16.dp, 10.dp, 16.dp, 8.dp))
            }
            if (tab == "Families") {
                items(families, key = { it.taxonId }) { family ->
                    val all = book.tree.species(family.taxonId)
                    val found = all.count { it.taxonId in seen }
                    val common = book.common(family.taxonId)
                    Line(
                        title = AnnotatedString(common ?: family.scientificName),
                        second = AnnotatedString(family.scientificName).takeIf { common != null },
                        start = { Thumb(null, faceOf(all), 56.dp) },
                        end = {
                            Text(
                                "$found of ${all.size}",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = if (found > 0) FontWeight.Bold else FontWeight.Normal,
                                color = if (found > 0) Look.Ink else Look.Soft,
                                modifier = Modifier.padding(end = 6.dp),
                            )
                            Onwards()
                        },
                    ) { go(Place.Family(family.taxonId)) }
                }
            } else {
                if (species.isEmpty()) item {
                    Text(
                        if (typed.isNotEmpty()) "Nothing here matches that."
                        else if (tab == "Found") "Nothing found here yet. Missing shows what people record most."
                        else "Nothing missing. You have found them all.",
                        color = Look.Soft, modifier = Modifier.padding(16.dp),
                    )
                }
                items(species.take(many), key = { it.taxonId }) {
                    TaxonLine(book, it.taxonId, it.taxonId in seen, yours[it.taxonId]) {
                        go(Place.Species(it.taxonId))
                    }
                }
                if (species.size > many) item {
                    Press(
                        "Show more, ${thousands(species.size - many)} left", { many += PAGE },
                        Modifier.padding(16.dp).fillMaxWidth(),
                    )
                }
            }
        }
    }
}

/** The species that stands for a family: the commonest one there is a picture of. */
@Composable
private fun faceOf(all: List<ChecklistSpecies>): Int {
    val pictures = LocalPictures.current
    return remember(all, pictures) { all.firstOrNull { pictures.has(it.taxonId) }?.taxonId ?: 0 }
}

private fun matches(book: Book, taxonId: Int, typed: String): Boolean =
    typed.isEmpty() || (listOfNotNull(book.common(taxonId), book.scientific(taxonId)) + book.names.danish[taxonId].orEmpty())
        .any { typed in Finder.fold(it) }

private enum class Sort(val label: String) { RECORDS("Most recorded"), NAME("Name"), LATIN("Scientific name") }

@Composable
fun FamilyScreen(
    book: Book,
    place: Place.Family,
    records: List<Record>,
    go: (Place) -> Unit,
    onHome: () -> Unit,
    onBack: () -> Unit,
) {
    val family = book.tree.family(place.taxonId) ?: return
    val (group, section) = book.tree.placeOf(place.taxonId)
    val all = remember(book, place.taxonId) { book.tree.species(place.taxonId) }
    val seen = remember(records, book) { book.seen(records) }
    val yours = remember(records) { yourPhotos(records) }
    val broad = remember(records, place.taxonId) {
        records.filter {
            !book.isSpecies(it.taxonId) && it.taxonId in book.taxonomy && place.taxonId in book.taxonomy &&
                book.taxonomy.isAncestorOrSelf(place.taxonId, it.taxonId)
        }
    }
    var tab by rememberSaveable { mutableStateOf("All") }
    var filter by rememberSaveable { mutableStateOf(place.filter) }
    var sort by rememberSaveable { mutableStateOf(Sort.RECORDS) }
    var sorting by remember { mutableStateOf(false) }
    val typed = remember(filter) { Finder.fold(filter) }
    val rows = remember(all, tab, typed, sort, seen) {
        all.filter { (tab == "All" || (it.taxonId in seen) == (tab == "Found")) && matches(book, it.taxonId, typed) }
            .let { found ->
                when (sort) {
                    Sort.RECORDS -> found
                    Sort.NAME -> found.sortedBy { it.name.lowercase() }
                    Sort.LATIN -> found.sortedBy { it.scientificName }
                }
            }
    }
    val common = book.common(place.taxonId)
    val count = "${all.count { it.taxonId in seen }} of ${all.size} found"

    Column(Modifier.fillMaxSize().background(Color.White)) {
        Head(
            colour = Look.group(group),
            title = AnnotatedString(common ?: family.scientificName),
            line = AnnotatedString(if (common != null) "${family.scientificName} · $count" else count),
            onBack = onBack,
            crumbs = listOf(
                "All life" to onHome,
                (section?.label ?: group) to { go(Place.Branch(group, section?.key)) },
            ),
        )
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 40.dp)) {
            if (all.size > 12 || filter.isNotEmpty()) item(key = "filter") {
                SearchBox(filter, { filter = it }, "Find in this family", Modifier.padding(16.dp, 12.dp, 16.dp, 0.dp))
            }
            item(key = "tabs") {
                Choose(listOf("All", "Found", "Missing"), tab, { tab = it }, Modifier.padding(16.dp, 12.dp, 16.dp, 4.dp))
            }
            item(key = "sort") {
                if (all.size > 6) Box(Modifier.padding(start = 8.dp)) {
                    Row(
                        Modifier.clickable(role = Role.Button, onClickLabel = "Change the order") { sorting = true }
                            .heightIn(min = 48.dp).padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("${sort.label} first".takeIf { sort == Sort.RECORDS } ?: "By ${sort.label.lowercase()}", style = MaterialTheme.typography.bodySmall)
                        Icon(Icons.Filled.KeyboardArrowDown, contentDescription = null, Modifier.size(20.dp))
                    }
                    DropdownMenu(sorting, { sorting = false }) {
                        Sort.entries.forEach {
                            DropdownMenuItem({ Text(it.label) }, { sort = it; sorting = false })
                        }
                    }
                } else Spacer(Modifier.height(8.dp))
            }
            if (typed.isEmpty() && tab != "Missing") items(broad, key = { "r${it.id}" }) { record ->
                SightingLine(book, record, note = "Species still open") { go(Place.Sighting(record.id)) }
            }
            items(rows, key = { it.taxonId }) {
                TaxonLine(book, it.taxonId, it.taxonId in seen, yours[it.taxonId]) { go(Place.Species(it.taxonId)) }
            }
            if (rows.isEmpty() && (broad.isEmpty() || tab == "Missing")) item {
                Text(
                    when {
                        typed.isNotEmpty() -> "Nothing here matches that."
                        tab == "Found" -> "Nothing found here yet."
                        else -> "You have found them all."
                    },
                    color = Look.Soft, modifier = Modifier.padding(16.dp),
                )
            }
        }
    }
}
