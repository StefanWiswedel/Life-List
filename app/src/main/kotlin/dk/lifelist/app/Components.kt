package dk.lifelist.app

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dk.lifelist.core.NameRun
import dk.lifelist.core.ROOT_ID
import dk.lifelist.core.Record
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// -- names --------------------------------------------------------------------------------

/**
 * §1.2 typography: a name is set in the italic serif, and `sp.`, `agg.` and everything above
 * genus stay in the upright face. Carried in the text itself, so no screen can forget it.
 */
fun List<NameRun>.annotated(): AnnotatedString = buildAnnotatedString {
    this@annotated.forEachIndexed { index, run ->
        if (index > 0) append(" ")
        if (run.italic) {
            withStyle(SpanStyle(fontFamily = Serif, fontStyle = FontStyle.Italic, fontSize = 1.06.em())) {
                append(run.text)
            }
        } else append(run.text)
    }
}

private fun Double.em() = androidx.compose.ui.unit.TextUnit(toFloat(), androidx.compose.ui.unit.TextUnitType.Em)

/** 8912 reads as a serial number; 8,912 reads as a number of species. */
fun thousands(n: Int): String = "%,d".format(java.util.Locale.UK, n)

// -- pictures -----------------------------------------------------------------------------

/** A species' picture or one of yours, decoded off the main thread and shown when it lands. */
@Composable
fun rememberPicture(what: Any?, pixels: Int): Bitmap? {
    if (what == null) return null
    val pictures = LocalPictures.current
    val picture by produceState(pictures.ready(what, pixels), what, pixels, pictures) {
        if (value == null || pictures.ready(what, pixels) == null) {
            value = withContext(Dispatchers.IO) { pictures.load(what, pixels) }
        }
    }
    return picture
}

/**
 * A square picture. Framed when it is not yours.
 *
 * A reference photograph passed off as your own would quietly turn a life list into a field
 * guide, so every one of them wears the same thin frame wherever it appears.
 */
@Composable
fun Thumb(
    yours: String?,
    taxonId: Int,
    size: Dp,
    modifier: Modifier = Modifier,
    empty: String = "No photo",
) {
    val pictures = LocalPictures.current
    val reference = yours == null && pictures.has(taxonId)
    val shape = MaterialTheme.shapes.small
    val picture = rememberPicture(yours ?: taxonId.takeIf { reference }, (size.value * 2.6f).toInt())
    Box(
        modifier
            .size(size)
            .clip(shape)
            .background(if (reference) Color.White else Look.Sunk)
            .then(if (reference) Modifier.border(1.5.dp, Look.Edge, shape).padding(3.5.dp) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        if (picture != null) {
            Image(
                picture.asImageBitmap(), contentDescription = null,
                modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(if (reference) 3.dp else 0.dp)),
                contentScale = ContentScale.Crop,
            )
        } else if (yours == null && !reference) {
            Text(
                empty, style = MaterialTheme.typography.labelSmall, color = Look.Soft,
                fontSize = 12.sp, lineHeight = 14.sp, textAlign = TextAlign.Center,
                modifier = Modifier.padding(4.dp),
            )
        }
    }
}

/** The tag on a big picture: whose it is. iNaturalist's licences require the name. */
@Composable
fun Tag(text: String, modifier: Modifier = Modifier) {
    Text(
        text, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold,
        modifier = modifier
            .padding(12.dp)
            .background(Color.White, RoundedCornerShape(5.dp))
            .padding(horizontal = 9.dp, vertical = 4.dp),
    )
}

@Composable
fun BigPicture(
    bitmap: Bitmap?,
    description: String,
    tag: String?,
    height: Dp,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    Box(
        modifier
            .fillMaxWidth()
            .height(height)
            .background(Look.Sunk)
            .then(if (onClick != null) Modifier.clickable(onClickLabel = "See it larger", onClick = onClick) else Modifier)
    ) {
        bitmap?.let {
            Image(
                it.asImageBitmap(), contentDescription = description,
                modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop,
            )
        }
        tag?.let { Tag(it, Modifier.align(Alignment.BottomStart)) }
    }
}

