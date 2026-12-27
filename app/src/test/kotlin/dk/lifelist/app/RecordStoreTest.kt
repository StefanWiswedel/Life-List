package dk.lifelist.app

import dk.lifelist.core.Determiner
import dk.lifelist.core.Record
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.concurrent.thread

/** The one file that cannot be made again. */
class RecordStoreTest {

    @get:Rule val folder = TemporaryFolder()
    private val root get() = folder.root
    private val list get() = File(root, "life-list.json")

    private fun open() = RecordStore(root)
    private fun record(id: String, notes: String? = null, photos: List<String> = emptyList()) = Record(
        id = id, taxonId = 212, observedAt = 1_700_000_000_000, photoPaths = photos,
        threshold = 0.7f, modelVersion = "t", determinedBy = Determiner.MODEL, notes = notes,
    )
    private fun RecordStore.ids() = records.value.map { it.id }
    private fun setAside() = root.listFiles { f -> "damaged" in f.name }.orEmpty()

    @Test fun `what is added is there when the app opens again`() {
        val store = open()
        assertTrue(store.add(record("a")))
        assertTrue(store.add(record("b")))
        assertEquals(listOf("a", "b"), open().ids())
        assertNull(open().trouble)
    }

    @Test fun `a damaged list is recovered, not overwritten`() {
        open().run { add(record("a")); add(record("b")); add(record("c")) }
        val whole = list.readText()
        list.writeText(whole.dropLast(40))

        val store = open()
        // `previous` is the version before the last change.
        assertEquals(listOf("a", "b"), store.ids())
        assertTrue(store.trouble is RecordStore.Trouble.Recovered)
        assertEquals(whole.dropLast(40), setAside().single().readText())

        store.add(record("d"))
        assertEquals(listOf("a", "b", "d"), open().ids())
        assertEquals(1, setAside().size)
    }

    @Test fun `one unreadable sighting does not cost the others`() {
        open().run { add(record("a")); add(record("b")) }
        list.writeText(list.readText().replaceFirst("\"taxonId\": 212", "\"taxonId\": \"moth\""))
        assertEquals(setOf("a", "b"), open().ids().toSet())
        assertEquals(1, setAside().size)
    }

    @Test fun `damaged with no copy keeps the damaged file and says so`() {
        list.writeText("not a list")
        val store = open()
        assertEquals(emptyList<String>(), store.ids())
        assertTrue(store.trouble is RecordStore.Trouble.Lost)
        assertTrue(store.add(record("a")))
        assertEquals("not a list", setAside().single().readText())
    }

    @Test fun `a list that cannot be read is never written over`() {
        // A directory where the file should be: exists, and will not read.
        list.mkdirs()
        val store = open()
        assertEquals(RecordStore.Trouble.Locked, store.trouble)
        assertFalse(store.add(record("a")))
        assertEquals(emptyList<String>(), store.ids())
    }

    @Test fun `a write that fails is reported and not shown`() {
        val store = open()
        store.add(record("a"))
        File(root, "life-list.json.tmp").mkdirs() // nothing can be written there now
        assertFalse(store.add(record("b")))
        assertEquals(listOf("a"), store.ids())
        assertEquals(listOf("a"), open().ids())
    }

    @Test fun `twenty threads lose nothing`() {
        val store = open()
        (1..20).map { n -> thread { store.add(record("r$n")); store.edit("r$n") { it.copy(notes = "$n") } } }
            .forEach { it.join() }
        val back = open().records.value
        assertEquals(20, back.size)
        assertTrue(back.all { it.notes == it.id.drop(1) })
    }

    @Test fun `an edit works on the sighting as it is now`() {
        val store = open()
        store.add(record("a"))
        store.edit("a") { it.copy(place = "Amager Fælled") }
        store.edit("a") { it.copy(notes = "on bramble") }
        val only = open().records.value.single()
        assertEquals("Amager Fælled" to "on bramble", only.place to only.notes)
    }

    @Test fun `deleting everything is not mistaken for damage`() {
        open().run { add(record("a")); delete("a") }
        val store = open()
        assertEquals(emptyList<String>(), store.ids())
        assertNull(store.trouble)
    }

    // -- not kept yet, and deleted --------------------------------------------------------

    @Test fun `deleting can be undone after the app has been closed`() {
        open().run { add(record("a")); add(record("b")); delete("a") }
        val store = open()
        assertEquals(listOf("b"), store.ids())
        assertTrue(store.restoreDeleted("a"))
        assertEquals(setOf("a", "b"), open().ids().toSet())
        assertEquals(0, open().deleted.items.value.size)
    }

    @Test fun `a draft is not on the list until it is kept, and goes back if that is undone`() {
        val store = open()
        store.drafts.put(record("a"))
        assertEquals(emptyList<String>(), open().ids())
        assertEquals("a", open().drafts.items.value.single().record.id)
        assertTrue(store.keep(record("a").copy(reason = "three dots")))
        assertEquals("three dots", open().records.value.single().reason)
        assertEquals(0, open().drafts.items.value.size)
        assertTrue(store.unkeep("a"))
        assertEquals(0 to 1, open().let { it.records.value.size to it.drafts.items.value.size })
    }

