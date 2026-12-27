package dk.lifelist.core

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * One big file, over a connection that will drop.
 *
 * What has arrived stays in `<name>.part` and the next attempt asks for the rest, so walking out
 * of range at 300 MB costs nothing. The file gets its real name only once its SHA-256 is right,
 * which makes the name itself the proof: anything called [to] is whole.
 */
class Download(
    private val url: String,
    private val to: File,
    private val size: Long,
    private val sha256: String?,
    private val agent: String = "LifeList",
    /** How long to wait before each new attempt. An attempt that got anywhere starts it over. */
    private val patience: List<Long> = listOf(1_000, 3_000, 8_000, 20_000),
) {
    class Stopped : Exception("stopped")

    /** Arrived, and not what it should be. Trying the same thing again would not help. */
    class Wrong(message: String) : IOException(message)

    private val part = File(to.parentFile, "${to.name}.part")

    val arrived: Long get() = if (to.exists()) size else part.length()

    /** Blocking. [progress] gets the bytes on disk, and answers whether to carry on. */
    fun run(progress: (Long) -> Boolean) {
        if (to.exists()) return
        to.parentFile?.mkdirs()
        var tries = 0
        while (part.length() < size) {
            val before = part.length()
            try {
                stretch(progress)
            } catch (e: Wrong) {
                throw e
            } catch (e: IOException) {
                if (part.length() > before) tries = 0
                if (tries >= patience.size) throw e
                var left = patience[tries++]
                while (left > 0) {
                    if (!progress(part.length())) throw Stopped()
                    Thread.sleep(minOf(left, 250)); left -= 250
                }
            }
        }
        if (part.length() != size || (sha256 != null && sha256Of(part) != sha256)) {
            part.delete()
            throw Wrong("${to.name} did not arrive as it was sent")
        }
        if (!part.renameTo(to)) throw IOException("could not keep ${to.name}")
    }

    /** As much as one connection gives. */
    private fun stretch(progress: (Long) -> Boolean) {
        val have = part.length()
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            setRequestProperty("User-Agent", agent)
            // Or Android asks for gzip, and the byte counts mean something else.
            setRequestProperty("Accept-Encoding", "identity")
            if (have > 0) setRequestProperty("Range", "bytes=$have-")
        }
        try {
            when (val code = connection.responseCode) {
                206 -> check(connection.getHeaderField("Content-Range")?.startsWith("bytes $have-") == true) {
                    "asked for the rest and was given something else"
                }
                // It ignored the question and is sending the whole thing again.
                200 -> if (have > 0) part.delete()
                404, 410 -> throw Wrong("${to.name} is not there any more")
                else -> throw IOException("the server answered $code")
            }
            var total = part.length()
            connection.inputStream.use { input ->
                FileOutputStream(part, true).use { output ->
                    val buffer = ByteArray(256 * 1024)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        output.write(buffer, 0, n)
                        total += n
                        if (total > size) { output.close(); part.delete(); throw Wrong("${to.name} is bigger than it should be") }
                        if (!progress(total)) throw Stopped()
                    }
                }
            }
            if (total < size) throw IOException("the connection closed early")
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        fun sha256Of(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(1024 * 1024)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    digest.update(buffer, 0, n)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
    }
}

/** "0.24.0" against "0.9.3", as numbers. */
fun newer(offered: String, have: String): Boolean {
    fun parts(v: String) = v.trim().removePrefix("v").substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
    val a = parts(offered)
    val b = parts(have)
    for (i in 0 until maxOf(a.size, b.size)) {
        val d = a.getOrElse(i) { 0 }.compareTo(b.getOrElse(i) { 0 })
        if (d != 0) return d > 0
    }
    return false
}
