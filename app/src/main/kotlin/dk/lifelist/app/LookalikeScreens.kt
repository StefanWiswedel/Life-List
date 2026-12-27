package dk.lifelist.app

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dk.lifelist.core.Clues
import dk.lifelist.core.Outline
import dk.lifelist.core.SizeStep
import dk.lifelist.core.UNGROUPED
import java.time.Instant
import java.time.Month
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

private enum class Step { GROUP, SHAPE, SIZE, PHOTOS }

private const val TILES = 60

fun monthOf(time: Long): Int = Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()).monthValue

private fun monthName(month: Int?) =
    month?.let { Month.of(it).getDisplayName(TextStyle.FULL, Locale.ENGLISH) } ?: "Any month"

/**
 * For somebody with a picture in their head and no name to type.
 *
 * Shape, then size, then photographs, likeliest first for the time of year. Every answer moves
 * photographs up or down and none takes one away (see [Clues]), and every question can be
 * skipped, because "not sure" is most of what people know about a bird that has just left.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LookalikesScreen(
    book: Book,
    note: String,
    /** Already known, when it is asked from the page about birds. */
    startWith: String?,
    /** 1 to 12: when it was seen. */
    month: Int,
    onKeep: (taxonId: Int, note: String?) -> Unit,
    onBack: () -> Unit,
) {
    var group by rememberSaveable { mutableStateOf(startWith) }
    var shapes by rememberSaveable { mutableStateOf(emptyList<String>()) }
    var size by rememberSaveable { mutableStateOf<Int?>(null) }
    var around by rememberSaveable { mutableStateOf<Int?>(month) }
    var section by rememberSaveable { mutableStateOf<String?>(null) }

    fun begin(group: String) = if (book.clues.outlinesFor(group).isEmpty()) Step.PHOTOS else Step.SHAPE
    var step by rememberSaveable { mutableStateOf(startWith?.let(::begin) ?: Step.GROUP) }

    fun back() {
        val chosen = group
        when {
            step == Step.GROUP || chosen == null || (startWith != null && step == begin(chosen)) -> onBack()
            step == begin(chosen) -> {
                step = Step.GROUP; group = null; shapes = emptyList(); size = null; section = null
            }
            else -> step = if (step == Step.PHOTOS) Step.SIZE else Step.SHAPE
        }
    }
    BackHandler { back() }

    when (step) {
        Step.GROUP -> {
            val faces = remember(book) { faces(book) }
            Column(Modifier.fillMaxSize().background(Color.White)) {
                Top("What kind of thing was it?", ::back)
                LazyColumn(Modifier.weight(1f)) {
                    items(book.tree.order, key = { it }) {
                        Drawer(if (it == UNGROUPED) "Something else" else it, null, faces[it]) {
                            group = it; step = begin(it)
                        }
                    }
                    item { Spacer(Modifier.navigationBarsPadding()) }
                }
            }
        }

        Step.SHAPE -> Shapes(book.clues.outlinesFor(group!!), shapes, { shapes = it }, { step = Step.SIZE }, ::back)

        Step.SIZE -> Sizes(group!!, book.clues.sizesFor(group!!), size, { size = it; step = Step.PHOTOS }, ::back)

        Step.PHOTOS -> Photos(
            book, group!!, shapes, size, around, section, note.takeIf { it.isNotBlank() },
            onShape = { step = Step.SHAPE }, onSize = { step = Step.SIZE },
            onMonth = { around = it }, onSection = { section = it }, onKeep = onKeep, onBack = ::back,
        )
    }
}

// -- shape -----------------------------------------------------------------------------------

private val drawn = HashMap<String, ImageBitmap?>()

/** A silhouette. Only its shape is in the file, so it takes any colour. */
@Composable
private fun Silhouette(key: String, modifier: Modifier = Modifier, tint: Color = Look.Ink) {
    val context = LocalContext.current
    val image = remember(key) {
        drawn.getOrPut(key) {
            runCatching {
                context.assets.open("outlines/$key.png").use { BitmapFactory.decodeStream(it) }.asImageBitmap()
            }.getOrNull()
        }
    } ?: return
    Image(image, contentDescription = null, modifier, contentScale = ContentScale.Fit, colorFilter = ColorFilter.tint(tint))
}

