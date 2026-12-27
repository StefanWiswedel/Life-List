package dk.lifelist.app

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import android.view.KeyEvent
import androidx.core.content.ContextCompat
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import dk.lifelist.core.Checklist
import dk.lifelist.core.Certainties
import dk.lifelist.core.CertaintyTable
import dk.lifelist.core.Determiner
import dk.lifelist.core.Evidence
import dk.lifelist.core.Families
import dk.lifelist.core.Index
import dk.lifelist.core.LifeList
import dk.lifelist.core.LocationSource
import dk.lifelist.core.Names
import dk.lifelist.core.Presentation
import dk.lifelist.core.Record
import dk.lifelist.core.Rollup
import dk.lifelist.core.Taxon
import dk.lifelist.core.Sighting
import dk.lifelist.core.Spectrograph
import dk.lifelist.core.Taxonomy
import dk.lifelist.core.windowOverlaps
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.concurrent.thread

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        // First, so a crash during startup is still recorded.
        CrashLog.install(this)
        // Edge-to-edge is the default from targetSdk 35 whether asked for or not, so the
        // choice is only whether the app respects the insets or draws under the buttons.
        enableEdgeToEdge()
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
 * One surface.
 *
 * Home is your life list. Capture is a full-screen moment you enter on purpose and leave with
 * an X. The result slides in over it, and dismissing it puts you back on a list that just grew.
 * There is no tab bar, because there is nowhere else to be.
 *
 * A group opens on top of home rather than replacing it — the counts on the home screen were
 * going nowhere, which made them a scoreboard rather than a way in.
 */
private enum class Screen { HOME, GROUP, CAPTURE, THINKING, RESULT, LISTEN }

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

/** The sighting this screen has already put on the list, so a change of mind changes *it*. */
private data class Held(val id: String, val taxonId: Int, val photos: Int)

