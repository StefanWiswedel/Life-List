package dk.lifelist.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts

/**
 * The system photo picker, asked for the location too.
 *
 * It strips coordinates from everything it hands over, and `ACCESS_MEDIA_LOCATION` does not
 * change that: `setRequireOriginal` on a picker URI throws. So every gallery sighting the app
 * ever made was filed wherever the phone was standing, and §46 and §56 both believed they had
 * fixed it (§97).
 *
 * This extra is Android's own answer. The picker shows its own include-location choice, which
 * is final, and a phone too old to know the extra ignores it.
 */
class PickPhotos(max: Int = MAX_PHOTOS) : ActivityResultContracts.PickMultipleVisualMedia(max) {
    override fun createIntent(context: Context, input: PickVisualMediaRequest): Intent =
        super.createIntent(context, input).putExtra(LOCATION_EXTRA, true)

    companion object {
        /** `MediaStore.EXTRA_REQUEST_LOCATION_METADATA_ACCESS`, newer than the SDK built against. */
        const val LOCATION_EXTRA = "android.provider.extra.REQUEST_LOCATION_METADATA_ACCESS"
    }
}

/** One picked photograph, with whatever it knows about itself. Slow; not for the main thread. */
fun shotFrom(context: Context, uri: Uri): Shot? =
    runCatching { decodeSoftware(context, uri) }.getOrNull()?.let { bitmap ->
        Shot(bitmap, Gallery.evidenceOf(context, uri))
    }
