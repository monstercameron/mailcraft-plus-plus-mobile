// SPDX-FileCopyrightText: MailCraft contributors
// SPDX-License-Identifier: MIT OR Apache-2.0
package work.mailcraft.personal

import org.junit.Assert.*
import org.junit.Test

class MailWindowTest {
    private fun batch(start: Int, count: Int = 30, last: Boolean = false): ReaderState {
        val rows =
            List(count) {
                MailRow(
                    (start + it).toString(),
                    "",
                    "",
                    "",
                    "",
                    "",
                    "",
                    "Inbox",
                    0,
                    false,
                    false,
                    "",
                    "",
                    false,
                    emptyList(),
                )
            }
        return ReaderState(
            screen = "all",
            offset = start,
            rows = rows,
            more = !last,
            batches = listOf(MailBatch(start, count, if (last) 0 else start + 30)),
        )
    }

    @Test
    fun readsPreserveSiblingOrderAndTrackUnreadCursor() {
        val list = batch(0).extend(batch(30), 1)
        val initial =
            list.copy(
                screen = "detail",
                detail = list.rows.first(),
                folders = listOf(ReaderFolder("Inbox", FolderCounts(60, 0))),
            )
        val changed = initial.afterRead("0", true, true).afterRead("0", true, true)
        assertTrue(changed.detail!!.read)
        assertTrue(changed.rows.first().read)
        assertEquals(FolderCounts(59, 1), changed.folders.single().counts)
        assertEquals(29, changed.offsetFor("30"))
        assertEquals(59, changed.adjacentOffset(1))
        assertEquals(60, changed.afterRead("0", false, true).adjacentOffset(1))
        assertEquals(60, initial.afterRead("0", true, false).adjacentOffset(1))
        val allRead =
            (0..29).fold(batch(0)) { state, id -> state.afterRead(id.toString(), true, true) }
        assertEquals(0, allRead.adjacentOffset(1))
        assertEquals(30, allRead.rows.size)
    }

    @Test
    fun backTargetsPreserveListContextAndBoundHistory() {
        val inbox = ReaderState()
        assertNull(inbox.backTarget)
        val folders = ReaderState(screen = "folders", trail = inbox.trailTo("folders"))
        val all = ReaderState(screen = "all", trail = folders.trailTo("all"))
        assertTrue(all.folderShortcut)
        assertEquals(folders.location, all.backTarget)
        assertEquals(folders.trail, all.trailTo("folders"))
        val folder =
            ReaderState(
                screen = "folder",
                folder = "Travel",
                folderUnreadOnly = true,
                offset = 60,
                trail = folders.trailTo("folder"),
            )
        val search =
            ReaderState(screen = "search", query = "flight", trail = folder.trailTo("search"))
        assertEquals(folder.location, search.backTarget)
        assertEquals(search.trail, search.trailTo("search"))
        assertTrue(search.trailTo("inbox").isEmpty())
        var page = search
        repeat(100) {
            val tab = if (it % 2 == 0) "codes" else "search"
            page = ReaderState(screen = tab, trail = page.trailTo(tab))
        }
        assertEquals(MAX_TRAIL, page.trail.size)
    }

    @Test
    fun boundedInBothDirections() {
        var list = batch(0)
        for (i in 1..300) {
            list = list.extend(batch(i * 30), 1)
            assertTrue(list.rows.size <= 120)
            assertEquals(list.offset.toString(), list.rows.first().id)
            assertEquals(i * 30, list.offsetFor(list.rows.last().id))
            assertEquals((i + 1) * 30, list.adjacentOffset(1))
        }
        list = list.extend(batch(9030, 4, true), 1)
        assertNull(list.adjacentOffset(1))
        while (list.offset > 0) {
            list = list.extend(batch(list.offset - 30), -1)
            assertTrue(list.rows.size <= 120)
            assertEquals(
                (list.offset until list.offset + list.rows.size).map { it.toString() },
                list.rows.map { it.id },
            )
        }
        assertNull(list.adjacentOffset(-1))
    }

    @Test
    fun edgeOnlyWhenNeeded() {
        val m = batch(0)
        assertEquals(0, m.prefetchDirection(0, 8, 30))
        assertEquals(1, m.prefetchDirection(18, 24, 30))
        assertEquals(0, m.copy(loadingEdge = 1).prefetchDirection(18, 24, 30))
        assertEquals(0, m.copy(retryEdge = 1).prefetchDirection(18, 24, 30))
        assertEquals(0, m.copy(staleWindow = true).prefetchDirection(18, 24, 30))
        assertEquals(0, m.copy(screen = "detail").prefetchDirection(18, 24, 30))
        assertEquals(-1, batch(30).prefetchDirection(3, 9, 30))
        assertEquals(0, batch(0, 24, true).prefetchDirection(20, 23, 24))
    }

    @Test
    fun filteredRowsUseTheServerCursor() {
        val m = batch(0, 0).extend(batch(30, 2), 1).extend(batch(60, 0), 1)
        assertEquals(90, m.adjacentOffset(1))
        assertEquals(30, m.offsetFor("31"))
        assertEquals(1, m.prefetchDirection(0, 1, 2))
    }

    @Test(expected = RelayError::class)
    fun overlappingRowsRequireRefresh() {
        val m = batch(0)
        m.extend(batch(30).copy(rows = m.rows), 1)
    }
}
