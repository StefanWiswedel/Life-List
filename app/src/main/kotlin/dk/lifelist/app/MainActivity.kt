package dk.lifelist.app

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import dk.lifelist.core.Certainties
import dk.lifelist.core.CertaintyTable
import dk.lifelist.core.Determiner
import dk.lifelist.core.Evidence
import dk.lifelist.core.LifeList
import dk.lifelist.core.LocationSource
import dk.lifelist.core.Names
import dk.lifelist.core.Presentation
import dk.lifelist.core.Record
import dk.lifelist.core.Sections
import dk.lifelist.core.Sighting
import dk.lifelist.core.Spectrograph
import dk.lifelist.core.Spot
import dk.lifelist.core.renamed
import dk.lifelist.core.windowOverlaps
import kotlin.concurrent.thread
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        // First, so a crash during startup is still recorded.
        CrashLog.install(this)
        // Edge-to-edge is the default from targetSdk 35 whether asked for or not, so the
        // choice is only whether the app respects the insets or draws under the buttons.
        enableEdgeToEdge()
        // Every page colours the strip under the phone's own buttons itself. Left on, Android
        // lays a grey-brown film over it, which on a black bar reads as a fault.
        if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
        super.onCreate(savedInstanceState)
        setContent { LifeListTheme { App() } }
    }

    /**
     * Volume down or up takes the picture while the camera is open.
     *
     * Consumed only when the capture screen is listening, so everywhere else in the app the
     * keys still change the volume. Handled on key *down* rather than up, because that is the
     * moment a camera app fires and the difference is felt.
     */
    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        val isVolume = keyCode == KeyEvent.KEYCODE_VOLUME_DOWN ||
            keyCode == KeyEvent.KEYCODE_VOLUME_UP
        // repeatCount guards the long press: holding the key would otherwise fire a burst.
        if (isVolume && event?.repeatCount == 0 && VolumeShutter.press()) return true
        return super.onKeyDown(keyCode, event)
    }

    /** Swallowed to match, or the system raises the volume UI when the key comes back up. */
    override fun onKeyUp(keyCode: Int, event: KeyEvent?): Boolean {
        val isVolume = keyCode == KeyEvent.KEYCODE_VOLUME_DOWN ||
            keyCode == KeyEvent.KEYCODE_VOLUME_UP
        if (isVolume && VolumeShutter.listening) return true
        return super.onKeyUp(keyCode, event)
    }
}

/**
 * The location permissions a photograph wants, and does not have yet.
 *
 * Both or neither, in one dialog: a second request raised while the first is up is dropped.
 * Coarse location is for a photograph taken now; `ACCESS_MEDIA_LOCATION` is what stops the
 * gallery handing over pictures with their coordinates stripped (§46).
 */
private fun missingLocationPermissions(context: android.content.Context): Array<String> =
    buildList {
        if (!Where.granted(context)) add(Where.PERMISSION)
        Gallery.MEDIA_LOCATION_PERMISSION?.let {
            if (!Gallery.canReadPhotoLocation(context)) add(it)
        }
    }.toTypedArray()

/** What came back from the camera or the picker, with whatever it knows about itself. */
data class Shot(
    val bitmap: Bitmap,
    val evidence: Evidence = Evidence(),
)

/** What the model says once a sighting has more to go on than it did. An offer, never applied. */
data class Suggestion(
    val recordId: String,
    val taxonId: Int,
    val name: String,
    val percent: String,
    val probability: Float,
    val threshold: Float,
    val modelVersion: String,
    val heard: Boolean = false,
)

/** What came back from loading the photo model. */
private data class Loaded(
    val outcome: Identifier.Companion.Outcome,
    val meta: TaxonomyAssets.Meta?,
)

/** How much of the microphone to keep, in seconds, for saving a sample (§94). */
private const val TAPE_SECONDS = 60

/** How much of it to keep when you name the bird yourself. */
private const val CLIP_SECONDS = 10

/** Heard this well and it is worth deciding about later. At a floor of 0.03, wind gets a line. */
private const val WORTH_KEEPING = 0.5f

private data class Entry(val place: Place, val key: Int)

/** A line at the bottom that says what just happened, and lets you take it back. */
private data class Said(val text: String, val actions: List<Pair<String, () -> Unit>>)

