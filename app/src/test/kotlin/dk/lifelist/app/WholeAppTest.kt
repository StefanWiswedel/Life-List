package dk.lifelist.app

import android.content.Intent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.espresso.Espresso
import org.junit.Assert.assertEquals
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
 * The app itself, launched.
 *
 * No model, because it is not in the repository. What it proves is that the pieces are joined
 * up: a sighting goes in by name, opens, takes a note, and is on the disk.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class WholeAppTest {

    @get:Rule val app = createAndroidComposeRule<MainActivity>()

    private fun store() = RecordStore.of(app.activity)

    private fun waitFor(text: String) = app.waitUntil(20_000) {
        app.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    }

    /** The store outlives an activity on purpose, and so it outlives a test. */
    @Before fun empty() {
        store().change { emptyList() }
    }

    private fun addByName(typed: String, latin: String) {
        waitFor("on your list")
        app.onNodeWithContentDescription(BY_NAME, useUnmergedTree = true).performClick()
        waitFor("What did you see?")
        app.onNode(hasSetTextAction()).performTextInput(typed)
        app.waitUntil(20_000) {
            app.onAllNodes(hasText(latin, substring = true) and !hasSetTextAction())
                .fetchSemanticsNodes().isNotEmpty()
        }
        app.onNode(
            hasText(latin, substring = true) and hasClickAction() and !hasSetTextAction()
        ).performClick()
        waitFor("you, without the model")
    }

    private fun openNotes() {
        app.onNodeWithText("Edit date, place or notes").performScrollTo().performClick()
        waitFor("Edit sighting")
        app.onNode(hasSetTextAction() and hasText("Notes")).performTextInput("three on the canal")
    }

    @Test fun `a species added by name can be opened, noted and found again`() {
        addByName("Mallard", "Anas platyrhynchos")
        openNotes()
        app.onNodeWithText("Save").performScrollTo().performClick()
        waitFor("three on the canal")
        assertEquals("three on the canal", store().records.value.single().notes)
    }

    @Test fun `pressing back while writing a note keeps the note`() {
        addByName("Mallard", "Anas platyrhynchos")
        openNotes()
        Espresso.pressBack() // the keyboard, or the sheet
        app.waitForIdle()
        if (store().records.value.single().notes == null) Espresso.pressBack()
        app.waitUntil(5_000) { store().records.value.single().notes == "three on the canal" }
    }

    /** Neither is a bird the camera can name. Both used to be "Not in this model". */
    @Test fun `a buzzard has a name, and goes with the birds`() {
        assumeTrue("needs the audio taxonomy asset", Listener.TAXONOMY_ASSET in assets())
        addByName("Buteo buteo", "Buteo buteo")
        app.onNode(hasText("Not in this model")).assertDoesNotExist()
        Espresso.pressBack()
        waitFor("Birds")
    }

    /** A click beetle with no common name, that neither model has heard of. */
    @Test fun `a species only the Danish list knows can be added`() {
        assumeTrue("needs the checklist asset", ChecklistAssets.ASSET in assets())
        val list = ChecklistAssets(app.activity).checklist.species.values
        val camera = TaxonomyAssets.loadTaxonomy(app.activity)
        val obscure = list.first { it.vernacularEn == null && it.taxonId !in camera }
        addByName(obscure.scientificName, obscure.scientificName)
        assertEquals(obscure.taxonId, store().records.value.single().taxonId)
    }

    private fun assets() = app.activity.assets.list("").orEmpty()

    @Test fun `backing up asks where to put the file`() {
        waitFor("on your list")
        app.onNodeWithContentDescription("Back up and restore").performClick()
        app.onNodeWithText("Never backed up").assertIsDisplayed()
        app.onNodeWithText("Back up my list").performClick()
        app.waitForIdle()
        val asked = shadowOf(app.activity).nextStartedActivityForResult.intent
        assertEquals(Intent.ACTION_CREATE_DOCUMENT, asked.action)
    }

    private companion object {
        const val BY_NAME = "Add a species by name"
    }
}
