package com.agentreader.mobile.ui

import com.agentreader.mobile.engine.DocMeta
import com.agentreader.mobile.sync.HlcClock
import com.agentreader.mobile.sync.SettingsFile

/** How the shelf orders books. */
enum class ShelfSort(val id: String, val label: String) {
    /** Most recently read first — the default, and what the desktop shelf does. */
    Recent("recent", "最近阅读"),

    /** A–Z by title. */
    Title("title", "书名"),

    /** Newest import first, regardless of reading. */
    Imported("imported", "导入时间"),

    /** Largest file first, which is how you find the scans. */
    Size("size", "文件大小"),
    ;

    companion object {
        fun fromId(id: String?): ShelfSort =
            entries.firstOrNull { it.id == id?.lowercase() } ?: Recent
    }
}

/** The shelf's filter chips. `Cloud` is decided by the caller, which knows whether the file is local. */
enum class ShelfFilter(val label: String) {
    All("全部"),
    Reading("在读"),
    Unread("未开始"),
    Finished("已读完"),
    Cloud("仅云端"),
}

/**
 * The shelf's filter + order, as a pure function so it can be tested without Compose.
 *
 * Titles are matched case-insensitively on the display title *and* the file name, because the
 * display title drops the extension and a user may type either ("joss" / "joss-10644.pdf").
 */
object ShelfList {

    fun apply(
        docs: List<DocMeta>,
        query: String,
        sort: ShelfSort,
        filter: ShelfFilter = ShelfFilter.All,
        isCloudOnly: (DocMeta) -> Boolean = { false },
    ): List<DocMeta> {
        val needle = query.trim()
        val searched = if (needle.isEmpty()) {
            docs
        } else {
            docs.filter {
                it.displayTitle().contains(needle, ignoreCase = true) ||
                    it.title.contains(needle, ignoreCase = true)
            }
        }
        val filtered = searched.filter { meta ->
            when (filter) {
                ShelfFilter.All -> true
                ShelfFilter.Reading -> meta.positionUpdatedAt != null && !meta.isFinished()
                ShelfFilter.Unread -> meta.positionUpdatedAt == null && !meta.isFinished()
                ShelfFilter.Finished -> meta.isFinished()
                ShelfFilter.Cloud -> isCloudOnly(meta)
            }
        }
        return when (sort) {
            // Activity, not just reading: a book imported five minutes ago belongs at the top even
            // if it has never been opened. Ties fall back to import time, then to the title so the
            // order never depends on the file system's iteration order.
            ShelfSort.Recent -> filtered.sortedWith(
                compareByDescending<DocMeta> {
                    maxOf(it.positionUpdatedAt ?: 0L, it.importedAt ?: 0L)
                }
                    .thenByDescending { it.importedAt ?: 0L }
                    .thenBy { it.displayTitle().lowercase() },
            )

            ShelfSort.Title -> filtered.sortedBy { it.displayTitle().lowercase() }
            ShelfSort.Imported -> filtered.sortedByDescending { it.importedAt ?: 0L }
            ShelfSort.Size -> filtered.sortedByDescending { it.sizeBytes ?: 0L }
        }
    }
}

/** Remembers the shelf order and its grid/list shape in `settings.json`. */
object ShelfPreference {

    private const val KEY = "shelfSort"
    private const val VIEW_KEY = "shelfView"

    fun read(settings: SettingsFile): ShelfSort = ShelfSort.fromId(settings.readValues()[KEY])

    fun write(settings: SettingsFile, sort: ShelfSort) {
        val values = settings.readValues().toMutableMap()
        values[KEY] = sort.id
        settings.writeValuesChanging(values, HlcClock(values["syncDeviceId"] ?: "local"))
    }

    fun readView(settings: SettingsFile): ShelfView =
        if (settings.readValues()[VIEW_KEY]?.equals("list", ignoreCase = true) == true) ShelfView.List else ShelfView.Grid

    fun writeView(settings: SettingsFile, view: ShelfView) {
        val values = settings.readValues().toMutableMap()
        values[VIEW_KEY] = view.id
        settings.writeValuesChanging(values, HlcClock(values["syncDeviceId"] ?: "local"))
    }
}

/** Covers or rows. Rows fit more titles, which is what a wide desktop window is for. */
enum class ShelfView(val id: String) {
    Grid("grid"),
    List("list"),
}
