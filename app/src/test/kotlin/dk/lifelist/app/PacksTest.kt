package dk.lifelist.app

import dk.lifelist.core.Download
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.nio.file.Files
import kotlin.concurrent.thread
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What becomes of the data on a phone, from any version to this one. */
class PacksTest {

    private val root = Files.createTempDirectory("phone").toFile()
    private val folder = File(root, "packs")
    private val old = File(root, "lifelist.onnx")

    private val model = ByteArray(700_000) { (it * 7).toByte() }
    private val photos = ByteArray(900_000) { (it * 3).toByte() }
    private var alive = true
    private val asked = mutableListOf<String>()

    /** A web server small enough to read: the Android test classpath has none. */
    private val server = ServerSocket(0, 50, InetAddress.getLoopbackAddress()).also { socket ->
        thread(isDaemon = true) {
            while (true) runCatching { socket.accept() }.getOrNull()?.use { client ->
                val lines = client.getInputStream().bufferedReader()
                val name = lines.readLine().split(' ')[1].removePrefix("/")
                while (lines.readLine().isNotEmpty()) Unit
                asked += name
                val body = if (name == "photos.zip") photos else model
                client.getOutputStream().run {
                    if (alive) {
                        write("HTTP/1.1 200 OK\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray())
                        write(body)
                    } else write("HTTP/1.1 404 Gone\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                    flush()
                }
            } ?: break
        }
    }

    @After fun stop() { server.close(); root.deleteRecursively() }

    private fun pack(name: String, file: String, bytes: ByteArray) = Pack(
        name, file, "http://127.0.0.1:${server.localPort}/$file", bytes.size.toLong(),
        File(root, "whole").apply { writeBytes(bytes) }.let(Download::sha256Of),
    )

    private fun packs() = Packs(
        folder, listOf(old), listOf(pack(Packs.PHOTOS, "photos.zip", photos), pack(Packs.PHOTO_MODEL, "model.onnx", model)),
    )

    private fun Packs.settle(): Packs.State {
        val end = System.currentTimeMillis() + 10_000
        while (state.value.running && System.currentTimeMillis() < end) Thread.sleep(20)
        return state.value
    }

    @Test fun `a new phone fetches everything`() {
        val packs = packs().apply { look() }
        assertEquals(2, packs.missing().size)
        assertNull(packs.file(Packs.PHOTOS))
        packs.fetch()
        val after = packs.settle()
        assertNull(after.trouble)
        assertTrue(packs.missing().isEmpty())
        assertTrue(photos.contentEquals(packs.file(Packs.PHOTOS)!!.readBytes()))
    }

    /** 503 MB is on the phone already, unpacked by 0.23. It is moved, not fetched again. */
    @Test fun `updating keeps the model that is already there`() {
        old.writeBytes(model)
        val packs = packs().apply { look() }
        assertEquals(listOf(Packs.PHOTOS), packs.missing().map { it.name })
        assertFalse(old.exists())
        packs.fetch(); packs.settle()
        assertEquals(listOf("photos.zip"), asked)
    }

    /** The same length and not the same model is the one that would name everything wrongly. */
    @Test fun `a different model of the same size is not taken for this one`() {
        old.writeBytes(model.copyOf().also { it[5] = 99 })
        val packs = packs().apply { look() }
        assertEquals(2, packs.missing().size)
        assertFalse(old.exists())
    }

    @Test fun `data no version needs any more is cleared away, and a half download is not`() {
        folder.mkdirs()
        File(folder, "photos-old.zip").writeText("old")
        File(folder, "photos.zip.part").writeText("half")
        packs().look()
        assertEquals(listOf("photos.zip.part"), folder.list()!!.toList())
    }

    @Test fun `a failure is said in words, and can be tried again`() {
        alive = false
        val packs = packs().apply { look(); fetch() }
        assertNotNull(packs.settle().trouble)
        alive = true
        packs.fetch()
        assertNull(packs.settle().trouble)
        assertTrue(packs.missing().isEmpty())
    }

    @Test fun `the packs this version names are real ones`() {
        val wanted = Packs.read(File("src/main/assets/packs.json").readText())
        assertEquals(listOf(Packs.PHOTOS, Packs.PHOTO_MODEL, Packs.SOUND_MODEL, Packs.SOUNDS, Packs.MAP, Packs.WORLD), wanted.map { it.name })
    }

    @Test fun `a download says what is in it`() {
        assertEquals("Map", contents(listOf(Packs.MAP, Packs.WORLD)))
        assertEquals("Photos and sounds", contents(listOf(Packs.PHOTOS, Packs.SOUNDS)))
        assertEquals("Photos, sounds, models and map", contents(Packs.read(File("src/main/assets/packs.json").readText()).map { it.name }))
    }

    private val release = """{"tag_name":"v0.25.0","name":"x","assets":[
        {"name":"life-list-0.25.0.apk","browser_download_url":"https://x/a.apk","size":70,"digest":"sha256:ab"}]}"""

    @Test fun `a newer version is offered, and only a newer one`() {
        assertEquals(Update("0.25.0", "https://x/a.apk", 70, "ab"), Updates.parse(release, "0.24.0"))
        assertNull(Updates.parse(release, "0.25.0"))
        assertNull(Updates.parse(release, "0.26.0"))
        assertNull("published, and still building", Updates.parse("""{"tag_name":"v0.25.0","assets":[]}""", "0.24.0"))
    }
}
