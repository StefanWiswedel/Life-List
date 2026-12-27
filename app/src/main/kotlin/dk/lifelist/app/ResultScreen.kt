package dk.lifelist.app

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dk.lifelist.core.Answer
import dk.lifelist.core.Characters
import dk.lifelist.core.Record

/** What the photograph on screen turned out to be, or did not. */
data class Outcome(
    /** Null when there was no model to ask. Never made up: see [problem]. */
    val answer: Answer?,
    /** Why there is no answer, in a sentence somebody can act on. */
    val problem: String? = null,
    /** The likeliest species, with what each was given. */
    val candidates: List<Pair<Int, String>> = emptyList(),
    val needed: Float = 0.7f,
    /** The photograph that would settle it, if the animal may still be there. */
    val view: String? = null,
    /** Whether something you answered is in these numbers. */
    val helped: Boolean = false,
)

/**
 * The answer.
 *
 * Three shapes and one place for each thing in all of them: what it is, how sure, what it might
 * be instead, and one black button. If the app cannot tell, it says so in grey and the button
 * becomes "Name it".
 */
@Composable
fun ResultScreen(
    book: Book,
    outcome: Outcome,
    photos: List<Bitmap>,
    /** The sighting being made: on the list if [kept], otherwise not kept yet. */
    record: Record?,
    kept: Boolean,
    /** A name you gave it yourself, over whatever the model said. */
    named: Int?,
    isNew: Boolean,
    /** Another photograph from the same trip to the gallery is waiting. */
    more: Boolean,
    onKeep: () -> Unit,
    onKeepAs: (Int) -> Unit,
    onUndo: () -> Unit,
    onNext: () -> Unit,
    onOpen: () -> Unit,
    onName: () -> Unit,
    onAddPhoto: () -> Unit,
    onCompare: (Int) -> Unit,
    onEdit: ((Record) -> Record) -> Unit,
    onOpenPhoto: (Viewing) -> Unit,
    onBack: () -> Unit,
) {
    val answer = outcome.answer
    val id = named ?: answer?.taxonId?.takeIf { it != 0 }
    val species = id != null && book.isSpecies(id)
    val colour = id?.let { book.colour(it) } ?: Look.Unsure

    Column(Modifier.fillMaxSize().background(Color.White)) {
        Top("", onBack) { if (!kept) Press("Later", onBack, small = true, plain = true) }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            YourPhotos(photos, 220) { onOpenPhoto(Viewing.Live(it, "Your photo")) }

            Column(
                Modifier.fillMaxWidth().background(colour).padding(16.dp, 14.dp, 16.dp, 16.dp)
                    // Said aloud when it lands: the screen changed without anybody touching it.
                    .semantics { liveRegion = LiveRegionMode.Polite },
            ) {
                if (id == null) {
                    Text(
                        if (answer == null) "No answer this time" else "Not sure enough to say",
                        style = MaterialTheme.typography.headlineMedium, color = Color.White,
                        modifier = Modifier.semantics { heading() },
                    )
                    Text(
                        outcome.problem ?: "Your photo is safe. Name it, keep it as a group, or try a sharper one.",
                        color = Color.White, modifier = Modifier.padding(top = 5.dp),
                    )
                } else {
                    val common = book.common(id)
                    Text(
                        common?.let { AnnotatedString(it) } ?: book.latin(id),
                        style = MaterialTheme.typography.headlineMedium, color = Color.White,
                        modifier = Modifier.semantics { heading() },
                    )
                    Text(
                        buildAnnotatedString {
                            if (common != null) append(book.latin(id))
                            if (!species) append("  ${book.rank(id)}".trimStart(if (common == null) ' ' else '\u0000'))
                        },
                        fontSize = 19.sp, color = Color.White, modifier = Modifier.padding(top = 3.dp),
                    )
                    if (isNew && species) {
                        Text(
                            "New to your list", color = Color.White, fontWeight = FontWeight.SemiBold,
                            style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                }
            }

            Column(Modifier.padding(vertical = 18.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                when {
                    named != null -> Column(Modifier.padding(Sides)) {
                        Text("You named it", fontWeight = FontWeight.SemiBold)
                        answer?.takeIf { it.taxonId != 0 && it.taxonId != named }?.let {
                            Quiet("The app said ${book.title(it.taxonId)}, ${it.confidence.percent} sure.")
                        }
                    }
                    id == null -> Column(Modifier.padding(Sides), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Heading("Keep it as")
                        listOf("Insects", "Birds", "Plants", "Fungi", "Mammals", null).chunked(2).forEach { pair ->
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                pair.forEach { group ->
                                    Press(group ?: "Something else", {
                                        onKeepAs(group?.let { groupTaxon(book, it) } ?: Book.ANIMAL)
                                    }, Modifier.weight(1f), small = true)
                                }
                            }
                        }
                    }
                    answer != null -> Sureness(
                        answer.confidence.probability, outcome.needed,
                        when {
                            species && outcome.helped -> "Sure of the species, with what you saw"
                            species -> "Sure of the species"
                            else -> "Sure of the ${book.rank(id)}, not of the species"
                        },
                        Modifier.padding(Sides),
                    )
                }

                if (!kept && named == null && outcome.candidates.isNotEmpty()) {
                    Column {
                        Heading(
                            if (species) "Does it look like this?" else "Which one?",
                            Modifier.padding(horizontal = 16.dp).padding(bottom = 10.dp),
                        )
                        LazyRow(contentPadding = Sides, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(outcome.candidates, key = { it.first }) { (taxon, percent) ->
                                PictureCard(book, taxon, "$percent likely") { onCompare(taxon) }
                            }
                        }
                        Quiet(
                            "Reference photos. Tap one to hold it beside yours.",
                            Modifier.padding(16.dp, 10.dp, 16.dp, 0.dp),
                        )
                    }
                }

                if (!kept && named == null && outcome.view != null && photos.size < MAX_PHOTOS) {
                    Note(Modifier.padding(Sides), onClick = onAddPhoto) {
                        Text("Still there? Photograph ${outcome.view}. That is where the difference is.")
                        Text(
                            "Take that photo", fontWeight = FontWeight.SemiBold,
                            textDecoration = TextDecoration.Underline,
                        )
                    }
                }

                record?.let {
                    Column(Modifier.padding(Sides)) {
                        Heading("When and where")
                        WhenAndWhere(it, onEdit)
                    }
                }
            }
        }
        if (kept) Actions {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("On your list", fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Press("Undo", onUndo, small = true, plain = true)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Press(if (more) "Next, your other photo" else "Next photo", onNext, Modifier.weight(1f), main = true)
                Press("Open sighting", onOpen, Modifier.weight(1f))
            }
        } else Actions {
            if (id != null) {
                Press(
                    if (species) "Keep ${book.title(id)}" else "Keep as ${book.title(id)}", onKeep,
                    Modifier.fillMaxWidth(), main = true,
                )
            } else Press("Name it", onName, Modifier.fillMaxWidth(), main = true)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (id != null || outcome.candidates.isNotEmpty()) {
                    Press(if (id != null) "Change name" else "All guesses", onName, Modifier.weight(1f), small = true)
                }
                Press("Add photo", onAddPhoto, Modifier.weight(1f), small = true, enabled = photos.size < MAX_PHOTOS)
            }
        }
    }
}

