package dk.lifelist.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dk.lifelist.core.Atlas
import java.io.File
import kotlin.math.pow

/** A map with nothing on it but the pins, in the right places. The real one wants a phone. */
object PaperMap {
    fun lay() { MapEngine.draw = { scene, modifier -> Paper(scene, modifier) }; MapEngine.files = MapFiles(File("map"), File("world")) }
    fun clear() { MapEngine.files = null }

    @Composable
    private fun Paper(scene: MapScene, modifier: Modifier) {
        var at by remember { mutableStateOf(scene.start) }
        LaunchedEffect(scene.journey) { scene.journey?.let { at = it.to } }
        LaunchedEffect(at) { scene.onRest(at) }
        BoxWithConstraints(modifier.background(Color(0xFFDCE8CF))) {
            val scale = 512 * 2.0.pow(at.zoom)
            for ((spot, pins) in scene.pins.groupBy { it.spot }) {
                val x = maxWidth.value / 2 + (Atlas.x(spot.longitude) - Atlas.x(at.longitude)) * scale
                val y = maxHeight.value / 2 + (Atlas.y(spot.latitude) - Atlas.y(at.latitude)) * scale
                Box(
                    Modifier.offset((x - 11).dp, (y - 11).dp).size(22.dp)
                        .background(Color(pins.first().colour), CircleShape).border(2.dp, Color.White, CircleShape)
                        .clickable { scene.onPress(pins.map { it.id }) }
                        .semantics { contentDescription = "${pins.size} pinned" },
                )
            }
            Text("slide", Modifier.clickable { at = at.copy(longitude = at.longitude + 0.05) }, Color(0xFF8AA17A))
        }
    }
}
