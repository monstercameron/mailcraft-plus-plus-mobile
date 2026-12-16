// SPDX-FileCopyrightText: MailCraft contributors
// SPDX-License-Identifier: MIT OR Apache-2.0
package work.mailcraft.personal

import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.security.NetworkSecurityPolicy
import android.view.accessibility.AccessibilityEvent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReaderTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(inst)
    private val context = inst.targetContext
    private val fixture = "sample-only-reader-fixture"

    private fun show(selector: BySelector): UiObject2 =
        device.wait(Until.findObject(selector), 10000L) ?: throw AssertionError("Missing $selector")

    private fun expectToast(message: String, action: () -> Unit) {
        inst.uiAutomation.executeAndWaitForEvent(
            { action() },
            { event ->
                event.eventType == AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED &&
                    event.text.any { it.toString() == message }
            },
            6000L,
        )
        // A confirmation must not also occupy a row above the inbox.
        assertFalse(device.hasObject(By.text(message).pkg(context.packageName)))
    }

    @org.junit.Before
    fun freshDevice() {
        org.junit.Assume.assumeTrue(
            "Start the optional Go test fixture before building",
            BuildConfig.HAS_FIXTURE,
        )
        PhoneKey.forget(context)
        context.getSharedPreferences("reader_device", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun settings() {
        show(By.desc("Settings")).click()
        show(By.text("Settings"))
        device.waitForIdle()
    }

    private fun closeSettings() {
        show(By.desc("Back")).click()
        assertTrue(device.wait(Until.gone(By.text("Settings")), 5000))
        device.waitForIdle()
    }

    private fun signOut() {
        show(By.text("Sign out")).click()
        show(By.text("Sign out on this phone?"))
        show(By.text("Sign out")).click()
        show(By.text("Unlock"))
    }

    private fun enableLock() {
        settings()
        expectToast("App lock on") { show(By.text("App lock")).click() }
        show(By.text("Lock now").enabled(true))
        closeSettings()
    }

    private fun start(): MainActivity {
        val activity =
            inst.startActivitySync(
                Intent(context, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            ) as MainActivity
        inst.waitForIdleSync()
        show(By.text("Unlock"))
        return activity
    }

    private fun signIn() {
        show(By.clazz("android.widget.EditText")).text = fixture
        show(By.text("Unlock").enabled(true)).click()
        show(By.text("MailCraft++"))
        show(By.descContains("Revised vendor quote"))
    }

    @Test
    fun appearanceFollowsSystemAndRemembersOverrides() {
        val originalNight =
            device.executeShellCommand("cmd uimode night").substringAfter("Night mode: ").trim()
        val originalMode = Appearance.load(context)
        fun night(value: String) {
            device.executeShellCommand("cmd uimode night $value")
            inst.waitForIdleSync()
        }
        try {
            night("no")
            Appearance.System.save(context)
            start()
            settings()
            show(By.text("System default (light)"))
            assertFalse(device.hasObject(By.text("App lock")))
            assertFalse(device.hasObject(By.text("Mail alerts")))
            assertFalse(device.hasObject(By.text("Sign out")))
            show(By.text("Appearance")).click()
            show(By.text("Currently Light"))
            expectToast("Appearance set to Dark") { show(By.text("Dark")).click() }
            show(By.text("Dark"))
            assertEquals(Appearance.Dark, Appearance.load(context))
            closeSettings()
            val activity = start()
            fun assertBars(light: Boolean) {
                inst.waitForIdleSync()
                var flags = 0
                inst.runOnMainSync {
                    flags = activity.window.insetsController!!.systemBarsAppearance
                }
                val mask =
                    android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                        android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
                assertEquals("System bar contrast", if (light) mask else 0, flags and mask)
            }
            settings()
            show(By.text("Dark"))
            assertBars(false)
            closeSettings()
            signIn()
            settings()
            show(By.text("Appearance")).click()
            show(By.text("System default")).click()
            show(By.text("System default (light)"))
            assertBars(true)
            night("yes")
            show(By.text("System default (dark)"))
            assertBars(false)
            show(By.text("Appearance")).click()
            show(By.text("Currently Dark"))
            show(By.text("Light")).click()
            show(By.text("Light"))
            night("no")
            night("yes")
            show(By.text("Light"))
            assertBars(true)
            signOut()
            start()
            settings()
            show(By.text("Light"))
            show(By.text("Appearance")).click()
            show(By.text("System default")).click()
            show(By.text("System default (dark)"))
            night("no")
            show(By.text("System default (light)"))
            assertEquals(Appearance.System, Appearance.load(context))
        } finally {
            originalMode.save(context)
            if (originalNight in listOf("no", "yes", "auto")) night(originalNight)
        }
    }

    @Test
    fun navigationKeysIgnoreRefreshAndTyping() {
        val inbox = ReaderState()
        assertEquals(inbox.pageKey(), inbox.copy(busy = true, notice = "Refreshing").pageKey())
        assertEquals(inbox.pageKey(), inbox.copy(screen = "unread").pageKey())
        assertNotEquals(inbox.pageKey(true), inbox.copy(screen = "important").pageKey(true))
        val search = inbox.copy(screen = "search")
        assertEquals(search.pageKey(), search.copy(query = "Travel").pageKey())
        assertEquals(1, inbox.copy(screen = "folder", folder = "Work").pageKey().depth)
        assertEquals(2, inbox.copy(screen = "detail").pageKey().depth)
        assertEquals(
            listOf(0, 1, 2, 3),
            listOf("inbox", "codes", "search", "folders").map(::tabIndex),
        )
    }

    @Test
    fun updateCheckWorksBeforeAndAfterSignIn() {
        start()
        fun checkUpdate() {
            settings()
            show(By.textStartsWith("Check for updates")).click()
            show(By.text("Installed · v${BuildConfig.VERSION_NAME}"))
            show(By.text("This relay has no Android download yet."))
            show(By.text("Cancel")).click()
            closeSettings()
        }
        checkUpdate()
        show(By.text("Unlock"))
        signIn()
        show(By.desc("Folders")).click()
        show(By.text("PRIVATE FOLDERS"))
        assertFalse(device.hasObject(By.text("Appearance")))
        assertFalse(device.hasObject(By.text("Check for updates")))
        checkUpdate()
        show(By.text("PRIVATE FOLDERS"))
    }

    private fun swipeBack(right: Boolean = false) {
        device.waitForIdle()
        val w = device.displayWidth
        val y = device.displayHeight / 2
        assertTrue(device.swipe(if (right) w - 2 else 1, y, if (right) w / 4 else w * 3 / 4, y, 28))
        device.waitForIdle()
    }

    @Test
    fun backSwipeReturnsToFoldersAndRespectsOverlays() {
        val activity = start()
        signIn()
        device.waitForIdle()
        var unreservedEdge = false
        inst.runOnMainSync {
            unreservedEdge =
                activity.window.decorView.rootWindowInsets
                    ?.getInsets(android.view.WindowInsets.Type.systemGestures())
                    ?.left == 0
        }
        show(By.desc("Folders")).click()
        show(By.text("PRIVATE FOLDERS"))
        device.waitForIdle()
        show(By.text("All Mail")).click()
        show(By.text("Newest first"))
        device.waitForIdle()
        show(By.desc("Back")).click()
        show(By.text("PRIVATE FOLDERS"))
        device.waitForIdle()
        show(By.text("All Mail")).click()
        show(By.text("Newest first"))
        device.waitForIdle()
        inst.runOnMainSync { activity.recreate() }
        device.wait(Until.gone(By.text("Newest first")), 3000)
        show(By.text("Newest first"))
        show(By.descContains("Travel receipt")).click()
        show(By.textContains("Flight confirmation"))
        settings()
        show(By.text("Appearance")).click()
        show(By.text("Dark"))
        device.pressBack()
        show(By.text("Mail alerts"))
        swipeBack()
        show(By.textContains("Flight confirmation"))
        swipeBack(true)
        show(By.text("Newest first"))
        swipeBack()
        show(By.text("PRIVATE FOLDERS"))
        show(By.text("Saved on device")).click()
        show(By.text("No saved messages"))
        swipeBack(true)
        show(By.text("PRIVATE FOLDERS"))
        show(By.text("Travel")).click()
        show(By.descContains("Travel receipt"))
        device.waitForIdle()
        // On a button-navigation emulator, short horizontal and vertical
        // edge drags should leave the folder open.
        if (unreservedEdge) {
            val h = device.displayHeight
            device.swipe(1, h / 2, device.displayWidth / 12, h / 2, 22)
            device.waitForIdle()
            show(By.descContains("Travel receipt"))
            device.swipe(1, h * 3 / 4, 2, h / 3, 24)
            device.waitForIdle()
            show(By.descContains("Travel receipt"))
        }
        show(By.text("Unread")).click()
        show(By.text("No unread messages"))
        show(By.desc("Codes")).click()
        show(By.text("1 recent code"))
        device.pressBack()
        show(By.text("No unread messages"))
        show(By.desc("Back")).click()
        show(By.text("PRIVATE FOLDERS"))
        swipeBack()
        show(By.descContains("Revised vendor quote"))
        settings()
        signOut()
    }

    @Test
    fun backSwipeKeepsSearchAndProtectsDrafts() {
        start()
        signIn()
        show(By.desc("Search")).click()
        show(By.clazz("android.widget.EditText")).text = "Travel receipt"
        show(By.descContains("Travel receipt")).click()
        show(By.textContains("Flight confirmation"))
        swipeBack()
        show(By.descContains("Travel receipt"))
        assertEquals("Travel receipt", show(By.clazz("android.widget.EditText")).text)
        show(By.desc("New message")).click()
        show(By.text("Message"))
        device.findObjects(By.clazz("android.widget.EditText")).last().text = "Unsaved draft"
        swipeBack(true)
        show(By.text("Save draft?"))
        device.pressBack()
        show(By.text("Unsaved draft"))
        swipeBack()
        show(By.text("Discard")).click()
        show(By.descContains("Travel receipt"))
        swipeBack(true)
        show(By.descContains("Revised vendor quote"))
        settings()
        signOut()
    }

    @Test
    fun pullRefreshPreservesUnreadAndAllMailIncludesFiledMessages() {
        start()
        signIn()
        show(By.text("Unread")).click()
        show(By.text("3 unread"))
        device.waitForIdle()
        val x = device.displayWidth / 2
        val h = device.displayHeight
        device.swipe(x, h / 3, x, h * 4 / 5, 40)
        // The synthetic relay has no live IMAP worker. Its explicit refresh
        // response proves the gesture reached Go and the cache stayed usable.
        show(By.textContains("Gmail sync is paused"))
        show(By.text("3 unread"))
        show(By.desc("Folders")).click()
        show(By.text("All Mail")).click()
        show(By.text("Newest first"))
        show(By.descContains("Travel receipt"))
        assertFalse(device.hasObject(By.text("URGENT DEADLINES")))
        show(By.descContains("Travel receipt")).click()
        show(By.textContains("Flight confirmation"))
        show(By.desc("Back")).click()
        show(By.text("Newest first"))
    }

    // Keep the shared synthetic mailbox in its original state between tests.
    private fun leaveUnread() {
        show(By.desc("Mark unread").enabled(true)).click()
        show(By.desc("Mark read").enabled(true))
    }

    @Test
    fun combinedSearchTracksReadState() {
        start()
        signIn()
        show(By.desc("Search")).click()
        val query = "subject:quote is:unread"
        show(By.clazz("android.widget.EditText")).text = query
        show(By.text("1 result"))
        show(By.descContains("Revised vendor quote")).click()
        show(By.desc("Mark unread").enabled(true))
        show(By.desc("Back")).click()
        show(By.text("0 results"))
        assertEquals(query, show(By.clazz("android.widget.EditText")).text)
        show(By.desc("Inbox")).click()
        show(By.descContains("Revised vendor quote")).click()
        leaveUnread()
        show(By.desc("Back")).click()
        show(By.descContains("Revised vendor quote"))
    }

    @Test
    fun middleSwipeNeverOpensUnreadMail() {
        start()
        signIn()
        show(By.text("Unread")).click()
        show(By.text("3 unread"))
        device.waitForIdle()
        val message = By.descContains("Sign-in code")
        val y = show(message).visibleCenter.y
        val left = device.displayWidth / 5
        val right = device.displayWidth - left
        for ((from, to) in listOf(left to right, right to left, left to left + 80)) {
            device.swipe(from, y, to, y, 48)
            device.waitForIdle()
            show(message)
            show(By.text("3 unread"))
            assertFalse(device.hasObject(By.desc("Reply")))
        }
        show(message).click()
        show(By.text("Sign-in code"))
        leaveUnread()
        show(By.desc("Back")).click()
        show(By.text("3 unread"))
    }

    @Test
    fun openingLiveMailMarksReadAndUpdatesUnread() {
        start()
        signIn()
        show(By.text("Unread")).click()
        show(By.text("3 unread"))
        show(By.descContains("Revised vendor quote")).click()
        show(By.text("AI summary"))
        show(By.desc("Mark unread").enabled(true))
        show(By.text("Read"))
        show(By.text("Next").enabled(true)).click()
        show(By.text("Sign-in code"))
        leaveUnread()
        show(By.desc("Back")).click()
        show(By.text("2 unread"))
        device.waitForIdle()
        assertFalse(device.hasObject(By.descContains("Revised vendor quote")))
        show(By.descContains("Sign-in code"))
        show(By.desc("Folders")).click()
        show(By.text("2 unread · 40 read"))
        show(By.desc("Inbox")).click()
        show(By.descContains("Revised vendor quote")).click()
        leaveUnread()
        show(By.desc("Back")).click()
        show(By.descContains("Revised vendor quote"))
        device.waitForIdle()
        show(By.text("Unread")).click()
        show(By.text("3 unread"))
        // The synthetic index has UID 3 but the fake Gmail server does not.
        show(By.descContains("Private appointment")).click()
        show(By.textStartsWith("Could not mark read."))
        show(By.text("Retry marking read")).click()
        show(By.textStartsWith("Could not mark read."))
        show(By.desc("Mark read").enabled(true))
        show(By.desc("Back")).click()
        show(By.text("3 unread"))
    }

    @Test
    fun savedCopyAndRestorationDoNotUndoExplicitUnread() {
        val activity = start()
        signIn()
        show(By.descContains("Revised vendor quote")).click()
        leaveUnread()
        inst.runOnMainSync { activity.recreate() }
        device.wait(Until.gone(By.text("AI summary")), 4000)
        show(By.text("AI summary"))
        show(By.desc("Mark read").enabled(true))
        show(By.text("Save to device")).click()
        show(By.text("Saved \u2713"))
        show(By.desc("Back")).click()
        show(By.desc("Folders")).click()
        show(By.text("Saved on device")).click()
        show(By.descContains("Revised vendor quote")).click()
        show(By.text("AI summary"))
        show(By.text("Unread"))
        assertFalse(device.hasObject(By.desc("Mark unread")))
        show(By.text("Saved \u2713")).click()
        show(By.text("Remove copy")).click()
        show(By.text("No saved messages"))
        show(By.desc("Inbox")).click()
        show(By.text("Unread")).click()
        show(By.text("3 unread"))
    }

    @Test
    fun folderUnreadSelectionSurvivesRefreshAndBack() {
        start()
        signIn()
        show(By.desc("Folders")).click()
        show(By.text("3 unread · 39 read")).click()
        show(By.descContains("Workshop notes 7"))
        val unread = By.text("Unread")
        val all = By.text("All")
        device.waitForIdle()
        show(unread).click()
        assertTrue(device.wait(Until.gone(By.descContains("Workshop notes 7")), 5000))
        show(By.descContains("Revised vendor quote"))
        device.waitForIdle()
        assertFalse(device.hasObject(By.descContains("Workshop notes 7")))
        show(By.text("3 unread · 39 read"))
        show(By.descContains("Revised vendor quote")).click()
        show(By.text("AI summary"))
        // Immediate Back must not cancel the signed read or forget the filter.
        show(By.desc("Back")).click()
        show(unread)
        show(By.text("2 unread · 40 read"))
        show(By.descContains("Sign-in code"))
        device.waitForIdle()
        assertFalse(device.hasObject(By.descContains("Revised vendor quote")))
        assertFalse(device.hasObject(By.descContains("Workshop notes 7")))
        assertFalse(device.hasObject(By.desc("Refresh")))
        device.waitForIdle()
        device.swipe(
            device.displayWidth / 2,
            device.displayHeight / 3,
            device.displayWidth / 2,
            device.displayHeight * 4 / 5,
            40,
        )
        show(By.textContains("Gmail sync is paused"))
        assertFalse(device.hasObject(By.descContains("Workshop notes 7")))
        show(all).click()
        show(By.descContains("Workshop notes 7"))
        show(By.descContains("Revised vendor quote")).click()
        leaveUnread()
        show(By.desc("Back")).click()
        show(By.descContains("Workshop notes 7"))
        show(By.desc("Back")).click()
        show(By.text("Travel")).click()
        show(By.descContains("Travel receipt"))
        show(unread).click()
        show(By.text("No unread messages"))
        assertFalse(device.hasObject(By.descContains("Travel receipt")))
        show(By.text("Show all messages")).click()
        show(By.descContains("Travel receipt"))
    }

    private fun assertContinuousList() {
        assertFalse(device.hasObject(By.textStartsWith("Page ")))
        assertFalse(device.hasObject(By.text("Next")))
        assertFalse(device.hasObject(By.text("Previous")))
    }

    private fun scrollUntil(label: String, older: Boolean = true) {
        val target = By.descContains(label)
        val h = device.displayHeight
        val x = device.displayWidth / 2
        repeat(17) {
            device.waitForIdle()
            if (device.hasObject(target)) return
            val top = h * 3 / 10
            val bottom = h * 7 / 10
            device.swipe(x, if (older) bottom else top, x, if (older) top else bottom, 48)
            if (device.wait(Until.hasObject(target), 350)) {
                device.waitForIdle()
                if (device.hasObject(target)) return
            }
        }
        show(target)
    }

    @Test
    fun readerStepsAcrossPagesAndSavesASeparateCopy() {
        val activity = start()
        signIn()
        assertFalse(device.hasObject(By.desc("Refresh")))
        show(By.text("All Mail")).click()
        show(By.text("Newest first"))
        assertContinuousList()
        scrollUntil("Workshop notes 33")
        assertContinuousList()
        show(By.descContains("Workshop notes 33")).click()
        show(By.text("Save to device"))
        show(By.text("Previous").enabled(true)).click()
        show(By.text("Workshop notes 32"))
        show(By.text("Next").enabled(true)).click()
        show(By.text("Workshop notes 33"))
        show(By.text("Next").enabled(true)).click()
        show(By.text("Workshop notes 34"))
        inst.runOnMainSync { activity.recreate() }
        device.wait(Until.gone(By.text("Workshop notes 34")), 4000)
        show(By.text("Workshop notes 34"))
        show(By.text("Save to device").enabled(true)).click()
        show(By.text("Saved \u2713"))
        show(By.desc("Back")).click()
        show(By.descContains("Workshop notes 34"))
        assertContinuousList()
        show(By.desc("Folders")).click()
        show(By.text("Saved on device")).click()
        show(By.descContains("Workshop notes 34")).click()
        show(By.textContains("Outline for the next session"))
        show(By.text("Saved \u2713")).click()
        show(By.text("Remove copy")).click()
        show(By.text("No saved messages"))
        show(By.desc("Back")).click()
        show(By.text("All Mail")).click()
        show(By.text("Newest first"))
        scrollUntil("Workshop notes 34")
        scrollUntil("Workshop notes 8", false)
        assertContinuousList()
    }

    @Test
    fun encryptedCopiesOutliveCacheAndRejectTampering() {
        val id = java.util.UUID.randomUUID().toString()
        var time = System.currentTimeMillis()
        val unique = "Fixture-secret-" + id
        val m =
            MailRow(
                id,
                "Demo",
                "example@example.org",
                unique,
                "Short",
                "Long body",
                "Summary",
                "Work",
                123L,
                false,
                true,
                "",
                "",
                false,
                listOf("Work"),
                "abc".repeat(100000),
            )
        val p = Page("demo", 0, emptyList(), listOf(m))
        DeviceMail(context) { time }
            .use { store ->
                store.putList("demo", p)
                store.putMessage(p)
                store.save(m)
                assertEquals(unique, store.list("demo")!!.rows.single().subject)
                assertNull(store.message(id, "other"))
                time += DeviceMail.LIST_TTL
                assertNull(store.list("demo"))
                assertEquals(m.rich, store.message(id, "demo")!!.rich)
                time += DeviceMail.MAIL_TTL
                assertNull(store.message(id, "demo"))
                store.clearTemporary()
            }
        DeviceMail(context) { time }
            .use { store ->
                assertEquals(unique, store.saved(id)!!.subject)
                val db = store.writableDatabase
                assertTrue(
                    db.rawQuery(
                            "SELECT 1 FROM mail WHERE instr(bytes,cast(? as blob))>0",
                            arrayOf(unique),
                        )
                        .use { !it.moveToFirst() }
                )
                db.execSQL(
                    "UPDATE mail SET bytes=zeroblob(length(bytes)) WHERE expires=0 AND created=?",
                    arrayOf(time - DeviceMail.MAIL_TTL - DeviceMail.LIST_TTL),
                )
                assertTrue(runCatching { store.saved(id) }.isFailure)
                store.remove(id)
                assertNull(store.saved(id))
            }
    }

    @Test
    fun backRestoresScrolledInbox() {
        start()
        signIn()
        device.waitForIdle()
        val w = device.displayWidth
        val h = device.displayHeight
        device.swipe(w / 2, h * 3 / 4, w / 2, h / 4, 35)
        device.waitForIdle()
        // Reacquire semantics nodes after the fling and any first-page refresh.
        val summary =
            (1..10).firstNotNullOfOrNull {
                device.waitForIdle()
                try {
                    device
                        .findObjects(By.descContains("Workshop notes "))
                        .firstOrNull { it.visibleCenter.y in h / 3..(2 * h / 3) }
                        ?.contentDescription
                } catch (_: androidx.test.uiautomator.StaleObjectException) {
                    null
                }
            } ?: throw AssertionError("No row near center")
        device.waitForIdle()
        val y = show(By.desc(summary)).visibleCenter.y
        show(By.desc(summary)).click()
        show(By.textContains("Outline for the next session"))
        show(By.desc("Back")).click()
        show(By.desc(summary))
        device.waitForIdle()
        assertEquals(
            "Back should restore the same row and offset",
            y.toDouble(),
            show(By.desc(summary)).visibleCenter.y.toDouble(),
            6.0,
        )
        show(By.text("Unread")).click()
        show(By.text("3 unread"))
        device.findObjects(By.text("Inbox")).minBy { it.visibleCenter.y }.click()
        show(By.desc(summary))
        device.waitForIdle()
        assertEquals(y.toDouble(), show(By.desc(summary)).visibleCenter.y.toDouble(), 6.0)
    }

    @Test
    fun documentPickerSurvivesLockAndSendsOnlyToFixture() {
        start()
        signIn()
        enableLock()
        val resolver = context.contentResolver
        val filename = "Reader-sample-" + System.nanoTime() + ".txt"
        val file =
            checkNotNull(
                resolver.insert(
                    android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    android.content.ContentValues().apply {
                        put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, filename)
                        put(android.provider.MediaStore.MediaColumns.MIME_TYPE, "text/plain")
                        put(android.provider.MediaStore.MediaColumns.IS_PENDING, 1)
                    },
                )
            )
        try {
            checkNotNull(resolver.openOutputStream(file)).use {
                it.write("synthetic document".toByteArray())
            }
            resolver.update(
                file,
                android.content.ContentValues().apply {
                    put(android.provider.MediaStore.MediaColumns.IS_PENDING, 0)
                },
                null,
                null,
            )
            show(By.desc("New message")).click()
            show(By.text("Add Bcc")).click()
            show(By.text("Bcc"))
            val fields = device.findObjects(By.clazz("android.widget.EditText"))
            fields[0].text = "team@example.org"
            fields[1].text = "copy@example.org"
            fields[2].text = "Fixture with a document"
            fields.last().text = "Synthetic only"
            device.waitForIdle()
            if (!device.hasObject(By.text("Attach file")))
                device.swipe(
                    device.displayWidth / 2,
                    device.displayHeight * 3 / 4,
                    device.displayWidth / 2,
                    device.displayHeight / 4,
                    25,
                )
            show(By.text("Attach file")).click()
            if (!device.wait(Until.hasObject(By.text(filename)), 3000L)) {
                show(By.descContains("Show roots")).click()
                show(By.text("Downloads")).click()
            }
            show(By.text(filename)).click()
            show(By.text("Unlock"))
            assertFalse(device.hasObject(By.text("Synthetic only")))
            show(By.clazz("android.widget.EditText")).text = fixture
            show(By.text("Unlock").enabled(true)).click()
            show(By.text("Fixture with a document"))
            show(By.text("copy@example.org"))
            if (!device.hasObject(By.text(filename)))
                device.swipe(
                    device.displayWidth / 2,
                    device.displayHeight * 3 / 4,
                    device.displayWidth / 2,
                    device.displayHeight / 4,
                    25,
                )
            show(By.text(filename))
            assertTrue(BuildConfig.HAS_FIXTURE && BuildConfig.ORIGIN == "https://localhost:18443")
            show(By.text("Send").enabled(true)).click()
            show(By.descContains("Revised vendor quote"))
            assertFalse(
                DeviceMail.get(context).listDrafts().any { it.subject == "Fixture with a document" }
            )
        } finally {
            resolver.delete(file, null, null)
        }
    }

    @Test
    fun saveResumeAndDiscardDraft() {
        start()
        signIn()
        show(By.desc("New message")).click()
        show(By.text("Message"))
        val fields = device.findObjects(By.clazz("android.widget.EditText"))
        fields[0].text = "team@example.org"
        fields[1].text = "Unfinished quote"
        fields.last().text = "Work in progress"
        show(By.text("Draft saved"))
        show(By.desc("Close draft")).click()
        show(By.text("Save draft")).click()
        show(By.desc("Folders")).click()
        show(By.text("Drafts")).click()
        show(By.text("Unfinished quote")).click()
        show(By.text("Work in progress"))
        show(By.text("team@example.org"))
        show(By.desc("Discard draft")).click()
        show(By.text("Discard")).click()
        show(By.text("No drafts"))
        device.pressBack()
        show(By.text("Saved on device"))
    }

    @Test
    fun draftReopensWithBlindCopyQuoteAndLargeAttachment() {
        val sample = ByteArray(3 * 1024 * 1024) { (it % 251).toByte() }
        val draft =
            MailDraft(
                id = newDraftId(),
                kind = "reply",
                replyToId = "1".repeat(64),
                to = "team@example.org",
                bcc = "copy@example.org",
                subject = "Private synthetic project",
                body = "Internal draft marker",
                includeOriginal = true,
                quotedOriginal = "Original synthetic text",
                attachments = listOf(OutboundFile("local.pdf", "application/pdf", sample)),
            )
        val first = DeviceMail(context)
        try {
            first.saveDraft(draft)
            first.clearTemporary()
            first.readableDatabase
                .rawQuery(
                    "SELECT instr(bytes,cast(? as blob)) FROM drafts WHERE k=?",
                    arrayOf(draft.body, draftStorageKey(BuildConfig.ORIGIN, draft.id)),
                )
                .use {
                    assertTrue(it.moveToFirst())
                    assertEquals(0, it.getInt(0))
                }
        } finally {
            first.close()
        }
        val next = DeviceMail(context)
        try {
            val restored = checkNotNull(next.draft(draft.id))
            assertTrue(draft.sameContentAs(restored))
            assertTrue(next.listDrafts().any { it.id == draft.id })
            next.writableDatabase.execSQL(
                "UPDATE drafts SET updated=updated+1 WHERE k=?",
                arrayOf(draftStorageKey(BuildConfig.ORIGIN, draft.id)),
            )
            assertNull(runCatching { next.draft(draft.id) }.getOrNull())
        } finally {
            next.deleteDraft(draft.id)
            next.close()
        }
    }

    @Test
    fun optionalRecipientsAndAttachmentsAreExplicit() {
        val empty = org.json.JSONObject()
        empty.addExtras("  ", emptyList())
        assertEquals(0, empty.length())
        val request = org.json.JSONObject()
        val pdf = OutboundFile("sample.pdf", "application/pdf", byteArrayOf(1, 2, 3, -1))
        request.addExtras(" copy@example.org ", listOf(pdf))
        assertEquals("copy@example.org", request.getString("Bcc"))
        val part = request.getJSONArray("Attachments").getJSONObject(0)
        assertEquals(pdf.name, part.getString("Name"))
        assertEquals(pdf.type, part.getString("Type"))
        assertArrayEquals(
            pdf.data,
            android.util.Base64.decode(part.getString("Data"), android.util.Base64.DEFAULT),
        )
        assertTrue(runCatching { request.addExtras("", List(6) { pdf }) }.isFailure)
        val tooBig = OutboundFile("large.pdf", "application/pdf", ByteArray(MAX_FILE_BYTES))
        assertTrue(runCatching { request.addExtras("", listOf(tooBig, pdf)) }.isFailure)
    }

    @Test
    fun messageControlsAndCompose() {
        start()
        signIn()
        show(By.descContains("Revised vendor quote")).click()
        show(By.desc("Remove importance").enabled(true)).click()
        show(By.desc("Mark important").enabled(true)).click()
        show(By.desc("Remove importance").enabled(true))
        leaveUnread()
        show(By.desc("Mark read").enabled(true)).click()
        leaveUnread()
        show(By.desc("Delete")).click()
        show(By.text("Move to Gmail Trash?"))
        show(By.text("Cancel")).click()
        show(By.desc("Reply all")).click()
        show(By.text("Re: Revised vendor quote"))
        show(By.text("team@example.org"))
        show(By.desc("Close draft")).click()
        show(By.desc("Forward")).click()
        show(By.text("Fwd: Revised vendor quote"))
        show(By.textContains("Forwarded message"))
        show(By.desc("Close draft")).click()
        show(By.desc("Reply")).click()
        show(By.text("team@example.org"))
        show(By.text("Re: Revised vendor quote"))
        assertEquals(3, device.findObjects(By.clazz("android.widget.EditText")).size)
        show(By.text("Add Cc")).click()
        show(By.text("Cc"))
        val inputs = device.findObjects(By.clazz("android.widget.EditText"))
        assertEquals(4, inputs.size)
        inputs.last().text = "Thanks for the synthetic quote."
        show(By.text("Send").enabled(true)).click()
        show(By.desc("Reply"))
        show(By.desc("Back")).click()
        show(By.descContains("Revised vendor quote"))
        show(By.desc("New message")).click()
        show(By.text("New message"))
        show(By.desc("Close draft")).click()
        settings()
        signOut()
    }

    @Test
    fun previewReturnToInboxWithoutChangingMail() {
        start()
        signIn()
        show(By.desc("Folders")).click()
        show(By.text("Travel")).click()
        show(By.descContains("Travel receipt")).click()
        show(By.text("Move to Inbox")).click()
        show(By.textContains("Travel \u2192 Inbox"))
        show(By.text("Cancel")).click()
        show(By.desc("Back")).click()
        show(By.descContains("Travel receipt"))
    }

    @Test
    fun learnedFilingPreviewApplyAndUndo() {
        start()
        signIn()
        show(By.descContains("Revised vendor quote")).longClick()
        show(By.text("Learned Filing"))
        show(By.text("Travel"))
        show(By.text("Preview matches")).click()
        show(By.textContains("1 Inbox match "))
        show(By.text("Apply to 1")).click()
        show(By.text("Undo last batch"))
        show(By.text("Done")).click()
        show(By.desc("Folders")).click()
        show(By.text("1 unread · 1 read"))
        show(By.text("Travel")).click()
        show(By.descContains("Revised vendor quote")).click()
        leaveUnread()
        show(By.desc("Back")).click()
        show(By.descContains("Revised vendor quote"))
        show(By.desc("Back")).click()
        show(By.text("Learned Filing")).click()
        show(By.text("Undo last batch")).click()
        show(By.text("Last batch undone."))
        show(By.text("Done").enabled(true)).click()
        show(By.text("0 unread · 1 read"))
        show(By.desc("Inbox")).click()
        show(By.descContains("Revised vendor quote")).click()
        leaveUnread()
        show(By.text("File similar")).click()
        show(By.text("Cancel")).click()
        settings()
        signOut()
    }

    @Test
    fun readPrioritySearchAndLock() {
        start()
        signIn()
        show(By.text("Important")).click()
        show(By.text("1 important"))
        device.waitForIdle()
        show(By.descContains("Revised vendor quote")).click()
        show(By.text("AI summary"))
        show(By.textContains("Confirm the budget"))
        show(By.textContains("Please review the revised invoice"))
        leaveUnread()
        show(By.desc("Back")).click()
        show(By.desc("Search")).click()
        show(By.clazz("android.widget.EditText")).text = "Travel receipt"
        show(By.descContains("Travel receipt")).click()
        show(By.textContains("Flight confirmation"))
        show(By.desc("Back")).click()
        show(By.desc("Folders")).click()
        show(By.text("PRIVATE FOLDERS"))
        show(By.text("3 unread · 39 read"))
        show(By.text("0 unread · 1 read"))
        show(By.text("Travel")).click()
        show(By.descContains("Travel receipt"))
        show(By.text("0 unread · 1 read"))
        enableLock()
        settings()
        show(By.text("Lock now")).click()
        show(By.text("Unlock"))
        assertFalse(device.hasObject(By.descContains("Travel receipt")))
    }

    @Test
    fun codeCopyAndBackground() {
        start()
        signIn()
        show(By.desc("Codes")).click()
        show(By.text("1 recent code"))
        expectToast("Code copied") { show(By.descContains("Copy verification code for ")).click() }
        val cm = context.getSystemService(ClipboardManager::class.java)
        assertTrue(
            cm?.primaryClipDescription?.extras?.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE) ==
                true
        )
        assertTrue(cm?.primaryClip?.getItemAt(0)?.text?.toString() == "003971")
        cm?.clearPrimaryClip()
        assertFalse(device.hasObject(By.textContains("812934")))
        enableLock()
        device.pressHome()
        device.wait(Until.gone(By.text("1 recent code")), 5000)
        context.startActivity(
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        show(By.text("Unlock"))
        assertFalse(device.hasObject(By.text("1 recent code")))
    }

    @Test
    fun excludedTaskReturnsToRecentsAndKeepsItsOpenMessage() {
        val activity = start()
        val manager =
            checkNotNull(context.getSystemService(android.app.ActivityManager::class.java))
        fun currentTask() = manager.appTasks.single { it.taskInfo?.taskId == activity.taskId }
        fun excluded() =
            checkNotNull(currentTask().taskInfo).baseIntent.flags and
                Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS != 0

        signIn()
        show(By.descContains("Revised vendor quote")).click()
        show(By.text("AI summary"))
        leaveUnread()
        // Simulate a task inherited from an external launch, then re-enter it
        // from the launcher. The existing task must be repaired in place.
        currentTask().setExcludeFromRecents(true)
        assertTrue(excluded())
        device.pressHome()
        assertTrue(device.wait(Until.gone(By.text("AI summary")), 5000))
        context.startActivity(
            Intent.makeMainActivity(activity.componentName)
                .addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
                )
        )
        show(By.text("AI summary"))
        assertFalse(excluded())
        context.startActivity(
            Intent(android.provider.Settings.ACTION_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        assertTrue(device.wait(Until.gone(By.text("AI summary")), 5000))
        assertFalse(excluded())
        currentTask().moveToFront()
        show(By.text("AI summary"))
        assertEquals(
            1,
            manager.appTasks.count { it.taskInfo?.baseIntent?.component == activity.componentName },
        )
        settings()
        signOut()
    }

    @Test
    fun rememberOnlyOnThisPhone() {
        val task = start().taskId
        signIn()
        assertTrue(PhoneKey.remembered(context))
        assertFalse(PhoneKey.lockEnabled(context))
        show(By.descContains("Revised vendor quote")).click()
        show(By.text("AI summary"))
        leaveUnread()
        settings()
        assertFalse(device.hasObject(By.text("AI summary")))
        device.pressBack()
        show(By.text("AI summary"))
        device.pressHome()
        device.wait(Until.gone(By.text("AI summary")), 5000)
        val recent =
            context.getSystemService(android.app.ActivityManager::class.java)!!.appTasks.first {
                it.taskInfo?.taskId == task
            }
        assertEquals(
            0,
            checkNotNull(recent.taskInfo).baseIntent.flags and
                Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS,
        )
        recent.moveToFront()
        show(By.text("AI summary"))
        inst.startActivitySync(
            Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        )
        show(By.descContains("Revised vendor quote"))
        settings()
        assertFalse(device.hasObject(By.text("Lock now")))
        signOut()
        assertFalse(PhoneKey.remembered(context))
        start()
    }

    // Run only on a dedicated test emulator with a synthetic enrolled finger.
    // Supply -e biometric true and simulate a touch at each positive prompt.
    @Test
    fun enrolledDeviceSignature() {
        org.junit.Assume.assumeTrue(
            InstrumentationRegistry.getArguments().getString("biometric") == "true"
        )
        assertTrue(PhoneKey.canScan(context))
        start()
        signIn()
        enableLock()
        assertTrue(PhoneKey.remembered(context))
        device.pressHome()
        device.wait(Until.gone(By.desc("Settings")), 5000)
        context.startActivity(
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        show(By.text("Cancel")).click()
        show(By.text("Unlock"))
        assertFalse(device.hasObject(By.descContains("Revised vendor quote")))
        show(By.text("Use fingerprint or face")).click()
        assertTrue(device.wait(Until.hasObject(By.descContains("Revised vendor quote")), 45000))
        settings()
        show(By.text("App lock")).click()
        assertTrue(device.wait(Until.gone(By.text("Lock now")), 45000))
        closeSettings()
        assertFalse(PhoneKey.lockEnabled(context))
        inst.startActivitySync(
            Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        )
        show(By.descContains("Revised vendor quote"))
        settings()
        signOut()
    }

    @Test
    fun privateBackgroundAlerts() {
        inst.uiAutomation.grantRuntimePermission(
            context.packageName,
            android.Manifest.permission.POST_NOTIFICATIONS,
        )
        val jobs = context.getSystemService(android.app.job.JobScheduler::class.java)!!
        val notifications = context.getSystemService(android.app.NotificationManager::class.java)!!
        fun active() = notifications.activeNotifications.filter { it.id == MailAlerts.JOB }
        MailAlerts.disable(context)
        try {
            start()
            signIn()
            val quote = By.descContains("Revised vendor quote")
            val before = show(quote).visibleCenter.y
            settings()
            expectToast("Mail alerts on") { show(By.text("Mail alerts")).click() }
            closeSettings()
            device.waitForIdle()
            assertEquals(
                "Enabling alerts must not move the inbox",
                before,
                show(quote).visibleCenter.y,
            )
            device.pressHome()
            val job = jobs.getPendingJob(MailAlerts.JOB)!!
            assertTrue(job.isPersisted && job.isPeriodic && job.isRequireBatteryNotLow)
            assertTrue(job.requiredNetwork != null && job.intervalMillis >= 900000L)
            var current = ""
            kotlinx.coroutines.runBlocking {
                MailAlerts.checkMail(context) { grant ->
                    val denied = runCatching { Relay.page(grant, "inbox") }.exceptionOrNull()
                    assertTrue(denied is RelayError && denied.status == 403)
                    current = Relay.arrival(grant)
                    current
                }
                assertTrue(active().isEmpty())
                val changed = current.take(32) + "a".repeat(32)
                MailAlerts.checkMail(context) { changed }
                kotlinx.coroutines.delay(700)
                val posted = active().single()
                assertEquals(
                    "New mail",
                    posted.notification.extras.getString(android.app.Notification.EXTRA_TITLE),
                )
                assertEquals(
                    android.app.Notification.VISIBILITY_PRIVATE,
                    posted.notification.visibility,
                )
                MailAlerts.checkMail(context) { changed }
                kotlinx.coroutines.delay(400)
                assertEquals(posted.postTime, active().single().postTime)
            }
            context.startActivity(
                Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            show(By.descContains("Revised vendor quote"))
            settings()
            expectToast("Mail alerts off") { show(By.text("Mail alerts")).click() }
            closeSettings()
            assertNull(jobs.getPendingJob(MailAlerts.JOB))
            assertFalse(MailAlerts.enabled(context))
        } finally {
            MailAlerts.disable(context)
        }
    }

    @Test
    fun liveReaderContract() {
        assertEquals("https://localhost:18443", BuildConfig.ORIGIN)
        assertFalse(NetworkSecurityPolicy.getInstance().isCleartextTrafficPermitted("localhost"))
        assertFalse(NetworkSecurityPolicy.getInstance().isCleartextTrafficPermitted("example.org"))
        assertEquals(
            0,
            context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_ALLOW_BACKUP,
        )
        val denied = runCatching { Relay.login("synthetic-invalid", "") }.exceptionOrNull()
        assertTrue("Invalid login must be rejected", denied is RelayError && denied.status == 401)
        val token = Relay.login(fixture, "")
        try {
            val first = Relay.page(token, "inbox")
            assertEquals(first.snapshot, Relay.status(token))
            val all = Relay.page(token, "all")
            assertTrue(all.rows.any { it.folder == "Travel" })
            assertTrue(all.rows.zipWithNext().all { (a, b) -> a.date >= b.date })
            assertEquals(30, first.rows.size)
            assertEquals(30, first.next)
            assertTrue(first.rows.first().important && first.rows.first().due.isNotEmpty())
            val exempt = first.rows.first { it.subject == "Private appointment" }
            assertTrue(exempt.excluded && exempt.summary.isEmpty() && exempt.code.isEmpty())
            val next = Relay.page(token, "inbox", snapshot = first.snapshot, offset = first.next)
            assertEquals(12, next.rows.size)
            assertFalse(next.rows.any { row -> first.rows.any { it.id == row.id } })
            val stale =
                runCatching {
                        Relay.page(token, "inbox", snapshot = "a".repeat(64), offset = first.next)
                    }
                    .exceptionOrNull()
            assertTrue(stale is RelayError && stale.status == 409)
            assertEquals(3, Relay.page(token, "unread").rows.size)
            assertEquals(1, Relay.page(token, "important").rows.size)
            assertEquals(1, Relay.page(token, "folder", folder = "Travel").rows.size)
            assertTrue(Relay.page(token, "search", query = "Removed from Gmail").rows.isEmpty())
            val code = Relay.page(token, "codes").rows.single { it.code.isNotEmpty() }
            assertTrue(code.code == "003971")
            assertTrue(
                Relay.page(token, "detail", id = code.id, snapshot = first.snapshot)
                    .rows
                    .single()
                    .body
                    .contains("003 971")
            )
        } finally {
            Relay.logout(token)
        }
        val locked = runCatching { Relay.status(token) }.exceptionOrNull()
        assertTrue(locked is RelayError && locked.status == 401)
    }
}