/** Where a photograph is being taken, looked at or named. Leaving these leaves the sighting. */
private val Place.isWork: Boolean
    get() = this == Place.Capture() || this == Place.Thinking || this == Place.Result ||
        (this is Place.Compare && id == null) || this == Place.Find(Why.Photo) ||
        (this is Place.Lookalikes && why == Why.Photo) || (this is Place.Species && pick?.why == Why.Photo)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun App() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember { RecordStore.of(context) }
    val records by store.records.collectAsState()
    val drafts by store.drafts.items.collectAsState()
    val deleted by store.deleted.items.collectAsState()

    // -- the data, which is not in the app ---------------------------------------------------

    val packs = remember { Packs.of(context) }
    val data by packs.state.collectAsState()
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { packs.look(); Updates.tidy(context) } }
    val references by produceState(ReferencePhotos(null), Packs.PHOTOS in data.here) {
        // Read once out of sight: the credits alone are a megabyte.
        value = withContext(Dispatchers.IO) { ReferencePhotos(packs.file(Packs.PHOTOS)).also { it.available } }
    }
    val referenceAudio by produceState(ReferenceAudio(context, null), Packs.SOUNDS in data.here) {
        value = withContext(Dispatchers.IO) { ReferenceAudio(context, packs.file(Packs.SOUNDS)).also { it.available } }
    }
    val mapFiles = MapEngine.files ?: remember(data.here) {
        packs.file(Packs.MAP)?.let { map -> packs.file(Packs.WORLD)?.let { MapFiles(map, it) } }
    }
    var costly by remember { mutableStateOf<Pair<Long, () -> Unit>?>(null) }
    /** At once on wifi, and after a question on anything paid for by the megabyte. */
    fun fetching(bytes: Long, then: () -> Unit) { if (Packs.metered(context)) costly = bytes to then else then() }
    fun fetchData() = fetching(data.toCome.takeIf { it > 0 }?.let { it - data.arrived } ?: packs.missing().sumOf { it.size }) { packs.fetch() }

    var update by remember { mutableStateOf<Update?>(null) }
    /** Bytes so far, while a new version is arriving. */
    var updating by remember { mutableStateOf<Long?>(null) }
    var updateFile by remember { mutableStateOf<java.io.File?>(null) }
    var updateNote by remember { mutableStateOf<String?>(null) }
    suspend fun lookForUpdate() {
        updateNote = "Looking…"
        withContext(Dispatchers.IO) { runCatching { Updates.look() } }.fold(
            {
                Prefs.setAskedForUpdate(context, System.currentTimeMillis())
                update = it
                updateNote = if (it == null) "This is the newest version." else "Version ${it.version} is out."
            },
            { updateNote = "Could not check." },
        )
    }
    LaunchedEffect(Unit) { if (Updates.due(context, System.currentTimeMillis())) lookForUpdate() }
    fun install(file: java.io.File) {
        runCatching { Updates.install(context, file) }.onFailure { updateNote = "The installer would not open." }
    }
    fun fetchUpdate(it: Update) = fetching(it.size) {
        if (updating == null) scope.launch {
            updating = 0L; updateNote = null
            val got = withContext(Dispatchers.IO) {
                runCatching { Updates.fetch(context, it) { bytes -> updating = bytes; true } }
            }
            updating = null
            got.fold({ file -> updateFile = file; install(file) }, { updateNote = "Download stopped" })
        }
    }
    val notices = listOfNotNull(
        packNotice(data, packs.missing(), ::fetchData, packs::pause),
        update?.let { new ->
            val bytes = updating
            val file = updateFile
            when {
                bytes != null -> Notice(
                    "update", "Getting version ${new.version}", "${bytes / 1_000_000} of ${megabytes(new.size)}",
                    progress = (bytes.toFloat() / new.size).coerceIn(0f, 1f),
                )
                file != null -> Notice("update", "Version ${new.version} is ready", updateNote, "Install") { install(file) }
                else -> Notice(
                    "update", "Version ${new.version} is out",
                    updateNote?.takeIf { it.startsWith("Download") } ?: megabytes(new.size), "Update",
                ) { fetchUpdate(new) }
            }
        },
    )

    val wikipedia = remember { Wikipedia(context) }
    val redList = remember { RedList(context) }
    val characters = remember { CharacterAssets(context) }
    val largePhotos = remember { LargePhotos(context) }
    val clipPlayer = rememberClipPlayer()

    var trouble by remember { mutableStateOf(store.trouble) }
    var crash by remember { mutableStateOf(CrashLog.last(context)) }
    var settings by remember { mutableStateOf(false) }
    var thresholdSheet by remember { mutableStateOf(false) }
    var viewing by remember { mutableStateOf<Viewing?>(null) }
    var said by remember { mutableStateOf<Said?>(null) }
    var askingWhere by remember { mutableStateOf<String?>(null) }

    fun say(text: String, vararg actions: Pair<String, () -> Unit>) { said = Said(text, actions.toList()) }
    fun couldNotSave() =
        say("Could not save. The phone may be out of space.")

    // -- getting about --------------------------------------------------------------------

    var stack by remember { mutableStateOf(listOf(Entry(Place.Home, 0))) }
    var nextKey by remember { mutableIntStateOf(1) }
    val pages = rememberSaveableStateHolder()
    val here = stack.last().place

    fun drop(gone: List<Entry>) {
        stack = stack - gone.toSet()
        // A page opened again later is a new visit; one gone *back* to is where you left it.
        gone.forEach { pages.removeState(it.key) }
    }
    fun go(place: Place) {
        // What the last page had to say belongs to the last page.
        said = null
        if (place != stack.last().place) stack = stack + Entry(place, nextKey++)
    }
    fun pop() { if (stack.size > 1) drop(listOf(stack.last())) }
    fun home() = drop(stack.drop(1))
    fun dropWhileTop(which: (Place) -> Boolean) = drop(stack.takeLastWhile { it.key != 0 && which(it.place) })
    /** The next step of the photograph in hand, in place of the last one. */
    fun work(place: Place) { dropWhileTop { it.isWork }; go(place) }
    fun leaveNaming() = dropWhileTop { 
        it is Place.Find || it is Place.Lookalikes || it is Place.Compare || (it is Place.Species && it.pick != null)
    }

    // -- what there is to know ------------------------------------------------------------

    // Loading a 335 MB session takes a moment, so it happens off the main thread and the
    // absence of a model is a state rather than a crash.
    val names = remember { lazy { loadNames(context) } }
    val vision = remember { lazy { TaxonomyAssets.loadTaxonomy(context).renamed(names.value.english) } }
    val loaded by produceState<Loaded?>(initialValue = null, data.looked, Packs.PHOTO_MODEL in data.here) {
        value = null
        if (!data.looked) return@produceState
        value = withContext(Dispatchers.IO) {
            runCatching {
                val meta = TaxonomyAssets.loadMeta(context)
                Loaded(Identifier.openOrReport(packs.file(Packs.PHOTO_MODEL), vision.value, meta.temperature), meta)
            }.getOrElse {
                Loaded(Identifier.Companion.Outcome.Failed("assets: ${it.message}"), null)
            }
        }
    }
    val identifier = (loaded?.outcome as? Identifier.Companion.Outcome.Ready)?.identifier

    /**
     * Null only while the files are being read. Never a stand-in: §36 is what happened when a
     * screen that reads real sightings could reach a made-up tree.
     */
    val book by produceState<Book?>(initialValue = null) {
        value = withContext(Dispatchers.IO) {
            val better = names.value
            val list = ChecklistAssets(context).checklist.renamed(better.english)
            val audio = runCatching {
                TaxonomyAssets.loadTaxonomy(context, Listener.TAXONOMY_ASSET)
            }.getOrNull()
            Book(
                taxonomy = Names.merge(listOfNotNull(vision.value, audio), list).renamed(better.english),
                checklist = list,
                names = better,
                clues = loadClues(context),
            )
        }
    }
    LaunchedEffect(book) { withContext(Dispatchers.Default) { book?.finder } }
    fun title(taxonId: Int) = book?.title(taxonId) ?: "It"

    /** The page about a taxon, whatever rank it is. */
    fun pageOf(taxonId: Int): Place? {
        val it = book ?: return null
        if (it.isSpecies(taxonId)) return Place.Species(taxonId)
        Sections.at(taxonId)?.let { (group, section) -> return Place.Branch(group, section?.key) }
        if (it.tree.family(taxonId) != null) return Place.Family(taxonId)
        for (above in it.taxonomy.lineage(taxonId).asReversed()) {
            if (it.tree.family(above) != null) return Place.Family(above, it.scientific(taxonId).orEmpty())
            Sections.at(above)?.let { (group, section) -> return Place.Branch(group, section?.key) }
        }
        return null
    }

    // -- where ----------------------------------------------------------------------------

    /**
     * Fill in where a sighting was, once it is already saved.
     *
     * [at] is the photograph's own position; null asks the phone. Never over something already
     * there: this can land seconds later, after a place has been typed in.
     */
    fun locate(id: String, at: Pair<Double, Double>?) {
        thread {
            val fix = if (at == null) Where.current(context) ?: return@thread else null
            val latitude = at?.first ?: fix!!.latitude
            val longitude = at?.second ?: fix!!.longitude
            val place = Where.describe(context, latitude, longitude)
            store.editAnywhere(id) {
                if ((it.latitude != null && at == null) || it.locationSource == LocationSource.YOU) it else it.copy(
                    latitude = latitude,
                    longitude = longitude,
                    place = it.place ?: place,
                    locationSource = if (at == null) LocationSource.DEVICE else LocationSource.PHOTO,
                )
            }
        }
    }

    /** Put somewhere by hand. [spot] null when only the name of the place was changed. */
    fun place(id: String, spot: Spot?, name: String?) {
        val ok = store.editAnywhere(id) {
            if (spot == null) it.copy(place = name)
            else it.copy(latitude = spot.latitude, longitude = spot.longitude, place = name, locationSource = LocationSource.YOU)
        }
        if (!ok) { couldNotSave(); return }
        if (spot != null && name == null) thread {
            val found = Where.describe(context, spot.latitude, spot.longitude) ?: return@thread
            store.editAnywhere(id) { if (it.latitude == spot.latitude && it.place == null) it.copy(place = found) else it }
        }
    }

    val allowWhere = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { yes ->
        askingWhere?.let { if (yes) locate(it, null) }
        askingWhere = null
    }

    /** The phone's position, for something seen just now. Asks for permission once, afterwards. */
    fun locateNow(id: String) {
        if (Where.granted(context)) locate(id, null)
        else if (!Prefs.askedWhere(context)) { Prefs.setAskedWhere(context); askingWhere = id }
    }

    // -- the photograph in hand -----------------------------------------------------------

    /** The accuracy asked for. The threshold is worked out from it, per group (spec §4.4). */
    var target by remember { mutableFloatStateOf(Prefs.target(context)) }
    var shots by remember { mutableStateOf<List<Shot>>(emptyList()) }
    /** How many of [shots] are on disk, or on their way there. */
    var stored by remember { mutableIntStateOf(0) }
    var saving by remember { mutableStateOf<Job?>(null) }
    var sightingId by remember { mutableStateOf<String?>(null) }
    /** Goes up with every identification, so a slow answer cannot land on a newer photograph. */
    var attempt by remember { mutableIntStateOf(0) }
    var leafProbabilities by remember { mutableStateOf<FloatArray?>(null) }
    var failure by remember { mutableStateOf<String?>(null) }
    var named by remember { mutableStateOf<Int?>(null) }
    var reason by remember { mutableStateOf<String?>(null) }
    /** Whether it may still be in front of you. A second photograph beats a question (§95). */
    var fresh by remember { mutableStateOf(false) }
    var answers by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    /** The rest of a handful from the gallery that turned out to be different things. */
    var queue by remember { mutableStateOf<List<String>>(emptyList()) }
    var sorting by remember { mutableStateOf<List<Shot>?>(null) }

    val certaintyTable = loaded?.meta?.certainty ?: CertaintyTable.EMPTY
    val modelTaxonomy = identifier?.taxonomy
    val judged = remember(leafProbabilities, modelTaxonomy, target, certaintyTable, answers) {
        val given = leafProbabilities
        if (given == null || modelTaxonomy == null) null
        else judge(modelTaxonomy, given, certaintyTable, target, characters::forLineage, answers)
    }
    val answer = judged?.answer
    val guide = judged?.guide
    val outcome = judged?.outcome(stillThere = fresh) ?: Outcome(
        null,
        problem = failure?.let { "Something went wrong while naming it." }
            ?: when (loaded?.outcome) {
                is Identifier.Companion.Outcome.NotHere ->
                    "The photo model is not downloaded."
                is Identifier.Companion.Outcome.Failed ->
                    "The photo model would not open. Try restarting the app."
                else -> null
            },
    )
    val shown = named ?: answer?.taxonId?.takeIf { it != 0 }
    val inHand = sightingId?.let { id -> records.firstOrNull { it.id == id } ?: drafts.firstOrNull { it.record.id == id }?.record }
    val onList = sightingId != null && records.any { it.id == sightingId }
    val kept = onList && inHand?.taxonId == shown

    /** Nothing in hand: the next photograph is a new sighting. */
    fun letGo() {
        attempt++
        shots = emptyList(); stored = 0; saving = null; sightingId = null
        leafProbabilities = null; failure = null; named = null; reason = null; answers = emptyMap()
    }

    /**
     * On to the disk, before anything has looked at it.
     *
     * A new sighting starts as "not added yet". Another photograph of one already on the list
     * goes straight on it. Either way, leaving any screen after this loses nothing.
     */
    fun saveShots() {
        val id = sightingId ?: return
        val new = shots.drop(stored)
        if (new.isEmpty()) return
        stored = shots.size
        val facts = Sighting.of(shots.map { it.evidence }, System.currentTimeMillis())
        val before = saving
        saving = scope.launch {
            before?.join()
            val paths = withContext(Dispatchers.IO) { store.savePhotos(new.map { it.bitmap }) }
            val existing = store.find(id) != null
            val ok = if (existing) store.editAnywhere(id) { it.copy(photoPaths = it.photoPaths + paths) }
            else store.drafts.put(
                Record(
                    id = id, taxonId = 0, observedAt = facts.observedAt, photoPaths = paths,
                    threshold = 0f, modelVersion = "none", determinedBy = Determiner.MODEL,
                )
            )
            if (!ok) { store.deleteFiles(paths); couldNotSave(); return@launch }
            if (paths.size < new.size) say("${new.size - paths.size} of the photos could not be saved.")
            if (!existing) {
                val at = facts.latitude?.let { lat -> facts.longitude?.let { lat to it } }
                if (at != null || facts.askPhone) locate(id, at)
                if (!facts.dated) say("No date on that photo, so it is under today.")
            }
        }
    }

    // What the model said goes on the draft as well, so the list of them can say "maybe a wasp".
    LaunchedEffect(judged?.first, sightingId) {
        val id = sightingId ?: return@LaunchedEffect
        val result = judged?.first ?: return@LaunchedEffect
        saving?.join()
        store.drafts.edit(id) {
            if (it.determinedBy == Determiner.USER) it else it.copy(
                taxonId = result.result.taxonId,
                confidence = result.result.probability.takeIf { result.result.taxonId != 0 },
                threshold = result.certainty.threshold,
                modelVersion = loaded?.meta?.version ?: "unknown",
            )
        }
    }

    fun finishThinking() {
        stack = stack.map { if (it.place == Place.Thinking) Entry(Place.Result, nextKey++) else it }
    }

    // One place that starts an identification: whichever arrives last of the photograph and the
    // model.
    LaunchedEffect(attempt, loaded) {
        if (stack.none { it.place == Place.Thinking }) return@LaunchedEffect
        val ready = loaded ?: return@LaunchedEffect
        val model = (ready.outcome as? Identifier.Companion.Outcome.Ready)?.identifier
        if (model == null || shots.isEmpty()) {
            // Not instantly, or the shutter appears not to have done anything at all.
            delay(400)
            finishThinking()
            return@LaunchedEffect
        }
        val mine = attempt
        val bitmaps = shots.map { it.bitmap }
        scope.launch {
            val result = withContext(Dispatchers.Default) { runCatching { model.identify(bitmaps) } }
            if (mine != attempt) return@launch
            result.fold({ leafProbabilities = it }, { failure = "${it::class.simpleName}: ${it.message}" })
            finishThinking()
        }
    }

    fun identify(next: List<Shot>, justTaken: Boolean) {
        shots = next
        fresh = justTaken
        answers = emptyMap(); leafProbabilities = null; failure = null; named = null; reason = null
        sightingId = sightingId ?: store.newId()
        saveShots()
        work(Place.Thinking)
        attempt++
    }

    fun took(taken: List<Shot>) {
        if (taken.isEmpty()) { say("No photo was taken."); return }
        identify((shots + taken).take(MAX_PHOTOS), justTaken = taken.any { it.evidence.fromCamera })
    }

    /** Photographs with nothing asked about them yet, put by as one sighting. */
    fun stash(some: List<Shot>): String {
        val id = store.newId()
        val facts = Sighting.of(some.map { it.evidence }, System.currentTimeMillis())
        scope.launch {
            val paths = withContext(Dispatchers.IO) { store.savePhotos(some.map { it.bitmap }) }
            val ok = store.drafts.put(
                Record(
                    id = id, taxonId = 0, observedAt = facts.observedAt, photoPaths = paths,
                    threshold = 0f, modelVersion = "none", determinedBy = Determiner.MODEL,
                )
            )
            if (!ok) { store.deleteFiles(paths); couldNotSave(); return@launch }
            val at = facts.latitude?.let { lat -> facts.longitude?.let { lat to it } }
            if (at != null || facts.askPhone) locate(id, at)
        }
        return id
    }

    fun discard(id: String) {
        val wait = saving
        scope.launch {
            wait?.join()
            if (store.discardDraft(id)) say("Discarded", "Undo" to { store.restoreDeleted(id) }) else couldNotSave()
        }
    }

    /** Out of the photograph in hand. It waits under "not added yet" unless it is on the list. */
    fun leaveWork() {
        val id = sightingId
        val waiting = !onList && shots.isNotEmpty()
        dropWhileTop { it.isWork }
        letGo()
        if (waiting && id != null) say("Saved in Not added yet", "Discard" to { discard(id) })
    }

    /** Put what is in hand on the list, or change what it is there as. */
    fun keepInHand(taxonId: Int, byYou: Boolean, note: String? = null) {
        val id = sightingId ?: return
        // What the model itself said. An answer you gave moved the numbers, so the outcome is
        // yours and what the model said without you is kept beside it (§20).
        val model = judged?.first?.result?.takeIf { it.taxonId != 0 }
        val yours = byYou || (model != null && model.taxonId != taxonId)
        val why = reason ?: guide?.let {
            reason(Narrow.guideOf(it, 0).characters, answers, "")
        }
        val threshold = judged?.rolled?.certainty?.threshold ?: 0f
        val version = if (judged != null) loaded?.meta?.version ?: "unknown" else "none"
        fun decided(record: Record) = record.copy(
            taxonId = taxonId,
            threshold = threshold,
            modelVersion = version,
            determinedBy = if (yours) Determiner.USER else Determiner.MODEL,
            refinedFrom = model?.taxonId?.takeIf { yours && it != taxonId },
            confidence = model?.probability,
            reason = why ?: record.reason,
            notes = note?.let { n -> listOfNotNull(record.notes, n).joinToString("\n") } ?: record.notes,
        )
        named = taxonId.takeIf { yours }
        val wait = saving
        scope.launch {
            wait?.join()
            val draft = store.drafts.find(id)
            val ok = if (draft != null) store.keep(decided(draft)) else store.edit(id, ::decided)
            if (!ok || store.records.value.none { it.id == id }) couldNotSave()
        }
    }

    fun openDraft(record: Record) {
        if (record.photoPaths.isEmpty()) { go(Place.Sighting(record.id)); return }
        scope.launch {
            val bitmaps = withContext(Dispatchers.IO) {
                record.photoPaths.mapNotNull { runCatching { BitmapFactory.decodeFile(it) }.getOrNull() }
            }
            if (bitmaps.isEmpty()) { go(Place.Sighting(record.id)); return@launch }
            letGo()
            sightingId = record.id
            stored = bitmaps.size
            identify(bitmaps.map { Shot(it, Evidence(record.observedAt, record.latitude, record.longitude)) }, false)
        }
    }

    // -- a sighting that already exists ---------------------------------------------------

    var suggestion by remember { mutableStateOf<Suggestion?>(null) }

    /**
     * Ask again now that there is more to go on, and offer what it says.
     *
     * Of your own determinations too. "Updating a sighting with a new photograph" is exactly
     * when somebody wants a second opinion, and an offer can be declined.
     */
    fun askAgain(id: String) {
        val model = identifier ?: return
        val record = store.find(id) ?: return
        scope.launch {
            val offer = withContext(Dispatchers.Default) {
                runCatching {
                    val bitmaps = record.photoPaths.mapNotNull { BitmapFactory.decodeFile(it) }
                    if (bitmaps.isEmpty()) return@runCatching null
                    val again = Certainties.rollup(model.taxonomy, model.identify(bitmaps), certaintyTable, target)
                    val to = again.result.taxonId
                    val tree = book?.taxonomy ?: return@runCatching null
                    // Nothing new in "a wasp" for something already down as a German wasp.
                    if (to == 0 || to !in tree || (record.taxonId in tree && tree.isAncestorOrSelf(to, record.taxonId))) null
                    else Suggestion(
                        id, to, title(to), Presentation.confidence(again.result.probability).percent,
                        again.result.probability, again.certainty.threshold, loaded?.meta?.version ?: "unknown",
                    )
                }.getOrNull()
            }
            if (offer != null) suggestion = offer
        }
    }

    fun addPhotos(id: String, new: List<Shot>, lost: Int = 0) {
        val record = store.find(id) ?: return
        val room = (MAX_PHOTOS - record.photoPaths.size).coerceAtLeast(0)
        val fits = new.take(room)
        scope.launch {
            val paths = withContext(Dispatchers.IO) { store.savePhotos(fits.map { it.bitmap }) }
            if (paths.isEmpty()) { couldNotSave(); return@launch }
            if (!store.editAnywhere(id) { it.copy(photoPaths = it.photoPaths + paths) }) {
                store.deleteFiles(paths); couldNotSave(); return@launch
            }
            // A photograph knows where it was taken better than the phone knew where it was.
            val facts = Sighting.of(fits.map { it.evidence }, System.currentTimeMillis())
            val at = facts.latitude?.let { lat -> facts.longitude?.let { lat to it } }
            if (at != null && record.locationSource !in listOf(LocationSource.PHOTO, LocationSource.YOU)) locate(id, at)
            say(
                when {
                    new.size > room -> "A sighting holds $MAX_PHOTOS photos, so ${paths.size} of ${new.size} were added."
                    lost > 0 -> "$lost of those photos could not be opened."
                    paths.size == 1 -> "Photo added"
                    else -> "${paths.size} photos added"
                }
            )
            suggestion = null
            askAgain(id)
        }
    }

    var addingTo by remember { mutableStateOf<String?>(null) }
    val pickForExisting = rememberLauncherForActivityResult(PickPhotos()) { uris: List<Uri> ->
        val id = addingTo
        addingTo = null
        if (id != null && uris.isNotEmpty()) scope.launch {
            val chosen = withContext(Dispatchers.IO) { uris.mapNotNull { shotFrom(context, it) } }
            addPhotos(id, chosen, lost = uris.size - chosen.size)
        }
    }
    val askForPhotos = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        pickForExisting.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }
    fun galleryFor(id: String) {
        addingTo = id
        // Asked *before* the picker, or the photographs arrive with their location removed (§56).
        val wanted = missingLocationPermissions(context)
        if (wanted.isEmpty()) pickForExisting.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        else askForPhotos.launch(wanted)
    }

    fun rename(id: String, taxonId: Int, why: String? = null) {
        val tree = book?.taxonomy ?: return
        val before = store.find(id) ?: return
        if (before.taxonId == taxonId && why == null) return
        val ok = store.editAnywhere(id) { record ->
            when {
                taxonId == record.taxonId -> record.copy(determinedBy = Determiner.USER, reason = why ?: record.reason)
                // Back to what the app said, which makes it the app's again.
                taxonId == record.refinedFrom -> record.copy(
                    taxonId = taxonId, refinedFrom = null, reason = null,
                    determinedBy = if (record.confidence != null) Determiner.MODEL else Determiner.USER,
                )
                record.taxonId == 0 -> record.copy(taxonId = taxonId, determinedBy = Determiner.USER, reason = why)
                else -> LifeList.correct(tree, record, taxonId, Determiner.USER).copy(reason = why ?: record.reason)
            }
        }
        if (!ok) { couldNotSave(); return }
        suggestion = null
        say("Now ${title(taxonId)}", "Undo" to { store.editAnywhere(id) { before.copy(photoPaths = it.photoPaths, notes = it.notes) } })
    }

    /** Straight on to the list, under a name of yours. */
    fun log(taxonId: Int, note: String? = null, clip: String? = null): String? {
        val id = store.newId()
        val ok = store.add(
            Record(
                id = id, taxonId = taxonId, observedAt = System.currentTimeMillis(),
                threshold = 0f, modelVersion = "none", determinedBy = Determiner.USER,
                notes = note, clipPath = clip,
            )
        )
        if (!ok) { couldNotSave(); return null }
        locateNow(id)
        say(
            "${title(taxonId)} added",
            "Undo" to { store.delete(id) }, "Edit" to { go(Place.Sighting(id)) },
        )
        return id
    }

    // -- listening ------------------------------------------------------------------------

    var listening by remember { mutableStateOf(false) }
    var heard by remember { mutableStateOf<List<Heard>>(emptyList()) }
    /** The sighting each bird became, so looking at one twice does not make two. */
    var lookedAt by remember { mutableStateOf<Map<Int, String>>(emptyMap()) }
    var listenedFor by remember { mutableFloatStateOf(0f) }
    var listenNote by remember { mutableStateOf<String?>(null) }
    var micGranted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var micRefused by remember { mutableStateOf(false) }
    val recorder = remember { Recorder() }
    // The picture of the sound outlives a session, so the last ten seconds are still on screen
    // after "Stop": just after is the moment you most want to look at what was there.
    val spectrogram = remember { SpectrogramState() }
    val spectrograph = remember { Spectrograph(sampleRate = Listener.SAMPLE_RATE) }
    // The stretch of the session the app has decided not to trust, because the phone was
    // making the noise. Seconds since the session started, the same clock the windows use.
    var mutedFromS by remember { mutableFloatStateOf(0f) }
    var mutedToS by remember { mutableFloatStateOf(0f) }
    /** The best classes that never cleared the detection floor, for when nothing does. */
    var nearest by remember { mutableStateOf<List<Listener.Scored>>(emptyList()) }
    /** The last minute of everything the microphone delivered, to send to somebody (§94). */
    val tape = remember { java.util.ArrayDeque<FloatArray>() }
    var taped by remember { mutableIntStateOf(0) }
    /** Clips written this session, so the ones no sighting used can be cleared away. */
    val sessionClips = remember { java.util.Collections.synchronizedList(mutableListOf<String>()) }
    var listener by remember { mutableStateOf<Listener?>(null) }
    val audioModel = remember(listener) {
        if (listener == null) "BirdNET"
        else runCatching { AudioAssets.modelName(context) }.getOrDefault("BirdNET")
    }
    val askMicrophone = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { yes -> micGranted = yes; micRefused = !yes }

    fun recorded(seconds: Int = TAPE_SECONDS): FloatArray {
        val whole = synchronized(tape) {
            FloatArray(tape.sumOf { it.size }).also { out ->
                var at = 0
                tape.forEach { it.copyInto(out, at); at += it.size }
            }
        }
        val wanted = seconds * Listener.SAMPLE_RATE
        return if (whole.size <= wanted) whole else whole.copyOfRange(whole.size - wanted, whole.size)
    }

    fun startListening() {
        val model = listener ?: run {
            listenNote = NO_SOUND_MODEL
            return
        }
        store.discardClips(synchronized(sessionClips) { sessionClips.toList() })
        sessionClips.clear()
        heard = emptyList()
        lookedAt = emptyMap()
        listenedFor = 0f
        listening = true
        listenNote = null
        spectrograph.reset()
        spectrogram.clear()
        mutedFromS = 0f
        mutedToS = 0f
        nearest = emptyList()
        synchronized(tape) { tape.clear() }
        taped = 0
        thread {
            runCatching {
                var captured = 0L
                recorder.record(
                    context,
                    // On the microphone thread, so it has to be cheap: one 2048-point FFT per
                    // 50 ms of audio, which is about a thousandth of the budget the model
                    // spends on the same audio a moment later.
                    onSamples = { samples ->
                        spectrogram.offer(spectrograph.add(samples))
                        // A minute of tape, oldest chunk dropped. Held as the chunks arrived
                        // rather than one growing array: this runs on the microphone thread and
                        // a copy of a growing sixty-second buffer every 50 ms is how you turn a
                        // recorder into a stutter.
                        synchronized(tape) {
                            tape.addLast(samples)
                            var held = taped + samples.size
                            while (held > Listener.SAMPLE_RATE * TAPE_SECONDS) {
                                held -= (tape.pollFirst() ?: break).size
                            }
                            taped = held
                        }
                        // The counter ticks from the audio, four times a second, rather than
                        // from a window boundary every two and a half — which made it jump by
                        // three seconds and then two.
                        captured += samples.size
                        listenedFor = captured.toFloat() / Listener.SAMPLE_RATE
                    },
                ) { window ->
                    // Anything the phone's own speaker was sounding through is not evidence.
                    // Without this the app identifies its own playback and the confidence
                    // climbs with every replay, which looks exactly like growing certainty.
                    if (windowOverlaps(window.startS, 5f, mutedFromS, mutedToS)) return@record

                    val listened = model.listen(
                        window.samples,
                        target = target,
                        windowStartS = window.startS,
                    )
                    // Kept whether or not anything cleared the floor, and merged across
                    // windows by taxon keeping the best — so five minutes in a garden that
                    // produced nothing can still say what the model kept almost hearing.
                    nearest = (nearest + listened.nearest)
                        .groupBy { it.taxonId }
                        .map { (_, rows) -> rows.maxBy { it.score } }
                        .sortedByDescending { it.score }
                        .take(Listener.NEAREST)
                    val found = listened.identifications
                    if (found.isEmpty()) return@record
                    // The window is written once and shared by every detection in it: three
                    // birds singing at 0:35 were all in the same five seconds, and keeping three
                    // copies of the same audio would be a megabyte to say so.
                    val clip = runCatching {
                        store.saveClip(window.samples, Listener.SAMPLE_RATE)
                    }.getOrNull()
                    clip?.let { sessionClips.add(it) }
                    val latest = found.map { heardFrom(model.taxonomy, it, clip) }
                    // On the main thread, with every other change to this list: marking a bird
                    // as added while the next window was being folded in could lose the mark.
                    scope.launch { heard = foldHeard(heard, latest) }
                }
            }.onFailure { error ->
                listenNote = "The microphone stopped: ${error.message ?: error::class.simpleName}"
            }
            listening = false
        }
    }

    /** One thing heard, as a sighting that is not on the list yet. */
    fun draftOf(entry: Heard): String {
        lookedAt[entry.taxonId]?.let { if (store.find(it) != null) return it }
        val id = store.newId()
        if (!store.drafts.put(
                Record(
                    id = id, taxonId = entry.taxonId, observedAt = System.currentTimeMillis(),
                    threshold = entry.threshold, modelVersion = audioModel,
                    determinedBy = Determiner.MODEL, confidence = entry.probability, clipPath = entry.clipPath,
                )
            )
        ) couldNotSave()
        lookedAt = lookedAt + (entry.taxonId to id)
        locateNow(id)
        return id
    }

    fun keepHeard(entry: Heard) {
        val id = draftOf(entry)
        val draft = store.drafts.find(id) ?: return
        if (!store.keep(draft)) { couldNotSave(); return }
        heard = heard.map { if (it.taxonId == entry.taxonId) it.copy(saved = true) else it }
        say(
            "${entry.name} added",
            "Undo" to {
                store.delete(id)
                heard = heard.map { if (it.taxonId == entry.taxonId) it.copy(saved = false) else it }
            },
        )
    }

    /** Nothing worth a decision is lost by leaving, sure or not. */
    fun leaveListening() {
        recorder.stop()
        val attaching = (here as? Place.Listen)?.id != null
        pop()
        if (attaching) return
        val waiting = heard.filter {
            !it.saved && (it.confidence != null || it.probability >= WORTH_KEEPING) &&
                records.none { r -> r.id == lookedAt[it.taxonId] }
        }
        val ids = waiting.map { draftOf(it) }
        heard = emptyList()
        if (ids.isNotEmpty()) say(
            "${ids.size} heard, saved in Not added yet",
            "Discard" to { ids.forEach { store.discardDraft(it) } },
        )
    }

    // A phone lying in the grass listening is not being touched, and the display timing out
    // takes the microphone with it.
    val view = LocalView.current
    val awake = listening || data.running || updating != null
    DisposableEffect(awake) {
        view.keepScreenOn = awake
        onDispose { view.keepScreenOn = false }
    }

    // Opened when the screen is first visited, not at launch: mapping 149 MB for a feature
    // nobody has opened is a second of cold start spent on nothing.
    LaunchedEffect(here is Place.Listen, data.looked, Packs.SOUND_MODEL in data.here) {
        if (here !is Place.Listen || listener != null || !data.looked) return@LaunchedEffect
        thread {
            when (val opened = Listener.openOrReport(context, packs.file(Packs.SOUND_MODEL))) {
                is Listener.Companion.Outcome.Ready -> {
                    listener = opened.listener
                    if (listenNote == NO_SOUND_MODEL) listenNote = null
                }
                is Listener.Companion.Outcome.NotHere -> listenNote = NO_SOUND_MODEL
                is Listener.Companion.Outcome.Failed ->
                    listenNote = "The sound model would not open: ${opened.reason}"
            }
        }
    }

    // Both location permissions in one request rather than two launchers firing together: a
    // second dialog raised while the first is up is simply dropped. Asked on the way into the
    // camera, because after the first sighting is too late for the one that prompted it.
    val askBoth = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {}
    LaunchedEffect(here is Place.Capture) {
        if (here !is Place.Capture) return@LaunchedEffect
        val wanted = missingLocationPermissions(context)
        if (wanted.isNotEmpty()) { Prefs.setAskedWhere(context); askBoth.launch(wanted) }
    }

    // -- the list, somewhere else ---------------------------------------------------------

    var copying by remember { mutableStateOf(false) }

    /** Every photograph is copied, so this can take a while, and says how it went either way. */
    fun copyList(doing: String, failed: String, work: () -> String) {
        copying = true
        say(doing)
        scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching(work) }
            copying = false
            say(result.getOrElse { "$failed ${it.message ?: it::class.simpleName}." }, "OK" to {})
        }
    }
    val backUpTo = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")
    ) { to ->
        val it = book
        if (to != null && it != null) copyList("Backing up. Keep the app open.", "The backup did not finish:") {
            Backup.write(context, store, it.taxonomy, to)
        }
    }
    val restoreFrom = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { from ->
        if (from != null) copyList("Restoring. Keep the app open.", "Nothing was restored:") {
            Backup.read(context, store, from)
        }
    }

    // -- back -----------------------------------------------------------------------------

    fun back() {
        when (here) {
            is Place.Listen -> leaveListening()
            Place.Thinking -> leaveWork()
            // Un-naming first: a wrong tap in the search should cost one Back, not the photo.
            Place.Result -> if (named != null && !onList) { named = null; reason = null } else leaveWork()
            else -> pop()
        }
    }
    BackHandler(enabled = stack.size > 1) { back() }

    /** A name has been decided on, however it was come by. */
    fun settle(why: Why, id: Int, note: String?) {
        leaveNaming()
        when (why) {
            Why.Photo -> { finishThinking(); keepInHand(id, byYou = true, note = note) }
            is Why.Heard -> log(id, note, why.clip)
            is Why.Rename -> rename(why.id, id, note)
            else -> log(id, note)
        }
    }

    // Icons that can be seen against whatever is under them.
    val window = (view.context as? ComponentActivity)?.window
    SideEffect {
        window?.let {
            val bars = WindowCompat.getInsetsController(it, view)
            bars.isAppearanceLightStatusBars = !here.darkTop
            bars.isAppearanceLightNavigationBars = here != Place.Home && here !is Place.Capture
        }
    }

    // -- drawing --------------------------------------------------------------------------

    val about = remember {
        About(
            article = { wikipedia.article(it) },
            redList = { redList.notable(it)?.words },
            guide = { id -> book?.taxonomy?.takeIf { id in it }?.let { characters.forLineage(it.lineage(id)) } },
            clip = { referenceAudio.clip(it) },
            clipCredit = { referenceAudio.credit(it) },
            larger = { id ->
                withContext(Dispatchers.IO) {
                    largePhotos.cached(id) ?: references.credit(id)?.let { credit ->
                        credit.photo?.let { largePhotos.fetch(id, it, credit.ext ?: "jpeg") }
                    }
                }
            },
        )
    }

    CompositionLocalProvider(LocalPictures provides references) {
        Box(Modifier.fillMaxSize().background(Color.White)) {
            val it = book
            if (it == null) Opening() else AnimatedContent(
                targetState = stack.last(),
                transitionSpec = { fadeIn(tween(140)) togetherWith fadeOut(tween(90)) },
                contentKey = { entry -> entry.key },
                label = "page",
            ) { entry ->
                pages.SaveableStateProvider(entry.key) {
                    when (val place = entry.place) {
                        Place.Home -> HomeScreen(
                            it, records, waiting = drafts.size,
                            go = { to -> if (to == Place.Capture()) letGo(); go(to) },
                            onSettings = { settings = true },
                            notices = notices,
                        )

                        is Place.Branch -> BranchScreen(it, place, records, ::go, ::home, ::pop)
                        is Place.Family -> FamilyScreen(it, place, records, ::go, ::home, ::pop)

                        is Place.Species -> SpeciesScreen(
                            it, place.taxonId, records, about, clipPlayer.playing,
                            onPlay = { path -> clipPlayer.toggle(path) },
                            onOpenPhoto = { photo -> viewing = photo },
                            onSaw = {
                                val pick = place.pick
                                if (pick == null) log(place.taxonId) else settle(pick.why, place.taxonId, pick.note)
                            },
                            go = ::go, onBack = ::pop,
                            pick = place.pick,
                            onBroad = {
                                place.pick?.let { p -> settle(p.why, p.broad, "Looked like ${it.title(place.taxonId)}") }
                            },
                        )

                        is Place.Find -> {
                            val about_ = when (val why = place.why) {
                                Why.Photo -> remember(answer, outcome) {
                                    Suggestions(
                                        guesses = answer?.candidates.orEmpty().filter { c -> c.taxonId > 0 }
                                            .map { c -> c.taxonId to "${c.confidence.percent} likely" },
                                        broader = answer?.taxonId?.takeIf { id -> id != 0 && id in it.taxonomy }
                                            ?.let { id -> broader(it, id) }.orEmpty(),
                                    )
                                }
                                is Why.Rename -> store.find(why.id)?.let { record ->
                                    remember(record.taxonId, record.refinedFrom) { suggestionsFor(it, record) }
                                } ?: Suggestions()
                                else -> Suggestions()
                            }
                            FindScreen(
                                it, place.why, records, about_,
                                onPick = { id ->
                                    when (val why = place.why) {
                                        Why.Read -> pageOf(id)?.let(::go)
                                        Why.Add -> { leaveNaming(); log(id) }
                                        Why.Photo -> { named = id; reason = null; finishThinking(); leaveNaming() }
                                        is Why.Heard -> { leaveNaming(); log(id, clip = why.clip) }
                                        is Why.Rename -> { leaveNaming(); rename(why.id, id) }
                                    }
                                },
                                onAdd = { id -> log(id) },
                                onNoName = { typed -> go(Place.Lookalikes(if (place.why == Why.Read) Why.Add else place.why, typed)) },
                                onBack = ::pop,
                            )
                        }

                        is Place.Lookalikes -> LookalikesScreen(
                            it, place.note, place.why, place.group,
                            month = monthOf(
                                when (val why = place.why) {
                                    is Why.Rename -> store.find(why.id)?.observedAt
                                    Why.Photo -> Sighting.of(shots.map { s -> s.evidence }, System.currentTimeMillis()).observedAt
                                    else -> null
                                } ?: System.currentTimeMillis()
                            ),
                            onKeep = { id, note -> settle(place.why, id, note) },
                            onOpen = { id, pick -> go(Place.Species(id, pick)) },
                            onBack = ::pop,
                        )

                        Place.Mine -> MineScreen(
                            it, records, deleted, ::go,
                            onRestore = { id -> if (store.restoreDeleted(id)) say("Brought back") else couldNotSave() },
                            onBack = ::pop,
                        )

                        Place.Atlas -> MapScreen(it, records, mapFiles, ::go, ::pop)

                        is Place.Spot -> {
                            val record = records.firstOrNull { r -> r.id == place.id }
                                ?: drafts.firstOrNull { d -> d.record.id == place.id }?.record
                            if (record != null) SpotScreen(
                                record, mapFiles,
                                around = remember { records.filter { r -> r.spot != null }.maxByOrNull { r -> r.observedAt }?.spot },
                                describe = { spot -> withContext(Dispatchers.IO) { Where.describe(context, spot.latitude, spot.longitude) } },
                                find = { name -> withContext(Dispatchers.IO) { Where.find(context, name) } },
                                here = if (!Where.granted(context)) null else ({
                                    withContext(Dispatchers.IO) { Where.current(context) }?.let { f -> Spot(f.latitude, f.longitude) }
                                }),
                                onSave = { spot, name -> pop(); place(record.id, spot, name) },
                                onRemove = {
                                    pop()
                                    val was = record
                                    // Marked as yours, so that a slow answer from the phone does not fill it in again.
                                    if (store.editAnywhere(was.id) { r ->
                                            r.copy(latitude = null, longitude = null, place = null, locationSource = LocationSource.YOU)
                                        }) say("Location removed", "Undo" to {
                                        store.editAnywhere(was.id) { r ->
                                            r.copy(latitude = was.latitude, longitude = was.longitude, place = was.place, locationSource = was.locationSource)
                                        }
                                    }) else couldNotSave()
                                },
                                onBack = ::pop,
                            )
                        }

                        Place.Drafts -> DraftsScreen(it, drafts, ::openDraft, { record -> discard(record.id) }, ::pop)

                        is Place.Sighting -> {
                            val record = records.firstOrNull { r -> r.id == place.id }
                                ?: drafts.firstOrNull { d -> d.record.id == place.id }?.record
                            val draft = records.none { r -> r.id == place.id }
                            if (record != null) SightingScreen(
                                it, record, draft,
                                suggestion = suggestion?.takeIf { s -> s.recordId == record.id },
                                referenceClip = remember(record.taxonId) { referenceAudio.clip(record.taxonId) },
                                playing = clipPlayer.playing,
                                onPlay = { path -> clipPlayer.toggle(path) },
                                onOpenPhoto = { photo -> viewing = photo },
                                onEdit = { how -> if (!store.editAnywhere(record.id, how)) couldNotSave() },
                                onUseSuggestion = {
                                    suggestion?.let { offer ->
                                        val was = record
                                        suggestion = null
                                        val ok = store.editAnywhere(record.id) { r ->
                                            r.copy(
                                                taxonId = offer.taxonId, confidence = offer.probability,
                                                threshold = offer.threshold, modelVersion = offer.modelVersion,
                                                // The model's own word, on better evidence. Its
                                                // number and its name belong to each other.
                                                determinedBy = Determiner.MODEL, refinedFrom = null,
                                            )
                                        }
                                        if (ok) say("Now ${offer.name}", "Undo" to {
                                            store.editAnywhere(was.id) { r -> was.copy(photoPaths = r.photoPaths, clipPath = r.clipPath, notes = r.notes) }
                                        }) else couldNotSave()
                                    }
                                },
                                onDismissSuggestion = {
                                    val offer = suggestion
                                    suggestion = null
                                    say("Kept as it was", "Undo" to { suggestion = offer })
                                },
                                onKeep = {
                                    if (store.keep(record)) say("${it.title(record.taxonId)} added", "Undo" to { store.unkeep(record.id) })
                                    else couldNotSave()
                                },
                                onCamera = { go(Place.Capture(record.id)) },
                                onGallery = { galleryFor(record.id) },
                                onSound = { go(Place.Listen(record.id)) },
                                onRemovePhoto = { path ->
                                    val was = record.photoPaths
                                    if (store.editAnywhere(record.id) { r -> r.copy(photoPaths = r.photoPaths - path) }) {
                                        // The file stays for as long as the "Undo" does.
                                        say("Photo removed", "Undo" to { store.editAnywhere(record.id) { r -> r.copy(photoPaths = was) } })
                                    } else couldNotSave()
                                },
                                onSplit = {
                                    val last = record.photoPaths.last()
                                    val id = store.newId()
                                    val ok = store.change { all ->
                                        all.map { r -> if (r.id == record.id) r.copy(photoPaths = r.photoPaths - last) else r } +
                                            record.copy(id = id, photoPaths = listOf(last), clipPath = null, notes = null, reason = null)
                                    }
                                    if (ok) say("Moved to its own sighting", "Open" to { go(Place.Sighting(id)) }) else couldNotSave()
                                },
                                onDelete = {
                                    pop()
                                    if (draft) discard(record.id)
                                    else if (store.delete(record.id)) say("Sighting deleted", "Undo" to { store.restoreDeleted(record.id) })
                                    else couldNotSave()
                                },
                                go = ::go, onBack = ::pop,
                            ) else if (entry.key == stack.last().key) LaunchedEffect(Unit) { pop() }
                        }

                        is Place.Capture -> CaptureScreen(
                            addingTo = if (place.id != null) store.find(place.id)?.photoPaths?.size ?: 0 else shots.size,
                            onCapture = { taken ->
                                if (place.id == null) took(taken)
                                else if (taken.isEmpty()) say("No photo was taken.")
                                else { pop(); addPhotos(place.id, taken) }
                            },
                            onPicked = { chosen ->
                                if (place.id != null) { pop(); addPhotos(place.id, chosen) }
                                else if (chosen.size > 1 && shots.isEmpty()) sorting = chosen
                                else took(chosen)
                            },
                            onShot = { shot -> thread { Gallery.save(context, shot.bitmap) } },
                            onStash = { some ->
                                val id = stash(some)
                                pop()
                                say("${some.size} ${if (some.size == 1) "photo" else "photos"} saved in Not added yet", "Discard" to { discard(id) })
                            },
                            onClose = ::pop,
                        )

                        Place.Thinking -> ThinkingScreen(
                            shots.lastOrNull()?.bitmap,
                            onLater = ::leaveWork, onName = { go(Place.Find(Why.Photo)) },
                        )

                        Place.Result -> ResultScreen(
                            it, outcome, shots.map { s -> s.bitmap }, inHand, kept, named,
                            isNew = shown != null && records.none { r -> r.taxonId == shown && r.id != sightingId },
                            more = queue.any { id -> drafts.any { d -> d.record.id == id } },
                            onKeep = { shown?.let { id -> keepInHand(id, byYou = named != null) } },
                            onKeepAs = { id -> keepInHand(id, byYou = true) },
                            onUndo = { sightingId?.let { id -> if (!store.unkeep(id)) couldNotSave() } },
                            onNext = {
                                val next = queue.firstNotNullOfOrNull { id -> store.drafts.find(id) }
                                queue = queue - listOfNotNull(next?.id).toSet()
                                if (next != null) openDraft(next) else { letGo(); work(Place.Capture()) }
                            },
                            onOpen = {
                                val id = sightingId
                                dropWhileTop { p -> p.isWork }
                                letGo()
                                id?.let { go(Place.Sighting(it)) }
                            },
                            onName = { go(Place.Find(Why.Photo)) },
                            onAddPhoto = { go(Place.Capture()) },
                            onCompare = { id -> go(Place.Compare(null, id)) },
                            onWhere = { sightingId?.let { id -> go(Place.Spot(id)) } },
                            onEdit = { how -> sightingId?.let { id -> if (!store.editAnywhere(id, how)) couldNotSave() } },
                            onOpenPhoto = { photo -> viewing = photo },
                            onBack = ::back,
                        )

                        is Place.Compare -> {
                            val record = place.id?.let { id -> store.find(id) }
                            val photos by produceState(if (record == null) shots.map { s -> s.bitmap } else emptyList(), place) {
                                if (record != null) value = withContext(Dispatchers.IO) {
                                    record.photoPaths.mapNotNull { p -> references.load(p, 900) }
                                }
                            }
                            var given_ by remember(place) { mutableStateOf<Map<String, String>>(emptyMap()) }
                            CompareScreen(
                                it, photos,
                                candidates = if (record == null) outcome.candidates
                                else remember(record.taxonId) {
                                    it.tree.possible(it.taxonomy, record.taxonId, 12).map { s -> s.taxonId to null }
                                },
                                start = place.taxonId,
                                guide = if (record == null) guide
                                else remember(record.taxonId) { about.guide(record.taxonId) },
                                answers = if (record == null) answers else given_,
                                onAnswer = { character, label ->
                                    val next = { m: Map<String, String> -> if (label == null) m - character.key else m + (character.key to label) }
                                    if (record == null) answers = next(answers) else given_ = next(given_)
                                },
                                leaveAt = (if (record == null) answer?.taxonId else record.taxonId)
                                    ?.takeIf { id -> id != 0 && !it.isSpecies(id) }
                                    ?.let { id -> "Leave at ${it.rank(id)}" } ?: "Not sure",
                                onDecide = { id, why ->
                                    pop()
                                    if (record == null) { named = id; reason = why } else rename(record.id, id, why)
                                },
                                onBack = ::pop,
                            )
                        }

                        is Place.Listen -> ListenScreen(
                            spectrogram = spectrogram,
                            muted = listening && mutedToS > listenedFor,
                            playing = clipPlayer.playing,
                            onPlay = { path ->
                                // Mute first, unmute on the way out: a clip that starts sounding
                                // before the flag is set has already leaked into a window.
                                val at = listenedFor
                                val sounding = clipPlayer.toggle(path) { mutedToS = listenedFor }
                                if (sounding != null) { mutedFromS = at; mutedToS = Float.POSITIVE_INFINITY }
                                else mutedToS = listenedFor
                            },
                            referenceFor = { id -> referenceAudio.clip(id) },
                            listening = listening,
                            heard = heard.map { h -> if (records.any { r -> r.id == lookedAt[h.taxonId] }) h.copy(saved = true) else h },
                            elapsedSeconds = listenedFor,
                            onShareSample = {
                                scope.launch {
                                    val notes = SoundSample.notes(recorder.facts, heard, nearest.map { s -> nearestFrom(listener, s) })
                                    runCatching {
                                        withContext(Dispatchers.IO) {
                                            SoundSample.share(context, recorded(), Listener.SAMPLE_RATE, notes)
                                        }
                                    }.onFailure { e -> say("Could not share it: ${e.message}") }
                                }
                            },
                            canShareSample = taped > Listener.SAMPLE_RATE,
                            nearest = remember(nearest, listener) { nearest.map { s -> nearestFrom(listener, s) } },
                            permission = micGranted,
                            modelReady = listener != null,
                            note = listenNote,
                            onStart = ::startListening,
                            onStop = { recorder.stop() },
                            attaching = place.id?.let { id -> store.find(id) }?.let { r -> it.title(r.taxonId) },
                            onSave = { bird ->
                                val id = place.id
                                val record = id?.let { r -> store.find(r) }
                                if (id == null) keepHeard(bird)
                                else if (record != null && bird.clipPath != null) {
                                    leaveListening()
                                    if (!store.editAnywhere(id) { r -> r.copy(clipPath = bird.clipPath) }) couldNotSave()
                                    else {
                                        say("Sound added", "Undo" to { store.editAnywhere(id) { r -> r.copy(clipPath = null) } })
                                        val tree = it.taxonomy
                                        if (bird.confidence != null && bird.taxonId in tree &&
                                            !(record.taxonId in tree && tree.isAncestorOrSelf(bird.taxonId, record.taxonId))
                                        ) suggestion = Suggestion(
                                            id, bird.taxonId, it.title(bird.taxonId),
                                            Presentation.confidence(bird.confidence).percent, bird.confidence,
                                            bird.threshold, audioModel, heard = true,
                                        )
                                    }
                                }
                            },
                            onLook = { bird -> go(Place.Sighting(draftOf(bird))) },
                            onKnow = {
                                scope.launch {
                                    val clip = runCatching {
                                        withContext(Dispatchers.IO) { store.saveClip(recorded(CLIP_SECONDS), Listener.SAMPLE_RATE) }
                                    }.getOrNull()
                                    val id = place.id
                                    if (clip == null) couldNotSave()
                                    else if (id == null) { sessionClips.add(clip); go(Place.Find(Why.Heard(clip))) }
                                    else {
                                        leaveListening()
                                        if (store.editAnywhere(id) { r -> r.copy(clipPath = clip) }) say("Sound added") else couldNotSave()
                                    }
                                }
                            },
                            onAskMicrophone = { askMicrophone.launch(Manifest.permission.RECORD_AUDIO) },
                            onOpenSettings = if (micRefused) ({ openPhoneSettings(context) }) else null,
                            onBack = ::leaveListening,
                        )
                    }
                }
            }
            said?.let { line ->
                Toast(
                    line,
                    // Clear of the buttons, which on the result are two rows deep.
                    above = when (here) {
                        Place.Home -> 92.dp
                        Place.Result -> 164.dp
                        is Place.Capture -> 180.dp
                        else -> 84.dp
                    },
                    onDone = { if (said === line) said = null },
                )
            }
        }
    }

    // -- over everything ------------------------------------------------------------------

    if (settings) SettingsSheet(
        lastBackup = remember(settings) { Backup.last(context) },
        waiting = drafts.size, enabled = book != null && !copying,
        updateNote = updateNote,
        onUpdate = { scope.launch { lookForUpdate() } },
        onCertainty = { settings = false; thresholdSheet = true },
        onBackUp = { settings = false; backUpTo.launch(Backup.fileName()) },
        onRestore = {
            settings = false
            // Not only zip: file managers disagree on what one is.
            restoreFrom.launch(arrayOf("application/zip", "application/octet-stream", "*/*"))
        },
        onDismiss = { settings = false },
    )
    if (thresholdSheet) ThresholdSheet(
        target = target, table = certaintyTable, certainty = judged?.rolled?.certainty,
        onChange = { target = it; Prefs.setTarget(context, it) },
        onDismiss = { thresholdSheet = false },
    )
    costly?.let { (bytes, then) ->
        AlertDialog(
            onDismissRequest = { costly = null },
            title = { Text("Use mobile data?") },
            text = { Text(megabytes(bytes)) },
            confirmButton = { TextButton({ costly = null; then() }) { Text("Download now") } },
            dismissButton = { TextButton({ costly = null }) { Text("Wait for wifi") } },
        )
    }
    askingWhere?.let {
        AlertDialog(
            onDismissRequest = { askingWhere = null },
            title = { Text("Remember where you saw things?") },
            text = { Text("Saved on this phone only.") },
            confirmButton = { TextButton({ allowWhere.launch(Where.PERMISSION) }) { Text("Allow location") } },
            dismissButton = { TextButton({ askingWhere = null }) { Text("Not now") } },
        )
    }
    sorting?.let { some ->
        AlertDialog(
            onDismissRequest = { sorting = null },
            title = { Text("Do they show the same thing?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        some.take(4).forEach { shot ->
                            Image(
                                shot.bitmap.asImageBitmap(), contentDescription = null,
                                modifier = Modifier.weight(1f).height(84.dp), contentScale = ContentScale.Crop,
                            )
                        }
                    }
                }
            },
            confirmButton = { TextButton({ sorting = null; took(some) }) { Text("Yes, one sighting") } },
            dismissButton = {
                TextButton({
                    sorting = null
                    queue = some.drop(1).map { stash(listOf(it)) }
                    took(some.take(1))
                }) { Text("No, ${some.size} sightings") }
            },
        )
    }
    crash?.let { report -> CrashSheet(report, onDismiss = { CrashLog.clear(context); crash = null }) }
    trouble?.let { TroubleDialog(it, onDismiss = { trouble = null }) }
    viewing?.let { PhotoViewer(it, onDismiss = { viewing = null }) }
}

