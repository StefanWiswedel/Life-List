package dk.lifelist.core

import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** What one photograph knows about itself, apart from its pixels. */
data class Evidence(
    /** When the shutter went, if anything recorded it. */
    val takenAt: Long? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    /** Taken with this app a moment ago, so the phone is standing where the animal is. */
    val fromCamera: Boolean = false,
) {
    val located: Boolean get() = latitude != null && longitude != null
}

/**
 * When and where a sighting happened, worked out from its photographs.
 *
 * Pure, because it was wrong in three ways at once and none of them could be seen from the
 * screen: gallery photographs were dated the day they were imported, given wherever the phone
 * was standing, and could inherit the coordinates of the *previous* sighting (§97).
 */
object Sighting {

    data class Facts(
        val observedAt: Long,
        /** False when no photograph knew its date and [observedAt] is only "now". */
        val dated: Boolean,
        val latitude: Double?,
        val longitude: Double?,
        /**
         * Whether the phone's own position is evidence.
         *
         * Only for something photographed here and now. For a picture out of the gallery the
         * phone knows where *you* are, which is a different fact — and a wrong coordinate is
         * worse than a missing one, because it looks like data.
         */
        val askPhone: Boolean,
    )

    fun of(evidence: List<Evidence>, now: Long): Facts {
        // The earliest: several pictures of one animal are one sighting, and it happened when
        // the first of them was taken.
        val taken = evidence.mapNotNull { it.takenAt }.minOrNull()
        val placed = evidence.filter { it.located }.minByOrNull { it.takenAt ?: Long.MAX_VALUE }
        return Facts(
            observedAt = taken ?: now,
            dated = taken != null,
            latitude = placed?.latitude,
            longitude = placed?.longitude,
            askPhone = placed == null && evidence.any { it.fromCamera },
        )
    }

    private val EXIF = DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss")

    /**
     * EXIF's `2026:08:12 14:20:03`, with its offset when the camera wrote one.
     *
     * Without an offset it is wall-clock time with no zone, and the phone's own zone is the
     * best reading available. Null for a blank, a row of zeros, or a date in the future — a
     * camera with an unset clock should not get to say when something was seen.
     */
    fun exifMillis(dateTime: String?, offset: String?, zone: ZoneId, now: Long): Long? {
        val local = runCatching { LocalDateTime.parse(dateTime?.trim(), EXIF) }.getOrNull()
            ?: return null
        val shift = offset?.trim()?.let { runCatching { ZoneOffset.of(it) }.getOrNull() }
        val millis = local.atZone(shift ?: zone).toInstant().toEpochMilli()
        // A day of grace: a photograph from a zone ahead, with no offset, reads as tomorrow.
        return millis.takeIf { it in 1..(now + 86_400_000L) }
    }
}
