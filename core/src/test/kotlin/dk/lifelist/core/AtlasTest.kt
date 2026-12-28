package dk.lifelist.core

import kotlin.math.pow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AtlasTest {
    private val amager = Spot(55.65, 12.58)
    private val lyngby = Spot(55.77, 12.50)
    private val skagen = Spot(57.72, 10.58)
    private val capeTown = Spot(-33.92, 18.42)

    private fun inView(spot: Spot, camera: Camera, w: Double, h: Double): Boolean {
        val scale = 512 * 2.0.pow(camera.zoom)
        val dx = (Atlas.x(spot.longitude) - Atlas.x(camera.longitude)) * scale
        val dy = (Atlas.y(spot.latitude) - Atlas.y(camera.latitude)) * scale
        return dx in -w / 2..w / 2 && dy in -h / 2..h / 2
    }

    @Test fun `everything seen is in view, however far apart`() {
        for (spots in listOf(listOf(amager), listOf(amager, lyngby), listOf(amager, skagen), listOf(amager, capeTown))) {
            val camera = Atlas.fit(spots, 400.0, 600.0)
            assertTrue(spots.all { inView(it, camera, 400.0, 600.0) }, "$spots $camera")
        }
    }

    @Test fun `one sighting is not a map of a doorstep`() {
        assertEquals(Atlas.NEAR, Atlas.fit(listOf(amager), 400.0, 600.0).zoom)
        assertEquals(Atlas.NEAR, Atlas.fit(listOf(amager, amager), 400.0, 600.0).zoom)
    }

    @Test fun `no sightings is Denmark`() = assertEquals(Atlas.DENMARK, Atlas.fit(emptyList(), 400.0, 600.0))

    @Test fun `distances are about right`() {
        assertTrue(Atlas.metres(amager, lyngby) in 13_000.0..15_000.0)
        assertTrue(Atlas.metres(amager, capeTown) in 9.8e6..10.1e6)
    }

    @Test fun `pins on one spot are listed, and pins apart are gone closer to`() {
        assertTrue(Atlas.together(listOf(amager, amager), 6.0))
        assertFalse(Atlas.together(listOf(amager, lyngby), 6.0))
        assertTrue(Atlas.together(listOf(amager, Spot(55.6502, 12.584)), 15.0))
    }

    @Test fun `a map that has only settled has not been moved`() {
        assertFalse(Atlas.moved(Camera(55.65, 12.58, 12.0), Camera(55.650001, 12.580001, 12.0)))
        assertTrue(Atlas.moved(Camera(55.65, 12.58, 12.0), Camera(55.651, 12.58, 12.0)))
    }
}
