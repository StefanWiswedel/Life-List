package dk.lifelist.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dk.lifelist.core.Determiner
import dk.lifelist.core.LocationSource
import dk.lifelist.core.ROOT_ID
import dk.lifelist.core.Record
import dk.lifelist.core.unaided
import java.util.Calendar
import java.util.TimeZone
import kotlinx.coroutines.delay

/**
 * One sighting, on the list or still waiting to be.
 *
 * Nothing on this page has a Save button. When, where and what you noted are written as they
 * change, and the determination keeps what the app said beside what you did.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SightingScreen(
    book: Book,
    record: Record,
    /** Not on the list yet. */
    draft: Boolean,
    suggestion: Suggestion?,
    /** The clean recording of what this is said to be, if the app has one. */
    referenceClip: String?,
    playing: String?,
    onPlay: (String) -> Unit,
    onOpenPhoto: (Viewing) -> Unit,
    onEdit: ((Record) -> Record) -> Unit,
    onUseSuggestion: () -> Unit,
    onDismissSuggestion: () -> Unit,
    onKeep: () -> Unit,
    onCamera: () -> Unit,
    onGallery: () -> Unit,
    onSound: () -> Unit,
    onRemovePhoto: (String) -> Unit,
    onSplit: () -> Unit,
    onDelete: () -> Unit,
    go: (Place) -> Unit,
    onBack: () -> Unit,
) {
    val id = record.taxonId
    val species = book.isSpecies(id)
    val possible = remember(book, id) { if (species) emptyList() else book.tree.possible(book.taxonomy, id, 12) }
    var adding by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    val pictures = LocalPictures.current

    Column(Modifier.fillMaxSize().background(Color.White).imePadding()) {
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().heightIn(min = 56.dp).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Back(onBack)
            Quiet(
                if (draft) "Not on your list yet" else "Changes save by themselves",
                Modifier.weight(1f), 
            )
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, contentDescription = "More") }
                DropdownMenu(menu, { menu = false }) {
                    if (species) DropdownMenuItem({ Text("About ${book.title(id)}") }, { menu = false; go(Place.Species(id)) })
                    if (record.photoPaths.size > 1) {
                        DropdownMenuItem({ Text("Move the last photo to a new sighting") }, { menu = false; onSplit() })
                    }
                    DropdownMenuItem(
                        { Text(if (draft) "Discard" else "Delete this sighting", color = Look.Bad) },
                        { menu = false; onDelete() },
                    )
                }
            }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            if (record.photoPaths.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    itemsIndexed(record.photoPaths, key = { _, path -> path }) { index, path ->
                        val alone = record.photoPaths.size == 1
                        Box(if (alone) Modifier.fillParentMaxWidth() else Modifier.fillParentMaxWidth(0.88f)) {
                            BigPicture(
                                rememberPicture(path, 900), "Your photo ${index + 1}",
                                if (alone) "Your photo" else "Your photo, ${index + 1} of ${record.photoPaths.size}",
                                250.dp,
                            ) { onOpenPhoto(Viewing.Stored(path)) }
                            Press("Remove", { onRemovePhoto(path) }, Modifier.align(Alignment.TopEnd).padding(10.dp), small = true)
                        }
                    }
                }
            } else if (pictures.has(id)) {
                Box(Modifier.padding(16.dp, 0.dp, 16.dp, 12.dp).border(1.5.dp, Look.Edge, MaterialTheme.shapes.small).padding(4.dp)) {
                    BigPicture(
                        rememberPicture(id, 700), "Reference photo",
                        "Reference photo by ${pictures.credit(id)?.credit}. None of yours yet", 180.dp,
                    )
                }
            }

            Column(Modifier.fillMaxWidth().background(if (draft) Look.Unsure else book.colour(id)).padding(16.dp, 14.dp, 16.dp, 16.dp)) {
                val common = book.common(id)
                Text(
                    buildAnnotatedString {
                        if (draft && id != ROOT_ID && record.determinedBy == Determiner.MODEL) append("Might be ")
                        append(common?.let { AnnotatedString(it) } ?: if (id == ROOT_ID) AnnotatedString("Not named yet") else book.latin(id))
                    },
                    style = MaterialTheme.typography.headlineMedium, color = Color.White,
                    modifier = Modifier.semantics { heading() },
                )
                if (common != null) Text(book.latin(id), fontSize = 19.sp, color = Color.White)
                Text(
                    said(book, record, draft), style = MaterialTheme.typography.bodySmall, color = Color.White,
                    modifier = Modifier.padding(top = 7.dp),
                )
            }

            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                suggestion?.let { offer ->
                    Note(colour = Look.Note) {
                        Text(buildAnnotatedString {
                            pushStyle(androidx.compose.ui.text.SpanStyle(fontWeight = FontWeight.SemiBold))
                            append("The new ${if (offer.heard) "sound" else "photo"} points to ${offer.name}"); pop()
                            append(", ${offer.percent} sure.")
                        })
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Press("Use this", onUseSuggestion, Modifier.weight(1f), main = true, small = true)
                            Press("Keep mine", onDismissSuggestion, Modifier.weight(1f), small = true)
                        }
                    }
                }
                if (!draft) {
                    if (possible.isNotEmpty()) {
                        Press(
                            "Work out the species",
                            {
                                if (record.photoPaths.isNotEmpty() && book.rank(id) == "genus") {
                                    go(Place.Compare(record.id, possible.first().taxonId))
                                } else go(Place.Find(Why.Rename(record.id)))
                            },
                            Modifier.fillMaxWidth(), main = true,
                        )
                    }
                    Press("Add photo or sound", { adding = true }, Modifier.fillMaxWidth(), main = possible.isEmpty())
                }
                if (record.clipPath != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PlayButton("What you heard", playing == record.clipPath, Modifier.weight(1f)) { onPlay(record.clipPath!!) }
                        referenceClip?.let { clip ->
                            PlayButton("Reference", playing == clip, Modifier.weight(1f)) { onPlay(clip) }
                        }
                    }
                }
                WhenAndWhere(record, onEdit)
                Saved("Notes", record.notes.orEmpty(), "Behaviour, plant it was on, who you were with", record.id) { text ->
                    onEdit { it.copy(notes = text.trim().ifBlank { null }) }
                }
                if (record.reason != null || record.refinedFrom != null) {
                    Saved("What settled it", record.reason.orEmpty(), "Three small dots on the face", "r${record.id}") { text ->
                        onEdit { it.copy(reason = text.trim().ifBlank { null }) }
                    }
                }
                if (!draft) {
                    Press("Change identification", { go(Place.Find(Why.Rename(record.id))) }, Modifier.fillMaxWidth())
                    if (species) Press("About ${book.title(id)}", { go(Place.Species(id)) }, Modifier.fillMaxWidth())
                }
                Spacer(Modifier.height(20.dp))
            }
        }
        if (draft) Actions {
            if (id != ROOT_ID) {
                Press("Keep as ${book.title(id)}", onKeep, Modifier.fillMaxWidth(), main = true)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Press("Name it", { go(Place.Find(Why.Rename(record.id))) }, Modifier.weight(1f), main = id == ROOT_ID, small = true)
                Press("Discard", onDelete, Modifier.weight(1f), small = true)
            }
        }
    }

    if (adding) ModalBottomSheet({ adding = false }, sheetState = rememberModalBottomSheetState(true)) {
        Column(Modifier.padding(16.dp, 0.dp, 16.dp, 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Heading("Add to this sighting")
            if (record.photoPaths.size < MAX_PHOTOS) {
                Press("Take a photo", { adding = false; onCamera() }, Modifier.fillMaxWidth(), icon = Icons.Filled.PhotoCamera)
                Press("Choose from gallery", { adding = false; onGallery() }, Modifier.fillMaxWidth(), icon = Icons.Filled.PhotoLibrary)
            } else Text("It has $MAX_PHOTOS photos, which is as many as one can hold.")
            if (record.clipPath == null) {
                Press("Record its sound", { adding = false; onSound() }, Modifier.fillMaxWidth(), icon = Icons.Filled.GraphicEq)
            } else Quiet("It already has a recording. One is as many as a sighting can hold for now.")
        }
    }
}

