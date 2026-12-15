// SPDX-FileCopyrightText: MailCraft contributors
// SPDX-License-Identifier: MIT OR Apache-2.0
package work.mailcraft.personal

import org.junit.Assert.*
import org.junit.Test

class AppReleaseTest {
    @Test
    fun comparesNumericVersionsUsingAndroidVersionCodes() {
        val release = AppRelease.parse("0.13.0", 1024)
        assertEquals(13000L, release.code)
        assertTrue(release.code > AppRelease.parse("0.9.11", 1024).code)
        assertTrue(release.code < AppRelease.parse("1.0.0", 1024).code)
        assertEquals(2099999999L, AppRelease.parse("2099.999.999", 1).code)
    }

    @Test
    fun rejectsInvalidVersionsAndUnboundedPackages() {
        for (name in
            listOf(
                null,
                "",
                "1.2",
                "01.2.3",
                "v1.2.3",
                "1.2.3-rc",
                "2100.0.0",
                "1.1000.0",
                "1.2.1000",
                "0.0.0\n",
            )) {
            assertThrows(UpdateError::class.java) { AppRelease.parse(name, 1024) }
        }
        for (size in listOf(-1L, 0L, 96L * 1024 * 1024 + 1, Long.MAX_VALUE)) {
            assertThrows(UpdateError::class.java) { AppRelease.parse("1.2.3", size) }
        }
    }
}
