// SPDX-FileCopyrightText: MailCraft contributors
// SPDX-License-Identifier: MIT OR Apache-2.0
package work.mailcraft.personal

import org.junit.Assert.assertEquals
import org.junit.Test

class ReaderTokenTest {
    @Test
    fun accessLastsOneWeekEvenAfterLongUptime() {
        val issued = 4_000_000_000L
        assertEquals(issued + 604_800_000L, readerTokenDeadline(issued))
    }
}