/** Everything above a taxon that is worth keeping a sighting at. */
private fun broader(book: Book, taxonId: Int): List<Int> =
    LifeList.broader(book.taxonomy, taxonId).map { it.taxonId }
        // "Animalia" and "Arthropoda" are true and no help. Named steps, and the genus.
        .filter { it > 0 && (book.common(it) != null || book.rank(it) in listOf("genus", "family")) }
        .distinctBy { book.title(it) }.take(6)

private fun suggestionsFor(book: Book, record: Record): Suggestions {
    val id = record.taxonId
    if (id == 0 || id !in book.taxonomy) return Suggestions(
        broader = LifeList.startingPoints(book.taxonomy).map { it.taxonId }.distinctBy { book.title(it) },
    )
    val possible = if (book.isSpecies(id)) emptyList() else book.tree.possible(book.taxonomy, id).map { it.taxonId }
    return Suggestions(
        within = possible,
        withinTitle = "Danish species in ${book.title(id)}",
        broader = broader(book, id),
        original = record.refinedFrom?.takeIf { it != id && it in book.taxonomy },
    )
}

private fun nearestFrom(listener: Listener?, scored: Listener.Scored): Nearest {
    val node = listener?.taxonomy?.nodeOrNull(scored.taxonId)
    return Nearest(
        name = node?.let { it.vernacularEn ?: it.scientificName } ?: "taxon ${scored.taxonId}",
        rank = node?.rank ?: "unknown",
        score = scored.score,
    )
}

