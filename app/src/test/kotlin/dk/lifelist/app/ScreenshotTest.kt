package dk.lifelist.app

import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Color as Tone
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import dk.lifelist.core.Candidate
import dk.lifelist.core.Characters
import dk.lifelist.core.Determiner
import dk.lifelist.core.LocationSource
import dk.lifelist.core.Names
import dk.lifelist.core.Presentation
import dk.lifelist.core.Record
import dk.lifelist.core.RollupResult
import dk.lifelist.core.renamed
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import org.junit.Rule
import org.junit.Test

/**
 * Every screen, drawn from the names and numbers the app ships.
 *
 * Every screen in this app has shipped at least one bug a single glance would have caught, and
 * a made-up list of three species hides most of them: it has no family with a 40-letter name and
 * no fungus without a common one. `./gradlew :app:recordPaparazziDebug` writes the images. They
 * are for looking at, not for comparing pixels in CI.
 */
class ScreenshotTest {

    @get:Rule val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_5, showSystemUi = false)

    private val book: Book get() = shared ?: read().also { shared = it }

    private fun read(): Book {
        val context = paparazzi.context
        val names = loadNames(context)
        val list = ChecklistAssets(context).checklist.renamed(names.english)
        check(list.species.isNotEmpty()) { "copy shared/model/{checklist,names}.json to app/src/main/assets first" }
        val audio = TaxonomyAssets.loadTaxonomy(context, Listener.TAXONOMY_ASSET)
        return Book(
            Names.merge(listOf(TaxonomyAssets.loadTaxonomy(context), audio), list).renamed(names.english),
            list, names, loadClues(context),
        )
    }

    private fun id(latin: String): Int =
        book.checklist.species.values.firstOrNull { it.scientificName == latin }?.taxonId
            ?: book.taxonomy.nodes.values.first { it.scientificName == latin && it.taxonId > 0 }.taxonId

    // -- photographs ---------------------------------------------------------------------

    /** Real ones where a folder of them is given; otherwise a gradient, so cropping still shows. */
    private val photos = System.getenv("LIFELIST_PHOTOS")?.let(::File)

    private fun gradient(seed: Int): Bitmap {
        val hue = (seed * 47 % 360 + 360) % 360f
        val bitmap = Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888)
        Canvas(bitmap).drawRect(0f, 0f, 300f, 300f, Paint().apply {
            shader = LinearGradient(
                0f, 0f, 300f, 300f, Color.HSVToColor(floatArrayOf(hue, 0.35f, 0.75f)),
                Color.HSVToColor(floatArrayOf(hue, 0.5f, 0.3f)), Shader.TileMode.CLAMP,
            )
        })
        return bitmap
    }

    private fun picture(name: String): Bitmap =
        photos?.let { File(it, name) }?.takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path) }
            ?: gradient(name.hashCode())

    private val pictures = object : Pictures {
        override fun has(taxonId: Int) = taxonId in book.checklist.species &&
            (taxonId % 7 != 0 || photos?.let { File(it, "$taxonId.jpg").exists() } == true)
        override fun credit(taxonId: Int) = ReferencePhotos.Credit("Gilles San Martin", "CC BY-SA 4.0")
        override fun ready(what: Any, pixels: Int) = if (what is Int) picture("$what.jpg") else picture("$what")
    }

    private fun shoot(content: @Composable () -> Unit) = paparazzi.snapshot {
        LifeListTheme { CompositionLocalProvider(LocalPictures provides pictures) { content() } }
    }

    // -- sightings -----------------------------------------------------------------------

    private val noon = 1_797_850_800_000L

    private fun record(
        latin: String, daysAgo: Int, by: Determiner = Determiner.MODEL, photo: String? = null,
        clip: String? = null, place: String? = "Amager Fælled",
    ) = Record(
        id = latin, taxonId = id(latin), observedAt = noon - daysAgo * 86_400_000L,
        photoPaths = listOfNotNull(photo), threshold = 0.70f, modelVersion = "test", determinedBy = by,
        confidence = 0.93f.takeIf { by == Determiner.MODEL }, clipPath = clip, place = place,
        latitude = 55.65, longitude = 12.57, locationSource = LocationSource.PHOTO,
    )

    private val mine by lazy {
        listOf(
            record("Erithacus rubecula", 1, clip = "/c.wav"),
            record("Vespula", 3, photo = "mywasp.jpg"),
            record("Turdus merula", 5, Determiner.USER),
            record("Sciurus vulgaris", 30, place = "Kongelunden"),
            record("Coccinella septempunctata", 60, place = null),
            record("Amanita muscaria", 80, Determiner.USER, place = "Kongelunden"),
            record("Buteo buteo", 200),
        )
    }

    // -- the tree ------------------------------------------------------------------------

    @Test fun `home`() = shoot { HomeScreen(book, mine, 2, {}, {}) }

    @Test fun `insects`() = shoot { BranchScreen(book, Place.Branch("Insects"), mine, {}, {}, {}) }

    @Test fun `birds`() = shoot { BranchScreen(book, Place.Branch("Birds"), mine, {}, {}, {}) }

    @Test fun `home, fetching its data`() = shoot {
        val some = listOf(Pack(Packs.PHOTOS, "a", "", 217_150_512, ""), Pack(Packs.SOUNDS, "b", "", 16_003_480, ""))
        HomeScreen(
            book, mine, 0, {}, {},
            listOfNotNull(
                packNotice(Packs.State(true, emptySet(), true, 120_000_000, 233_153_992), some, {}, {}),
                Notice("update", "Version 0.25.0 is out", "70 MB", "Update"),
            ),
        )
    }

    /** As launchers cut it: a circle, a rounded square, and the themed one. */
    @Test fun `the icon`() = shoot {
        @Composable fun Cut(drawable: Int, size: Int, shape: Shape, ground: Tone, tint: Tone? = null) =
            Box(Modifier.size(size.dp).clip(shape).background(ground), contentAlignment = Alignment.Center) {
                Image(
                    painterResource(drawable), null, Modifier.requiredSize((size * 1.5f).dp),
                    colorFilter = tint?.let { ColorFilter.tint(it) },
                )
            }
        Column(Modifier.fillMaxSize().background(Tone(0xFFCFD6DC)).padding(24.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
            for (size in listOf(160, 56)) {
                Cut(R.drawable.ic_launcher_foreground, size, CircleShape, Tone.White)
                Cut(R.drawable.ic_launcher_foreground, size, RoundedCornerShape(28), Tone.White)
                Cut(R.drawable.ic_launcher_monochrome, size, CircleShape, Tone(0xFFD3E3F5), Tone(0xFF22405F))
            }
        }
    }

    @Test fun `home, first time`() = shoot { HomeScreen(book, emptyList(), 0, {}, {}) }

    @Test fun `beetles`() = shoot { BranchScreen(book, Place.Branch("Insects", "Beetles"), mine, {}, {}, {}) }

    @Test fun `ladybirds`() = shoot { FamilyScreen(book, Place.Family(id("Coccinellidae")), mine, {}, {}, {}) }

    @Test fun `social wasps, with one still open`() =
        shoot { FamilyScreen(book, Place.Family(id("Vespidae")), mine, {}, {}, {}) }

    private val about = About(
        article = { null }, redList = { "Vulnerable in Denmark" }, guide = { null },
        clip = { null }, clipCredit = { null },
    )

    @Test fun `a species not found yet`() =
        shoot { SpeciesScreen(book, id("Harmonia axyridis"), mine, about, null, {}, {}, {}, {}, {}) }

    @Test fun `a species, deciding`() = shoot {
        SpeciesScreen(
            book, id("Corvus cornix"), mine, About.Nothing, null, {}, {}, {}, {}, {},
            pick = Pick(Why.Add, null, id("Corvidae")),
        )
    }

    @Test fun `a species you have`() =
        shoot { SpeciesScreen(book, id("Turdus merula"), mine, About.Nothing, null, {}, {}, {}, {}, {}) }

    // -- names ---------------------------------------------------------------------------

    @Test fun `naming, before typing`() =
        shoot { FindScreen(book, Why.Photo, mine, Suggestions(), {}, {}, {}, {}) }

    @Test fun `changing a name`() = shoot {
        FindScreen(
            book, Why.Rename("x"), mine,
            Suggestions(
                within = book.tree.possible(book.taxonomy, id("Vespula")).map { it.taxonId },
                withinTitle = "Danish species in Vespula wasps",
                broader = listOf(id("Vespidae"), id("Hymenoptera")), original = id("Vespula"),
            ), {}, {}, {}, {},
        )
    }

    @Test fun `what kind of thing was it`() = shoot { LookalikesScreen(book, "", Why.Add, null, 6, { _, _ -> }, { _, _ -> }, {}) }

    @Test fun `which shape of bird`() = shoot { LookalikesScreen(book, "", Why.Add, "Birds", 6, { _, _ -> }, { _, _ -> }, {}) }

    @Test fun `which shape of insect`() = shoot { LookalikesScreen(book, "", Why.Add, "Insects", 6, { _, _ -> }, { _, _ -> }, {}) }

    // -- sightings -----------------------------------------------------------------------

    @Test fun `my sightings`() =
        shoot { MineScreen(book, mine, listOf(RecordStore.Put(record("Bufo bufo", 9), noon)), {}, {}, {}) }

    @Test fun `not kept yet`() = shoot {
        DraftsScreen(
            book, listOf(
                RecordStore.Put(mine[0], noon), RecordStore.Put(mine[1].copy(id = "z", taxonId = 0), noon),
            ), {}, {}, {},
        )
    }

    @Composable private fun Sighting(record: Record, draft: Boolean = false, offer: Suggestion? = null, clip: String? = null) =
        SightingScreen(
            book, record, draft, offer, clip, null, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {},
        )

    @Test fun `a sighting still open, with an offer`() = shoot {
        Sighting(
            mine[1].copy(photoPaths = listOf("mywasp.jpg", "mywasp2.jpg")),
            offer = Suggestion("Vespula", id("Vespula germanica"), "German Wasp", "88%", 0.88f, 0.7f, "test"),
        )
    }

    @Test fun `a sighting you named and only heard`() =
        shoot { Sighting(mine[0].copy(determinedBy = Determiner.USER, reason = "Sang from the hedge"), clip = "/r.opus") }

    @Test fun `heard and not sure enough`() =
        shoot { Sighting(mine[0].copy(confidence = 0.62f, threshold = 0.82f), draft = true, clip = "/r.opus") }

    // -- the answer ----------------------------------------------------------------------

    private fun outcome(latin: String, p: Float, view: String? = null, vararg others: Pair<String, Float>): Outcome {
        val vision = TaxonomyAssets.loadTaxonomy(paparazzi.context).renamed(book.names.english)
        val node = vision.node(id(latin))
        val answer = Presentation.present(
            vision, RollupResult(
                node.taxonId, node.rank, p,
                others.mapIndexed { i, (name, q) -> Candidate(id(name), i, q) }, 0.70f,
            ),
        )
        return Outcome(answer, null, others.map { (name, q) -> id(name) to Presentation.confidence(q).percent }, 0.7f, view)
    }

    private val wasps by lazy {
        outcome(
            "Vespula", 0.96f, "the face, from the front",
            "Vespula vulgaris" to 0.52f, "Vespula germanica" to 0.38f, "Vespula rufa" to 0.06f,
        )
    }

    @Composable private fun Result(outcome: Outcome, photo: String, kept: Boolean = false, named: Int? = null, record: Record? = null) =
        ResultScreen(
            book, outcome, listOf(picture(photo)), record ?: mine[1], kept, named, true, false,
            {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {},
        )

    @Test fun `a genus, and which one`() = shoot { Result(wasps, "mywasp.jpg") }

    @Test fun `a species`() = shoot {
        Result(outcome("Aglais io", 0.97f, null, "Aglais io" to 0.97f, "Aglais urticae" to 0.01f), "4535827.jpg")
    }

    @Test fun `kept`() = shoot { Result(wasps, "mywasp.jpg", kept = true, named = id("Vespula germanica")) }

    /** It used to show an invented answer here, under your own photograph. */
    @Test fun `no model to ask`() = shoot {
        Result(Outcome(null, "The photo model would not open. Try restarting the app."), "blur.jpg")
    }

    @Test fun `compare, with the question answered`() = shoot {
        val clypeus = Narrow.RawCharacter(
            "clypeus", "What does the face look like?",
            listOf(
                Narrow.RawOption("One black mark, like an anchor or dagger", listOf(id("Vespula vulgaris")), 0.85f),
                Narrow.RawOption("Three small black dots", listOf(id("Vespula germanica")), 0.85f),
            ),
            "https://en.wikipedia.org/wiki/Vespula_germanica",
        )
        CompareScreen(
            book, listOf(picture("mywasp.jpg")), wasps.candidates, id("Vespula germanica"),
            Narrow.RawGuide("Vespula", "the face", listOf(clypeus)),
            mapOf("clypeus" to "Three small black dots"), { _: Characters.Character, _ -> }, "Leave at genus", { _, _ -> }, {},
        )
    }

    @Test fun `looking`() = shoot {
        ThinkingScreen(picture("mywasp.jpg"), {}, {})
    }

    // -- listening -----------------------------------------------------------------------

    /**
     * A spectrogram filled by the real thing: synthetic birdsong through the real
     * [dk.lifelist.core.Spectrograph] and the real colour scale. A hand-painted gradient here
     * would render beautifully and prove nothing — the question this snapshot answers is
     * whether a song is legible at 136dp on a phone, and only real columns can answer it.
     */
    private fun sungInto(state: SpectrogramState): SpectrogramState {
        val rate = 32_000
        val graph = dk.lifelist.core.Spectrograph(sampleRate = rate)
        val random = java.util.Random(4)

        // A phase accumulator, not `sin(2 * PI * f(t) * t)`. The second is the obvious way to
        // write a falling note and is not one: the instantaneous frequency of it is
        // `f + t·df/dt`, which for a note falling over half a second is several kilohertz below
        // zero within a breath, and what it draws is the aliasing rather than the bird. The
        // first version of this fixture did exactly that and rendered a convincing picture of
        // nothing. Caught by reading the snapshot against where the mel axis says 8 kHz is.
        var phase = 0.0
        val samples = FloatArray(rate * 10) { i ->
            val t = i.toDouble() / rate
            var v = random.nextGaussian() * 0.0006          // the afternoon
            val phrase = t % 2.4

            // A chaffinch-ish cascade: falling, twice a bar, with a second harmonic.
            val hz = if (phrase < 0.55) 5200 - 2600 * (phrase / 0.55) else 0.0
            phase += 2 * Math.PI * hz / rate
            if (hz > 0) {
                val envelope = kotlin.math.sin(Math.PI * (phrase / 0.55))
                v += 0.30 * kotlin.math.sin(phase) * envelope
                v += 0.08 * kotlin.math.sin(2 * phase) * envelope
            }

            // A single high seep, steady, where a goldcrest lives.
            if (phrase > 1.2 && phrase < 1.45) {
                v += 0.10 * kotlin.math.sin(2 * Math.PI * 8100 * t)
            }

            // A car going past: broadband, low, and nothing to do with any bird.
            if (t > 6.0 && t < 8.5) {
                v += random.nextGaussian() * 0.02 * kotlin.math.sin(Math.PI * (t - 6.0) / 2.5)
            }
            v.toFloat()
        }
        // Offered and then drained: in the app the columns are paced out on the frame clock,
        // and a snapshot has no frames.
        state.offer(graph.add(samples))
        state.drain()
        return state
    }

    private fun heard(latin: String, rank: String, p: Float, sure: Boolean, saved: Boolean = false) = Heard(
        id(latin), book.title(id(latin)), rank, p.takeIf { sure }, p, p, 12f, emptyList(), 0.82f, "/c.wav", saved,
    )

    @Test fun `listening`() = shoot {
        ListenScreen(
            spectrogram = sungInto(SpectrogramState()), listening = true, elapsedSeconds = 24f,
            heard = listOf(
                heard("Turdus merula", "species", 0.94f, true, saved = true),
                heard("Cyanistes caeruleus", "species", 0.91f, true),
                heard("Phylloscopus", "genus", 0.85f, true),
                heard("Erithacus rubecula", "species", 0.62f, false),
            ),
            permission = true, modelReady = true, note = null, onStart = {}, onStop = {}, onSave = {},
            referenceFor = { "/r.opus" }, onKnow = {}, canShareSample = true, onShareSample = {},
        )
    }

    @Test fun `listening, not allowed yet`() = shoot {
        ListenScreen(
            spectrogram = SpectrogramState(), listening = false, heard = emptyList(), elapsedSeconds = 0f,
            permission = false, modelReady = true, note = null, onStart = {}, onStop = {}, onSave = {},
            onOpenSettings = {},
        )
    }

    private companion object {
        /** Reading 14,541 species for each picture would be most of the time this takes. */
        var shared: Book? = null
    }
}
