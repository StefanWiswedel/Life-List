package dk.lifelist.app

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import dk.lifelist.core.Determiner
import dk.lifelist.core.Record
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The app itself, launched, and used the way somebody uses it.
 *
 * No models, because they are not in the repository, which is itself worth testing: this is
 * the build that used to answer with an invented butterfly.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class WholeAppTest {

    @get:Rule val app = createAndroidComposeRule<MainActivity>()

    private fun store() = RecordStore.of(app.activity)
    private fun list() = store().records.value
    private fun waiting() = store().drafts.items.value

    private fun there(text: String) =
        app.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()

    private fun waitFor(text: String) = app.waitUntil(30_000) { there(text) }

    /** For looking at. Written where LIFELIST_SHOTS says, if it says anywhere. */
    private fun shot(name: String) {
        val folder = System.getenv("LIFELIST_SHOTS") ?: return
        app.waitForIdle()
        Thread.sleep(400) // photographs arrive from another thread
        app.waitForIdle()
        runCatching {
            File(folder, "$name.png").outputStream().use {
                val view = app.activity.window.decorView
                val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
                app.runOnUiThread { view.draw(android.graphics.Canvas(bitmap)) }
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
            }
        }
    }

    private fun tap(text: String) =
        app.onAllNodes(hasText(text, substring = true) and hasClickAction()).onFirst().performClick()

    private fun back() = app.runOnUiThread { app.activity.onBackPressedDispatcher.onBackPressed() }

    /** The store outlives an activity on purpose, and so it outlives a test. */
    @Before fun empty() {
        PaperMap.clear()
        assumeTrue("needs shared/model/checklist.json in the assets", ChecklistAssets.ASSET in assets())
        store().change { emptyList() }
        store().drafts.change { emptyList() }
        store().deleted.change { emptyList() }
        Prefs.setAskedWhere(app.activity)
        waitFor("species found")
    }

    private fun assets() = app.activity.assets.list("").orEmpty()

    private fun type(text: String) = app.onNode(hasSetTextAction()).performTextInput(text)

    /** Look it up, and the + beside it. */
    private fun addByName(typed: String, latin: String) {
        tap("Find any species")
        waitFor("Find a species")
        type(typed)
        val row = hasText(latin, substring = true) and hasClickAction() and !hasSetTextAction()
        app.waitUntil(30_000) { app.onAllNodes(row).fetchSemanticsNodes().isNotEmpty() }
        app.onAllNodes(hasContentDescription("to life list", substring = true)).onFirst().performClick()
        app.waitUntil(10_000) { list().isNotEmpty() }
    }

    // -- where -------------------------------------------------------------------------

    @Test fun `added from memory, and put where it was`() {
        PaperMap.lay()
        addByName("robin", "Erithacus rubecula")
        tap("Edit")
        waitFor("Not set")
        tap("Where")
        waitFor("Where was it?")
        shot("where")
        tap("slide")
        app.onNode(hasText("Save")).performClick()
        app.waitUntil(5_000) { list().single().longitude != null }
        val record = list().single()
        assertEquals(dk.lifelist.core.Atlas.DENMARK.longitude + 0.05, record.longitude!!, 1e-6)
        assertEquals(dk.lifelist.core.LocationSource.YOU, record.locationSource)
        waitFor("Notes")
        // And off again, which can be taken back.
        tap("Where"); waitFor("Where was it?")
        tap("Remove")
        app.waitUntil(5_000) { list().single().latitude == null }
        tap("Undo")
        app.waitUntil(5_000) { list().single().longitude == record.longitude }
    }

    @Test fun `everything on the map, and into one of them`() {
        PaperMap.lay()
        addByName("robin", "Erithacus rubecula")
        app.runOnUiThread {
            val store = RecordStore.of(app.activity)
            val robin = store.records.value.single()
            store.edit(robin.id) { it.copy(latitude = 55.65, longitude = 12.58, place = "Amager") }
            store.add(robin.copy(id = "two", latitude = 55.77, longitude = 12.50, place = "Lyngby"))
            store.add(robin.copy(id = "three", latitude = 55.77, longitude = 12.50, place = "Lyngby"))
            store.add(robin.copy(id = "lost", latitude = null, longitude = null, place = null))
        }
        back(); waitFor("My sightings"); tap("My sightings")
        waitFor("4 sightings")
        tap("Map")
        waitFor("3 sightings")
        waitFor("1 without a location")
        shot("map")
        app.onNodeWithContentDescription("2 pinned").performClick()
        waitFor("Lyngby")
        shot("map-chosen")
        app.onAllNodes(hasText("Lyngby", substring = true)).onFirst().performClick()
        waitFor("Notes")
        back(); waitFor("3 sightings")
        // Still chosen, and Back lets go of them before it leaves the page.
        waitFor("Lyngby")
        back(); waitFor("1 without a location")
        back(); waitFor("4 sightings")
    }

    @Test fun `a place can be named without the map`() {
        addByName("robin", "Erithacus rubecula")
        tap("Edit"); waitFor("Not set"); tap("Where")
        waitFor("The map is not downloaded.")
        type("Kirstenbosch")
        app.onNode(hasText("Save")).performClick()
        app.waitUntil(5_000) { list().single().place == "Kirstenbosch" }
        assertEquals(null, list().single().latitude)
    }

    // -- the data ------------------------------------------------------------------------

    @Test fun `without its data the app says so, and everything else works`() {
        waitFor("Photos, sounds, models and map")
        waitFor("884 MB")
        shot("home-no-data")
        app.onNodeWithContentDescription("Settings and backup").performClick()
        waitFor("Look for a new version")
        shot("settings")
    }

    /** With LIFELIST_PACKS pointing at real ones: the photographs come straight out of the zip. */
    @Test fun `the real photographs, out of the real pack`() {
        val from = System.getenv("LIFELIST_PACKS")
        assumeTrue("LIFELIST_PACKS", from != null)
        val wanted = Packs.of(app.activity).wanted
        for (name in listOf(Packs.PHOTOS, Packs.SOUNDS)) {
            val file = File(from!!, wanted.first { it.name == name }.file)
            val pictures = ReferencePhotos(file.takeIf { name == Packs.PHOTOS })
            val sounds = ReferenceAudio(app.activity, file.takeIf { name == Packs.SOUNDS })
            val tree = ChecklistAssets(app.activity).checklist.species.keys
            if (name == Packs.PHOTOS) {
                val have = tree.filter { pictures.has(it) }
                assertTrue("${have.size} have a photo", have.size > 12_000)
                have.shuffled(java.util.Random(1)).take(200).forEach { assertTrue("$it", pictures.load(it, 200) != null) }
            } else {
                val have = tree.filter { sounds.credit(it) != null }
                assertTrue("${have.size} have a sound", have.size > 400)
                have.take(20).forEach { assertTrue(File(sounds.clip(it)!!).length() > 1_000) }
            }
        }
    }

    // -- finding -------------------------------------------------------------------------

    /** "Even though I wrote seven, it only picks up the ladybird if I put a space after." */
    @Test fun `the ladybird is there while seven is still being typed`() {
        tap("Find any species")
        waitFor("Find a species")
        for (letter in "seven") type("$letter")
        waitFor("Seven-spot Ladybird")
        shot("find-seven")
        app.onNode(hasSetTextAction()).performTextClearance()
        type("sols")
        waitFor("Eurasian Blackbird")
        waitFor("Solsort")
        shot("find-sols")
        app.onNode(hasSetTextAction()).performTextClearance()
        type("warbler")
        waitFor("Leaf warblers")
        shot("find-warbler")
    }

    @Test fun `from the home screen down to a species, on to the list, and back`() {
        app.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Insects"))
        tap("Insects")
        waitFor("Coleoptera")
        app.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Beetles"))
        tap("Beetles")
        waitFor("Coccinellidae")
        tap("Coccinellidae")
        waitFor("Seven-spot Ladybird")
        tap("Seven-spot Ladybird")
        waitFor("Add to life list")
        tap("Add to life list")
        app.waitUntil(5_000) { list().size == 1 }
        waitFor("Your sightings")
        shot("species-logged")
        back(); waitFor("1 of 37 found")
        back(); waitFor("1 of 1,443 found")
        back(); waitFor("Coleoptera")
        back(); waitFor("1 species found")
    }

    // -- adding --------------------------------------------------------------------------

    @Test fun `adding by name can be taken back`() {
        addByName("Mallard", "Anas platyrhynchos")
        waitFor("Mallard added")
        tap("Undo")
        app.waitUntil(5_000) { list().isEmpty() }
        assertEquals(1, store().deleted.items.value.size)
    }

    /** Neither is a bird the camera can name. Both used to be "Not in this model". */
    @Test fun `a buzzard has a name, and goes with the birds`() {
        addByName("Buteo buteo", "Buteo buteo")
        waitFor("Common Buzzard")
        back()
        waitFor("1 of 496 found")
    }

    /** A click beetle with no common name, that neither model has heard of. */
    @Test fun `a species only the Danish list knows can be added`() {
        val camera = TaxonomyAssets.loadTaxonomy(app.activity)
        val obscure = ChecklistAssets(app.activity).checklist.species.values
            .first { it.vernacularEn == null && it.taxonId !in camera }
        addByName(obscure.scientificName, obscure.scientificName)
        assertEquals(obscure.taxonId, list().single().taxonId)
    }

    @Test fun `some kind of warbler is kept as a bird, with the word on it`() {
        tap("Find any species")
        waitFor("Find a species")
        type("warbler")
        waitFor("Saw one and not sure which?")
        tap("Saw one and not sure which?")
        waitFor("What kind of thing was it?")
        shot("lookalikes-groups")
        tap("Birds")
        waitFor("Which shape is it like?")
        tap("Skip")
        waitFor("About how big?")
        tap("Skip")
        waitFor("Add it as birds")
        tap("Add it as birds")
        app.waitUntil(5_000) { list().size == 1 }
        assertEquals("warbler" to 212, list().single().let { it.notes to it.taxonId })
    }

    @Test fun `a bird that got away, worked out from its shape and size`() {
        app.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Birds"))
        tap("Birds")
        waitFor("Saw one and don't know which?")
        shot("birds")
        tap("Saw one and don't know")
        waitFor("Which shape is it like?")
        app.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Small and round, acrobatic"))
        tap("Small and round, acrobatic")
        shot("shapes-birds")
        tap("Next")
        waitFor("Smaller than a sparrow")
        shot("sizes-birds")
        tap("Smaller than a sparrow")
        waitFor("Long-tailed Tit")
        shot("photos-birds")
        // Back is the last question, with its answer still there, and not the way out.
        back(); waitFor("About how big?")
        back(); waitFor("Which shape is it like?")
        tap("Next"); tap("Smaller than a sparrow")
        waitFor("Long-tailed Tit")
        tap("Not sure. Add it as")
        app.waitUntil(5_000) { list().size == 1 }
        assertEquals("Shape like tit, size about smaller than a sparrow", list().single().notes)
        shot("photos-kept")
    }

    @Test fun `a picture leads to the whole page about it, and that is where it is added`() {
        tap("Describe")
        waitFor("What kind of thing was it?")
        shot("describe")
        tap("Birds")
        waitFor("Which shape is it like?")
        app.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Strong bill"))
        tap("Strong bill"); tap("Next")
        waitFor("About how big?")
        tap("Skip")
        waitFor("Hooded Crow")
        tap("Hooded Crow")
        waitFor("In Denmark")
        waitFor("Corvus cornix")
        waitFor("Not sure. Add it as crows, magpies and jays")
        shot("species-deciding")
        // A look at one is not a decision.
        back(); waitFor("Does one of these look right?")
        assertTrue(list().isEmpty())
        tap("Hooded Crow"); waitFor("In Denmark")
        tap("Add to life list")
        app.waitUntil(5_000) { list().size == 1 }
        assertEquals("Hooded Crow", ChecklistAssets(app.activity).checklist.species[list().single().taxonId]?.vernacularEn)
        waitFor("Find any species")
    }

    @Test fun `not sure of the crow, but sure it was one of them`() {
        tap("Describe"); waitFor("What kind of thing was it?"); tap("Birds")
        waitFor("Which shape is it like?")
        app.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Strong bill"))
        tap("Strong bill"); tap("Next"); waitFor("About how big?"); tap("Skip")
        waitFor("Hooded Crow"); tap("Hooded Crow")
        waitFor("Not sure. Add it as")
        tap("Not sure. Add it as")
        app.waitUntil(5_000) { list().size == 1 }
        assertEquals("Looked like Hooded Crow", list().single().notes)
    }

    @Test fun `an insect that got away can be kept as what it certainly was`() {
        tap("Describe")
        waitFor("What kind of thing was it?")
        tap("Insects")
        waitFor("Which shape is it like?")
        shot("shapes-insects")
        app.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Hovers, often striped"))
        tap("Hovers, often striped")
        tap("Next")
        waitFor("Body length, actual size")
        shot("sizes-insects")
        tap("12 mm")
        waitFor("Not sure. Add it as")
        shot("photos-insects")
        tap("Not sure. Add it as")
        app.waitUntil(5_000) { list().size == 1 }
        assertEquals(6920, list().single().taxonId)
    }

    // -- a photograph, and no model ------------------------------------------------------

    private fun photograph(n: Int = 1): List<Uri> = (1..n).map {
        val file = File(app.activity.cacheDir, "picked$it.jpg")
        file.outputStream().use { out ->
            Bitmap.createBitmap(640, 480, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(90, 120 + 40 * it, 60)) }
                .compress(Bitmap.CompressFormat.JPEG, 90, out)
        }
        Uri.fromFile(file)
    }

    private fun pick(n: Int = 1) {
        shadowOf(app.activity.application).grantPermissions(
            Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_MEDIA_LOCATION,
        )
        tap("Photo")
        waitFor("Gallery")
        shot("camera")
        tap("Gallery")
        app.waitForIdle()
        val asked = shadowOf(app.activity).nextStartedActivityForResult
        val uris = photograph(n)
        val result = Intent().apply {
            clipData = ClipData.newRawUri(null, uris.first()).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
        }
        app.runOnUiThread { shadowOf(app.activity).receiveResult(asked.intent, Activity.RESULT_OK, result) }
    }

    @Test fun `without a model there is no answer, and never a made-up one`() {
        pick()
        waitFor("No answer this time")
        shot("no-model")
        waitFor("The photo model is not downloaded")
        for (invented in listOf("Tortoiseshell", "Mallard", "Carabus", "%")) assertTrue(invented, !there(invented))
        assertEquals("already safe", 1, waiting().size)

        back()
        waitFor("Saved in Not added yet")
        waitFor("1 not added yet")
        shot("home-waiting")
        assertTrue(list().isEmpty())
        tap("1 not added yet")
        waitFor("Not named yet")
        tap("Not named yet")
        waitFor("No answer this time")
        tap("Insects")
        app.waitUntil(5_000) { list().size == 1 && waiting().isEmpty() }
        waitFor("On your list")
        shot("kept")
        val kept = list().single()
        assertEquals(216 to Determiner.USER, kept.taxonId to kept.determinedBy)
        assertNull(kept.confidence)
        assertTrue(File(kept.photoPaths.single()).exists())

        tap("Undo")
        app.waitUntil(5_000) { list().isEmpty() && waiting().size == 1 }
    }

    @Test fun `naming the photograph yourself puts that name on it`() {
        pick()
        waitFor("No answer this time")
        tap("Name it")
        waitFor("What is it?")
        type("grey heron")
        waitFor("Ardea cinerea")
        app.onAllNodes(hasText("Ardea cinerea", substring = true) and hasClickAction() and !hasSetTextAction()).onFirst().performClick()
        tap("Add to life list")
        app.waitUntil(5_000) { list().size == 1 }
        assertEquals(1, list().single().photoPaths.size)
        tap("Open sighting")
        waitFor("Add photo or sound")
        shot("sighting")
    }

    @Test fun `two animals from the gallery are two sightings`() {
        pick(2)
        waitFor("Do they show the same thing?")
        shot("two")
        tap("No, 2 sightings")
        waitFor("No answer this time")
        app.waitUntil(5_000) { waiting().size == 2 }
        tap("Birds")
        waitFor("Next, your other photo")
        tap("Next, your other photo")
        waitFor("No answer this time")
        tap("Insects")
        app.waitUntil(5_000) { list().size == 2 && waiting().isEmpty() }
        assertEquals(listOf(212, 216), list().map { it.taxonId }.sorted())
    }

    // -- changing ------------------------------------------------------------------------

    private fun wasp(): Record {
        val genus = TaxonomyAssets.loadTaxonomy(app.activity).nodes.values.first { it.scientificName == "Vespula" }.taxonId
        val record = Record(
            id = "wasp", taxonId = genus, observedAt = System.currentTimeMillis() - 86_400_000L,
            threshold = 0.7f, modelVersion = "test", determinedBy = Determiner.MODEL, confidence = 0.96f,
        )
        store().add(record)
        return record
    }

    @Test fun `a genus is settled, and can go back to what the app said`() {
        val before = wasp()
        waitFor("Vespula wasps")
        tap("Vespula wasps")
        waitFor("Species still open")
        tap("Work out the species")
        waitFor("Danish species in Vespula wasps")
        shot("rename")
        tap("Vespula germanica")
        waitFor("Now German Wasp")
        val settled = list().single()
        assertEquals(before.taxonId to Determiner.USER, settled.refinedFrom to settled.determinedBy)
        assertEquals("the app's number is kept", 0.96f, settled.confidence)
        app.onNodeWithText("Change identification").performScrollTo().performClick()
        waitFor("Back to what the app said")
        tap("Back to what the app said")
        app.waitUntil(5_000) { list().single().taxonId == before.taxonId }
        assertEquals(Determiner.MODEL to null, list().single().let { it.determinedBy to it.refinedFrom })
    }

    @Test fun `a note is kept without a save button, whichever way you leave`() {
        wasp()
        waitFor("Vespula wasps")
        tap("Vespula wasps")
        waitFor("Add photo or sound")
        app.onNode(hasSetTextAction() and hasText("Notes")).performScrollTo().performTextInput("three on the canal")
        back()
        app.waitUntil(5_000) { list().single().notes == "three on the canal" }
    }

    @Test fun `a deleted sighting can be brought back after the message has gone`() {
        wasp()
        waitFor("Vespula wasps")
        tap("Vespula wasps")
        waitFor("Add photo or sound")
        app.onNodeWithContentDescription("More").performClick()
        tap("Delete this sighting")
        app.waitUntil(5_000) { list().isEmpty() }
        waitFor("0 species found")
        tap("My sightings")
        waitFor("Recently deleted")
        shot("deleted")
        tap("Bring back")
        app.waitUntil(5_000) { list().size == 1 }
        assertEquals("wasp", list().single().id)
    }

    // -- the rest ------------------------------------------------------------------------

    @Test fun `backing up asks where to put the file`() {
        app.onNodeWithContentDescription("Settings and backup").performClick()
        waitFor("Never backed up")
        tap("Back up my list")
        app.waitForIdle()
        val asked = shadowOf(app.activity).nextStartedActivityForResult.intent
        assertEquals(Intent.ACTION_CREATE_DOCUMENT, asked.action)
    }
}
