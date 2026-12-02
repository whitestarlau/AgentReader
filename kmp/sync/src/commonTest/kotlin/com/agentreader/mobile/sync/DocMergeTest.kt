package com.agentreader.mobile.sync

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DocMergeTest {

    private fun annotation(id: String, updatedAt: Long, device: String, text: String): JsonObject =
        buildJsonObject {
            put("id", id)
            put("updatedAt", updatedAt)
            put("deviceId", device)
            put("text", text)
        }

    private fun message(id: String, timestamp: Long, device: String, text: String): JsonObject =
        buildJsonObject {
            put("id", id)
            put("timestamp", timestamp)
            put("dev", device)
            put("text", text)
        }

    @Test
    fun annotationsAddedOnBothSidesUnionWithoutConflicts() {
        val local = emptyDocState("doc").copy(annotations = listOf(annotation("a", 10, "A", "local")))
        val remote = emptyDocState("doc").copy(annotations = listOf(annotation("b", 11, "B", "remote")))
        val merged = mergeDocState(null, local, remote)
        assertEquals(listOf("a", "b"), merged.state.annotations.map { it["id"].toString().trim('"') })
        assertTrue(merged.conflicts.isEmpty())
    }

    @Test
    fun sameAnnotationChangedOnBothSidesTakesTheLaterStamp() {
        val base = emptyDocState("doc").copy(annotations = listOf(annotation("a", 5, "A", "base")))
        val local = emptyDocState("doc").copy(annotations = listOf(annotation("a", 20, "A", "local")))
        val remote = emptyDocState("doc").copy(annotations = listOf(annotation("a", 30, "B", "remote")))
        val merged = mergeDocState(base, local, remote)
        assertEquals("remote", merged.state.annotations.single().getValue("text").toString().trim('"'))
        assertEquals(1, merged.conflicts.size)
        assertEquals(DocConflictKind.ANNOTATION, merged.conflicts.single().kind)
    }

    @Test
    fun annotationDeletedLocallyButChangedRemotelyIsKept() {
        val base = emptyDocState("doc").copy(annotations = listOf(annotation("a", 5, "A", "base")))
        val local = emptyDocState("doc")
        val remote = emptyDocState("doc").copy(annotations = listOf(annotation("a", 9, "B", "remote")))
        val merged = mergeDocState(base, local, remote)
        assertEquals(1, merged.state.annotations.size)
        assertEquals("remote", merged.state.annotations.single().getValue("text").toString().trim('"'))
        assertEquals(1, merged.conflicts.size)
    }

    @Test
    fun chatsMergeWithinOneConversation() {
        val local = emptyDocState("doc").copy(chats = mapOf("c1" to listOf(message("m1", 10, "A", "hi"))))
        val remote = emptyDocState("doc").copy(
            chats = mapOf("c1" to listOf(message("m1", 10, "A", "hi"), message("m2", 20, "B", "there"))),
        )
        val merged = mergeDocState(null, local, remote)
        assertEquals(listOf("m1", "m2"), merged.state.chats.getValue("c1").map { it["id"].toString().trim('"') })
        assertTrue(merged.conflicts.isEmpty())
    }

    @Test
    fun positionTakesTheLaterStampAndKeepsAStampWhenEqual() {
        val base = emptyDocState("doc").copy(position = PositionState(page = 1, at = 5, dev = "A"))
        val local = emptyDocState("doc").copy(position = PositionState(page = 1, at = 6, dev = "A"))
        val remote = emptyDocState("doc").copy(position = PositionState(page = 9, at = 20, dev = "B"))
        val merged = mergeDocState(base, local, remote)
        assertEquals(9, merged.state.position.page)
        assertEquals(Stamp(20, "B"), merged.state.position.stamp())
        assertTrue(merged.conflicts.isEmpty())

        val equal = mergeDocState(
            null,
            emptyDocState("doc").copy(position = PositionState(page = 3, at = 1, dev = "A")),
            emptyDocState("doc").copy(position = PositionState(page = 3, at = 2, dev = "B")),
        )
        assertEquals(Stamp(2, "B"), equal.state.position.stamp())
    }

    @Test
    fun remoteTitleWinsButLocalFillsWhenMissing() {
        val local = emptyDocState("doc", title = "Local", ext = "pdf")
        val remote = emptyDocState("doc", title = "", ext = "epub")
        val merged = mergeDocState(null, local, remote)
        assertEquals("Local", merged.state.title)
        assertEquals("epub", merged.state.ext)
    }

    @Test
    fun canonicalStateIgnoresRev() {
        val a = emptyDocState("doc").copy(rev = 1, annotations = listOf(annotation("a", 1, "A", "x")))
        val b = a.copy(rev = 7)
        assertEquals(canonicalDocState(a), canonicalDocState(b))
    }

    @Test
    fun tombstoneOnlyHidesOlderLocalContent() {
        val tombstone = Stamp(100, "A")
        assertTrue(!localIsNewerThan(listOf(50, 99), tombstone))
        assertTrue(localIsNewerThan(listOf(50, 101), tombstone))
    }
}