@Composable
private fun Shapes(
    outlines: List<Outline>,
    chosen: List<String>,
    onChoose: (List<String>) -> Unit,
    onNext: () -> Unit,
    onBack: () -> Unit,
) {
    Column(Modifier.fillMaxSize().background(Color.White)) {
        Top("Which shape is it like?", onBack)
        LazyVerticalGrid(
            GridCells.Adaptive(108.dp), Modifier.weight(1f),
            contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 20.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) { Quiet("Go by shape, not colour. Choose two if you are torn.") }
            outlines.groupBy { it.heading }.forEach { (heading, inside) ->
                if (heading.isNotEmpty()) item(key = heading, span = { GridItemSpan(maxLineSpan) }) {
                    Heading(heading, Modifier.padding(top = 12.dp))
                }
                items(inside, key = { it.key }) { outline ->
                    val on = outline.key in chosen
                    Column(
                        Modifier
                            .clip(MaterialTheme.shapes.medium)
                            .background(if (on) Look.Note else Look.Sunk)
                            .border(if (on) 2.dp else 0.dp, if (on) Look.Ink else Color.Transparent, MaterialTheme.shapes.medium)
                            .toggleable(on, role = Role.Checkbox) {
                                // The oldest of three goes: a third choice is a change of mind.
                                onChoose(if (on) chosen - outline.key else (chosen + outline.key).takeLast(2))
                            }
                            .heightIn(min = 158.dp)
                            .padding(8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Silhouette(outline.key, Modifier.fillMaxWidth().height(74.dp).padding(4.dp))
                        Spacer(Modifier.height(6.dp))
                        Text(
                            outline.label, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 17.sp,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        )
                        if (outline.hint.isNotEmpty()) Text(
                            outline.hint, fontSize = 13.sp, lineHeight = 16.sp, color = Look.Soft,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        )
                    }
                }
            }
            item(key = "credit", span = { GridItemSpan(maxLineSpan) }) {
                Quiet(
                    "Outlines from PhyloPic, by " + outlines.map { it.credit }.filter { it.isNotBlank() }.distinct().joinToString(", ") + ".",
                    Modifier.padding(top = 16.dp),
                )
            }
        }
        Actions {
            if (chosen.isEmpty()) Press("Not sure, skip this", onNext, Modifier.fillMaxWidth())
            else Press("Next", onNext, Modifier.fillMaxWidth(), main = true)
        }
    }
}

// -- size ------------------------------------------------------------------------------------

/** What stands for each size of bird, and how tall to draw it. */
private val BIRDS = listOf("creeper" to 22, "finch" to 32, "thrush" to 46, "crow" to 70, "duck" to 80, "goose" to 112)

