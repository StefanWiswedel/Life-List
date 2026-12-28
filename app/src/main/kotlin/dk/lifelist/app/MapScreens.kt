package dk.lifelist.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dk.lifelist.core.Atlas
import dk.lifelist.core.Camera
import dk.lifelist.core.Record
import dk.lifelist.core.Spot
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

val Record.spot: Spot? get() = latitude?.let { lat -> longitude?.let { Spot(lat, it) } }

/** The licence asks for this on the map itself. */
@Composable
private fun BoxScope.Credit(modifier: Modifier = Modifier) = Text(
    "© OpenStreetMap", fontSize = 11.sp, color = Look.Soft,
    modifier = modifier.align(Alignment.BottomStart).background(Color.White.copy(alpha = 0.8f)).padding(6.dp, 2.dp),
)

@Composable
private fun BoxScope.NoMap() = Text("The map is not downloaded.", color = Look.Soft, modifier = Modifier.align(Alignment.Center))

/** Everything on the list, where it was. */
@Composable
fun MapScreen(book: Book, records: List<Record>, files: MapFiles?, go: (Place) -> Unit, onBack: () -> Unit) {
    val placed = remember(records) { records.filter { it.spot != null } }
    val lost = remember(records) { records.filter { it.spot == null }.sortedByDescending { it.observedAt } }
    val pins = remember(placed, book) { placed.map { Pin(it.id, it.spot!!, book.colour(it.taxonId).toArgb()) } }
    // Kept, so coming back from a sighting is coming back to the same view.
    var at by rememberSaveable { mutableStateOf<List<Double>?>(null) }
    var chosen by rememberSaveable { mutableStateOf(emptyList<String>()) }
    var journey by remember { mutableStateOf<Journey?>(null) }
    val open = remember(chosen, records) { records.filter { it.id in chosen }.sortedByDescending { it.observedAt } }
    BackHandler(open.isNotEmpty()) { chosen = emptyList() }

    Column(Modifier.fillMaxSize().background(Color.White)) {
        Top("Map", onBack) {
            Quiet("${placed.size} ${if (placed.size == 1) "sighting" else "sightings"}", Modifier.padding(end = 16.dp))
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().background(Look.Sunk).clipToBounds()) {
            val wide = maxWidth.value.toDouble()
            val tall = maxHeight.value.toDouble()
            if (files == null) NoMap() else {
                val start = remember { at?.let { Camera(it[0], it[1], it[2]) } ?: Atlas.fit(placed.mapNotNull { it.spot }, wide, tall) }
                MapEngine.draw(
                    MapScene(
                        files, start, pins, journey,
                        onRest = { at = listOf(it.latitude, it.longitude, it.zoom) },
                        onPress = { ids ->
                            val spots = placed.filter { it.id in ids }.mapNotNull { it.spot }
                            val zoom = at?.get(2) ?: start.zoom
                            if (spots.size > 1 && !Atlas.together(spots, zoom)) {
                                chosen = emptyList()
                                val near = Atlas.fit(spots, wide, tall)
                                // Always some way closer, or a press would seem to do nothing.
                                journey = Journey(near.copy(zoom = maxOf(near.zoom, zoom + 1)), (journey?.turn ?: 0) + 1)
                            } else chosen = ids
                        },
                    ),
                    Modifier.fillMaxSize(),
                )
                // Nothing below the map means it runs under the phone's own buttons.
                Credit(if (open.isEmpty() && lost.isEmpty()) Modifier.navigationBarsPadding() else Modifier)
            }
        }
        if (open.isNotEmpty()) LazyColumn(Modifier.heightIn(max = 290.dp).navigationBarsPadding()) {
            items(open, key = { it.id }) { SightingLine(book, it) { go(Place.Sighting(it.id)) } }
        } else if (lost.isNotEmpty()) Actions {
            Press("${lost.size} without a location", { chosen = lost.map { it.id } }, Modifier.fillMaxWidth(), small = true)
        }
    }
}

/**
 * Where one sighting was: slide the map under the pin, or look a place up by name.
 *
 * One box is both the name of the place and the search for it, because they are the same words.
 */