    @Test fun `a discarded draft comes back as a draft, not on to the list`() {
        val store = open()
        store.drafts.put(record("a"))
        store.discardDraft("a")
        assertEquals(0, open().drafts.items.value.size)
        open().restoreDeleted("a")
        assertEquals(0 to 1, open().let { it.records.value.size to it.drafts.items.value.size })
    }

    @Test fun `a recording is kept for as long as anything points at it`() {
        val store = open()
        val clip = store.saveClip(FloatArray(100), 32_000)
        store.drafts.put(record("a").copy(clipPath = clip))
        store.discardClips(listOf(clip))
        assertTrue(java.io.File(clip).exists())
        store.discardDraft("a")
        store.discardClips(listOf(clip))
        assertTrue("it can still be brought back", java.io.File(clip).exists())
    }

    @Test fun `after thirty days a deleted sighting is gone, and its files with it`() {
        val store = open()
        val clip = store.saveClip(FloatArray(100), 32_000)
        store.deleted.put(record("old").copy(clipPath = clip), now = System.currentTimeMillis() - 31L * 86_400_000L)
        store.deleted.put(record("new"))
        assertEquals("new", open().deleted.items.value.single().record.id)
        assertTrue(!java.io.File(clip).exists())
    }

    @Test fun `a damaged drafts file does not touch the list`() {
        open().run { add(record("a")); drafts.put(record("b")) }
        list.resolveSibling("not-kept-yet.json").writeText("{ half a fi")
        val store = open()
        assertEquals(listOf("a"), store.ids())
        assertNull(store.trouble)
        assertTrue(list.resolveSibling("not-kept-yet.json.damaged").exists())
    }

    @Test fun `the oldest list format still opens`() {
        list.writeText("""[{"id":"a","taxonId":212,"observedAt":1,"photoPath":"/x/y.jpg"}]""")
        assertEquals(listOf("/x/y.jpg"), open().records.value.single().photoPaths)
    }

    // -- backup and restore --------------------------------------------------------------

    private val describe = { _: Record -> RecordStore.Described("Birds, all", "Aves", "class") }

    private fun filled(): RecordStore = open().apply {
        val photo = File(root, "photos/p1.jpg").apply { writeText("a photograph") }
        val clip = File(root, "clips/c1.wav").apply { writeText("a recording") }
        add(record("a", notes = "said \"hello\", twice", photos = listOf(photo.path)).copy(clipPath = clip.path))
        add(record("b", photos = listOf(File(root, "photos/gone.jpg").path)))
    }

    @Test fun `a backup restores onto an empty phone, photographs and all`() {
        val zip = ByteArrayOutputStream()
        val out = filled().export(zip, describe)
        assertEquals(RecordStore.Exported(2, 2, 1), out)

        val other = folder.newFolder("new-phone")
        val store = RecordStore(other)
        assertEquals(RecordStore.Restored(2, 0, 1), store.restore(ByteArrayInputStream(zip.toByteArray())))
        val a = RecordStore(other).records.value.first { it.id == "a" }
        assertTrue(a.photoPath!!.startsWith(other.path))
        assertEquals("a photograph", File(a.photoPath!!).readText())
        assertEquals("a recording", File(a.clipPath!!).readText())
        assertEquals("said \"hello\", twice", a.notes)
        assertFalse(File(other, "restoring").exists())
    }

    @Test fun `restoring twice adds nothing and keeps later edits`() {
        val store = filled()
        val zip = ByteArrayOutputStream().also { store.export(it, describe) }.toByteArray()
        store.edit("a") { it.copy(notes = "edited since") }
        assertEquals(RecordStore.Restored(0, 2, 0), store.restore(ByteArrayInputStream(zip)))
        assertEquals("edited since", store.records.value.first { it.id == "a" }.notes)
    }

    @Test fun `half a backup changes nothing`() {
        val store = filled()
        val zip = ByteArrayOutputStream().also { store.export(it, describe) }.toByteArray()
        val other = RecordStore(folder.newFolder("other"))
        assertThrows(Exception::class.java) {
            other.restore(ByteArrayInputStream(zip.copyOf(60)))
        }
        assertEquals(emptyList<String>(), other.ids())
    }

    @Test fun `a zip cannot write outside its two folders`() {
        val zip = ByteArrayOutputStream()
        ZipOutputStream(zip).use {
            for (name in listOf("../evil.jpg", "photos/../../evil.jpg", "life-list.json")) {
                it.putNextEntry(ZipEntry(name)); it.write("[]".toByteArray()); it.closeEntry()
            }
        }
        val home = folder.newFolder("home")
        RecordStore(home).restore(ByteArrayInputStream(zip.toByteArray()))
        assertFalse(File(root, "evil.jpg").exists())
        assertFalse(File(root.parentFile, "evil.jpg").exists())
    }

    @Test fun `the spreadsheet survives commas and quotes`() {
        val zip = ByteArrayOutputStream()
        filled().export(zip, describe)
        val csv = java.util.zip.ZipInputStream(ByteArrayInputStream(zip.toByteArray())).use { z ->
            generateSequence { z.nextEntry }.first { it.name.endsWith(".csv") }
            z.readBytes().decodeToString()
        }
        assertTrue(csv, "\"Birds, all\",Aves,class" in csv)
        assertTrue(csv, "\"said \"\"hello\"\", twice\"" in csv)
    }
}
