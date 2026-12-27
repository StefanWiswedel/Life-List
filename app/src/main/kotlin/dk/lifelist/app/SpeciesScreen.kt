package dk.lifelist.app

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dk.lifelist.core.Record

/** What the species page needs that is not in the [Book]. */
class About(
    val article: (Int) -> Wikipedia.Article?,
    val redList: (Int) -> String?,
    val guide: (Int) -> Narrow.RawGuide?,
    val clip: (Int) -> String?,
    val clipCredit: (Int) -> ReferenceAudio.Credit?,
    /** A bigger photograph, if the phone has signal. Null is ordinary and is never mentioned. */
    val larger: suspend (Int) -> Bitmap? = { null },
) {
    companion object {
        val Nothing = About({ null }, { null }, { null }, { null }, { null })
    }
}

/** One species: what it is, whether you have found it, and the button that says you have. */
@Composable
fun SpeciesScreen(
    book: Book,
    taxonId: Int,
    records: List<Record>,
    about: About,
    playing: String?,
    onPlay: (String) -> Unit,
    onOpenPhoto: (Viewing) -> Unit,
    onSaw: () -> Unit,
    go: (Place) -> Unit,
    onBack: () -> Unit,
    pick: Pick? = null,
    /** The safe answer in place of this one. */
    onBroad: () -> Unit = {},
) {
    val pictures = LocalPictures.current
    val yours = remember(records, taxonId) {
        records.filter { it.taxonId == taxonId }.sortedByDescending { it.observedAt }
    }
    val yourPhoto = yours.firstNotNullOfOrNull { it.photoPath }
    val colour = book.colour(taxonId)
    val common = book.common(taxonId)
    val scientific = book.scientific(taxonId).orEmpty()
    val family = book.tree.familyOf(taxonId)
    val place = book.tree.placeOfSpecies(taxonId)
    val bundled = rememberPicture(yourPhoto ?: taxonId.takeIf { pictures.has(it) }, 900)
    val larger by produceState<Bitmap?>(null, taxonId, yourPhoto) {
        if (yourPhoto == null) value = about.larger(taxonId)
    }
    val photo = larger ?: bundled
    val credit = pictures.credit(taxonId)
    // Read off the disk, so not on the frame that is sliding this page in.
    val text by produceState<Pair<Wikipedia.Article?, List<Narrow.RawDifference>>?>(null, taxonId) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            about.article(taxonId) to about.guide(taxonId)?.differences.orEmpty().filter { it.taxon_id == taxonId }
        }
    }
    val relatives = remember(book, taxonId) { book.tree.relatives(taxonId).take(20) }

    Column(Modifier.fillMaxSize().background(Color.White)) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Box(Modifier.background(colour)) {
                if (photo != null) {
                    BigPicture(
                        photo,
                        if (yourPhoto != null) "Your photo" else "Reference photo",
                        if (yourPhoto != null) "Your photo"
                        else credit?.let { "Reference photo by ${it.credit}, ${it.licence}" },
                        300.dp,
                    ) {
                        onOpenPhoto(
                            yourPhoto?.let { Viewing.Stored(it) } ?: Viewing.Live(photo, "Reference photo")
                        )
                    }
                } else {
                    Box(Modifier.fillMaxWidth().statusBarsPadding().height(120.dp)) {
                        if (yourPhoto == null && !pictures.has(taxonId)) {
                            Tag("No photo of this one", Modifier.align(Alignment.BottomStart))
                        }
                    }
                }
                Box(Modifier.statusBarsPadding().padding(8.dp).background(Color.White, CircleShape)) { Back(onBack) }
            }
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.material3.LocalContentColor provides Color.White
            ) {
                Column(Modifier.fillMaxWidth().background(colour).padding(bottom = 18.dp)) {
                    Crumbs(
                        listOfNotNull(
                            place?.let { (g, s) -> (s?.label ?: g) to { go(Place.Branch(g, s?.key)) } },
                            family?.let { f -> (book.common(f.taxonId) ?: f.scientificName) to { go(Place.Family(f.taxonId)) } },
                        ),
                        Modifier.padding(horizontal = 16.dp),
                    )
                    Text(
                        common?.let { AnnotatedString(it) } ?: book.latin(taxonId),
                        style = MaterialTheme.typography.headlineMedium,
                        modifier = Modifier.padding(horizontal = 16.dp).semantics { heading() },
                    )
                    if (common != null) {
                        Text(book.latin(taxonId), fontSize = 19.sp, modifier = Modifier.padding(16.dp, 4.dp, 16.dp, 0.dp))
                    }
                    book.danish(taxonId)?.let {
                        Text("$it in Danish", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(16.dp, 4.dp, 16.dp, 0.dp))
                    }
                }
            }

            if (yours.isNotEmpty()) {
                Heading("Your sightings", Modifier.padding(16.dp, 20.dp, 16.dp, 4.dp))
                yours.forEach { record ->
                    Line(
                        title = AnnotatedString(day(record.observedAt)),
                        second = AnnotatedString(
                            listOfNotNull(record.place ?: "No place", "heard".takeIf { record.heard }).joinToString(", ")
                        ),
                        start = { Thumb(record.photoPath, taxonId, 56.dp) },
                        end = { Onwards() },
                    ) { go(Place.Sighting(record.id)) }
                }
            }

            Part("In Denmark") {
                book.checklist.species[taxonId]?.let { species ->
                    val standing = book.tree.standing(taxonId)
                    Text(
                        "Recorded ${thousands(species.records)} ${if (species.records == 1) "time" else "times"}." +
                            (standing?.takeIf { it.second > 1 }?.let { (at, of) ->
                                " The ${if (at == 1) "" else ordinal(at) + " "}most recorded of ${thousands(of)} in its family."
                            } ?: ""),
                    )
                }
                about.redList(taxonId)?.let { Text(it, fontWeight = FontWeight.SemiBold) }
                val clip by produceState<String?>(null, taxonId) {
                    value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { about.clip(taxonId) }
                }
                clip?.let { path ->
                    PlayButton("Hear it", playing == path) { onPlay(path) }
                    about.clipCredit(taxonId)?.let { Quiet("Recording by ${it.credit}, ${it.licence}") }
                }
                val sees = book.checklist.species[taxonId]?.identifiable == true
                Quiet(
                    when {
                        sees && book.canHear(taxonId) -> "The camera and the microphone can both name it."
                        sees -> "The camera can name it."
                        book.canHear(taxonId) -> "The microphone can name it. The camera cannot."
                        else -> "The app cannot name this one itself, so add it by name."
                    }
                )
            }

            text?.let { (article, differences) ->
                if (differences.isNotEmpty()) Part("Telling it apart") {
                    differences.flatMap { it.says }.forEach { Text("“$it”") }
                    Quiet("From Wikipedia. It narrows the answer without settling it.")
                }
                Part("About") {
                    if (article == null) Text("Nothing written about this one in the app.", color = Look.Soft)
                    else {
                        Text(article.extract)
                        Quiet("From Wikipedia, CC BY-SA 4.0")
                    }
                    SourceLinks(scientific, article?.url)
                }
            }

            if (relatives.isNotEmpty()) {
                Part("Others in this genus") {}
                LazyRow(
                    contentPadding = PaddingValues(16.dp, 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(relatives, key = { it.taxonId }) {
                        PictureCard(book, it.taxonId) { go(Place.Species(it.taxonId, pick)) }
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
        Actions {
            Press(
                when {
                    pick?.why is Why.Rename -> "Yes, this is it"
                    yours.isEmpty() -> "Add to life list"
                    else -> "Add another sighting"
                },
                onSaw, Modifier.fillMaxWidth(), main = true,
            )
            pick?.let { Press("Not sure. Add it as ${book.kind(it.broad)}", onBroad, Modifier.fillMaxWidth()) }
        }
    }
}

@Composable
fun Part(title: String, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(16.dp, 22.dp, 16.dp, 0.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) { Heading(title); content() }
}

@Composable
fun PlayButton(label: String, playing: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) = Press(
    if (playing) "Stop" else label, onClick, modifier, small = true,
    icon = if (playing) Icons.Filled.Stop else Icons.Filled.PlayArrow,
)

/** A species as a picture with its name under it. */
@Composable
fun PictureCard(book: Book, taxonId: Int, note: String? = null, onClick: () -> Unit) {
    Column(Modifier.width(116.dp).clickable(role = Role.Button, onClick = onClick)) {
        Thumb(null, taxonId, 116.dp)
        Spacer(Modifier.height(6.dp))
        val common = book.common(taxonId)
        Text(
            common?.let { AnnotatedString(it) } ?: book.latin(taxonId),
            style = MaterialTheme.typography.labelLarge, fontSize = 15.sp, lineHeight = 18.sp,
        )
        if (note != null) Quiet(note)
        else if (common != null) Text(book.latin(taxonId), color = Look.Soft, fontSize = 15.sp, lineHeight = 18.sp)
    }
}

private fun ordinal(n: Int) = thousands(n) + when {
    n % 100 in 11..13 -> "th"
    n % 10 == 1 -> "st"
    n % 10 == 2 -> "nd"
    n % 10 == 3 -> "rd"
    else -> "th"
}
