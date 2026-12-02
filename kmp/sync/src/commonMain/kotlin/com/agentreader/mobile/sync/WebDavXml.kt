package com.agentreader.mobile.sync

/** One entry of a WebDAV directory listing. */
data class DavEntry(
    val href: String,
    val isDirectory: Boolean,
    val size: Long?,
    val etag: String?,
    val lastModified: String?,
)

/**
 * A deliberately small WebDAV `multistatus` reader. The desktop app hand-parses the same
 * response (`webdav-xml.ts`), and the shape is machine-generated, so a tag scanner keeps this
 * dependency-free and testable; entity and percent decoding are the parts that matter.
 */
object WebDavXml {

    private val FLAGS = setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
    private val PREFIX = """(?:[A-Za-z0-9_-]+:)?"""

    private val RESPONSE = Regex("""<$PREFIX\bresponse\b[^>]*>(.*?)</$PREFIX\bresponse>""", FLAGS)
    private val HREF = Regex("""<$PREFIX\bhref\b[^>]*>(.*?)</$PREFIX\bhref>""", FLAGS)
    private val SIZE = Regex("""<$PREFIX\bgetcontentlength\b[^>]*>\s*(-?\d+)\s*</$PREFIX\bgetcontentlength>""", FLAGS)
    private val ETAG = Regex("""<$PREFIX\bgetetag\b[^>]*>(.*?)</$PREFIX\bgetetag>""", FLAGS)
    private val MODIFIED = Regex("""<$PREFIX\bgetlastmodified\b[^>]*>(.*?)</$PREFIX\bgetlastmodified>""", FLAGS)
    private val COLLECTION = Regex("""<$PREFIX\bcollection\b""", FLAGS)

    fun parse(xml: String): List<DavEntry> = RESPONSE.findAll(xml).mapNotNull { block ->
        val body = block.groupValues[1]
        val href = HREF.find(body)?.groupValues?.get(1)?.let(::decodeHref) ?: return@mapNotNull null
        DavEntry(
            href = href,
            isDirectory = COLLECTION.containsMatchIn(body),
            size = SIZE.find(body)?.groupValues?.get(1)?.toLongOrNull(),
            etag = ETAG.find(body)?.groupValues?.get(1)?.let(::decodeEntities)?.trim()?.trim('"'),
            lastModified = MODIFIED.find(body)?.groupValues?.get(1)?.let(::decodeEntities)?.trim(),
        )
    }.toList()

    fun decodeHref(raw: String): String = percentDecode(decodeEntities(raw.trim()))

    fun decodeEntities(text: String): String = text
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&apos;", "'")

    /** UTF-8 percent decoding (`%E4%B9%A6` → `书`). */
    fun percentDecode(text: String): String {
        if ('%' !in text) return text
        val out = ArrayList<Byte>(text.length)
        var index = 0
        while (index < text.length) {
            val char = text[index]
            if (char == '%' && index + 2 < text.length) {
                val byte = text.substring(index + 1, index + 3).toIntOrNull(16)
                if (byte != null) {
                    out.add(byte.toByte())
                    index += 3
                    continue
                }
            }
            out.addAll(char.toString().encodeToByteArray().toList())
            index += 1
        }
        return out.toByteArray().decodeToString()
    }
}
