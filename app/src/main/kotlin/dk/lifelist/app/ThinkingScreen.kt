package dk.lifelist.app

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/**
 * The second and a half between the shutter and the answer.
 *
 * Showing the photograph back confirms that the shutter fired, which is the commonest complaint
 * about a camera that gives no feedback. The first launch after an update takes several seconds
 * longer, so there are two ways out that keep the photograph.
 */
@Composable
fun ThinkingScreen(photo: Bitmap?, note: String, onLater: () -> Unit, onName: () -> Unit) {
    Column(Modifier.fillMaxSize().background(Look.Dark)) {
        Box(Modifier.fillMaxWidth().weight(1f)) {
            photo?.let {
                Image(
                    it.asImageBitmap(), contentDescription = "Your photo",
                    modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop,
                )
            }
        }
        Column(
            Modifier.fillMaxWidth().padding(16.dp, 22.dp).semantics { liveRegion = LiveRegionMode.Polite },
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Looking", style = MaterialTheme.typography.headlineMedium, color = Color.White)
            LinearProgressIndicator(Modifier.fillMaxWidth(), color = Color.White, trackColor = Look.Soft)
            Text(note, color = Color.White)
        }
        Actions {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Press("Later", onLater, Modifier.weight(1f))
                Press("Name it myself", onName, Modifier.weight(1f))
            }
        }
    }
}