/** One line on who decided this, and what the other one thought. */
private fun said(book: Book, record: Record, draft: Boolean): String {
    val percent = record.confidence?.let { "${Math.round(it * 100)}%" }
    val open = if (!draft && !book.isSpecies(record.taxonId)) "Species still open. " else ""
    return when {
        record.taxonId == ROOT_ID -> "The app was not sure enough to say."
        draft && percent != null && record.determinedBy == Determiner.MODEL ->
            "The app is $percent sure" + (if (record.threshold > 0) ", and needs ${Math.round(record.threshold * 100)}%." else ".")
        record.unaided -> "${open}You named it."
        record.determinedBy == Determiner.USER -> open + "You named it." +
            (record.refinedFrom?.let { from -> " The app said ${book.title(from)}${percent?.let { ", $it sure" } ?: ""}." }
                ?: percent?.let { " The app was $it sure." } ?: "")
        else -> open + (percent?.let { "The app was $it sure." } ?: "Named by the app.")
    }
}

@Composable
private fun Fact(label: String, value: String, note: String?, action: String, onClick: () -> Unit) {
    Column {
        Row(
            Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = "$action $label", onClick = onClick)
                .heightIn(min = 56.dp).padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, color = Look.Soft, modifier = Modifier.width(74.dp))
            Column(Modifier.weight(1f)) { Text(value); note?.let { Quiet(it) } }
            Text(action, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(start = 8.dp))
        }
        HorizontalDivider(color = Look.Line)
    }
}