/**
 * The second before the files are read.
 *
 * Not an empty list: an empty life list and one that has not loaded yet look identical, and
 * telling somebody they have found nothing when they have found forty things is its own small
 * betrayal.
 */
@Composable
private fun Opening() {
    Column(Modifier.fillMaxSize().statusBarsPadding().padding(16.dp, 12.dp)) {
        Text("Life List", style = MaterialTheme.typography.headlineLarge)
    }
}

@Composable
private fun BoxScope.Toast(line: Said, above: Dp, onDone: () -> Unit) {
    LaunchedEffect(line) { delay(if (line.actions.isEmpty()) 4_500 else 8_000); onDone() }
    Row(
        Modifier
            .align(Alignment.BottomCenter)
            .navigationBarsPadding()
            .padding(start = 12.dp, end = 12.dp, bottom = above)
            .fillMaxWidth()
            .background(Look.Ink, MaterialTheme.shapes.large)
            .border(1.dp, Color.White, MaterialTheme.shapes.large)
            .heightIn(min = 56.dp)
            .padding(start = 16.dp, end = 4.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(line.text, color = Color.White, modifier = Modifier.weight(1f).padding(vertical = 10.dp))
        line.actions.forEach { (label, act) ->
            TextButton({ onDone(); act() }) {
                Text(label, color = Color.White, textDecoration = TextDecoration.Underline)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsSheet(
    lastBackup: String,
    waiting: Int,
    enabled: Boolean,
    updateNote: String?,
    onUpdate: () -> Unit,
    onCertainty: () -> Unit,
    onBackUp: () -> Unit,
    onRestore: () -> Unit,
    onDismiss: () -> Unit,
) {
    Sheet(onDismiss) {
        Column(
            Modifier.padding(16.dp, 0.dp, 16.dp, 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Heading("Settings")
            Press("How sure before naming", onCertainty, Modifier.fillMaxWidth())
            Press("Back up my list", onBackUp, Modifier.fillMaxWidth(), enabled = enabled)
            Quiet(lastBackup)
            if (waiting > 0) Quiet("Leaves out the $waiting not added yet")
            Press("Restore from a backup", onRestore, Modifier.fillMaxWidth(), enabled = enabled)
            // The only way to install this app is to sideload it, and "I see no difference" is
            // otherwise impossible to tell from "this is still last week's".
            Press("Look for a new version", onUpdate, Modifier.fillMaxWidth())
            Quiet(listOfNotNull("Version ${BuildConfig.VERSION_NAME}.", updateNote).joinToString(" "))
            Quiet("Sound model: BirdNET, CC BY-SA")
        }
    }
}

private const val NO_SOUND_MODEL = "The sound model is not downloaded."