@Composable
private fun Sizes(group: String, steps: List<SizeStep>, chosen: Int?, onChoose: (Int?) -> Unit, onBack: () -> Unit) {
    val metrics = LocalContext.current.resources.displayMetrics
    val density = LocalDensity.current
    Column(Modifier.fillMaxSize().background(Color.White)) {
        Top("About how big?", onBack)
        LazyColumn(Modifier.weight(1f)) {
            if (group != "Birds") item {
                Quiet(
                    "The bars are drawn at real size. Body only, without legs, wings or antennae.",
                    Modifier.padding(16.dp, 0.dp, 16.dp, 12.dp),
                )
            }
            items(steps.size, key = { it }) { at ->
                Column(
                    Modifier.fillMaxWidth()
                        .background(if (at == chosen) Look.Note else Color.White)
                        .clickable(role = Role.Button) { onChoose(at) },
                ) {
                    Row(
                        Modifier.heightIn(min = 72.dp).padding(16.dp, 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (group == "Birds") {
                            val (key, tall) = BIRDS[at]
                            Box(Modifier.width(140.dp), contentAlignment = Alignment.Center) { Silhouette(key, Modifier.height(tall.dp)) }
                            Spacer(Modifier.width(16.dp))
                            Text(steps[at].label, fontWeight = FontWeight.SemiBold)
                        } else Column {
                            Text(steps[at].label, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.height(8.dp))
                            // The screen's real dots per inch, or a millimetre is only roughly one.
                            val long: Dp = with(density) { (steps[at].about / 25.4f * metrics.xdpi).toDp() }
                            Box(Modifier.width(long).height(9.dp).background(Look.Ink))
                        }
                    }
                    HorizontalDivider(color = Look.Line)
                }
            }
        }
        Actions { Press("Not sure, skip this", { onChoose(null) }, Modifier.fillMaxWidth()) }
    }
}

// -- photographs -----------------------------------------------------------------------------

/** An answer already given, which is also the way to change it. */
@Composable
private fun Answer(text: String, shape: String? = null, menu: Boolean = false, onClick: () -> Unit) {
    Row(
        Modifier.clip(MaterialTheme.shapes.large).background(Look.Sunk)
            .clickable(role = Role.Button, onClickLabel = "Change", onClick = onClick)
            .heightIn(min = 48.dp).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        shape?.let { Silhouette(it, Modifier.size(30.dp)); Spacer(Modifier.width(8.dp)) }
        Text(text, style = MaterialTheme.typography.labelLarge, fontSize = 15.sp)
        if (menu) Icon(Icons.Filled.KeyboardArrowDown, contentDescription = null, Modifier.size(20.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Photos(
    book: Book,
    group: String,
    shapes: List<String>,
    size: Int?,
    month: Int?,
    section: String?,
    typed: String?,
    onShape: () -> Unit,
    onSize: () -> Unit,
    onMonth: (Int?) -> Unit,
    onSection: (String?) -> Unit,
    onKeep: (Int, String?) -> Unit,
    onBack: () -> Unit,
) {
    val pictures = LocalPictures.current
    val outlines = remember(book, group) { book.clues.outlinesFor(group) }
    val sizes = remember(book, group) { book.clues.sizesFor(group) }
    val picked = outlines.filter { it.key in shapes }
    var many by rememberSaveable { mutableStateOf(TILES) }
    var asking by remember { mutableStateOf<Int?>(null) }
    var choosing by remember { mutableStateOf(false) }

    val ranked = remember(book, group, section, shapes, size, month) {
        book.clues.rank(
            group, Clues.Seen(shapes.toSet(), size, month), book.tree.species(book.tree.branch(group, section)),
        ) { book.tree.familyOf(it.taxonId)?.scientificName }
    }
    val broad = remember(book, group, shapes) { book.holding(group, shapes.toSet()) }
    val name = when {
        broad == Book.ANIMAL -> "an animal"
        broad == groupTaxon(book, group) -> group.lowercase()
        else -> book.title(broad).lowercase()
    }
    // What they were sure of is worth more next month than the word "Birds".
    val noted = typed ?: listOfNotNull(
        picked.joinToString(" or ") { it.label.lowercase() }.takeIf { it.isNotEmpty() }?.let { "shape like $it" },
        size?.let { "size about ${sizes[it].label.lowercase()}" },
    ).joinToString(", ").replaceFirstChar { it.uppercase() }.takeIf { it.isNotEmpty() }

    Column(Modifier.fillMaxSize().background(Color.White)) {
        Top("Does one of these look right?", onBack)
        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(16.dp, 0.dp, 16.dp, 10.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (outlines.isNotEmpty()) Answer(
                picked.joinToString(" or ") { it.label }.ifEmpty { "Any shape" }, picked.firstOrNull()?.key, onClick = onShape,
            )
            if (sizes.isNotEmpty()) Answer(size?.let { sizes[it].label } ?: "Any size", onClick = onSize)
            Box {
                Answer(monthName(month), menu = true) { choosing = true }
                DropdownMenu(choosing, { choosing = false }) {
                    (listOf<Int?>(null) + (1..12)).forEach {
                        DropdownMenuItem({ Text(monthName(it)) }, { onMonth(it); choosing = false })
                    }
                }
            }
        }
        val sections = if (outlines.isEmpty()) book.tree.sections(group) else emptyList()
        if (sections.isNotEmpty()) Choose(
            listOf("All") + sections.map { it.section!!.label }, section ?: "All",
            { s -> onSection(s.takeIf { it != "All" }) }, Modifier.padding(16.dp, 0.dp, 16.dp, 10.dp),
        )
        LazyVerticalGrid(
            GridCells.Adaptive(150.dp), Modifier.weight(1f),
            contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 20.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Quiet(if (month == null) "Most recorded in Denmark first." else "Likeliest in Denmark in ${monthName(month)} first.")
            }
            items(ranked.take(many), key = { it.taxonId }) { species ->
                Column(Modifier.clickable(role = Role.Button) { asking = species.taxonId }) {
                    Thumb(null, species.taxonId, 164.dp)
                    Spacer(Modifier.height(5.dp))
                    val common = book.common(species.taxonId)
                    Text(common?.let { AnnotatedString(it) } ?: book.latin(species.taxonId), fontWeight = FontWeight.SemiBold, lineHeight = 19.sp)
                    if (common != null) Text(book.latin(species.taxonId), color = Look.Soft, lineHeight = 19.sp)
                }
            }
            if (ranked.size > many) item(span = { GridItemSpan(maxLineSpan) }) {
                Press("Show more", { many += TILES }, Modifier.fillMaxWidth())
            }
        }
        Actions {
            Press(
                "Keep it as $name" + (typed?.let { ", noted “$it”" } ?: ""), { onKeep(broad, noted) },
                Modifier.fillMaxWidth(),
            )
        }
    }
    // Tapping a photograph used to be enough to file a species. A thumb slipping while scrolling
    // put a Hooded Crow on the list, so now it asks.
    asking?.let { id ->
        ModalBottomSheet(
            onDismissRequest = { asking = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (pictures.has(id)) BigPicture(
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
