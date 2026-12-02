package com.agentreader.mobile.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import com.agentreader.mobile.engine.DocumentEngine

/** Remembers [ReaderAppState] for one engine, bound to the composition's coroutine scope. */
@Composable
fun rememberReaderAppState(engine: DocumentEngine): ReaderAppState {
    val scope = rememberCoroutineScope()
    return remember(engine, scope) { ReaderAppState(engine, scope) }
}