/** How much of the microphone to keep, in seconds, for saving a sample (§94). */
private const val TAPE_SECONDS = 60

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun App() {
    val context = LocalContext.current
    val store = remember { RecordStore.of(context) }
    val records by store.records.collectAsState()
    var trouble by remember { mutableStateOf(store.trouble) }
    val references = remember { ReferencePhotos(context) }
    val wikipedia = remember { Wikipedia(context) }
    val redList = remember { RedList(context) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()


    var screen by remember { mutableStateOf(Screen.HOME) }
    var group by remember { mutableStateOf<String?>(null) }
    var thresholdSheet by remember { mutableStateOf(false) }
    var viewing by remember { mutableStateOf<Viewing?>(null) }
    var readingAbout by remember { mutableStateOf<Int?>(null) }
    var openRecordId by remember { mutableStateOf<String?>(null) }
    var crash by remember { mutableStateOf(CrashLog.last(context)) }
    // Naming an identification yourself, straight off the result screen.
    var searchingAll by remember { mutableStateOf(false) }
    var keepingBroader by remember { mutableStateOf(false) }

    // The accuracy the person asked for, remembered across launches. The *threshold* is derived
    // from it per group at display time, so the same record re-renders honestly when the model
    // changes underneath it (spec §4.4).
    var target by remember { mutableFloatStateOf(Prefs.target(context)) }
    var caseIndex by remember { mutableIntStateOf(0) }

    // Listening. The session lives on a background thread and posts into these; a session is a
    // container of observations, not one observation, so `heard` is a list that grows.
    var listening by remember { mutableStateOf(false) }
    var heard by remember { mutableStateOf<List<Heard>>(emptyList()) }
    var listenedFor by remember { mutableFloatStateOf(0f) }
    var listenNote by remember { mutableStateOf<String?>(null) }
    var micGranted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val recorder = remember { Recorder() }
    // The picture of the sound, and the thing that fills it. Both outlive a session so the last
    // ten seconds are still on screen after "Stop listening" — the moment you most want to look
    // at what was there is just after you stopped.
    val spectrogram = remember { SpectrogramState() }
    val spectrograph = remember { Spectrograph(sampleRate = Listener.SAMPLE_RATE) }
    // The stretch of the session the app has decided not to trust, because the phone was
    // making the noise. Seconds since the session started, the same clock the windows use.
    var mutedFromS by remember { mutableFloatStateOf(0f) }
    var mutedToS by remember { mutableFloatStateOf(0f) }
    /** The best classes that never cleared the detection floor, for when nothing does. */
    var nearest by remember { mutableStateOf<List<Listener.Scored>>(emptyList()) }
    /**
     * The last minute of everything the microphone delivered, kept so it can be saved.
     *
     * Not for identifying — for *sending to somebody*. When the app hears nothing and you can
     * hear a blue tit, the only way to find out which of a dozen things went wrong is to run
     * the exact samples the model was given through the same graph off the phone. Every
     * explanation this session ruled out was ruled out on somebody else's recording; this is
     * the one that ends the guessing (§94).
     */
    val tape = remember { java.util.ArrayDeque<FloatArray>() }
    var taped by remember { mutableIntStateOf(0) }
    /** Clips written this session, so the ones no sighting used can be cleared away. */
    val sessionClips = remember { java.util.Collections.synchronizedList(mutableListOf<String>()) }
    /** Characters answered about the sighting on screen, by character key (§95). */
    var answers by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    /**
     * Whether the thing on screen might still be in front of you.
     *
     * The whole of §95 turns on this. A sighting that came from the camera a moment ago can be
     * photographed again and a photograph beats a memory; one opened from the camera roll
     * cannot, and then asking is all there is.
     */
    var fromCamera by remember { mutableStateOf(false) }
    val characterAssets = remember { CharacterAssets(context) }
    // Adding something you identified yourself, with no photograph and no model.
    var addingByName by remember { mutableStateOf(false) }
    val clipPlayer = rememberClipPlayer()
    val referenceAudio = remember { ReferenceAudio(context) }
    val occurrences = remember { OccurrenceIndex(context) }
    // 4.7 MB of JSON, parsed on a background thread the first time a group is opened rather
    // than at launch — the index is a screen you visit, and nobody pressing the camera button
    // should pay for it.
    val checklistAssets = remember { ChecklistAssets(context) }
    val largePhotos = remember { LargePhotos(context) }
    val checklist by produceState(Checklist.EMPTY, checklistAssets) {
        value = withContext(Dispatchers.IO) { checklistAssets.checklist }
    }
    /** Which family's full Danish roster is open, if any. */
    var openChecklistFamily by remember { mutableStateOf<Int?>(null) }
    var listener by remember { mutableStateOf<Listener?>(null) }
    val audioModel = remember(listener) {
        if (listener == null) "BirdNET"
        else runCatching { AudioAssets.modelName(context) }.getOrDefault("BirdNET")
    }

    // The photographs *with* what each knows about itself. Coordinates used to live in a
    // variable of their own that only one of the ways out of this screen remembered to clear,
    // so a sighting could inherit where the last one happened (§97).
    var shots by remember { mutableStateOf<List<Shot>>(emptyList()) }
    val photos = remember(shots) { shots.map { it.bitmap } }
    /** Goes up with every identification, so a slow answer cannot land on a newer photograph. */
    var attempt by remember { mutableIntStateOf(0) }
    var leafProbabilities by remember { mutableStateOf<FloatArray?>(null) }
    var failure by remember { mutableStateOf<String?>(null) }
    var held by remember { mutableStateOf<Held?>(null) }
    var picked by remember { mutableStateOf<Choice?>(null) }

    // Adding a photograph to a record that already exists, rather than to the one being made.
    var addingPhotoTo by remember { mutableStateOf<String?>(null) }
    // What the model says now that there are more photographs of the same individual. Offered,
    // never applied: the home screen promises "photograph one again and it may settle", and a
    // determination that silently rewrote itself would be a different and worse promise.
    var suggestion by remember { mutableStateOf<Suggestion?>(null) }

    // Loading a 335 MB session takes a moment, so it happens off the main thread and the
    // absence of a model is a state rather than a crash.
    //
    // It used to say that and not do it: `produceState` runs on the main thread, and the first
    // launch after every update copied 335 MB there.
    val vision = remember { lazy { TaxonomyAssets.loadTaxonomy(context) } }
    val loaded by produceState<Loaded?>(initialValue = null) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val taxonomy = vision.value
                val meta = TaxonomyAssets.loadMeta(context)
                Loaded(Identifier.openOrReport(context, taxonomy, meta.temperature), meta, taxonomy)
            }.getOrElse {
                Loaded(Identifier.Companion.Outcome.Failed("assets: ${it.message}"), null, null)
            }
        }
    }
    val identifier = (loaded?.outcome as? Identifier.Companion.Outcome.Ready)?.identifier

    /**
     * The tree the saved list is read against. Null only while the asset is still loading.
     *
     * v0.7.1 crashed on launch for anyone holding a single record because this was
     * `if (live) identifier.taxonomy else Demo.taxonomy` — and `live` requires an
     * identification to have already happened, so on every cold start the home screen was
     * handed a nineteen-node stand-in and asked to look up real taxa in it. `Taxonomy.node`
     * throws. There is no demo fallback here now, and there must never be one again: the demo
     * exists to give the *result* screen something to show, and the list is not the result
     * screen.
     */
    //
    // Wider than the camera's: everything the microphone can name and everything Denmark has
    // is in it too, because all three can be on the list (§97). And it no longer waits for the
    // model, which the list has never needed.
    val listTaxonomy by produceState<Taxonomy?>(initialValue = null) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val heard = runCatching {
                    TaxonomyAssets.loadTaxonomy(context, Listener.TAXONOMY_ASSET)
                }.getOrNull()
                Names.merge(listOfNotNull(vision.value, heard), checklistAssets.checklist)
            }.getOrElse { runCatching { vision.value }.getOrNull() }
        }
    }

    /** Over whatever is on screen. A snackbar sits behind an open sheet, where nobody sees it. */
    fun couldNotSave() {
        Toast.makeText(
            context,
            "That could not be saved. The phone may be out of space. Nothing was changed.",
            Toast.LENGTH_LONG,
        ).show()
    }

    val addPhotoToRecord = rememberLauncherForActivityResult(PickPhotos()) { uris ->
        val id = addingPhotoTo
        addingPhotoTo = null
        val room = MAX_PHOTOS - (records.firstOrNull { it.id == id }?.photoPaths?.size ?: MAX_PHOTOS)
        if (uris.isNotEmpty() && id != null) scope.launch {
            // Only as many as fit. The rest used to be written to disk and then forgotten.
            val paths = withContext(Dispatchers.IO) {
                store.savePhotos(
                    uris.take(room.coerceAtLeast(0))
                        .mapNotNull { runCatching { decodeSoftware(context, it) }.getOrNull() }
                )
            }
            if (paths.isNotEmpty()) {
                if (store.edit(id) { it.copy(photoPaths = it.photoPaths + paths) }) {
                    suggestion = null
                    store.records.value.firstOrNull { it.id == id }?.let { updated ->
                        reIdentify(identifier, updated) { suggestion = it }
                    }
                } else {
                    store.deleteFiles(paths)
                    couldNotSave()
                }
            }
            if (paths.size < uris.size) {
                Toast.makeText(
                    context,
                    if (uris.size > room) "A sighting holds $MAX_PHOTOS photos, so ${paths.size} of ${uris.size} were added."
                    else "${uris.size - paths.size} of those photos could not be added.",
                    Toast.LENGTH_LONG,
                ).show()
            }
        }
    }


    val live = identifier != null && leafProbabilities != null
    val answerTaxonomy = if (live) identifier!!.taxonomy else Demo.taxonomy
    val probabilities = if (live) leafProbabilities!! else Demo.cases[caseIndex].probabilities

    val certaintyTable = loaded?.meta?.certainty ?: CertaintyTable.EMPTY
    val targeted = Certainties.rollup(answerTaxonomy, probabilities, certaintyTable, target)
    val rollup = targeted.result
    val threshold = targeted.certainty.threshold
    val answer = Presentation.present(answerTaxonomy, rollup)

    // On the list, under this name, with these photographs. Anything else is still to be kept.
    val kept = held?.let {
        it.taxonId == (picked?.taxonId ?: answer.taxonId) && it.photos == shots.size
    } ?: false

    // The contenders a hedge can hand back. Built from the full probability vector rather than
    // the top-five candidate list, so a genus holding one of the top five still gets to ask.
    val choices = remember(rollup, answerTaxonomy) {
        LifeList.choices(answerTaxonomy, probabilities, rollup.taxonId).map { candidate ->
            val node = answerTaxonomy.node(candidate.taxonId)
            val confidence = Presentation.confidence(candidate.probability)
            Choice(
                taxonId = candidate.taxonId,
                name = Presentation.styleName(node.scientificName, node.rank).annotated(),
                vernacular = node.vernacularEn,
                percent = confidence.percent,
                fraction = confidence.barFraction,
                photo = references.photo(candidate.taxonId),
            )
        }
    }

    /** Run the model, and use the answer only if nothing has moved on since. */
    fun runModel(model: Identifier) {
        val mine = attempt
        val bitmaps = shots.map { it.bitmap }
        scope.launch {
            val answered = withContext(Dispatchers.Default) {
                runCatching { model.identify(bitmaps) }
            }
            if (mine != attempt || screen != Screen.THINKING) return@launch
            answered.fold(
                onSuccess = { leafProbabilities = it },
                onFailure = { failure = "${it::class.simpleName}: ${it.message}" },
            )
            screen = Screen.RESULT
        }
    }

    // One place that starts an identification: whichever arrives last of the photograph and the
    // model. A photograph taken before the model was ready used to be shown the demo answer.
    LaunchedEffect(attempt, loaded) {
        if (screen != Screen.THINKING) return@LaunchedEffect
        val ready = loaded ?: return@LaunchedEffect
        val model = (ready.outcome as? Identifier.Companion.Outcome.Ready)?.identifier
        if (model != null && shots.isNotEmpty()) {
            runModel(model)
        } else {
            // No model in this build: still show the demo answer, but not instantly, or the
            // shutter appears not to have done anything at all.
            val mine = attempt
            delay(700)
            if (mine == attempt && screen == Screen.THINKING) screen = Screen.RESULT
        }
    }

    fun identify(next: List<Shot>, justTaken: Boolean = false) {
        shots = next
        fromCamera = justTaken
        answers = emptyMap()
        leafProbabilities = null
        failure = null
        picked = null
        screen = Screen.THINKING
        attempt++
    }

    /** Nothing in hand: the next photograph is a new sighting. */
    fun fresh() {
        attempt++
        shots = emptyList()
        held = null
        leafProbabilities = null
        failure = null
        picked = null
    }

    fun took(taken: List<Shot>) {
        if (taken.isEmpty()) {
            // Only a build with no model at all has an example to show. Anywhere else this is a
            // camera that was not ready, and an invented answer is the last thing to offer.
            if (loaded?.outcome is Identifier.Companion.Outcome.NotBundled) {
                identify(shots)
            } else {
                Toast.makeText(
                    context, "No photo was taken. Try once more.", Toast.LENGTH_SHORT,
                ).show()
            }
            return
        }
        // Straight to the camera roll, before anything else can go wrong. Losing a photograph
        // by backing out of the wrong screen is not a trade-off anyone agreed to.
        val shot = taken.filter { it.evidence.fromCamera }
        if (shot.isNotEmpty()) {
            thread { shot.forEach { Gallery.save(context, it.bitmap) } }
        }
        identify((shots + taken).take(MAX_PHOTOS), justTaken = shot.isNotEmpty())
    }

    // Straight from the home screen into an identification, skipping the camera entirely.
    // Same contract as the capture screen's picker: several images, one sighting. Declared
    // after `took` because that is what it calls, and a local function does not exist above
    // its own declaration.
    //
    // Decoding runs off the main thread: six full-resolution photographs is a visible stall
    // on the frame that should be drawing the transition into the thinking screen.
    val pickForNewRecord = rememberLauncherForActivityResult(PickPhotos()) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            scope.launch {
                took(withContext(Dispatchers.IO) { uris.mapNotNull { shotFrom(context, it) } })
            }
        }
    }

    // Both location permissions in one request rather than two launchers firing together: a
    // second dialog raised while the first is up is simply dropped. Declining either costs a
    // field on the record, never a sighting.
    //
    // Declared after `pickForNewRecord` because it finishes by opening it: the gallery button
    // has to ask *before* the picker rather than on the way into the camera it never visits,
    // and a dialog the user answers should hand them straight on to what they were doing.
    var pickAfterPermissions by remember { mutableStateOf(false) }

    val askWhere = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        if (pickAfterPermissions) {
            pickAfterPermissions = false
            pickForNewRecord.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
            )
        }
    }

    var menu by remember { mutableStateOf(false) }
    var copying by remember { mutableStateOf(false) }

    /** Every photograph is copied, so this can take a while, and says how it went either way. */
    fun copyList(doing: String, failed: String, work: () -> String) {
        copying = true
        scope.launch {
            val note = launch {
                snackbar.showSnackbar(doing, duration = SnackbarDuration.Indefinite)
            }
            val result = withContext(Dispatchers.IO) { runCatching(work) }
            note.cancel()
            copying = false
            snackbar.showSnackbar(
                result.getOrElse { "$failed ${it.message ?: it::class.simpleName}." },
                duration = SnackbarDuration.Long,
                withDismissAction = true,
            )
        }
    }

    val backUpTo = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")
    ) { to ->
        val tree = listTaxonomy
        if (to != null && tree != null) {
            copyList("Backing up. Keep the app open.", "The backup did not finish:") {
                Backup.write(context, store, tree, to)
            }
        }
    }

    val restoreFrom = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { from ->
        if (from != null) {
            copyList("Restoring. Keep the app open.", "Nothing was restored:") {
                Backup.read(context, store, from)
            }
        }
    }

    fun startOver() {
        screen = Screen.HOME
        fresh()
        caseIndex = (caseIndex + 1) % Demo.cases.size
    }

    // Back, in the order a person means it. Un-picking a species used to throw the whole
    // identification away and land on the home screen, so the photograph had to be taken again.
    BackHandler(enabled = screen != Screen.HOME) {
        when {
            screen == Screen.RESULT && picked != null -> picked = null
            screen == Screen.RESULT || screen == Screen.THINKING -> startOver()
            screen == Screen.LISTEN -> { recorder.stop(); screen = Screen.HOME }
            screen == Screen.CAPTURE && photos.isNotEmpty() -> screen = Screen.RESULT
            else -> { screen = Screen.HOME; group = null }
        }
    }

    // Asked while the user is already granting the camera, not after the first sighting is
    // ready to be saved — which was too late for the record that prompted it.
    LaunchedEffect(screen) {
        if (screen != Screen.CAPTURE) return@LaunchedEffect
        val wanted = missingLocationPermissions(context)
        if (wanted.isNotEmpty()) askWhere.launch(wanted)
    }

    val askMicrophone = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> micGranted = granted }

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
            store.edit(id) {
                if (it.latitude != null) it else it.copy(
                    latitude = latitude,
                    longitude = longitude,
                    place = it.place ?: place,
                    locationSource = if (at == null) LocationSource.DEVICE else LocationSource.PHOTO,
                )
            }
        }
    }

    /**
     * Run a session on a background thread.
     *
     * Every window is scored and identified as it arrives, so the list grows while the bird is
     * still singing. A species already on the list is *updated* rather than repeated when a
     * later window hears it better — a blackbird singing for two minutes is one record, not
     * twenty-four, and the best window is the one worth keeping.
     */
    /**
     * Put a sighting on the list, and find out where it was afterwards.
     *
     * The location is filled in on a background thread rather than waited for: a fix takes up
     * to 2.5 s and the record should land the instant the button is pressed. DEVICE, not PHOTO
     * — the phone knows where it is, and for something seen or heard a moment ago that is the
     * same place. A photograph is the case where those two can differ by three days and a
     * sofa (§34).
     */
    fun keep(
        taxonId: Int,
        determinedBy: Determiner,
        confidence: Float?,
        threshold: Float,
        clipPath: String? = null,
        modelVersion: String = "none",
    ): String? {
        val id = store.newId()
        val saved = store.add(
            Record(
                id = id,
                taxonId = taxonId,
                observedAt = System.currentTimeMillis(),
                photoPaths = emptyList(),
                threshold = threshold,
                modelVersion = modelVersion,
                determinedBy = determinedBy,
                confidence = confidence,
                clipPath = clipPath,
            )
        )
        if (!saved) {
            couldNotSave()
            return null
        }
        locate(id, null)
        return id
    }

    fun startListening() {
        val model = listener ?: run {
            listenNote = "The audio model is not in this build."
            return
        }
        store.discardClips(synchronized(sessionClips) { sessionClips.toList() })
        sessionClips.clear()
        heard = emptyList()
        listenedFor = 0f
        listening = true
        listenNote = null
        spectrograph.reset()
        spectrogram.clear()
        mutedFromS = 0f
        mutedToS = 0f
        nearest = emptyList()
        tape.clear()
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

    // A phone lying in the grass listening is not being touched, and the display timing out
    // takes the microphone with it.
    val view = LocalView.current
    DisposableEffect(listening) {
        view.keepScreenOn = listening
        onDispose { view.keepScreenOn = false }
    }

    // Opened when the screen is first visited, not at launch: mapping 149 MB for a feature
    // nobody has opened is a second of cold start spent on nothing.
    LaunchedEffect(screen) {
        if (screen != Screen.LISTEN || listener != null) return@LaunchedEffect
        thread {
            when (val outcome = Listener.openOrReport(context)) {
                is Listener.Companion.Outcome.Ready -> listener = outcome.listener
                is Listener.Companion.Outcome.NotBundled ->
                    listenNote = "This build does not carry the audio model."
                is Listener.Companion.Outcome.Failed ->
                    listenNote = "The audio model would not open — ${outcome.reason}"
            }
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            when (screen) {
                Screen.HOME -> TopAppBar(
                    // The version rides next to the title because the only way to install this
                    // app is to sideload an APK, and "I don't see any difference" is otherwise
                    // impossible to tell apart from "I am still on last week's build".
                    title = {
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text("Life List", style = MaterialTheme.typography.titleLarge)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                BuildConfig.VERSION_NAME,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.outline,
                                modifier = Modifier.padding(bottom = 3.dp),
                            )
                        }
                    },
                    actions = {
                        IconButton(onClick = { thresholdSheet = true }) {
                            Icon(Icons.Outlined.Tune, contentDescription = "How sure before it commits")
                        }
                        Box {
                            IconButton(onClick = { menu = true }) {
                                Icon(Icons.Filled.MoreVert, contentDescription = "Back up and restore")
                            }
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                DropdownMenuItem(
                                    text = {
                                        Column {
                                            Text("Back up my list")
                                            Text(
                                                Backup.last(context),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    },
                                    enabled = listTaxonomy != null && !copying,
                                    onClick = { menu = false; backUpTo.launch(Backup.fileName()) },
                                )
                                DropdownMenuItem(
                                    text = { Text("Restore from a backup") },
                                    enabled = !copying,
                                    onClick = {
                                        menu = false
                                        // Not only zip: file managers disagree on what one is.
                                        restoreFrom.launch(
                                            arrayOf("application/zip", "application/octet-stream", "*/*")
                                        )
                                    },
                                )
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                        titleContentColor = MaterialTheme.colorScheme.onBackground,
                    ),
                )

                Screen.LISTEN -> TopAppBar(
                    title = { Text("Listen", style = MaterialTheme.typography.titleLarge) },
                    navigationIcon = {
                        IconButton(onClick = { recorder.stop(); screen = Screen.HOME }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                        titleContentColor = MaterialTheme.colorScheme.onBackground,
                    ),
                )

                Screen.GROUP -> TopAppBar(
                    title = { },
                    navigationIcon = {
                        IconButton(onClick = { screen = Screen.HOME; group = null }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                    ),
                )

                // Capture and result are full-bleed photographs and draw their own controls
                // over the image, which is what makes them feel like moments.
                else -> Unit
            }
        },
    ) { insets ->
        AnimatedContent(
            targetState = screen,
            transitionSpec = {
                when {
                    targetState == Screen.CAPTURE ->
                        (slideInVertically { it } + fadeIn()) togetherWith fadeOut()
                    initialState == Screen.CAPTURE && targetState != Screen.THINKING ->
                        fadeIn() togetherWith (slideOutVertically { it } + fadeOut())
                    targetState == Screen.HOME ->
                        (slideInHorizontally { -it / 6 } + fadeIn()) togetherWith
                            (slideOutHorizontally { it / 4 } + fadeOut())
                    else ->
                        (slideInHorizontally { it / 5 } + fadeIn()) togetherWith
                            (slideOutHorizontally { -it / 8 } + fadeOut())
                }
            },
            label = "screen",
        ) { current ->
            when (current) {
                Screen.HOME -> Box(Modifier.fillMaxSize().padding(insets)) {
                    val tree = listTaxonomy
                    if (tree == null) {
                        Opening()
                    } else {
                        HomeScreen(
                            taxonomy = tree,
                            records = records,
                            onOpenRecord = { openRecordId = it.id },
                            onOpenGroup = { group = it; screen = Screen.GROUP },
                            // A recent card is 116dp, so it asks for a bigger decode than the
                            // 44dp roster does. The cache is keyed by size, so both are right.
                            referencePhotoFor = { references.thumbnail(it, pixels = 360) },
                            standings = remember(checklist, records) {
                                Index.groups(checklist, records)
                            },
                        )
                    }
                    WaysIn(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .safeDrawingPadding()
                            .padding(18.dp),
                        onFromPhotos = {
                            fresh()
                            // Ask *before* the picker, not on the way into the camera. This
                            // button never visits the capture screen, so a photograph chosen
                            // here used to arrive with its coordinates stripped and the record
                            // honestly but wrongly said "from your phone" (§56).
                            val wanted = missingLocationPermissions(context)
                            if (wanted.isEmpty()) {
                                pickForNewRecord.launch(
                                    PickVisualMediaRequest(
                                        ActivityResultContracts.PickVisualMedia.ImageOnly
                                    )
                                )
                            } else {
                                pickAfterPermissions = true
                                askWhere.launch(wanted)
                            }
                        },
                        onByName = { addingByName = true },
                        onListen = {
                            screen = Screen.LISTEN
                            if (!micGranted) {
                                askMicrophone.launch(Manifest.permission.RECORD_AUDIO)
                            }
                        },
                        onCamera = { fresh(); screen = Screen.CAPTURE },
                    )
                }

                Screen.GROUP -> Box(Modifier.fillMaxSize().padding(insets)) {
                    val tree = listTaxonomy
                    if (tree == null) {
                        Opening()
                    } else {
                        GroupScreen(
                            taxonomy = tree,
                            label = group.orEmpty(),
                            records = records.filter {
                                LifeList.groupOf(tree, it.taxonId) == group
                            },
                            onOpenRecord = { openRecordId = it.id },
                            danishTotals = redList.familyTotals,
                            onOpenTaxon = { readingAbout = it },
                            thumbnailFor = { references.thumbnail(it) },
                            index = remember(checklist, group, records) {
                                Index.families(checklist, group.orEmpty(), records)
                            },
                            standing = remember(checklist, group, records) {
                                Index.groups(checklist, records).firstOrNull { it.label == group }
                            },
                            onOpenFamily = { openChecklistFamily = it },
                            heroFor = { references.thumbnail(heroOf(checklist, it), pixels = 240) },
                        )
                    }
                }

                Screen.LISTEN -> Box(Modifier.fillMaxSize().padding(insets)) {
                    ListenScreen(
                        spectrogram = spectrogram,
                        muted = listening && mutedToS > listenedFor,
                        playing = clipPlayer.playing,
                        onPlay = { path ->
                            // Mute first, unmute on the way out: a clip that starts sounding
                            // before the flag is set has already leaked into a window.
                            val at = listenedFor
                            val sounding = clipPlayer.toggle(path) {
                                mutedToS = listenedFor
                            }
                            if (sounding != null) {
                                mutedFromS = at
                                mutedToS = Float.POSITIVE_INFINITY
                            } else {
                                mutedToS = listenedFor
                            }
                        },
                        referenceFor = { referenceAudio.clip(it) },
                        referencesBundled = referenceAudio.available,
                        thumbnailFor = { references.thumbnail(it) },
                        listening = listening,
                        heard = heard,
                        elapsedSeconds = listenedFor,
                        // The audio taxonomy, not the camera's: BirdNET's classes live in
                        // their own tree and a near miss looked up in the vision taxonomy is
                        // a number with no name on it.
                        onShareSample = {
                            scope.launch {
                                val near = nearest.map { scored -> nearestFrom(listener, scored) }
                                val notes = SoundSample.notes(recorder.facts, heard, near)
                                runCatching {
                                    withContext(Dispatchers.IO) {
                                        val whole = synchronized(tape) {
                                            FloatArray(tape.sumOf { it.size }).also { out ->
                                                var at = 0
                                                tape.forEach { it.copyInto(out, at); at += it.size }
                                            }
                                        }
                                        SoundSample.share(context, whole, Listener.SAMPLE_RATE, notes)
                                    }
                                }.onFailure {
                                    snackbar.showSnackbar("Could not share it: ${it.message}")
                                }
                            }
                        },
                        canShareSample = taped > Listener.SAMPLE_RATE,
                        nearest = remember(nearest, listener) {
                            nearest.map { nearestFrom(listener, it) }
                        },
                        permission = micGranted,
                        modelReady = listener != null,
                        note = listenNote,
                        onStart = ::startListening,
                        onStop = { recorder.stop() },
                        onSave = { entry ->
                            val id = keep(
                                taxonId = entry.taxonId,
                                determinedBy = Determiner.MODEL,
                                confidence = entry.confidence,
                                threshold = entry.threshold,
                                clipPath = entry.clipPath,
                                modelVersion = audioModel,
                            )
                            if (id != null) {
                                heard = heard.map {
                                    if (it.taxonId == entry.taxonId) it.copy(saved = true) else it
                                }
                                scope.launch { snackbar.showSnackbar("Added to your list") }
                            }
                        },
                    )
                }

                Screen.CAPTURE -> CaptureScreen(
                    onCapture = { took(it) },
                    onClose = { if (photos.isEmpty()) startOver() else screen = Screen.RESULT },
                    addingTo = photos.size,
                )

                Screen.THINKING -> ThinkingScreen(
                    photo = photos.lastOrNull(),
                    note = thinkingNote(loaded, identifier),
                )

                Screen.RESULT -> ResultScreen(
                    narrowing = remember(answer, answers, fromCamera, characterAssets) {
                        narrowingFor(
                            answer, answerTaxonomy, characterAssets, answers,
                            fresh = fromCamera,
                        ) { character, chosen -> answers = answers + (character.key to chosen) }
                    },
                    answer = answer,
                    isFirst = LifeList.isFirst(records, picked?.taxonId ?: answer.taxonId),
                    photos = photos,
                    reference = references.photo(picked?.taxonId ?: answer.taxonId),
                    referenceCredit = references.credit(picked?.taxonId ?: answer.taxonId),
                    article = wikipedia.article(picked?.taxonId ?: answer.taxonId),
                    choices = choices,
                    picked = picked,
                    onPick = { picked = it },
                    keepable = live,
                    onKeep = {
                        val node = picked?.taxonId ?: answer.taxonId
                        // `live` guards the store: the demo taxonomy's ids mean nothing to the
                        // real one, and saving one would put a record in the list that no
                        // taxonomy can resolve.
                        if (live && !kept && node != 0) {
                            val facts = Sighting.of(
                                shots.map { it.evidence }, System.currentTimeMillis()
                            )
                            // Nothing cleared the bar, so there is no answer of the model's to
                            // keep beside yours.
                            val said = answer.taxonId != 0
                            // A tap is not a model prediction and must not be reported as one
                            // (§20). What the model said is kept alongside.
                            fun determined(record: Record) = record.copy(
                                taxonId = node,
                                threshold = threshold,
                                determinedBy = if (picked != null) Determiner.USER
                                else Determiner.MODEL,
                                refinedFrom = answer.taxonId.takeIf { picked != null && said },
                                confidence = answer.confidence.probability.takeIf { said },
                            )
                            // Still there? It may have been deleted from the list since.
                            val before = held?.takeIf { h -> records.any { it.id == h.id } }
                            val first = LifeList.isFirst(records, node)
                            val wanted = photos.drop(before?.photos ?: 0)
                            val paths = store.savePhotos(wanted)
                            val id = before?.id ?: store.newId()
                            val saved = if (before != null) {
                                store.edit(id) {
                                    determined(it).copy(photoPaths = it.photoPaths + paths)
                                }
                            } else {
                                store.add(
                                    determined(
                                        Record(
                                            id = id,
                                            taxonId = node,
                                            observedAt = facts.observedAt,
                                            photoPaths = paths,
                                            threshold = threshold,
                                            modelVersion = loaded?.meta?.version ?: "unknown",
                                            determinedBy = Determiner.MODEL,
                                        )
                                    )
                                )
                            }
                            if (!saved) {
                                store.deleteFiles(paths)
                                couldNotSave()
                            } else {
                                held = Held(id, node, photos.size)
                                val total = LifeList.totals(
                                    listTaxonomy ?: answerTaxonomy, store.records.value
                                ).taxa
                                val lost = wanted.size - paths.size
                                val message = listOfNotNull(
                                    when {
                                        before != null -> "Changed on your list."
                                        first -> "Added. That is $total on your list."
                                        else -> "Added to your list."
                                    },
                                    "That photo has no date, so it is under today."
                                        .takeIf { before == null && !facts.dated },
                                    "$lost of the photos could not be saved.".takeIf { lost > 0 },
                                ).joinToString(" ")
                                scope.launch { snackbar.showSnackbar(message) }
                                // Off the main thread: a fix waits up to 2.5 s and reverse
                                // geocoding hits the network. The record is already saved, so
                                // a slow or absent answer costs nothing. A gallery photograph
                                // that does not know where it was taken stays that way.
                                if (before == null) {
                                    val at = facts.latitude?.let { lat ->
                                        facts.longitude?.let { lat to it }
                                    }
                                    if (at != null || facts.askPhone) locate(id, at)
                                }
                            }
                        }
                    },
                    onAddPhoto = { screen = Screen.CAPTURE },
                    onRetake = { fresh(); screen = Screen.CAPTURE },
                    onBack = { if (picked != null) picked = null else startOver() },
                    onOpenPhoto = { bitmap, label -> viewing = Viewing.Live(bitmap, label) },
                    onOpenTaxon = { readingAbout = it },
                    onSearchAll = { searchingAll = true },
                    onKeepBroader = { keepingBroader = true },
                    kept = kept,
                    heldAs = held?.taxonId,
                    modelNote = note(loaded, identifier, leafProbabilities, photos, failure),
                )
            }
        }
    }

    if (thresholdSheet) {
        ThresholdSheet(
            target = target,
            table = certaintyTable,
            certainty = if (live) targeted.certainty else null,
            onChange = {
                target = it
                Prefs.setTarget(context, it)
            },
            onDismiss = { thresholdSheet = false },
        )
    }

    // Resolved rather than asserted, and with no state written during composition —
    // assigning to `openRecordId` from here would schedule a recomposition from inside one.
    // Looked up by id rather than held as an object, so an edit made inside the sheet is
    // visible in the sheet that made it.
    val openRecord = openRecordId?.let { id -> records.firstOrNull { it.id == id } }
    val names = listTaxonomy
    if (openRecord != null && names != null) {
        RecordSheet(
            playingClip = clipPlayer.playing,
            onPlayClip = { clipPlayer.toggle(it) },
            referenceAudio = referenceAudio,
            referencePhotoFor = { references.photo(it) },
            referenceCreditFor = { references.credit(it) },
            taxonomy = names,
            record = openRecord,
            article = wikipedia.article(openRecord.taxonId),
            redListStatus = redList.notable(openRecord.taxonId),
            familyProgress = remember(openRecord.taxonId, records, redList) {
                runCatching {
                    Families.progressFor(
                        names, records, openRecord.taxonId, redList.familyTotals
                    )
                }.getOrNull()
            },
            onOpenPhoto = { path -> viewing = Viewing.Stored(path) },
            onAddPhoto = {
                addingPhotoTo = openRecord.id
                addPhotoToRecord.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                )
            },
            onRefine = { taxonId ->
                if (taxonId != openRecord.taxonId) {
                    if (store.edit(openRecord.id) {
                            LifeList.refine(names, it, taxonId, Determiner.USER)
                        }
                    ) scope.launch { snackbar.showSnackbar("Settled — saved as your determination") }
                    else couldNotSave()
                }
            },
            onCorrect = { taxonId ->
                // Picking the name it already has is agreeing with it, and used to crash.
                if (taxonId != openRecord.taxonId) {
                    if (store.edit(openRecord.id) {
                            LifeList.correct(names, it, taxonId, Determiner.USER)
                        }
                    ) {
                        suggestion = null
                        scope.launch { snackbar.showSnackbar("Corrected — saved as your determination") }
                    } else {
                        couldNotSave()
                    }
                }
            },
            onEdit = { how ->
                if (store.edit(openRecord.id, how)) {
                    scope.launch { snackbar.showSnackbar("Saved") }
                } else {
                    couldNotSave()
                }
            },
            onDelete = {
                // Held rather than written over, so "Undo" has something to put back. The
                // photographs are left on disk until the snackbar goes: a life list that
                // deletes the picture the instant you tap is one you cannot change your mind
                // about, and the whole reason this button exists is that people do.
                val removed = openRecord
                openRecordId = null
                if (!store.delete(removed.id)) couldNotSave() else scope.launch {
                    val result = snackbar.showSnackbar(
                        message = "Sighting deleted",
                        actionLabel = "Undo",
                        duration = SnackbarDuration.Long,
                    )
                    if (result == SnackbarResult.ActionPerformed) {
                        if (!store.add(removed)) couldNotSave()
                    } else {
                        // A clip can stand behind more than one bird heard in the same window.
                        thread {
                            store.deleteFiles(removed.photoPaths)
                            store.discardClips(listOfNotNull(removed.clipPath))
                        }
                    }
                }
            },
            suggestion = suggestion?.takeIf { it.recordId == openRecord.id },
            onUseSuggestion = {
                suggestion?.let { offer ->
                    val saved = store.edit(offer.recordId) {
                        it.copy(
                            taxonId = offer.taxonId,
                            confidence = offer.probability,
                            // Still the model's call, not the user's — it simply had more to
                            // look at. Recording it as a user determination would be a lie.
                            determinedBy = Determiner.MODEL,
                            refinedFrom = it.refinedFrom ?: it.taxonId,
                        )
                    }
                    if (saved) suggestion = null else couldNotSave()
                }
            },
            onDismissSuggestion = { suggestion = null },
            onDismiss = { openRecordId = null },
        )
    }

    // A taxon the model's tree does not contain now has somewhere else to be looked up: most
    // of Denmark is outside the model's 3,482, and a species you tapped in the index has to
    // open a page rather than silently do nothing.
    val aboutId = readingAbout
    val aboutNode = aboutId?.let { (listTaxonomy ?: answerTaxonomy).nodeOrNull(it) }
    val aboutListed = aboutId?.let { checklist.species[it] }
    if (aboutId != null && (aboutNode != null || aboutListed != null)) {
        val scientific = aboutNode?.scientificName ?: aboutListed!!.scientificName
        val rank = aboutNode?.rank ?: "species"

        // The bundled photograph first, always, and a bigger one behind it if this species
        // ships the small tier and the phone has signal. Never waited for, never spun over:
        // the screen is already showing a photograph, so a fetch that does not land is a
        // thing nobody needs told about (§85).
        val aboutPhoto by produceState(references.photo(aboutId), aboutId) {
            val bundled = references.photo(aboutId)
            value = bundled
            largePhotos.cached(aboutId)?.let { value = it; return@produceState }
            val credit = references.credit(aboutId) ?: return@produceState
            val photoId = credit.photo ?: return@produceState
            withContext(Dispatchers.IO) {
                largePhotos.fetch(aboutId, photoId, credit.ext ?: "jpeg")
            }?.let { value = it }
        }
        TaxonSheet(
            brief = TaxonBrief(
                taxonId = aboutId,
                name = Presentation.styleName(scientific, rank).annotated(),
                vernacular = aboutNode?.vernacularEn ?: aboutListed?.vernacularEn,
                rank = rank,
                photo = aboutPhoto,
                credit = references.credit(aboutId),
                article = wikipedia.article(aboutId),
                clip = referenceAudio.clip(aboutId),
                clipCredit = referenceAudio.credit(aboutId),
                occurrence = occurrences.forTaxon(aboutId),
                family = Families.familyOf(listTaxonomy ?: answerTaxonomy, aboutId)?.scientificName
                    ?: aboutListed?.familyId?.let { checklist.families[it]?.name },
            ),
            onOpenPhoto = { bitmap, label -> viewing = Viewing.Live(bitmap, label) },
            onDismiss = { readingAbout = null },
            playingClip = clipPlayer.playing,
            onPlayClip = { clipPlayer.toggle(it) },
        )
    }

    // A family opened from the index: every Danish species in it, yours first.
    val rosterFamily = openChecklistFamily
    if (rosterFamily != null) {
        val family = checklist.families[rosterFamily]
        if (family == null) {
            openChecklistFamily = null
        } else {
            ChecklistFamilySheet(
                family = family,
                members = remember(checklist, rosterFamily, records) {
                    Index.members(checklist, rosterFamily, records)
                },
                onOpenTaxon = { readingAbout = it },
                onDismiss = { openChecklistFamily = null },
                thumbnailFor = { references.thumbnail(it) },
            )
        }
    }

    if (addingByName && names != null) {
        AddByNameSheet(
            taxonomy = names,
            onPick = { taxon ->
                addingByName = false
                // No confidence and no threshold, because nothing was thresholded. The record
                // page reads those two as "there was no model here" (`unaided`) and prints
                // neither, rather than printing an empty frame around machinery that was
                // never involved.
                openRecordId = keep(
                    taxonId = taxon.taxonId,
                    determinedBy = Determiner.USER,
                    confidence = null,
                    threshold = 0f,
                )
            },
            onDismiss = { addingByName = false },
        )
    }

    if (searchingAll) {
        TaxonSearchSheet(
            taxonomy = listTaxonomy ?: answerTaxonomy,
            onPick = { taxon ->
                searchingAll = false
                // Becomes the answer on screen, with no percentage attached — there is no
                // model number behind a name the user found themselves.
                picked = Choice(
                    taxonId = taxon.taxonId,
                    name = Presentation.styleName(taxon.scientificName, taxon.rank).annotated(),
                    vernacular = taxon.vernacularEn,
                    percent = null,
                    fraction = null,
                    photo = references.photo(taxon.taxonId),
                )
            },
            onDismiss = { searchingAll = false },
        )
    }

    if (keepingBroader) {
        BroaderSheet(
            taxonomy = listTaxonomy ?: answerTaxonomy,
            taxonId = picked?.taxonId ?: answer.taxonId,
            onPick = { taxon ->
                keepingBroader = false
                picked = Choice(
                    taxonId = taxon.taxonId,
                    name = Presentation.styleName(taxon.scientificName, taxon.rank).annotated(),
                    vernacular = taxon.vernacularEn,
                    percent = null,
                    fraction = null,
                    photo = references.photo(taxon.taxonId),
                )
            },
            onDismiss = { keepingBroader = false },
        )
    }

    crash?.let { report ->
        CrashSheet(report, onDismiss = { CrashLog.clear(context); crash = null })
    }

    trouble?.let { TroubleDialog(it, onDismiss = { trouble = null }) }

    viewing?.let { PhotoViewer(it, onDismiss = { viewing = null }) }

    LaunchedEffect(loaded) {
        val outcome = loaded?.outcome
        if (outcome is Identifier.Companion.Outcome.Failed) {
            snackbar.showSnackbar("Model failed to load — ${outcome.reason}")
        }
    }
}

private fun nearestFrom(listener: Listener?, scored: Listener.Scored): Nearest {
    val node = listener?.taxonomy?.nodeOrNull(scored.taxonId)
    return Nearest(
        name = node?.let { it.vernacularEn ?: it.scientificName } ?: "taxon ${scored.taxonId}",
        rank = node?.rank ?: "unknown",
        score = scored.score,
    )
}

private fun thinkingNote(loaded: Loaded?, identifier: Identifier?): String = when {
    loaded == null -> "Getting the model ready — this takes a moment the first time."
    identifier == null -> "No model in this build — showing an example."
    else -> "On this phone. Nothing leaves it."
}

private fun note(
    loaded: Loaded?,
    identifier: Identifier?,
    probabilities: FloatArray?,
    photos: List<Bitmap>,
    failure: String?,
): String = when {
    failure != null -> "Identification failed — $failure"
    loaded == null -> "Getting the model ready…"
    loaded.outcome is Identifier.Companion.Outcome.NotBundled ->
        "No model in this build — showing an example"
    loaded.outcome is Identifier.Companion.Outcome.Failed ->
        "Model failed to load — ${(loaded.outcome as Identifier.Companion.Outcome.Failed).reason}"
    identifier != null && probabilities == null && photos.isNotEmpty() -> "Identifying…"
    identifier != null && probabilities != null ->
        "Model ${loaded.meta?.version ?: "?"} · ${loaded.meta?.nTaxa ?: 0} taxa" +
            if (photos.size > 1) " · ${photos.size} photos fused" else ""
    else -> "Example result — take a photo to use the model"
}

/**
 * What came back from the asset load.
 *
 * The taxonomy is held here rather than only on the [Identifier], because the two fail
 * independently: a 350 MB ONNX session can refuse to open on a device where an 850 kB JSON
 * file parses perfectly. The life list needs only the taxonomy, so it should not be taken
 * hostage by the model.
 */
data class Loaded(
    val outcome: Identifier.Companion.Outcome,
    val meta: TaxonomyAssets.Meta?,
    val taxonomy: dk.lifelist.core.Taxonomy? = null,
)


/**
 * The second before the taxonomy is parsed.
 *
 * Not a spinner over an empty list: an empty life list and a life list that has not loaded yet
 * look identical, and telling the user they have collected nothing when they have collected
 * forty things is its own small betrayal.
 */
@Composable
private fun Opening() {
    androidx.compose.foundation.layout.Box(
        Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        androidx.compose.material3.CircularProgressIndicator(
            color = MaterialTheme.colorScheme.primary,
        )
    }
}


/**
 * What the model says once a sighting has more photographs than it did.
 *
 * A record is a claim made at a moment, and adding evidence is allowed to change the claim —
 * the home screen says so in as many words: "photograph one again and it may settle." What is
 * not allowed is changing it quietly, so this is an offer with a name and a number on it.
 */
data class Suggestion(
    val recordId: String,
    val taxonId: Int,
    val name: String,
    val percent: String,
    val probability: Float,
)

/**
 * Re-run the model over every photograph a record now holds.
 *
 * Off the main thread: this is several inference passes and a set of JPEG decodes. Silent about
 * everything except a genuinely different answer — telling someone "it still thinks the same
 * thing" every time they add a picture is noise, and a record the *user* determined is not the
 * model's to reopen at all.
 */
private fun reIdentify(
    identifier: Identifier?,
    record: Record,
    onSuggestion: (Suggestion?) -> Unit,
) {
    if (identifier == null || record.determinedBy == Determiner.USER) return
    if (record.photoPaths.size < 2) return

    thread {
        runCatching {
            val bitmaps = record.photoPaths.mapNotNull { path ->
                android.graphics.BitmapFactory.decodeFile(path)
            }
            if (bitmaps.size < 2) return@runCatching null

            val probabilities = identifier.identify(bitmaps)
            val rollup = Rollup.rollup(identifier.taxonomy, probabilities, record.threshold)
            if (rollup.taxonId == record.taxonId || rollup.taxonId == 0) return@runCatching null

            val node = identifier.taxonomy.node(rollup.taxonId)
            Suggestion(
                recordId = record.id,
                taxonId = rollup.taxonId,
                name = node.vernacularEn ?: node.scientificName,
                percent = Presentation.confidence(rollup.probability).percent,
                probability = rollup.probability,
            )
        }.onSuccess { onSuggestion(it) }
    }
}
