// SPDX-FileCopyrightText: MailCraft contributors
// SPDX-License-Identifier: MIT OR Apache-2.0
package work.mailcraft.personal

data class FolderCounts(val unread: Int, val read: Int) {
    val label: String
        get() = "$unread unread · $read read"
}

data class ReaderFolder(val name: String, val counts: FolderCounts?)

// Keep navigation lightweight. No bodies, message arrays or credentials in the trail.
data class ReaderLocation(
    val screen: String,
    val query: String = "",
    val folder: String = "",
    val unreadOnly: Boolean = false,
    val offset: Int = 0,
)

internal const val MAX_TRAIL = 8

data class ReaderState(
    val alerts: Boolean = false,
    val lockEnabled: Boolean = false,
    val screen: String = "inbox",
    val rows: List<MailRow> = emptyList(),
    val detail: MailRow? = null,
    val query: String = "",
    val more: Boolean = false,
    val offset: Int = 0,
    val batches: List<MailBatch> = emptyList(),
    val loadingEdge: Int = 0,
    val retryEdge: Int = 0,
    val staleWindow: Boolean = false,
    val returnTo: String = "",
    val saved: Boolean = false,
    val canPrevious: Boolean = false,
    val canNext: Boolean = false,
    val canFile: Boolean = true,
    val busy: Boolean = false,
    val markingRead: Boolean = false,
    val retryRead: Boolean = false,
    val refreshing: Boolean = false,
    val notice: String = "",
    val folders: List<ReaderFolder> = emptyList(),
    val folder: String = "",
    val folderUnreadOnly: Boolean = false,
    val trail: List<ReaderLocation> = emptyList(),
)

internal fun ReaderState.filtersUnread(source: String): Boolean =
    source == "unread" ||
        (source == "folder" && folderUnreadOnly) ||
        (source == "search" && parseSearchQuery(query).readFilter == SearchReadFilter.Unread)

internal val ReaderState.location: ReaderLocation
    get() = ReaderLocation(screen, query, folder, folderUnreadOnly, offset)

internal val ReaderState.folderShortcut: Boolean
    get() = screen == "all" && trail.lastOrNull()?.screen == "folders"

internal val ReaderState.backTarget: ReaderLocation?
    get() =
        when {
            screen == "inbox" -> null
            trail.isNotEmpty() -> trail.last()
            screen == "folder" || screen == "saved" -> ReaderLocation("folders")
            else -> ReaderLocation("inbox")
        }

// Tab switches are navigation. Typing, refreshing, sibling messages and
// changing All/Unread in the same folder don't create extra Back steps.
internal fun ReaderState.trailTo(destination: String): List<ReaderLocation> =
    when {
        destination == "inbox" -> emptyList()
        destination == screen -> trail
        destination == "folders" && trail.lastOrNull()?.screen == "folders" -> trail.dropLast(1)
        else -> (trail + location).takeLast(MAX_TRAIL)
    }

class MailRow(
    val id: String,
    val sender: String,
    val email: String,
    val subject: String,
    val preview: String,
    val body: String,
    val summary: String,
    val folder: String,
    val date: Long,
    val important: Boolean,
    val read: Boolean,
    val due: String,
    val code: String,
    val excluded: Boolean,
    val categories: List<String>,
    val rich: String = "",
)

class Page(
    val snapshot: String,
    val next: Int,
    val folders: List<ReaderFolder>,
    val rows: List<MailRow>,
)

// Mirror the visual Inbox sections. The recent-code band is a shortcut,
// not a second occurrence of a message.
internal fun ReaderState.readingOrder(): List<MailRow> {
    if (screen !in listOf("inbox", "unread", "important")) return rows
    val today = currentCalendarDay(System.currentTimeMillis() / 1000L)
    return rows.sortedBy { row ->
        val urgency = computeRailTiming(row, today).urgency
        when {
            urgency == DeadlineUrgency.Urgent -> 0
            row.important || urgency == DeadlineUrgency.Scheduled -> 1
            else -> 2
        }
    }
}
