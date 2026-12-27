package dk.lifelist.core

import com.sun.net.httpserver.HttpServer
import java.io.File
import java.io.IOException
import java.net.InetSocketAddress
import java.nio.file.Files
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Against a real server on this machine, being as unreliable as a real one. */
class DownloadTest {

    private val bytes = Random(3).nextBytes(3_000_000)
    private val folder = Files.createTempDirectory("packs").toFile()
    private val to = File(folder, "pack.zip")
    private val part = File(folder, "pack.zip.part")
    private val sha = File(folder, "whole").apply { writeBytes(bytes) }.let { Download.sha256Of(it) }
    private val asked = mutableListOf<String?>()

    /** Bytes to send before hanging up, one per request; the last repeats. */
    private var cuts = listOf(Int.MAX_VALUE)
    private var ranges = true
    private var status: Int? = null
    private var body = bytes

    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/moved") { it.responseHeaders.add("Location", "/pack"); it.sendResponseHeaders(302, -1); it.close() }
        createContext("/pack") { exchange ->
            val range = exchange.requestHeaders.getFirst("Range")
            val cut = cuts.getOrElse(asked.size) { cuts.last() }
            asked += range
            val from = if (ranges) range?.substringAfter("bytes=")?.substringBefore('-')?.toInt() ?: 0 else 0
            when {
                status != null -> exchange.sendResponseHeaders(status!!, -1)
                else -> {
                    if (from > 0) exchange.responseHeaders.add("Content-Range", "bytes $from-${body.size - 1}/${body.size}")
                    exchange.sendResponseHeaders(if (from > 0) 206 else 200, (body.size - from).toLong())
                    runCatching { exchange.responseBody.write(body, from, minOf(cut, body.size - from)); exchange.responseBody.flush() }
                }
            }
            exchange.close()
        }
        start()
    }

    @AfterTest fun stop() { server.stop(0); folder.deleteRecursively() }

    private fun download(path: String = "/pack", sha: String? = this.sha) = Download(
        "http://127.0.0.1:${server.address.port}$path", to, bytes.size.toLong(), sha, patience = listOf(1, 1),
    )

    @Test fun `it arrives, through a redirect`() {
        download("/moved").run { true }
        assertContentEquals(bytes, to.readBytes())
        assertFalse(part.exists())
    }

    @Test fun `a connection that keeps dropping is picked up where it stopped`() {
        cuts = listOf(400_000, 700_000, 900_000, Int.MAX_VALUE)
        download().run { true }
        assertContentEquals(bytes, to.readBytes())
        assertEquals(null, asked.first())
        assertTrue(asked.size >= 4 && asked.drop(1).all { it != null && it != "bytes=0-" }, "$asked")
    }

    @Test fun `stopping keeps what came, and the next time asks for the rest`() {
        assertFailsWith<Download.Stopped> { download().run { it < 1_000_000 } }
        val had = part.length()
        assertTrue(had >= 1_000_000 && !to.exists())
        assertEquals(had, download().arrived)
        download().run { true }
        assertEquals("bytes=$had-", asked.last())
        assertContentEquals(bytes, to.readBytes())
    }

    @Test fun `a server that starts from the beginning again is not added on the end`() {
        assertFailsWith<Download.Stopped> { download().run { it < 1_000_000 } }
        ranges = false
        download().run { true }
        assertContentEquals(bytes, to.readBytes())
    }

    @Test fun `the wrong bytes never get the name`() {
        body = bytes.copyOf().also { it[1_500_000] = (it[1_500_000] + 1).toByte() }
        assertFailsWith<Download.Wrong> { download().run { true } }
        assertFalse(to.exists() || part.exists())
    }

    @Test fun `no signal is given up on, and nothing is lost`() {
        cuts = listOf(500_000, 0)
        assertFailsWith<IOException> { download().run { true } }
        assertTrue(part.length() > 0 && !to.exists())
    }

    @Test fun `gone is said at once`() {
        status = 404
        assertFailsWith<Download.Wrong> { download().run { true } }
        assertEquals(1, asked.size)
    }

    @Test fun `ten is newer than nine`() {
        assertTrue(newer("v0.10.0", "0.9.3"))
        assertTrue(newer("0.24.1", "0.24.0"))
        assertFalse(newer("v0.24.0", "0.24.0"))
        assertFalse(newer("0.23.0", "0.24.0"))
    }
}
