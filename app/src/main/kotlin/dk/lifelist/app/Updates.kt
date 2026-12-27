package dk.lifelist.app

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import dk.lifelist.core.Download
import dk.lifelist.core.newer
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** A version of the app that is out and not on this phone. */
data class Update(val version: String, val url: String, val size: Long, val sha256: String?)

/**
 * Asking GitHub whether there is a newer version, and fetching it.
 *
 * Nothing about you is sent: it is the public releases page. Android itself asks before it
 * installs anything, and refuses a file that is not signed the way this app is.
 */
object Updates {

    private const val LATEST = "https://api.github.com/repos/StefanWiswedel/Life-List/releases/latest"

    /** Once a day is plenty for an app that changes once a week. */
    private const val EVERY_MS = 20 * 3_600_000L

    @Serializable
    private data class Release(val tag_name: String, val assets: List<Asset> = emptyList())

    @Serializable
    private data class Asset(val name: String, val browser_download_url: String, val size: Long, val digest: String? = null)

    fun parse(text: String, have: String): Update? {
        val release = Json { ignoreUnknownKeys = true }.decodeFromString<Release>(text)
        if (!newer(release.tag_name, have)) return null
        // Published a few minutes before its file is ready. Until then there is nothing to offer.
        val apk = release.assets.firstOrNull { it.name.endsWith(".apk") } ?: return null
        return Update(
            release.tag_name.removePrefix("v"), apk.browser_download_url, apk.size,
            apk.digest?.takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:"),
        )
    }

    /** Blocking. Null when this is the newest; throws when nobody could be asked. */
    fun look(have: String = BuildConfig.VERSION_NAME): Update? {
        val connection = (URL(LATEST).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8_000
            readTimeout = 15_000
            setRequestProperty("User-Agent", LargePhotos.USER_AGENT)
        }
        try {
            if (connection.responseCode != 200) throw IOException("the server answered ${connection.responseCode}")
            return parse(connection.inputStream.use { it.readBytes().decodeToString() }, have)
        } finally {
            connection.disconnect()
        }
    }

    /** Whether to ask unprompted. Never from a build that is not a release. */
    fun due(context: Context, now: Long): Boolean =
        !BuildConfig.VERSION_NAME.startsWith("0.0.0") && now - Prefs.askedForUpdate(context) > EVERY_MS

    private fun folder(context: Context) = File(context.cacheDir, "updates")

    /** What the last update left behind. */
    fun tidy(context: Context) {
        folder(context).listFiles()?.filter { !newer(it.name.substringAfter("life-list-").substringBefore(".apk"), BuildConfig.VERSION_NAME) }
            ?.forEach { it.delete() }
    }

    /** Blocking. */
    fun fetch(context: Context, update: Update, progress: (Long) -> Boolean): File {
        val to = File(folder(context), "life-list-${update.version}.apk")
        Download(update.url, to, update.size, update.sha256, LargePhotos.USER_AGENT).run(progress)
        return to
    }

    /** Hands it to Android, which asks. */
    fun install(context: Context, apk: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", apk)
        context.startActivity(
            Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}