/** Your photographs, newest first, one swipe apart. */
@Composable
private fun YourPhotos(photos: List<Bitmap>, height: Int, onOpen: ((Bitmap) -> Unit)? = null) {
    if (photos.isEmpty()) return
    val newest = photos.asReversed()
    // Short phones give the photograph less, or the question under it is off the screen.
    val tall = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp
    HorizontalPager(rememberPagerState { newest.size }) { page ->
        val photo = newest.getOrNull(page) ?: return@HorizontalPager
        BigPicture(
            photo, "Your photo",
            if (newest.size == 1) "Your photo" else "Your photo, ${page + 1} of ${newest.size}",
            (if (tall < 700) height * 7 / 10 else height).dp, onClick = onOpen?.let { { it(photo) } },
        )
    }
}

/**
 * Your photograph over the book's, and the one question that tells them apart.
 *
 * The question used to sit on the result screen, take an answer and do nothing with it. Here it
 * moves the numbers, says which species it fits, and stays on the sighting as the reason.
 */
@Composable
fun CompareScreen(
    book: Book,
    photos: List<Bitmap>,
    candidates: List<Pair<Int, String?>>,
    start: Int,
    guide: Narrow.RawGuide?,
    answers: Map<String, String>,
    onAnswer: (Characters.Character, String?) -> Unit,
    /** What the sighting is held at now, for the button that leaves it there. */
    leaveAt: String,
    onDecide: (taxonId: Int, reason: String?) -> Unit,
    onBack: () -> Unit,
) {
    var shown by rememberSaveable { mutableStateOf(start) }
    var why by rememberSaveable { mutableStateOf("") }
    val pictures = LocalPictures.current
    val questions = remember(guide, candidates) {
        guide?.let { Narrow.guideOf(it, 0).applicable(candidates.map { c -> c.first }) }.orEmpty()
    }
    val said = guide?.differences.orEmpty().filter { it.taxon_id == shown }

    Column(Modifier.fillMaxSize().background(Color.White).imePadding()) {
        Top("Compare", onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            YourPhotos(photos, 200)
            Spacer(Modifier.height(4.dp))
            BigPicture(
                rememberPicture(shown.takeIf { pictures.has(it) }, 700), "Reference photo of ${book.title(shown)}",
                pictures.credit(shown)?.let { "Reference photo by ${it.credit}" } ?: "No photo of this one", 210.dp,
            )
            LazyRow(
                contentPadding = PaddingValues(16.dp, 12.dp, 16.dp, 0.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(candidates, key = { it.first }) { (id, _) ->
                    Pill(book.title(id), id == shown) { shown = id }
                }
            }
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Column {
                    Text(book.title(shown), style = MaterialTheme.typography.headlineSmall)
                    if (book.common(shown) != null) Text(book.latin(shown), fontSize = 18.sp)
                    candidates.firstOrNull { it.first == shown }?.second?.let { Quiet("$it likely") }
                }
                questions.forEach { character ->
                    Note {
                        Text(character.prompt, fontWeight = FontWeight.SemiBold)
                        character.options.forEach { option ->
                            val on = answers[character.key] == option.label
                            Press(
                                option.label, { onAnswer(character, option.label.takeIf { !on }) },
                                Modifier.fillMaxWidth(), main = on, small = true,
                            )
                        }
                        answers[character.key]?.let { given ->
                            val fits = character.options.firstOrNull { it.label == given }?.taxa.orEmpty()
                            Text(
                                "Fits ${fits.joinToString(" or ") { book.title(it) }}. It does not rule the others out.",
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            )
                        }
                        if (character.note.isNotBlank()) Quiet(character.note)
                        Quiet("From ${character.source.removePrefix("https://")}")
                    }
                }
                if (said.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Heading("Telling it apart")
                    said.flatMap { it.says }.forEach { Text("“$it”") }
                    Quiet("From Wikipedia")
                }
                if (questions.isEmpty() && said.isEmpty()) {
                    Text("The app has no notes on telling these apart yet. Compare the photos, or leave it.", color = Look.Soft)
                }
                OutlinedTextField(
                    why, { why = it }, label = { Text("What settled it? Optional") },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        Actions {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Press("It's this one", { onDecide(shown, reason(questions, answers, why)) }, Modifier.weight(1f), main = true)
                Press(leaveAt, onBack, Modifier.weight(1f))
            }
        }
    }
}

/** "What does the face look like? Three small dots. Seen through the lens." */
internal fun reason(
    questions: List<Characters.Character>,
    answers: Map<String, String>,
    typed: String,
): String? =
    (questions.mapNotNull { q -> answers[q.key]?.let { "${q.prompt} $it." } } + typed.trim())
        .filter { it.isNotBlank() }.joinToString(" ").ifBlank { null }
