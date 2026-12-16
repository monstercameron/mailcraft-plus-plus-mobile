// SPDX-FileCopyrightText: MailCraft contributors
// SPDX-License-Identifier: MIT OR Apache-2.0

package work.mailcraft.personal

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class SearchFiltersTest {
    @Test
    fun parsesCombinableFiltersAndPreservesPlainText() {
        val parsed =
            parseSearchQuery(
                """from:"Elena Park" subject:"Vendor quote" after:2026-06-01 before:2026-06-15 is:unread revised invoice"""
            )
        assertEquals(listOf("Elena Park"), parsed.from)
        assertEquals(listOf("Vendor quote"), parsed.subject)
        assertEquals("2026-06-01", parsed.after)
        assertEquals("2026-06-15", parsed.before)
        assertEquals(SearchReadFilter.Unread, parsed.readFilter)
        assertFalse(parsed.conflictingRead)
        assertFalse(parsed.invalidDate)
        assertFalse(parsed.invalidDateRange)
        assertEquals("revised invoice", parsed.plainText)
        assertTrue(parsed.hasFilters)
    }

    @Test
    fun unknownPrefixesAndPlainQueriesStayPlainText() {
        val reSubject = parseSearchQuery("Re: Revised vendor quote")
        assertFalse(reSubject.hasFilters)
        assertEquals("Re: Revised vendor quote", reSubject.plainText)

        val attachmentText = parseSearchQuery("has:attachment is:starred")
        assertFalse(attachmentText.hasFilters)
        assertEquals("has:attachment is:starred", attachmentText.plainText)
    }

    @Test
    fun rejectsInvalidDatesAndFlagsConflictingReadFilters() {
        assertNull(parseIsoSearchDate("2026-02-30"))
        assertNull(parseIsoSearchDate("2026-6-1"))
        assertNull(parseIsoSearchDate("not-a-date"))
        assertEquals(LocalDate.of(2026, 6, 10), parseIsoSearchDate("2026/06/10"))

        val badDate = parseSearchQuery("after:2026-02-30")
        assertTrue(badDate.invalidDate)
        assertNull(badDate.after)

        val badRange = parseSearchQuery("after:2026-06-15 before:2026-06-10")
        assertTrue(badRange.invalidDateRange)

        val conflict = parseSearchQuery("is:unread is:read")
        assertTrue(conflict.conflictingRead)
        assertNull(conflict.readFilter)
    }

    @Test
    fun toggleReadFilterCombinesMutuallyExclusively() {
        assertEquals("is:unread", toggleReadFilter("", SearchReadFilter.Unread))
        assertEquals("", toggleReadFilter("is:unread", SearchReadFilter.Unread))
        assertEquals("invoice is:unread", toggleReadFilter("invoice", SearchReadFilter.Unread))
        assertEquals(
            "invoice is:read",
            toggleReadFilter("invoice is:unread", SearchReadFilter.Read),
        )
        assertEquals("invoice", toggleReadFilter("invoice is:read", SearchReadFilter.Read))
        assertEquals(
            "from:elena is:unread",
            toggleReadFilter("from:elena is:unread is:read", SearchReadFilter.Unread),
        )
    }

    @Test
    fun setAndClearFiltersQuoteSpacesAndReplaceInPlace() {
        val withFrom =
            requireNotNull(setSearchFilter("invoice", SearchFilterField.From, "Elena Park"))
        assertEquals("""invoice from:"Elena Park"""", withFrom)

        val withSubject =
            requireNotNull(setSearchFilter(withFrom, SearchFilterField.Subject, "quote"))
        assertEquals("""invoice from:"Elena Park" subject:quote""", withSubject)

        val updatedFrom =
            requireNotNull(setSearchFilter(withSubject, SearchFilterField.From, "mira@example.org"))
        assertEquals("invoice from:mira@example.org subject:quote", updatedFrom)

        val withAfter =
            requireNotNull(setSearchFilter(updatedFrom, SearchFilterField.After, "2026/06/10"))
        assertEquals("invoice from:mira@example.org subject:quote after:2026-06-10", withAfter)

        assertNull(setSearchFilter(withAfter, SearchFilterField.Before, "2026-02-30"))

        val clearedFrom = clearSearchFilter(withAfter, SearchFilterField.From)
        assertEquals("invoice subject:quote after:2026-06-10", clearedFrom)
    }

    @Test
    fun quickChipsPreservePlainBehaviorAndCombineWithFilters() {
        assertEquals("invoice", toggleQuickChip("", "invoice"))
        assertEquals("", toggleQuickChip("invoice", "invoice"))
        assertEquals("travel", toggleQuickChip("invoice", "travel"))
        assertEquals("is:unread invoice", toggleQuickChip("is:unread", "invoice"))
        assertEquals("is:unread", toggleQuickChip("is:unread invoice", "invoice"))
        assertEquals("from:elena travel", toggleQuickChip("from:elena invoice", "travel"))
    }

    @Test
    fun respectsQueryLengthLimitAndFormatsLabels() {
        val longQuery = "a".repeat(MAX_SEARCH_QUERY_LENGTH - 2)
        assertEquals(longQuery, toggleReadFilter(longQuery, SearchReadFilter.Unread))
        assertNull(setSearchFilter(longQuery, SearchFilterField.From, "elena"))

        assertEquals("From", formatSearchFilterChipLabel("From", emptyList()))
        assertEquals("From: elena", formatSearchFilterChipLabel("From", listOf("elena")))
        assertEquals(
            "From: elena.park@ex…",
            formatSearchFilterChipLabel("From", listOf("elena.park@example.org")),
        )
        assertEquals("After", formatSearchDateChipLabel("After", null))
        assertEquals("After: 2026-06-10", formatSearchDateChipLabel("After", "2026-06-10"))

        val today = LocalDate.of(2026, 6, 15)
        assertEquals(
            listOf("Today" to "2026-06-15", "Last 7d" to "2026-06-08", "Last 30d" to "2026-05-16"),
            searchDatePresets(SearchFilterField.After, today),
        )
    }
}
