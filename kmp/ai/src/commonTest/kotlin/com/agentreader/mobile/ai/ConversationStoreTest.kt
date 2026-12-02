package com.agentreader.mobile.ai

import com.agentreader.mobile.engine.Library
import com.agentreader.mobile.engine.systemFileSystem
import okio.Path.Companion.toPath
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ConversationStoreTest {

    private val fs = systemFileSystem()
    private val root = Files.createTempDirectory("ar-conv-test").toString().toPath()
    private val library = Library(root)
    private val store = ConversationStore(fs, library)

    @AfterTest
    fun cleanup() {
        fs.deleteRecursively(root, mustExist = false)
    }

    @Test
    fun appendsReadsRenamesAndDeletes() {
        val docId = "0123456789abcdef"
        fs.createDirectories(library.docDir(docId))
        fs.write(library.docDir(docId) / "doc.json") { writeUtf8("{\"id\":\"$docId\",\"title\":\"Book\"}") }

        val conversation = store.create(docId, "默认对话", now = 10L)
        store.append(
            docId,
            conversation.id,
            StoredMessage(id = "m1", timestamp = 11, role = "user", content = "你好"),
        )
        store.append(
            docId,
            conversation.id,
            StoredMessage(id = "m2", timestamp = 12, role = "assistant", content = "hello"),
        )

        val messages = store.read(docId, conversation.id)
        assertEquals(listOf("m1", "m2"), messages.map { it.id })
        assertEquals("你好", messages.first().content)

        val chatFile = library.docDir(docId) / "chats" / "${conversation.id}.jsonl"
        val raw = fs.read(chatFile) { readUtf8() }
        assertTrue(raw.lines().count { it.isNotBlank() } == 2)

        store.rename(docId, conversation.id, "新标题", now = 20L)
        assertEquals("新标题", store.list(docId).single().title)

        store.delete(docId, conversation.id)
        assertTrue(store.list(docId).isEmpty())
        assertTrue(!fs.exists(chatFile))
    }
}
