package com.agentreader.mobile.ui

import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.graphics.ImageBitmap
import com.agentreader.mobile.engine.DocumentEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Decodes PNG/JPEG bytes into a Compose image; used for shelf covers. */
expect fun decodeImageBitmap(bytes: ByteArray): ImageBitmap?

/**
 * Lazily generates and caches shelf covers. The engine writes `library/{docId}/cover.png` the
 * first time a cover is asked for (desktop does the same), so subsequent launches are cheap.
 */
class CoverCache(
    private val engine: DocumentEngine,
    private val scope: CoroutineScope,
) {
    private val images = mutableStateMapOf<String, ImageBitmap?>()

    /** The cached cover, or null while it is still being rendered. */
    fun peek(id: String): ImageBitmap? = images[id]

    fun request(id: String) {
        if (images.containsKey(id)) return
        images[id] = null
        scope.launch {
            val bytes = withContext(Dispatchers.Default) {
                runCatching { engine.cover(id) }.getOrNull()
            }
            images[id] = bytes?.let { withContext(Dispatchers.Default) { decodeImageBitmap(it) } }
        }
    }

    fun forget(id: String) {
        images.remove(id)
    }
}
