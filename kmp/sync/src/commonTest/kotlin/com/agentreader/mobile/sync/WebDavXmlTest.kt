package com.agentreader.mobile.sync

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class WebDavXmlTest {

    private val multistatus = """<?xml version="1.0" encoding="utf-8"?>
        <D:multistatus xmlns:D="DAV:">
          <D:response>
            <D:href>/dav/AgentReader/</D:href>
            <D:propstat><D:prop><D:resourcetype><D:collection/></D:resourcetype></D:prop></D:propstat>
          </D:response>
          <D:response>
            <D:href>/dav/AgentReader/state/abc.json</D:href>
            <D:propstat><D:prop>
              <D:getcontentlength>42</D:getcontentlength>
              <D:getetag>"x1"</D:getetag>
              <D:getlastmodified>Wed, 02 Dec 2026 08:00:00 GMT</D:getlastmodified>
              <D:resourcetype/>
            </D:prop></D:propstat>
          </D:response>
          <D:response>
            <D:href>/dav/AgentReader/books/%E4%B9%A6%20&amp;%20notes%20%5Babc%5D.epub</D:href>
            <D:propstat><D:prop><D:resourcetype/></D:prop></D:propstat>
          </D:response>
          <D:response>
            <D:href>/dav/AgentReader/books/</D:href>
            <D:propstat><D:prop><D:resourcetype><D:collection/></D:resourcetype></D:prop></D:propstat>
          </D:response>
        </D:multistatus>""".trimIndent()

    @Test
    fun parsesEntriesWithNamespacesEntitiesAndEncoding() {
        val entries = WebDavXml.parse(multistatus)
        assertEquals(4, entries.size)
        assertEquals("/dav/AgentReader/books/书 & notes [abc].epub", entries[2].href)
        assertTrue(entries[2].etag == null)
        assertEquals(42L, entries[1].size)
        assertEquals("x1", entries[1].etag)
        assertEquals("Wed, 02 Dec 2026 08:00:00 GMT", entries[1].lastModified)
        assertTrue(entries[0].isDirectory)
        assertTrue(!entries[1].isDirectory)
        assertTrue(entries[3].isDirectory)
    }

    @Test
    fun decodesPercentEncodedUtf8() {
        assertEquals("书 [abc].epub", WebDavXml.percentDecode("%E4%B9%A6%20%5Babc%5D.epub"))
        assertEquals("a b", WebDavXml.percentDecode("a%20b"))
        assertEquals("100%", WebDavXml.percentDecode("100%"))
    }
}