// -- things to press ----------------------------------------------------------------------

@Composable
fun Press(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    main: Boolean = false,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    small: Boolean = false,
    plain: Boolean = false,
) {
    val ground = if (main) Look.Ink else Color.White
    val ink = if (main) Color.White else Look.Ink
    Surface(
        onClick = onClick, enabled = enabled,
        shape = MaterialTheme.shapes.large,
        color = if (enabled) ground else Look.Sunk,
        contentColor = if (enabled) ink else Look.Soft,
        border = if (main || plain || !enabled) null else BorderStroke(1.5.dp, Look.Edge),
        modifier = modifier.heightIn(min = if (small) 48.dp else 54.dp).semantics { role = Role.Button },
    ) {
        Row(
            Modifier.padding(horizontal = if (plain) 4.dp else if (small) 12.dp else 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        ) {
            icon?.let { Icon(it, contentDescription = null, Modifier.size(20.dp)) }
            Text(
                text,
                style = MaterialTheme.typography.labelLarge,
                fontSize = if (small) 15.sp else 16.sp,
                textAlign = TextAlign.Center,
                textDecoration = if (plain) TextDecoration.Underline else null,
            )
        }
    }
}

/** The bar at the bottom of a page: what there is to do here. */
@Composable
fun Actions(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth().background(Color.White)) {
        HorizontalDivider(color = Look.Line)
        Column(
            Modifier.navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            content = content,
        )
    }
}

@Composable
fun Back(onBack: () -> Unit, close: Boolean = false) {
    IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
        Icon(
            if (close) Icons.Filled.Close else Icons.AutoMirrored.Filled.ArrowBack,
            contentDescription = if (close) "Close" else "Back",
        )
    }
}

/** The white bar on top of a page that is not one kind of life. */
@Composable
fun Top(
    title: String,
    onBack: () -> Unit,
    close: Boolean = false,
    end: @Composable RowScope.() -> Unit = {},
) {
    Row(
        Modifier.fillMaxWidth().statusBarsPadding().heightIn(min = 56.dp).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Back(onBack, close)
        Text(
            title, style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        end()
    }
}

/** The coloured top of a page, with the way up written out. */
@Composable
fun Head(
    colour: Color,
    title: AnnotatedString,
    line: AnnotatedString,
    onBack: () -> Unit,
    crumbs: List<Pair<String, () -> Unit>>,
) {
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.material3.LocalContentColor provides Color.White
    ) {
        Column(Modifier.fillMaxWidth().background(colour).statusBarsPadding().padding(bottom = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Back(onBack)
                Crumbs(crumbs)
            }
            Text(
                title, style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.padding(horizontal = 16.dp).semantics { heading() },
            )
            Text(line, modifier = Modifier.padding(horizontal = 16.dp).padding(top = 5.dp))
        }
    }
}

@Composable
fun Crumbs(crumbs: List<Pair<String, () -> Unit>>, modifier: Modifier = Modifier) {
    Row(modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
        crumbs.forEachIndexed { index, (label, go) ->
            if (index > 0) Text("›", Modifier.padding(horizontal = 7.dp))
            Box(
                Modifier.heightIn(min = 48.dp).clickable(role = Role.Button, onClick = go),
                contentAlignment = Alignment.CenterStart,
            ) {
                Text(
                    label, style = MaterialTheme.typography.bodySmall,
                    textDecoration = TextDecoration.Underline,
                )
            }
        }
    }
}

/** Pick one of a few. */
@Composable
fun Choose(options: List<String>, chosen: String, onChoose: (String) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        options.forEach { Pill(it, it == chosen) { onChoose(it) } }
    }
}

@Composable
fun Pill(label: String, on: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(CircleShape)
            .background(if (on) Look.Ink else Look.Sunk)
            .selectable(on, role = Role.Tab, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label, style = MaterialTheme.typography.labelLarge, fontSize = 15.sp,
            color = if (on) Color.White else Look.Ink,
        )
    }
}

