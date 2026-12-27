package dk.lifelist.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import java.io.File
import java.io.InputStream
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * The photographs the identification screen compares against, and who took them.
 *
 * 2,294 CC-licensed images by named people, fetched into assets by CI. Credit is not a
 * nicety here: CC-BY and CC-BY-SA require it, and BUILD.md §8 called the obligation real
 * before there was a screen to put it on.
 */
class ReferencePhotos(private val context: Context) : Pictures {

    @Serializable
    data class Credit(
        val credit: String,
        val licence: String,
        /** iNaturalist's photo id, so a bigger copy has a URL to come from (§85). */
        val photo: Long? = null,
        val ext: String? = null,
    )

    private val json = Json { ignoreUnknownKeys = true }

    private val checklistCredits: Map<String, Credit> by lazy { load("$CHECKLIST/credits.json") }

    private val credits: Map<String, Credit> by lazy { load("$REFERENCE/credits.json") }

    private fun load(path: String): Map<String, Credit> = runCatching {
        val text = context.assets.open(path).use { it.readBytes().decodeToString() }
        json.decodeFromString<Map<String, Credit>>(text)
    }.getOrDefault(emptyMap())

    /**
     * Decoded pictures, by what they are of and how big they were asked for.
     *
     * A sixteenth of the heap and no more. This was a map that only ever grew, so a long
     * scroll through the fungi ended with every photograph it had passed still in memory.
     */
    private val cache = object : LruCache<Pair<Any, Int>, Bitmap>(
        (Runtime.getRuntime().maxMemory() / 16).toInt().coerceIn(8_000_000, 64_000_000)
    ) {
        override fun sizeOf(key: Pair<Any, Int>, value: Bitmap) = value.byteCount
    }

    override fun has(taxonId: Int): Boolean = credit(taxonId) != null

    override fun ready(what: Any, pixels: Int): Bitmap? = cache.get(what to pixels)

    /**
     * [what] is a species, or the path of a photograph of yours.
     *
     * Two directories for the species. `reference/` holds 500 px photographs of the ones the
     * model can identify, drawn full-width; `checklist/` holds 240 px of the rest, because 500
     * px for all of them is 762 MB and an APK nobody sideloads. The bigger one wins.
     *
     * Decoded small rather than scaled down afterwards: eleven 500 px photographs at 56 dp is
     * 11 MB of heap for 200 KB of pixels anybody can see.
     */
    override fun load(what: Any, pixels: Int): Bitmap? {
        ready(what, pixels)?.let { return it }
        val open: () -> InputStream = when (what) {
            is Int -> {
                val folder = when {
                    what.toString() in credits -> REFERENCE
                    what.toString() in checklistCredits -> CHECKLIST
                    else -> return null
                }
                { context.assets.open("$folder/$what.jpg") }
            }
            is String -> { { File(what).inputStream() } }
            else -> return null
        }
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            open().use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            while (minOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= pixels) sample *= 2
            val options = BitmapFactory.Options().apply { inSampleSize = sample }
            open().use { BitmapFactory.decodeStream(it, null, options) }
        }.getOrNull()?.also { cache.put(what to pixels, it) }
    }

    override fun credit(taxonId: Int): Credit? =
        credits[taxonId.toString()] ?: checklistCredits[taxonId.toString()]

    companion object {
        /** 500 px, for the species the model can name and the screens that draw them big. */
        const val REFERENCE = "reference"

        /** 240 px, for the rest. See [load]. */
        const val CHECKLIST = "checklist"
    }

    /** True when this build shipped reference photos at all. */
    val available: Boolean by lazy { credits.isNotEmpty() }
}