@Composable
fun SpotScreen(
    record: Record,
    files: MapFiles?,
    /** Where to open the map for a sighting that has no place yet. */
    around: Spot?,
    describe: suspend (Spot) -> String?,
    find: suspend (String) -> Spot?,
    /** Null when the app may not ask. */
    here: (suspend () -> Spot?)?,
    /** [Spot] null when only the name changed. */
    onSave: (Spot?, String?) -> Unit,
    onRemove: () -> Unit,
    onBack: () -> Unit,
) {
    val start = remember {
        record.spot?.let { Camera(it.latitude, it.longitude, Atlas.NEAR) }
            ?: around?.let { Camera(it.latitude, it.longitude, 10.0) } ?: Atlas.DENMARK
    }
    var name by rememberSaveable { mutableStateOf(record.place.orEmpty()) }
    /** The words are theirs, and are not written over when the map moves. */
    var typed by rememberSaveable { mutableStateOf(false) }
    var at by remember { mutableStateOf(start) }
    var journey by remember { mutableStateOf<Journey?>(null) }
    var turn by remember { mutableIntStateOf(0) }
    var trouble by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val moved = Atlas.moved(start, at)

    fun travel(to: Spot) { turn++; journey = Journey(Camera(to.latitude, to.longitude, Atlas.NEAR), turn) }
    fun search() {
        if (name.isBlank()) return
        focus.clearFocus()
        scope.launch {
            val found = find(name.trim())
            trouble = if (found == null) "Not found" else null
            found?.let(::travel)
        }
    }
    LaunchedEffect(at) {
        if (!moved || typed) return@LaunchedEffect
        // The old name belongs to the old spot, and must not be saved with the new one.
        name = ""
        delay(500)
        describe(at.spot)?.let { if (!typed) name = it }
    }

    Column(Modifier.fillMaxSize().background(Color.White).imePadding()) {
        Top("Where was it?", onBack) {
            if (record.spot != null || record.place != null) Press("Remove", onRemove, Modifier.padding(end = 12.dp), small = true)
        }
        OutlinedTextField(
            name, { name = it; typed = it.isNotEmpty(); trouble = null },
            label = { Text("Place") }, singleLine = true,
            supportingText = trouble?.let { { Text(it) } }, isError = trouble != null,
            trailingIcon = {
                if (files != null) IconButton(::search) { Icon(Icons.Filled.Search, contentDescription = "Find this place on the map") }
            },
            keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = if (files != null) ImeAction.Search else ImeAction.Done),
            keyboardActions = KeyboardActions(onSearch = { search() }, onDone = { focus.clearFocus() }),
            modifier = Modifier.fillMaxWidth().padding(16.dp, 0.dp, 16.dp, 12.dp),
        )
        Box(Modifier.weight(1f).fillMaxWidth().background(Look.Sunk).clipToBounds()) {
            if (files == null) NoMap() else {
                MapEngine.draw(MapScene(files, start, journey = journey, onRest = { at = it }), Modifier.fillMaxSize())
                Icon(
                    Icons.Filled.Place, contentDescription = null,
                    // Pale until it means something. Its point, not its middle, is the spot.
                    tint = if (record.spot != null || moved) Look.Bad else Look.Soft.copy(alpha = 0.6f),
                    modifier = Modifier.align(Alignment.Center).size(48.dp).offset(y = (-20).dp),
                )
                here?.let { ask ->
                    IconButton(
                        { scope.launch { val spot = ask(); if (spot == null) trouble = "No position from the phone" else { typed = false; travel(spot) } } },
                        Modifier.align(Alignment.BottomEnd).padding(12.dp).clip(androidx.compose.foundation.shape.CircleShape).background(Color.White),
                    ) { Icon(Icons.Filled.MyLocation, contentDescription = "Where I am now") }
                }
                Credit()
            }
        }
        HorizontalDivider(color = Look.Line)
        Actions {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Press(
                    "Save", { onSave(at.spot.takeIf { moved }, name.trim().ifBlank { null }) }, Modifier.weight(1f),
                    main = true, enabled = moved || name.trim() != record.place.orEmpty(),
                )
            }
        }
    }
}
