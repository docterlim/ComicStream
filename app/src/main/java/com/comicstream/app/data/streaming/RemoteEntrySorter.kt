package com.comicstream.app.data.streaming

import com.comicstream.app.domain.model.RemoteEntry
import com.comicstream.app.domain.model.SortField
import com.comicstream.app.domain.model.SortOrder

fun sortRemoteEntries(
    entries: List<RemoteEntry>,
    sortField: SortField,
    sortOrder: SortOrder
): List<RemoteEntry> {
    val comparator = Comparator<RemoteEntry> { a, b ->
        // 폴더는 항상 상단에 배치
        if (a.isDirectory != b.isDirectory) {
            return@Comparator if (a.isDirectory) -1 else 1
        }
        val baseCmp = when (sortField) {
            SortField.NAME -> NaturalOrderComparator.compare(a.name, b.name)
            SortField.DATE -> a.modifiedTime.compareTo(b.modifiedTime)
            SortField.SIZE -> a.size.compareTo(b.size)
        }
        val directedCmp = if (sortOrder == SortOrder.ASC) baseCmp else -baseCmp
        if (directedCmp != 0) directedCmp else NaturalOrderComparator.compare(a.name, b.name)
    }
    return entries.sortedWith(comparator)
}
