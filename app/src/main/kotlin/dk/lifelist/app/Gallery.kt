package dk.lifelist.app

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import androidx.exifinterface.media.ExifInterface
import dk.lifelist.core.Evidence
import dk.lifelist.core.Sighting
import java.text.SimpleDateFormat
import java.time.ZoneId
import java.util.Date
import java.util.Locale

/**
 * The photographs, in the place a photograph belongs.
 *
 * Asked directly: "if I take a photo in the app, does it add it to my regular camera roll? so
 * I don't lose the photo if I go back to the wrong screen." It did not, and the answer was
 * worse than that — an un-kept capture existed only as a bitmap in memory, so backing out of
 * the result screen destroyed it.
 *
 * Every shutter press now writes a JPEG to `Pictures/Life List` through MediaStore, which
 * needs no permission from API 29 and puts it in the gallery immediately. Losing a photograph
 * to a wrong tap is not a trade-off anyone agreed to.
 */
object Gallery {

    private const val FOLDER = "Pictures/Life List"

    fun save(context: Context, bitmap: Bitmap): Uri? = runCatching {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss-SSS", Locale.UK).format(Date())
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "lifelist-$stamp.jpg")
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, FOLDER)
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: return@runCatching null
        resolver.openOutputStream(uri)?.use { bitmap.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        }
        uri
    }.getOrNull()

    /** Held from API 29; below that the EXIF is never redacted and this is not needed. */
    val MEDIA_LOCATION_PERMISSION: String? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            Manifest.permission.ACCESS_MEDIA_LOCATION
        } else {
            null
        }

    fun canReadPhotoLocation(context: Context): Boolean {
        val permission = MEDIA_LOCATION_PERMISSION ?: return true
        return ContextCompat.checkSelfPermission(context, permission) ==
            PackageManager.PERMISSION_GRANTED
    }

    /**
     * When and where a photograph was taken, as far as it knows.
     *
     * Read from the picked file as it is handed over; see [PickPhotos] for why the location is
     * there at all. The unredacted original is still tried first, for a URI that came from
     * MediaStore itself — it throws for one from the picker, *when opened*, and the first
     * version of this caught that around the whole read and called it "no location".
     */
    fun evidenceOf(context: Context, uri: Uri): Evidence {
        fun read(from: Uri): Evidence? = runCatching {
            context.contentResolver.openInputStream(from)?.use { stream ->
                val exif = ExifInterface(stream)
                val where = exif.latLong
                Evidence(
                    takenAt = Sighting.exifMillis(
                        exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)
                            ?: exif.getAttribute(ExifInterface.TAG_DATETIME_DIGITIZED),
                        exif.getAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL),
                        ZoneId.systemDefault(),
                        System.currentTimeMillis(),
                    ),
                    // 0, 0 is what a stripped tag can read as, and it is in the sea off Ghana.
                    latitude = where?.takeIf { it[0] != 0.0 || it[1] != 0.0 }?.get(0),
                    longitude = where?.takeIf { it[0] != 0.0 || it[1] != 0.0 }?.get(1),
                )
            }
        }.getOrNull()

        val original = if (canReadPhotoLocation(context)) {
            runCatching { MediaStore.setRequireOriginal(uri) }.getOrNull()
        } else {
            null
        }
        val plain = read(uri)
        if (plain?.located == true || original == null) return plain ?: Evidence()
        return read(original)?.takeIf { it.located } ?: plain ?: Evidence()
    }
}
