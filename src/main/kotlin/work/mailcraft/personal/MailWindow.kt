// SPDX-FileCopyrightText: MailCraft contributors
// SPDX-License-Identifier: MIT OR Apache-2.0
package work.mailcraft.personal

// The server offset counts source rows. Codes can discard an entire response
// and still need to advance by the original cursor.
data class MailBatch(val start: Int, val count: Int, val next: Int)

internal fun ReaderState.adjacentOffset(direction: Int): Int? =
    when {
        direction > 0 && more -> batches.lastOrNull()?.next
        direction < 0 && offset > 0 -> (offset - DeviceMail.PAGE).coerceAtLeast(0)
        else -> null
    }

// Retain read messages in the open reader's sibling order until Back.
// Unread pages shrink on the server as we read, so advance by the number
// of matches still present, including zero if we read the entire first page.
internal fun ReaderState.afterRead(id: String, read: Boolean, filtered: Boolean): ReaderState {
    val index = rows.indexOfFirst { it.id == id }
    if (index < 0) return this
    val target = rows[index]
    val delta =
        when {
            target.read == read -> 0
            read -> 1
            else -> -1
        }
    val kind = if (read) "read" else "unread"
    var first = 0
    return copy(
        detail = detail?.let { if (it.id == id) it.afterAction(kind) else it },
        rows = rows.map { if (it.id == id) it.afterAction(kind) else it },
        folders =
            folders.map { folder ->
                val counts = folder.counts
                if (folder.name != target.folder || counts == null) folder
                else
                    folder.copy(
                        counts =
                            FolderCounts(
                                (counts.unread - delta).coerceAtLeast(0),
                                (counts.read + delta).coerceAtLeast(0),
                            )
                    )
            },
        batches =
            if (!filtered || delta == 0) batches
            else
                batches.mapIndexed { i, batch ->
                    val start = if (index < first) batch.start - delta else batch.start
                    first += batch.count
                    val next =
                        if (index < first && (i < batches.lastIndex || more)) batch.next - delta
                        else batch.next
                    batch.copy(start = start, next = next)
                },
    )
}

internal fun ReaderState.offsetFor(id: String): Int {
    var index = rows.indexOfFirst { it.id == id }
    for (batch in batches) {
        if (index < batch.count) return batch.start
        index -= batch.count
    }
    return offset
}

// Append or prepend one verified batch and release distant rows. Keep only
// lightweight cursor metadata for empty runs between matching codes.
internal fun ReaderState.extend(batch: ReaderState, direction: Int): ReaderState {
    require(direction != 0 && adjacentOffset(direction) == batch.offset)
    val forward = direction > 0
    val combined = if (forward) rows + batch.rows else batch.rows + rows
    if (combined.distinctBy { it.id }.size != combined.size) throw RelayError(409)
    val spans = (if (forward) batches + batch.batches else batch.batches + batches).toMutableList()
    var first = 0
    var end = combined.size
    while (end - first > 4 * DeviceMail.PAGE) {
        if (forward) first += spans.removeAt(0).count
        else end -= spans.removeAt(spans.lastIndex).count
    }
    return copy(
        rows = combined.subList(first, end).toList(),
        offset = spans.first().start,
        batches = spans,
        more = spans.last().next > 0,
        loadingEdge = 0,
        retryEdge = 0,
        busy = false,
        refreshing = false,
        notice = batch.notice,
        folders = batch.folders,
        returnTo = "",
    )
}

internal fun ReaderState.prefetchDirection(first: Int, last: Int, total: Int): Int {
    if (
        busy ||
            staleWindow ||
            loadingEdge != 0 ||
            retryEdge != 0 ||
            screen == "detail" ||
            batches.isEmpty()
    )
        return 0
    if (more && (rows.isEmpty() || total > 0 && last >= total - 6)) return 1
    if (offset > 0 && first <= 4 && total > 0) return -1
    return 0
}

// Match the headers in the Compose list only when returning from a sibling.
internal fun ReaderState.listIndex(id: String): Int {
    val ordered = readingOrder()
    val at = ordered.indexOfFirst { it.id == id }
    if (at < 0) return -1
    val now = System.currentTimeMillis() / 1000L
    val codeBand =
        when (screen) {
            "inbox" -> rows.any { it.code.isNotBlank() && now - it.date in -300L..3600L }
            "search" -> rows.any { it.code.isNotBlank() }
            else -> false
        }
    var position = at + if (codeBand) 1 else 0
    if (screen in listOf("inbox", "important", "unread")) {
        val today = currentCalendarDay(now)
        position +=
            ordered
                .take(at + 1)
                .map { row ->
                    val urgency = computeRailTiming(row, today).urgency
                    when {
                        urgency == DeadlineUrgency.Urgent -> 0
                        row.important || urgency == DeadlineUrgency.Scheduled -> 1
                        else -> 2
                    }
                }
                .distinct()
                .size
    }
    return position
}