/** When and where, each a tap from being right. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WhenAndWhere(record: Record, onEdit: ((Record) -> Record) -> Unit) {
    var dating by remember { mutableStateOf(false) }
    var timing by remember { mutableStateOf(false) }
    var placing by remember { mutableStateOf(false) }
    val context = LocalContext.current
    Column {
        Fact("When", "${day(record.observedAt)}, ${time(record.observedAt)}", null, "Edit") { dating = true }
        Fact(
            "Where", record.place ?: if (record.latitude != null) "Marked on the map" else "Not set",
            when (record.locationSource) {
                LocationSource.PHOTO -> "From the photo"
                LocationSource.DEVICE -> "From your phone"
                null -> null
            }, "Edit",
        ) { placing = true }
        val latitude = record.latitude
        val longitude = record.longitude
        if (latitude != null && longitude != null) {
            Press("Show on a map", { Where.openInMaps(context, latitude, longitude, record.place) }, small = true, plain = true)
        }
    }

    if (dating) {
        val state = rememberDatePickerState(
            initialSelectedDateMillis = toUtcNoon(record.observedAt),
            selectableDates = object : SelectableDates {
                // The picker speaks UTC. Half a day covers a phone that is ahead of it.
                override fun isSelectableDate(utcTimeMillis: Long) =
                    utcTimeMillis <= System.currentTimeMillis() + 12 * 3_600_000L
            },
        )
        DatePickerDialog(
            onDismissRequest = { dating = false },
            confirmButton = {
                TextButton({
                    state.selectedDateMillis?.let { chosen ->
                        onEdit { it.copy(observedAt = notLater(withDate(it.observedAt, chosen))) }
                    }
                    dating = false; timing = true
                }) { Text("Next, the time") }
            },
            dismissButton = { TextButton({ dating = false }) { Text("Cancel") } },
        ) { DatePicker(state) }
    }
    if (timing) {
        val now = remember { Calendar.getInstance().apply { timeInMillis = record.observedAt } }
        val state = rememberTimePickerState(now.get(Calendar.HOUR_OF_DAY), now.get(Calendar.MINUTE), true)
        AlertDialog(
            onDismissRequest = { timing = false },
            title = { Text("What time?") },
            text = { TimePicker(state) },
            confirmButton = {
                TextButton({
                    onEdit { it.copy(observedAt = notLater(withTime(it.observedAt, state.hour, state.minute))) }
                    timing = false
                }) { Text("Set") }
            },
            dismissButton = { TextButton({ timing = false }) { Text("Leave it") } },
        )
    }
    if (placing) {
        var text by remember { mutableStateOf(record.place.orEmpty()) }
        fun save() {
            placing = false
            if (text != record.place.orEmpty()) onEdit { it.copy(place = text.trim().ifBlank { null }) }
        }
        AlertDialog(
            onDismissRequest = ::save,
            title = { Text("Where was it?") },
            text = {
                OutlinedTextField(
                    text, { text = it }, placeholder = { Text("Amager Fælled") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = { TextButton(::save) { Text("Save") } },
        )
    }
}

/**
 * A box that saves what is in it.
 *
 * Half a second after the last letter, and again on the way out, so neither Back nor a phone
 * that rings takes a note with it.
 */
@Composable
private fun Saved(label: String, value: String, hint: String, key: String, onSave: (String) -> Unit) {
    var text by rememberSaveable(key) { mutableStateOf(value) }
    var saved by remember(key) { mutableStateOf(value) }
    val save by rememberUpdatedState { if (text != saved) { saved = text; onSave(text) } }
    LaunchedEffect(text) { delay(500); save() }
    DisposableEffect(key) { onDispose { save() } }
    OutlinedTextField(
        text, { text = it }, label = { Text(label) }, placeholder = { Text(hint, color = Look.Soft) },
        modifier = Modifier.fillMaxWidth(), minLines = 2,
    )
}

/** Nobody has seen anything tomorrow. */
private fun notLater(millis: Long) = minOf(millis, System.currentTimeMillis())

/**
 * The record's day as UTC noon.
 *
 * Noon rather than midnight: the picker works in UTC, and a midnight seeded from a zone behind
 * UTC lands on the previous day, so opening the picker on a record would show yesterday.
 */
internal fun toUtcNoon(millis: Long): Long {
    val local = Calendar.getInstance().apply { timeInMillis = millis }
    return Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
        clear()
        set(local.get(Calendar.YEAR), local.get(Calendar.MONTH), local.get(Calendar.DAY_OF_MONTH), 12, 0)
    }.timeInMillis
}

/** The day from `chosenUtc`, at the time of day `original` already had, in the phone's zone. */
internal fun withDate(original: Long, chosenUtc: Long): Long {
    val chosen = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = chosenUtc }
    return Calendar.getInstance().apply {
        timeInMillis = original
        set(chosen.get(Calendar.YEAR), chosen.get(Calendar.MONTH), chosen.get(Calendar.DAY_OF_MONTH))
    }.timeInMillis
}

internal fun withTime(original: Long, hour: Int, minute: Int): Long =
    Calendar.getInstance().apply {
        timeInMillis = original
        set(Calendar.HOUR_OF_DAY, hour); set(Calendar.MINUTE, minute)
    }.timeInMillis
