package dk.lifelist.app

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.result.PickVisualMediaRequest
import androidx.exifinterface.media.ExifInterface
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Instant

/** The edges where the app meets Android, each of which had been wrong without saying so. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class PhoneTest {
    private val context = ApplicationProvider.getApplicationContext<android.app.Application>()

    private fun photo(tag: ExifInterface.() -> Unit): Uri {
        val file = File.createTempFile("photo", ".jpg", context.cacheDir)
        file.outputStream().use {
            Bitmap.createBitmap(40, 30, Bitmap.Config.ARGB_8888)
                .compress(Bitmap.CompressFormat.JPEG, 90, it)
        }
        ExifInterface(file).apply(tag).saveAttributes()
        return Uri.fromFile(file)
    }

    @Test fun `a photograph says when and where it was taken`() {
        val evidence = Gallery.evidenceOf(context, photo {
            setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, "2026:08:12 14:20:00")
            setAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL, "+02:00")
            setLatLong(55.6416, 12.5742)
        })
        assertEquals(Instant.parse("2026-08-12T12:20:00Z").toEpochMilli(), evidence.takenAt)
        assertEquals(55.6416, evidence.latitude!!, 0.001)
        assertEquals(12.5742, evidence.longitude!!, 0.001)
    }

    @Test fun `a photograph that says neither is not given an answer`() {
        val evidence = Gallery.evidenceOf(context, photo {})
        assertNull(evidence.takenAt)
        assertNull(evidence.latitude)
    }

    @Test fun `the picker is asked for the location`() {
        val intent = PickPhotos().createIntent(context, PickVisualMediaRequest())
        assertTrue(intent.getBooleanExtra(PickPhotos.LOCATION_EXTRA, false))
    }

    @Test fun `sharing the last minute hands over a readable recording and its notes`() {
        SoundSample.share(context, FloatArray(32_000), 32_000, "Microphone\n  source: x")
        val chooser = shadowOf(context).nextStartedActivity
        @Suppress("DEPRECATION")
        val send = chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
        @Suppress("DEPRECATION")
        val files = send.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)!!
        assertEquals(2, files.size)
        assertTrue(send.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        val read = files.map { uri -> context.contentResolver.openInputStream(uri)!!.use { it.readBytes() } }
        assertEquals("RIFF", read[0].copyOf(4).decodeToString())
        assertEquals(44 + 64_000, read[0].size)
        assertTrue("source: x" in read[1].decodeToString())
    }
}
