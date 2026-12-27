package dk.lifelist.core

import java.time.Instant
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SightingTest {
    private val now = Instant.parse("2026-12-26T20:00:00Z").toEpochMilli()
    private val copenhagen = ZoneId.of("Europe/Copenhagen")
    private val august = Instant.parse("2026-08-12T12:20:00Z").toEpochMilli()

    @Test
    fun `last week's photograph is dated last week and does not borrow the sofa`() {
        val facts = Sighting.of(listOf(Evidence(takenAt = august)), now)
        assertEquals(august, facts.observedAt)
        assertTrue(facts.dated)
        assertNull(facts.latitude)
        assertFalse(facts.askPhone, "the phone knows where you are, not where the moth was")
    }

    @Test
    fun `a photograph's own coordinates beat the phone`() {
        val facts = Sighting.of(
            listOf(Evidence(august, 56.1, 9.5), Evidence(now, fromCamera = true)), now
        )
        assertEquals(56.1, facts.latitude)
        assertFalse(facts.askPhone)
    }

    @Test
    fun `something photographed now asks the phone`() {
        val facts = Sighting.of(listOf(Evidence(now - 5000, fromCamera = true)), now)
        assertTrue(facts.askPhone)
        assertEquals(now - 5000, facts.observedAt)
    }

    @Test
    fun `several photographs are one sighting, at the first of them`() {
        val facts = Sighting.of(listOf(Evidence(august + 60_000), Evidence(august)), now)
        assertEquals(august, facts.observedAt)
    }

    @Test
    fun `no date anywhere falls back to now and says so`() {
        val facts = Sighting.of(listOf(Evidence()), now)
        assertEquals(now, facts.observedAt)
        assertFalse(facts.dated)
    }

    @Test
    fun `exif time is read in its own offset, else the phone's zone`() {
        assertEquals(august, Sighting.exifMillis("2026:08:12 14:20:00", null, copenhagen, now))
        assertEquals(august, Sighting.exifMillis("2026:08:12 13:20:00", "+01:00", copenhagen, now))
    }

    @Test
    fun `an unset clock does not get to say when`() {
        assertNull(Sighting.exifMillis("0000:00:00 00:00:00", null, copenhagen, now))
        assertNull(Sighting.exifMillis("2031:01:01 00:00:00", null, copenhagen, now))
        assertNull(Sighting.exifMillis("", null, copenhagen, now))
        assertNull(Sighting.exifMillis(null, null, copenhagen, now))
    }
}
