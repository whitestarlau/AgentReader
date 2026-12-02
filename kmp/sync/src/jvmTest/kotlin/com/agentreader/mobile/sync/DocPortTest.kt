package com.agentreader.mobile.sync

import com.agentreader.mobile.engine.Library
import com.agentreader.mobile.engine.systemFileSystem
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okio.Path.Companion.toPath
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class DocPortTest {

    private val fs = systemFileSystem()
    private val root = Files.createTempDirectory("ar-docport-test").toString().toPath()
    private val library = Library(root)
    private val port = DocPort()

    @AfterTest
    fun cleanup() {
        fs.deleteRecursively(root, mustExist = false)
    }

    private fun seed(id: String, files: Map<String, String>) {
        val dir = library.docDir(id)
        fs.createDirectories(dir / "chats")
        for ((name, text) in files) {
            fs.write(dir / name) { writeUtf8(text) }
        }
    }

    private fun annotation(id: String, at: Long): JsonObject = buildJsonObject {
        put("id", id)
        put("updatedAt", at)
        put("deviceId", "A")
        put("text", "hello")
    }

    @Test
    fun readMapsTheFiveFiles() {
        val id = "0123456789abcdef"
        seed(
            id,
            mapOf(
                "doc.json" to """{"id":"$id","title":"Book","ext":"pdf","importedAt":1,"originalPath":"/x","lastPage":4,"lastLocation":"cfi","positionUpdatedAt":10,"positionDevice":"A"}""",
                "annotations.json" to """[{"id":"a1","updatedAt":5,"text":"t"}]""",
                "conversations.json" to """[{"id":"c1","title":"Chat"}]""",
                "reader-chapter.json" to """{"chapter":2,"at":3,"dev":"A"}""",
                "chats/c1.jsonl" to """{"id":"m1","timestamp":1}
{"id":"m2","timestamp":2}

not json
""",
            ),
        )

        val state = assertNotNull(port.read(library, id))
        assertEquals("Book", state.title)
        assertEquals("pdf", state.ext)
        assertEquals(4, state.position.page)
        assertEquals("cfi", state.position.location)
        assertEquals(Stamp(10, "A"), state.position.stamp())
        assertEquals(2, state.chapter.value)
        assertEquals(listOf("a1"), state.annotations.map { it["id"].toString().trim('"') })
        assertEquals(listOf("c1"), state.conversations.map { it["id"].toString().trim('"') })
        assertEquals(listOf("m1", "m2"), state.chats.getValue("c1").map { it["id"].toString().trim('"') })
    }

    @Test
    fun writeKeepsLocalMetaAndWritesEveryFile() {
        val id = "fedcba9876543210"
        seed(
            id,
            mapOf(
                "doc.json" to """{"id":"$id","title":"Old","ext":"pdf","importedAt":1,"originalPath":"/x","hash":"$id"}""",
            ),
        )

        val state = DocState(
            docId = id,
            title = "New title",
            ext = "pdf",
            position = PositionState(page = 9, location = null, at = 20, dev = "B"),
            chapter = ChapterState(value = 3, at = 21, dev = "B"),
            annotations = listOf(annotation("a1", 5)),
            conversations = listOf(buildJsonObject { put("id", "c1") }),
            chats = mapOf(
                "c1" to listOf(buildJsonObject { put("id", "m1"); put("timestamp", 1) }),
            ),
        )
        port.write(library, id, state)

        val dir = library.docDir(id)
        val docJson = fs.read(dir / "doc.json") { readUtf8() }
        assertTrue(docJson.contains("\"importedAt\""), docJson)
        assertTrue(docJson.contains("\"originalPath\""), docJson)
        assertTrue(docJson.contains("\"New title\""), docJson)
        assertTrue(docJson.contains("\"lastPage\": 9"), docJson)
        assertTrue(docJson.contains("\"positionDevice\": \"B\""), docJson)

        val chapterJson = fs.read(dir / "reader-chapter.json") { readUtf8() }
        assertTrue(chapterJson.contains("\"chapter\": 3"), chapterJson)

        val chat = fs.read(dir / "chats" / "c1.jsonl") { readUtf8() }
        assertTrue(chat.contains("\"m1\""), chat)

        val reread = assertNotNull(port.read(library, id))
        assertEquals(9, reread.position.page)
        assertEquals(3, reread.chapter.value)
    }

    @Test
    fun missingDocJsonIsNotABook() {
        seed("abc", mapOf("annotations.json" to "[]"))
        assertEquals(null, port.read(library, "abc"))
    }
}
