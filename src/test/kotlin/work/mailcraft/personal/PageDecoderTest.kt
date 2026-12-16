// SPDX-FileCopyrightText: MailCraft contributors
// SPDX-License-Identifier: MIT OR Apache-2.0
package work.mailcraft.personal

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class PageDecoderTest {
    private val header = arrayOf("a".repeat(64), "30", "2", "Inbox", "3", "39", "Travel", "0", "1")

    private fun record(due: String = "") =
        arrayOf(
            "b".repeat(64),
            "Traveler",
            "person@example.org",
            "Gate 4",
            "Preview",
            "Body",
            "Summary",
            "Travel",
            "123",
            "true",
            "false",
            due,
            "005412",
            "false",
            "Travel\nWork",
            "[]",
        )

    @Test
    fun decodesMultipleRowsAndPreservesLeadingZeroes() {
        val page = decodePage(header + record() + record())
        assertEquals(
            listOf(
                ReaderFolder("Inbox", FolderCounts(3, 39)),
                ReaderFolder("Travel", FolderCounts(0, 1)),
            ),
            page.folders,
        )
        assertEquals(30, page.next)
        assertEquals(2, page.rows.size)
        val message = page.rows.last()
        assertTrue(message.important)
        assertFalse(message.read)
        assertEquals("005 412", formatCodeForDisplay(message.code))
        assertEquals(listOf("Travel", "Work"), message.categories)
        assertEquals("[]", message.rich)
    }

    @Test
    fun emptyAndUnknownFolderCountsDiffer() {
        val page = decodePage(arrayOf("a", "0", "2", "Empty", "0", "0", "Unknown", "", ""))
        assertEquals(FolderCounts(0, 0), page.folders.first().counts)
        assertNull(page.folders.last().counts)
    }

    @Test
    fun corruptBridgeDataFailsAsARelayError() {
        for (bad in
            listOf(
                emptyArray<String>(),
                arrayOf("a", "-1", "0"),
                header + "truncated",
                arrayOf("a", "0", "1", "Inbox", "-1", "0"),
                arrayOf("a", "0", "1", "Inbox", "", "3"),
                header + record().apply { this[8] = "not a date" },
                header + record().apply { this[9] = "yes" },
                arrayOf("a", "0", "513"),
            )) {
            assertEquals(502, assertThrows(RelayError::class.java) { decodePage(bad) }.status)
        }
    }

    @Test
    fun chronologicalViewAlwaysUsesReceiptDate() {
        val today = LocalDate.of(2028, 2, 28)
        val row = decodePage(header + record("2028-02-29")).rows.single()
        val received = computeRailTiming(row, today, chronological = true)
        assertEquals(DeadlineUrgency.None, received.urgency)
        assertEquals(currentCalendarDay(row.date).year.toString(), received.secondaryLabel)
        assertEquals("Due tomorrow · Feb 29", computeRailTiming(row, today).detailBannerText)
    }

    @Test
    fun codeLifetimeHintRequiresExplicitDuration() {
        fun check(message: String, age: Long) =
            decodePage(header + record().also { it[4] = message })
                .rows
                .single()
                .checkExpiry(123L + age)
        assertFalse(check("Sign in", 3600))
        assertFalse(check("Expires in 5 minutes", 299))
        assertTrue(check("Expires in 5 minutes", 300))
        assertTrue(check("This code is valid for five minutes.", 960))
        assertFalse(check("Valid for five hours", 3600))
    }

    @Test
    fun handlesLeapDaysAndInvalidDeadlines() {
        val today = LocalDate.of(2028, 2, 28)
        fun timing(due: String) =
            computeRailTiming(decodePage(header + record(due)).rows.single(), today)
        assertEquals("Tomorrow", timing("2028-02-29").primaryLabel)
        assertEquals("2D", timing("2028-03-01").secondaryLabel)
        assertEquals(DeadlineUrgency.None, timing("2028-02-30").urgency)
    }
}
