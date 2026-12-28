package dk.lifelist.app

import android.content.Context
import android.graphics.RectF
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dk.lifelist.core.Camera
import dk.lifelist.core.Spot
import java.io.File
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonOptions
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.Point

/** The two files a map is drawn from. */
data class MapFiles(val denmark: File, val world: File)

/** One sighting on the map, in the colour of what it is. */
data class Pin(val id: String, val spot: Spot, val colour: Int)

/** Somewhere to go. [turn] so that being sent to the same place twice is two journeys. */
data class Journey(val to: Camera, val turn: Int)

class MapScene(
    val files: MapFiles,
    val start: Camera,
    val pins: List<Pin> = emptyList(),
    val journey: Journey? = null,
    /** Where the map came to rest. */
    val onRest: (Camera) -> Unit = {},
    /** The sightings under a finger; none when it was bare map. */
    val onPress: (List<String>) -> Unit = {},
)

/**
 * Who draws the map. Replaced in tests, because the real one is C++ and wants a phone's
 * graphics.
 */
object MapEngine {
    var draw: @Composable (MapScene, Modifier) -> Unit = { scene, modifier -> LibreMap(scene, modifier) }

    /** Also only for tests, which have no 148 MB of map. */
    var files: MapFiles? by mutableStateOf(null)
}

private const val PINS = "sightings"
private const val PIN_LAYER = "sighting"
private const val BUNCH_LAYER = "bunch"

private fun styleOf(context: Context, files: MapFiles): String =
    context.assets.open("map-style.json").use { it.readBytes().decodeToString() }
        .replace("{map}", "file://${files.denmark.absolutePath}")
        .replace("{world}", "file://${files.world.absolutePath}")

private fun collection(pins: List<Pin>): FeatureCollection = FeatureCollection.fromFeatures(
    pins.map { pin ->
        Feature.fromGeometry(Point.fromLngLat(pin.spot.longitude, pin.spot.latitude)).apply {
            addStringProperty("id", pin.id)
            addStringProperty("colour", "#%06X".format(pin.colour and 0xFFFFFF))
        }
    }
)

private fun position(camera: Camera) =
    CameraPosition.Builder().target(LatLng(camera.latitude, camera.longitude)).zoom(camera.zoom).build()

/** Pins in the colours of the groups, and a dark one with a number where several would touch. */
private fun dress(style: Style, pins: List<Pin>) {
    style.addSource(
        GeoJsonSource(
            PINS, collection(pins),
            GeoJsonOptions().withCluster(true).withClusterRadius(34).withClusterMaxZoom(16),
        )
    )
    style.addLayer(
        CircleLayer(PIN_LAYER, PINS).withFilter(Expression.not(Expression.has("point_count"))).withProperties(
            PropertyFactory.circleRadius(9f),
            PropertyFactory.circleColor(Expression.toColor(Expression.get("colour"))),
            PropertyFactory.circleStrokeColor("#FFFFFF"), PropertyFactory.circleStrokeWidth(2.5f),
        )
    )
    style.addLayer(
        CircleLayer(BUNCH_LAYER, PINS).withFilter(Expression.has("point_count")).withProperties(
            PropertyFactory.circleRadius(
                Expression.step(Expression.get("point_count"), 15f, Expression.stop(10, 19f), Expression.stop(100, 24f))
            ),
            PropertyFactory.circleColor(Look.Ink.toArgb()),
            PropertyFactory.circleStrokeColor("#FFFFFF"), PropertyFactory.circleStrokeWidth(2.5f),
        )
    )
    style.addLayer(
        SymbolLayer("bunch-count", PINS).withFilter(Expression.has("point_count")).withProperties(
            PropertyFactory.textField(Expression.toString(Expression.get("point_count"))),
            PropertyFactory.textFont(arrayOf("Noto")), PropertyFactory.textSize(14f),
            PropertyFactory.textColor("#FFFFFF"),
            PropertyFactory.textAllowOverlap(true), PropertyFactory.textIgnorePlacement(true),
        )
    )
}

@Composable
private fun LibreMap(scene: MapScene, modifier: Modifier) {
    val context = LocalContext.current
    val now by rememberUpdatedState(scene)
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var style by remember { mutableStateOf<Style?>(null) }
    val view = remember {
        MapLibre.getInstance(context.applicationContext)
        // A texture, because a surface punches a hole through the page and flashes black when
        // the page changes.
        MapView(context, MapLibreMapOptions.createFromAttributes(context).textureMode(true).camera(position(scene.start)))
    }

    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner, view) {
        view.onCreate(null)
        var started = false
        var resumed = false
        // Told of everything up to now when it is added, so a map on a page already open starts.
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> { view.onStart(); started = true }
                Lifecycle.Event.ON_RESUME -> { view.onResume(); resumed = true }
                Lifecycle.Event.ON_PAUSE -> { view.onPause(); resumed = false }
                Lifecycle.Event.ON_STOP -> { view.onStop(); started = false }
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(observer)
        view.getMapAsync { ready ->
            ready.uiSettings.apply {
                isLogoEnabled = false
                // Written on the page instead, where it is always legible.
                isAttributionEnabled = false
                isCompassEnabled = false
                isRotateGesturesEnabled = false
                isTiltGesturesEnabled = false
            }
            ready.setMaxZoomPreference(17.0)
            ready.addOnCameraIdleListener {
                val at = ready.cameraPosition
                at.target?.let { now.onRest(Camera(it.latitude, it.longitude, at.zoom)) }
            }
            ready.addOnMapClickListener { where ->
                val point = ready.projection.toScreenLocation(where)
                val reach = 22 * context.resources.displayMetrics.density
                val under = ready.queryRenderedFeatures(
                    RectF(point.x - reach, point.y - reach, point.x + reach, point.y + reach), PIN_LAYER, BUNCH_LAYER,
                )
                val source = ready.style?.getSourceAs<GeoJsonSource>(PINS)
                now.onPress(
                    under.flatMap { feature ->
                        if (feature.hasProperty("point_count")) {
                            source?.getClusterLeaves(feature, 1_000, 0)?.features().orEmpty()
                                .mapNotNull { it.getStringProperty("id") }
                        } else listOfNotNull(feature.getStringProperty("id"))
                    }.distinct()
                )
                true
            }
            ready.setStyle(Style.Builder().fromJson(styleOf(context, scene.files))) {
                dress(it, now.pins)
                style = it
            }
            map = ready
        }
        onDispose {
            owner.lifecycle.removeObserver(observer)
            if (resumed) view.onPause()
            if (started) view.onStop()
            view.onDestroy()
        }
    }
    LaunchedEffect(style, scene.pins) {
        style?.takeIf { it.isFullyLoaded }?.getSourceAs<GeoJsonSource>(PINS)?.setGeoJson(collection(scene.pins))
    }
    LaunchedEffect(map, scene.journey) {
        val to = scene.journey ?: return@LaunchedEffect
        map?.animateCamera(CameraUpdateFactory.newCameraPosition(position(to.to)), 500)
    }
    AndroidView({ view }, modifier)
}
