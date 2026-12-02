package com.agentreader.mobile.android

import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.agentreader.mobile.engine.DocumentEngine
import com.agentreader.mobile.engine.Library
import com.agentreader.mobile.ui.AgentReaderApp
import com.agentreader.mobile.ui.ReaderAppState
import com.agentreader.mobile.ui.rememberReaderAppState
import java.io.File

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Same on-disk library shape as the desktop app, rooted in the app's private files dir.
        val libraryRoot = File(filesDir, "library").absolutePath
        val engine = DocumentEngine(Library(libraryRoot))

        setContent {
            val state = rememberReaderAppState(engine)
            val context = LocalContext.current
            val launcher = rememberLauncherForActivityResult(
                ActivityResultContracts.OpenDocument(),
            ) { uri: Uri? ->
                if (uri != null) importFromUri(context, uri, state)
            }
            AgentReaderApp(
                state = state,
                onPickFile = { launcher.launch(arrayOf("application/pdf", "application/epub+zip")) },
            )
        }
    }
}

private fun importFromUri(context: Context, uri: Uri, state: ReaderAppState) {
    val resolver = context.contentResolver
    val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
        ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
        ?: uri.lastPathSegment
        ?: "document.pdf"
    val bytes = resolver.openInputStream(uri)?.use { it.readBytes() } ?: return
    state.import(name, bytes)
}