@Composable
fun SearchBox(
    text: String,
    onText: (String) -> Unit,
    hint: String,
    modifier: Modifier = Modifier,
    keep: Boolean = false,
) {
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .background(Look.Sunk, MaterialTheme.shapes.large)
            .then(if (keep) Modifier.border(2.5.dp, Look.Ink, MaterialTheme.shapes.large) else Modifier)
            .padding(start = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.Search, contentDescription = null, Modifier.size(22.dp), tint = Look.Soft)
        Spacer(Modifier.width(10.dp))
        Box(Modifier.weight(1f).padding(vertical = 14.dp)) {
            if (text.isEmpty()) {
                Text(hint, color = Look.Soft, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            BasicTextField(
                value = text,
                onValueChange = onText,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = Look.Ink),
                cursorBrush = SolidColor(Look.Ink),
                // Autocorrect turns *Vespula* into "vestibule" as fast as it can be typed.
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.None,
                    autoCorrectEnabled = false,
                    imeAction = ImeAction.Search,
                ),
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = hint },
            )
        }
        if (text.isNotEmpty()) {
            IconButton(onClick = { onText("") }) {
                Icon(Icons.Filled.Close, contentDescription = "Clear")
            }
        }
    }
}

// -- rows ---------------------------------------------------------------------------------

@Composable
fun Line(
    title: AnnotatedString,
    modifier: Modifier = Modifier,
    strong: Boolean = true,
    second: AnnotatedString? = null,
    third: String? = null,
    start: @Composable () -> Unit = {},
    end: @Composable RowScope.() -> Unit = {},
    onClick: () -> Unit,
) {
    Column(modifier.fillMaxWidth().background(Color.White)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier
                    .weight(1f)
                    .clickable(role = Role.Button, onClick = onClick)
                    .heightIn(min = 72.dp)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(13.dp),
            ) {
                start()
                Column(Modifier.weight(1f)) {
                    Text(title, fontWeight = if (strong) FontWeight.SemiBold else FontWeight.Medium, lineHeight = 20.sp)
                    second?.let { Text(it, color = Look.Soft, lineHeight = 21.sp) }
                    third?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Look.Soft) }
                }
            }
            end()
        }
        HorizontalDivider(color = Look.Line)
    }
}

@Composable
fun Onwards() = Icon(
    Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null,
    modifier = Modifier.padding(end = 12.dp).size(22.dp),
)

/** Found. A tick, not a colour: thirteen group colours cannot also mean "yes". */
@Composable
fun FoundMark(modifier: Modifier = Modifier) {
    Box(
        modifier.size(26.dp).background(Look.Ink, CircleShape)
            .clearAndSetSemantics { contentDescription = "Found" },
        contentAlignment = Alignment.Center,
    ) { Icon(Icons.Filled.Check, contentDescription = null, Modifier.size(17.dp), tint = Color.White) }
}

/** One species, or a group of them, wherever it is listed. */
@Composable
fun TaxonLine(
    book: Book,
    taxonId: Int,
    found: Boolean,
    yours: String? = null,
    records: Boolean = true,
    note: String? = null,
    end: @Composable RowScope.() -> Unit = {},
    onClick: () -> Unit,
) {
    val species = book.isSpecies(taxonId)
    val common = book.common(taxonId)
    Line(
        title = common?.let { AnnotatedString(it) } ?: book.latin(taxonId),
        second = book.latin(taxonId).takeIf { common != null && it.text != common },
        third = note ?: book.checklist.species[taxonId]?.records?.takeIf { records }
            ?.let { "${thousands(it)} ${if (it == 1) "record" else "records"}" },
        strong = found || !species,
        start = {
            if (species) Thumb(yours, taxonId, 56.dp)
            else Box(
                Modifier.size(56.dp).background(book.colour(taxonId), MaterialTheme.shapes.small),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    book.rank(taxonId).replaceFirstChar { it.uppercase() }
                        .let { if (it == "Family" || it == "Genus") it else "Group" },
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color.White,
                )
            }
        },
        end = { if (found) FoundMark(Modifier.padding(end = 14.dp)); end() },
        onClick = onClick,
    )
}

