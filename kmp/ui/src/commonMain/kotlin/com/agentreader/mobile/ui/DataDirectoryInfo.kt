package com.agentreader.mobile.ui

/**
 * Where this run keeps its library, as the settings page shows it.
 *
 * The desktop host owns the choice (it is a filesystem question), so it hands the page a plain
 * description instead of the page reaching for paths itself. Hosts without a pickable directory —
 * Android, iOS, where the library lives in app storage — pass null and the section is not drawn.
 */
data class DataDirectoryInfo(
    /** Absolute path, shown verbatim so it can be copied into a terminal. */
    val path: String,
    /** False when the app had to give up saving (read-only volume, sandboxed shell). */
    val writable: Boolean,
    /** How this directory was picked: 默认位置 / 环境变量 / 你自己选的 / 退让到本地目录. */
    val source: String,
    /** One extra line: why it is not the default, or what the user should know before switching. */
    val note: String? = null,
    /** False when the UI must not offer a switch (environment variable pins it, or a read-only host). */
    val changeable: Boolean = true,
    /** True when a stored choice differs from the default, so "恢复默认" has something to do. */
    val customised: Boolean = false,
)