/** A sighting, in a list of them. */
@Composable
fun SightingLine(book: Book, record: Record, title: String? = null, note: String? = null, onClick: () -> Unit) {
    Line(
        title = AnnotatedString(title ?: book.title(record.taxonId)),
        second = AnnotatedString(
            listOfNotNull(day(record.observedAt), record.place, "heard".takeIf { record.heard })
                .joinToString(", ")
        ),
        third = note,
        start = { Thumb(record.photoPath, if (record.taxonId == ROOT_ID) 0 else record.taxonId, 56.dp) },
        end = { Onwards() },
        onClick = onClick,
    )
}

@Composable
fun Heading(text: String, modifier: Modifier = Modifier) = Text(
    text, style = MaterialTheme.typography.titleMedium,
    modifier = modifier.semantics { heading() },
)

@Composable
fun Quiet(text: String, modifier: Modifier = Modifier) = Text(
    text, style = MaterialTheme.typography.bodySmall, color = Look.Soft, modifier = modifier,
)

/**
 * Something that slides up over the page.
 *
 * A sheet is a window of its own, so Android lays its film over the strip under the buttons there
 * too, whatever the page behind has asked for.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun Sheet(onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) = androidx.compose.material3.ModalBottomSheet(
    onDismiss, sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true),
) {
    val view = androidx.compose.ui.platform.LocalView.current
    androidx.compose.runtime.SideEffect {
        generateSequence(view as Any?) { (it as? android.view.View)?.parent }
            .filterIsInstance<androidx.compose.ui.window.DialogWindowProvider>().firstOrNull()?.window?.let {
                it.isNavigationBarContrastEnforced = false
                androidx.core.view.WindowCompat.getInsetsController(it, view).isAppearanceLightNavigationBars = true
            }
    }
    content()
}

/** How sure, against how sure it had to be. */
@Composable
fun Sureness(probability: Float, needed: Float?, words: String, modifier: Modifier = Modifier) {
    val percent = Math.round(probability * 100)
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("$percent%", style = MaterialTheme.typography.displaySmall)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(words, style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(7.dp))
                Box(Modifier.fillMaxWidth().height(15.dp), contentAlignment = Alignment.CenterStart) {
                    Box(Modifier.fillMaxWidth().height(7.dp).background(Look.Line, CircleShape))
                    Box(Modifier.fillMaxWidth(probability.coerceIn(0f, 1f)).height(7.dp).background(Look.Ink, CircleShape))
                    needed?.let {
                        Row(Modifier.fillMaxSize()) {
                            Spacer(Modifier.fillMaxWidth(it.coerceIn(0f, 0.98f)))
                            Box(Modifier.width(6.dp).fillMaxHeight().background(Color.White), contentAlignment = Alignment.Center) {
                                Box(Modifier.width(2.dp).fillMaxHeight().background(Look.Ink))
                            }
                        }
                    }
                }
            }
        }
        needed?.let {
            Quiet("The mark is the ${Math.round(it * 100)}% it needs before it commits.", Modifier.padding(top = 4.dp))
        }
    }
}

/** A box for something to know or to do. */
@Composable
fun Note(
    modifier: Modifier = Modifier,
    colour: Color = Look.Sunk,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .background(colour)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp),
        content = content,
    )
}

val Sides = PaddingValues(horizontal = 16.dp)

// -- dates --------------------------------------------------------------------------------

private fun format(pattern: String, millis: Long) =
    java.text.SimpleDateFormat(pattern, java.util.Locale.UK).format(java.util.Date(millis))

fun day(millis: Long): String = format("d MMM yyyy", millis)
fun time(millis: Long): String = format("HH:mm", millis)
fun month(millis: Long): String = format("MMMM yyyy", millis)
