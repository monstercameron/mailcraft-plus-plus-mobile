// SPDX-FileCopyrightText: MailCraft contributors
// SPDX-License-Identifier: MIT OR Apache-2.0
package work.mailcraft.personal

import android.Manifest
import android.app.ActivityManager
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle
import android.os.SystemClock
import android.provider.Settings
import android.view.View
import android.view.WindowInsetsController
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*

// The relay also enforces expiry and can revoke access earlier.
internal fun readerTokenDeadline(issuedAtMs: Long): Long = issuedAtMs + TimeUnit.DAYS.toMillis(7)

private const val LOCK_FAILURE = "Could not change app lock. Sign in again and retry."
private const val COPY_FAILURE = "Could not copy code"

class MainActivity : ComponentActivity() {
    private var session by mutableStateOf("")
    private var ui by mutableStateOf(ReaderState())
    private var snapshot = ""
    private val vault by lazy { DeviceMail.get(applicationContext) }
    private var confirmRemove by mutableStateOf(false)
    private var restoreMessage: String? = null
    private var resumeRoute: ByteArray? = null
    private var currentRoute: ByteArray? = null
    private var previous = "inbox"
    private var generation = 0L
    private var openingTurn: Long? = null
    private var lockedEpoch by mutableStateOf(0)
    private var pending: Job? = null
    private var expiry = 0L
    private var watcher: Job? = null
    private var composer by mutableStateOf<String?>(null)
    private var draftsOpen by mutableStateOf(false)
    private var draftVersion by mutableStateOf(0)
    private var editingDraft by mutableStateOf<MailDraft?>(null)
    // The system file picker stops the activity. With Lock on exit, only
    // an opaque draft identifier survives in memory until the next unlock.
    private var pickingDraft: String? = null
    private var selectedFile by mutableStateOf<Pair<String, Uri?>?>(null)
    private val lockedFilePicker =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            pickingDraft?.let { selectedFile = it to uri }
            pickingDraft = null
        }
    private var deleting by mutableStateOf(false)
    private var actionsChanged = false
    // Returning to the list must not cancel an in-flight Gmail read receipt.
    private var readSync: Job? = null
    private var filingId by mutableStateOf<String?>(null)
    private var updateDialog by mutableStateOf(false)
    private var appearanceDialog by mutableStateOf(false)
    private var settingsOpen by mutableStateOf(false)
    private var changingAlerts by mutableStateOf(false)
    private var alertFailure: String? = null

    private fun reportAlertFailure(message: String) {
        alertFailure = message
        ui = ui.copy(notice = message)
    }

    private val permission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
            if (allowed && session.isNotEmpty() && MailAlerts.permitted(this)) changeAlerts(true)
            else if (session.isNotEmpty())
                reportAlertFailure("Notifications are off. Allow them in Android settings.")
        }

    // One-shot feedback belongs to the completed action, never to a recomposing screen.
    private var announcement: Toast? = null

    private fun announce(message: String, resolvedFailure: String? = null) {
        // A successful retry resolves only its own error, never a sync warning.
        if (ui.notice == resolvedFailure) ui = ui.copy(notice = "")
        if (!entered || checking) return
        announcement?.cancel()
        announcement =
            Toast.makeText(applicationContext, message, Toast.LENGTH_SHORT).also { it.show() }
    }

    private fun dismissAnnouncement() {
        announcement?.cancel()
        announcement = null
    }

    private fun toggleAlerts() {
        if (changingAlerts) return
        if (MailAlerts.enabled(this)) changeAlerts(false)
        else if (MailAlerts.permitted(this)) changeAlerts(true)
        else if (
            getPreferences(MODE_PRIVATE).getBoolean("asked", false) &&
                !shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)
        ) {
            runCatching {
                startActivity(
                    Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + packageName),
                    )
                )
            }
        } else {
            getPreferences(MODE_PRIVATE).edit().putBoolean("asked", true).apply()
            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun changeAlerts(enabled: Boolean) {
        if (changingAlerts || session.isEmpty()) return
        changingAlerts = true
        val current = session
        lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    if (enabled) MailAlerts.enable(applicationContext, current)
                    else MailAlerts.disable(applicationContext)
                }
                if (current == session) {
                    ui = ui.copy(alerts = enabled)
                    announce(if (enabled) "Mail alerts on" else "Mail alerts off", alertFailure)
                    alertFailure = null
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (current == session)
                    reportAlertFailure(
                        when ((e as? RelayError)?.status) {
                            503 -> "Gmail sync is paused. Reconnect Gmail and try again."
                            429 -> "Remove an old device in Security and try again."
                            else -> "Could not change alerts. Check notifications and try again."
                        }
                    )
            } finally {
                changingAlerts = false
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        resumeRoute = savedInstanceState?.getByteArray("resumeRoute")
        restoreMessage = savedInstanceState?.getString("resumeMessage")
        setRecentsScreenshotEnabled(!PhoneKey.lockEnabled(this))
        window.decorView.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        window.decorView.importantForContentCapture =
            View.IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS
        lifecycleScope.launch(Dispatchers.IO) { AppUpdate.cleanCache(applicationContext) }
        val initialMode = Appearance.load(this)
        setContent {
            var mode by remember { mutableStateOf(initialMode) }
            val dark = mode.isDark()
            // Android can reset the system bars on a configuration change even
            // when the user pinned the same palette. Reapply both icon styles.
            LaunchedEffect(dark, LocalConfiguration.current.uiMode) {
                val mask =
                    WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                        WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
                window.insetsController?.setSystemBarsAppearance(if (dark) 0 else mask, mask)
            }
            ReaderTheme(mode) {
                // Keep the current list, open message or sign-in form in place behind Settings.
                // Opening it never issues a reader page request or changes the mailbox snapshot.
                Box(Modifier.fillMaxSize().readerBackSwipe(::handleBack)) {
                    val covered = settingsOpen && !checking
                    // The topmost dialog and IME handle Back in their own windows.
                    // Keep a single activity callback across screen transitions.
                    BackHandler { handleBack() }
                    Box(
                        if (covered) Modifier.clearAndSetSemantics { hideFromAccessibility() }
                        else Modifier
                    ) {
                        if (checking) {
                            Surface(Modifier.fillMaxSize()) {
                                Box(contentAlignment = Alignment.Center) {
                                    CircularProgressIndicator()
                                }
                            }
                        } else if (session.isEmpty()) {
                            key(lockedEpoch) {
                                SignIn(
                                    ui.busy,
                                    ui.notice,
                                    lockEnabled,
                                    canResume,
                                    ::reopen,
                                    ::login,
                                ) {
                                    settingsOpen = true
                                }
                            }
                        } else if (draftsOpen) {
                            DraftsScreen(
                                vault = vault,
                                refreshKey = draftVersion,
                                onOpen = { draft ->
                                    if (draftsOpen && session.isNotEmpty() && composer == null) {
                                        editingDraft = draft
                                        composer = draft.kind
                                    }
                                },
                                onBack = ::handleBack,
                                onNew = { action("new", "") },
                                onDraftsChanged = { draftVersion++ },
                            )
                        } else {
                            ReaderViews(
                                ui.copy(
                                    lockEnabled = lockEnabled,
                                    canFile = ui.screen != "detail" || previous != "saved",
                                ),
                                ::action,
                            )
                        }
                    }
                    if (!checking) {
                        AnimatedVisibility(
                            visible = settingsOpen,
                            enter = slideInHorizontally(tween(245)) { it },
                            exit = slideOutHorizontally(tween(200)) { it },
                        ) {
                            val signedIn = session.isNotEmpty()
                            SettingsScreen(
                                signedIn = signedIn,
                                alerts = signedIn && MailAlerts.enabled(this@MainActivity),
                                lockEnabled = lockEnabled,
                                canScan =
                                    signedIn &&
                                        lockEnabled &&
                                        remember(lockEnabled) {
                                            PhoneKey.canScan(this@MainActivity)
                                        },
                                changingAlerts = changingAlerts,
                                changingLock = changingLock,
                                error =
                                    ui.notice
                                        .takeIf { it == alertFailure || it == LOCK_FAILURE }
                                        .orEmpty(),
                                onBack = ::handleBack,
                            ) { option ->
                                if (settingsOpen)
                                    when (option) {
                                        "theme" -> appearanceDialog = true
                                        "updates" -> updateDialog = true
                                        else -> if (signedIn) action(option, "")
                                    }
                            }
                        }
                    }
                }
                if (confirmRemove && !checking && session.isNotEmpty())
                    AlertDialog(
                        onDismissRequest = { confirmRemove = false },
                        title = { Text("Remove saved copy?") },
                        text = {
                            Text(
                                "The copy on this device will be removed. Your mailbox stays unchanged."
                            )
                        },
                        confirmButton = {
                            TextButton(
                                onClick = {
                                    confirmRemove = false
                                    saveMessage(false)
                                }
                            ) {
                                Text("Remove copy")
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = { confirmRemove = false }) { Text("Cancel") }
                        },
                    )
                if (deleting && session.isNotEmpty())
                    ui.detail?.let { row ->
                        AlertDialog(
                            onDismissRequest = { deleting = false },
                            title = { Text("Move to Gmail Trash?") },
                            text = {
                                Text(
                                    row.subject.take(150) +
                                        "\n\nThis removes the message from MailCraft and moves it to Gmail Trash." +
                                        if (ui.saved) " Your saved device copy stays on this phone."
                                        else ""
                                )
                            },
                            confirmButton = {
                                TextButton(
                                    onClick = {
                                        deleting = false
                                        changeMessage("trash", row)
                                    }
                                ) {
                                    Text("Move to Trash")
                                }
                            },
                            dismissButton = {
                                TextButton(onClick = { deleting = false }) { Text("Cancel") }
                            },
                        )
                    }
                LaunchedEffect(selectedFile, session, checking) {
                    val (id, uri) = selectedFile ?: return@LaunchedEffect
                    if (checking || session.isBlank() || SystemClock.elapsedRealtime() >= expiry)
                        return@LaunchedEffect
                    try {
                        val draft = withContext(Dispatchers.IO) { checkNotNull(vault.draft(id)) }
                        editingDraft =
                            if (uri == null) draft
                            else
                                try {
                                    withContext(Dispatchers.IO) {
                                        val remaining =
                                            MAX_FILE_BYTES -
                                                draft.attachments.sumOf { it.data.size }
                                        val file = contentResolver.pickFile(uri, remaining)
                                        vault.saveDraft(
                                            draft.copy(attachments = draft.attachments + file)
                                        )
                                    }
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (_: Exception) {
                                    announce("Couldn’t add file. Check access and size.")
                                    draft
                                }
                        composer = draft.kind
                        draftVersion++
                        selectedFile = null
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        selectedFile = null
                        announce("Open Drafts to resume your message.")
                    }
                }
                composer?.let { modeName ->
                    val key = phone
                    if (key != null && session.isNotEmpty() && !checking)
                        MailEditor(
                            modeName,
                            if (modeName == "new") null else ui.detail,
                            session,
                            key,
                            this@MainActivity,
                            draft = editingDraft,
                            lockedPicker =
                                if (!lockEnabled) null
                                else
                                    { id ->
                                        pickingDraft = id
                                        lockedFilePicker.launch(arrayOf("*/*"))
                                    },
                            onDraftsChanged = { draftVersion++ },
                        ) { sent ->
                            editingDraft = null
                            composer = null
                            draftVersion++
                            if (sent) announce("Message sent")
                        }
                }
                filingId?.let { id ->
                    val key = phone
                    if (key != null && session.isNotBlank() && !checking) {
                        FilingDialog(
                            id,
                            session,
                            key,
                            this@MainActivity,
                            dismiss = { changed ->
                                filingId = null
                                if (changed) {
                                    val screen = if (ui.screen == "detail") previous else ui.screen
                                    snapshot = ""
                                    load(
                                        screen,
                                        ui.query,
                                        ui.folder,
                                        unreadOnly = ui.folderUnreadOnly,
                                        force = true,
                                    )
                                }
                            },
                            expired = {
                                filingId = null
                                reopen()
                            },
                        )
                    }
                }
                if (updateDialog) UpdateDialog { updateDialog = false }
                if (appearanceDialog) {
                    AppearancePicker(
                        onSelect = {
                            if (mode != it) {
                                it.save(this)
                                mode = it
                                announce("Appearance set to ${it.label}")
                            }
                            appearanceDialog = false
                        },
                        dismiss = { appearanceDialog = false },
                    )
                }
            }
        }
    }

    // Reuse the existing foreground session check. No timer runs while locked.
    private fun watch(current: String) {
        watcher?.cancel()
        watcher =
            lifecycleScope.launch {
                while (isActive && current == session) {
                    if (SystemClock.elapsedRealtime() >= expiry) {
                        expired()
                        return@launch
                    }
                    val updated =
                        try {
                            withContext(Dispatchers.IO) { Relay.status(current) }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            if (current == session && !changingLock) {
                                if ((e as? RelayError)?.status in listOf(401, 403)) expired()
                                else ui = ui.copy(notice = "Connection interrupted. Retrying…")
                            }
                            delay(10000)
                            continue
                        }
                    if (current != session) return@launch
                    if (ui.notice == "Connection interrupted. Retrying…") ui = ui.copy(notice = "")
                    if (
                        updated != null &&
                            readSync?.isActive != true &&
                            composer == null &&
                            !draftsOpen &&
                            filingId == null &&
                            ui.loadingEdge == 0 &&
                            ui.retryEdge == 0 &&
                            !ui.staleWindow &&
                            !ui.busy &&
                            !settingsOpen &&
                            ui.screen != "detail" &&
                            ui.screen != "saved" &&
                            snapshot.isNotEmpty() &&
                            updated != snapshot
                    ) {
                        // Do not throw away the user's position in a long list.
                        if (ui.offset == 0 && ui.batches.size <= 1)
                            load(ui.screen, ui.query, ui.folder, force = true)
                        else if (ui.notice.isBlank())
                            ui =
                                ui.copy(
                                    notice = "Mail changed. Pull down to see the latest messages."
                                )
                    }
                    delay(10000)
                }
            }
    }

    private var phone: PhoneKey? = null
    private var authentication: Job? = null
    private var lockEnabled by mutableStateOf(false)
    private var changingLock by mutableStateOf(false)
    private var checking by mutableStateOf(true)
    private var canResume by mutableStateOf(false)
    private var entered = false

    // A caller can exclude the root task even when our manifest allows Recents.
    // Repair the task itself, including one reused after an update. A locked
    // reader still hides its thumbnail through setRecentsScreenshotEnabled.
    private fun keepReaderInRecents() {
        if (!isTaskRoot || isFinishing) return
        val current = taskId
        try {
            val tasks = getSystemService(ActivityManager::class.java)?.appTasks ?: return
            for (task in tasks) {
                val info = task.taskInfo ?: continue
                if (info.taskId != current || info.baseIntent.component != componentName) continue
                if (info.baseIntent.flags and Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS != 0) {
                    task.setExcludeFromRecents(false)
                }
                return
            }
        } catch (_: IllegalArgumentException) {
            // The task was removed while we were reading its state.
        } catch (_: SecurityException) {
            // Device policy can restrict task management.
        }
    }

    override fun onResume() {
        super.onResume()
        keepReaderInRecents()
        if (entered) return
        entered = true
        lockEnabled = PhoneKey.lockEnabled(this)
        canResume = PhoneKey.remembered(this)
        when {
            session.isNotEmpty() && !lockEnabled && SystemClock.elapsedRealtime() < expiry -> {
                checking = false
                watch(session)
            }
            session.isNotEmpty() || canResume -> reopen()
            else -> checking = false
        }
    }

    // Only opaque identifiers enter the Android task bundle. Restore message
    // content through the authenticated reader after process recreation.
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (!lockEnabled && session.isNotEmpty() && currentRoute != null) {
            outState.putByteArray("resumeRoute", currentRoute)
            outState.putString("resumeMessage", ui.detail?.id)
        }
    }

    // Keep the Compose tree and list scroll positions alive when app lock is off.
    override fun onStop() {
        entered = false
        dismissAnnouncement()
        authentication?.cancel()
        watcher?.cancel()
        changingLock = false
        if (lockEnabled || session.isEmpty()) hide()
        super.onStop()
    }

    private fun hide(signOut: Boolean = false, notice: String = "") {
        dismissAnnouncement()
        watcher?.cancel()
        composer = null
        draftsOpen = false
        editingDraft = null
        deleting = false
        actionsChanged = false
        readSync?.cancel()
        readSync = null
        filingId = null
        authentication?.cancel()
        appearanceDialog = false
        settingsOpen = false
        alertFailure = null
        val old = session
        val forget = signOut || phone?.biometric != true
        session = ""
        phone = null
        generation++
        pending?.cancel()
        snapshot = ""
        confirmRemove = false
        resumeRoute = null
        currentRoute = null
        restoreMessage = null
        lockedEpoch++
        ui = ReaderState(notice = notice)
        if (signOut) {
            pickingDraft = null
            selectedFile = null
            PhoneKey.forget(this)
        }
        canResume = PhoneKey.remembered(this)
        checking = !entered
        val app = applicationContext
        if (signOut)
            lifecycleScope.launch(Dispatchers.IO) { runCatching { vault.clearTemporary() } }
        if (old.isNotEmpty() || signOut)
            Thread {
                    if (old.isNotEmpty())
                        runCatching { if (forget) Relay.logout(old) else Relay.pause(old) }
                    if (signOut) runCatching { MailAlerts.disable(app) }
                }
                .start()
    }

    private fun activate(token: String, key: PhoneKey, preserve: Boolean = false) {
        session = token
        phone = key
        lockEnabled = key.locked
        setRecentsScreenshotEnabled(!lockEnabled)
        canResume = PhoneKey.remembered(this)
        checking = false
        expiry = readerTokenDeadline(SystemClock.elapsedRealtime())
        if (preserve && ui.busy) {
            pending?.cancel()
            ui = ui.copy(busy = false)
        }
        if (!preserve) {
            val route = resumeRoute
            resumeRoute = null
            if (route == null) load("inbox", force = true)
            else {
                ui = ui.copy(busy = true)
                pending =
                    lifecycleScope.launch {
                        val page =
                            withContext(Dispatchers.IO) {
                                runCatching { vault.restore(route) }.getOrNull()
                            }
                        if (session != token) return@launch
                        if (page == null) load("inbox", force = true)
                        else {
                            val (source, version) = page
                            snapshot = version
                            load(
                                source.screen,
                                source.query,
                                source.folder,
                                unreadOnly = source.folderUnreadOnly,
                                start = source.offset,
                                trail = source.trail,
                                force = true,
                            )
                        }
                    }
            }
        } else if (
            ui.screen != "detail" &&
                ui.screen != "saved" &&
                ui.offset == 0 &&
                ui.batches.size <= 1 &&
                !settingsOpen
        )
            load(ui.screen, ui.query, ui.folder, force = true)
        watch(token)
    }

    private fun reopen() {
        if (!entered || authentication?.isActive == true) return
        checking = true
        val old = session
        authentication =
            lifecycleScope.launch {
                try {
                    val key =
                        phone
                            ?: withContext(Dispatchers.IO) { PhoneKey.restore(applicationContext) }
                            ?: throw IllegalStateException()
                    val token = key.resume(this@MainActivity)
                    if (entered) activate(token, key, old.isNotEmpty())
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    val refused = (e as? RelayError)?.status in listOf(401, 403)
                    if (
                        !refused &&
                            old.isNotEmpty() &&
                            !lockEnabled &&
                            SystemClock.elapsedRealtime() < expiry
                    ) {
                        checking = false
                        ui =
                            ui.copy(busy = false, notice = "Connection interrupted. Retrying\u2026")
                        watch(old)
                        return@launch
                    }
                    if (refused) PhoneKey.forget(this@MainActivity)
                    val message =
                        when {
                            refused -> "This session ended. Sign in again."
                            e is UnlockDismissed -> "Use your fingerprint, face or owner password."
                            else -> "Could not resume this device. Retry or sign in."
                        }
                    // Network failure is not a sign-out. Keep the device key for retry.
                    session = ""
                    hide(notice = message)
                }
            }
    }

    private fun login(password: String, code: String) {
        if (ui.busy || checking || password.isEmpty() || authentication?.isActive == true) return
        ui = ui.copy(busy = true, notice = "")
        val app = applicationContext
        authentication =
            lifecycleScope.launch {
                try {
                    val key = withContext(Dispatchers.IO) { PhoneKey.forLogin(app, lockEnabled) }
                    val token = withContext(Dispatchers.IO) { Relay.enroll(password, code, key) }
                    withContext(Dispatchers.IO) { key.remember(app) }
                    if (entered) activate(token, key)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    ui =
                        ui.copy(
                            busy = false,
                            notice =
                                when ((e as? RelayError)?.status) {
                                    401 ->
                                        "Sign-in declined. Check your password and verification code."
                                    428 -> "Enter your authenticator or recovery code."
                                    429 -> "Too many attempts. Try again in a minute."
                                    else -> "Cannot establish a trusted connection to the relay."
                                },
                        )
                }
            }
    }

    private fun changeLock(enabled: Boolean) {
        val current = phone ?: return
        if (changingLock || enabled == lockEnabled || authentication?.isActive == true) return
        changingLock = true
        authentication =
            lifecycleScope.launch {
                try {
                    val next =
                        withContext(Dispatchers.IO) { PhoneKey.create(applicationContext, enabled) }
                    val token = current.resume(this@MainActivity, next)
                    if (entered) {
                        activate(token, next, true)
                        announce(if (lockEnabled) "App lock on" else "App lock off", LOCK_FAILURE)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (e is UnlockDismissed) announce("App lock unchanged")
                    else ui = ui.copy(notice = LOCK_FAILURE)
                } finally {
                    changingLock = false
                }
            }
    }

    private fun expired() {
        if (!lockEnabled && phone != null && entered) reopen() else if (lockEnabled) hide()
    }

    private fun load(
        screen: String,
        term: String = "",
        folderName: String = "",
        manual: Boolean = false,
        unreadOnly: Boolean =
            screen == "folder" &&
                ui.screen == "folder" &&
                ui.folder == folderName &&
                ui.folderUnreadOnly,
        start: Int = 0,
        force: Boolean = false,
        edge: Int = 0,
        trail: List<ReaderLocation> = ui.trail,
    ) {
        val current = session
        if (current.isEmpty() || start < 0) return
        val turn = ++generation
        pending?.cancel()
        val old = ui
        val continuation = edge != 0
        val sibling = continuation && old.screen == "detail"
        val anchor = if (start != 0 || continuation) snapshot else ""
        val same =
            old.screen == screen &&
                old.query == term &&
                old.folder == folderName &&
                old.folderUnreadOnly == unreadOnly
        val base =
            ReaderState(
                screen = screen,
                query = term,
                folder = folderName,
                folderUnreadOnly = unreadOnly,
                offset = start,
                trail = trail,
                alerts = old.alerts,
            )
        ui =
            (when {
                    same || edge != 0 -> old
                    screen == "folders" -> base.copy(folders = old.folders)
                    else -> base
                })
                .copy(
                    busy = !continuation || sibling,
                    loadingEdge = if (sibling) 0 else edge,
                    retryEdge = 0,
                    staleWindow = false,
                    refreshing = manual,
                    notice = "",
                )
        val toRestore = restoreMessage
        restoreMessage = null
        pending =
            lifecycleScope.launch {
                try {
                    readSync?.join()
                    if (turn != generation || current != session) return@launch
                    val revision = snapshot
                    if (
                        screen == "search" &&
                            term.isNotEmpty() &&
                            start == 0 &&
                            !manual &&
                            !continuation
                    )
                        delay(320)
                    var notice = ""
                    var scan: String? = null
                    val page =
                        withContext(Dispatchers.IO) {
                            if (screen == "saved") return@withContext vault.savedPage(start)
                            val name = DeviceMail.listKey(screen, folderName, unreadOnly, start)
                            // Keep searches and the time-sensitive codes feed out of the list
                            // cache.
                            val cacheable = screen != "search" && screen != "codes"
                            val cached =
                                if (cacheable) runCatching { vault.list(name) }.getOrNull()
                                else null
                            if (
                                !manual &&
                                    !force &&
                                    cached != null &&
                                    cached.snapshot == revision &&
                                    revision.isNotEmpty()
                            )
                                return@withContext cached
                            try {
                                if (manual)
                                    scan =
                                        try {
                                            Relay.refresh(current)
                                        } catch (e: RelayError) {
                                            if (e.status != 404) throw e
                                            "paused"
                                        }
                                val result =
                                    Relay.page(
                                        current,
                                        screen,
                                        term,
                                        folderName,
                                        snapshot = anchor,
                                        offset = start,
                                        unreadOnly = unreadOnly,
                                    )
                                ensureActive()
                                if (cacheable) runCatching { vault.putList(name, result) }
                                result
                            } catch (e: java.io.IOException) {
                                if (e is RelayError && e.status !in listOf(502, 503, 504)) throw e
                                if (
                                    cached == null ||
                                        (anchor.isNotEmpty() && cached.snapshot != anchor)
                                )
                                    throw e
                                notice = "Offline. Showing cached mail."
                                cached
                            }
                        }
                    if (turn != generation || current != session) return@launch
                    if (
                        continuation &&
                            (page.snapshot != anchor || page.next != 0 && page.next <= start)
                    )
                        throw RelayError(409)
                    if (screen == "saved" && start > 0 && page.rows.isEmpty()) {
                        load("saved", start = (start - DeviceMail.PAGE).coerceAtLeast(0))
                        return@launch
                    }
                    val folders =
                        when {
                            screen == "saved" -> old.folders
                            screen != "folder" -> page.folders
                            !old.markingRead &&
                                page.snapshot == revision &&
                                old.folders.any { it.counts != null } -> old.folders
                            // Folder rows carry names only. A quick Back can occur
                            // before the signed change updated the old counts.
                            old.screen == "detail" ->
                                withContext(Dispatchers.IO) {
                                    runCatching {
                                            Relay.page(current, "folders", snapshot = page.snapshot)
                                                .folders
                                        }
                                        .getOrNull()
                                } ?: page.folders
                            else -> page.folders
                        }
                    if (turn != generation || current != session) return@launch
                    val rows =
                        if (screen == "codes") page.rows.filter { it.code.isNotBlank() }
                        else page.rows
                    val chunk =
                        base.copy(
                            batches = listOf(MailBatch(start, rows.size, page.next)),
                            rows = rows,
                            folders = folders,
                            more = page.next > 0,
                            notice =
                                if (scan == "paused") "Gmail sync is paused. Showing saved mail."
                                else notice,
                        )
                    val ready =
                        if (continuation) {
                            val list =
                                if (sibling) old.copy(screen = screen, detail = null) else old
                            list.extend(chunk, edge)
                        } else chunk
                    val route =
                        withContext(Dispatchers.IO) {
                            runCatching { vault.route(ready, page.snapshot) }.getOrNull()
                        }
                    if (turn != generation || current != session) return@launch
                    if (sibling) {
                        val ordered = chunk.readingOrder()
                        val target = if (edge > 0) ordered.firstOrNull() else ordered.lastOrNull()
                        if (target != null) {
                            displayMessage(ready, target.id, page.snapshot, current, turn)
                        } else {
                            // A Codes batch can have no visible rows. Retain the open
                            // message while advancing past that range of source mail.
                            val hasSibling = ready.adjacentOffset(edge) != null
                            ui =
                                old.copy(
                                    busy = false,
                                    batches = ready.batches,
                                    offset = ready.offset,
                                    more = ready.more,
                                    canNext = if (edge > 0) hasSibling else old.canNext,
                                    canPrevious = if (edge < 0) hasSibling else old.canPrevious,
                                    notice = if (hasSibling) "" else "No other messages available.",
                                )
                            if (hasSibling) extend(edge)
                        }
                        return@launch
                    }
                    currentRoute = route
                    snapshot = page.snapshot
                    ui = ready
                    if (scan == "pending") announce("Gmail is still syncing")
                    if (
                        !continuation &&
                            screen == "inbox" &&
                            start == 0 &&
                            MailAlerts.enabled(this@MainActivity)
                    ) {
                        lifecycleScope.launch {
                            runCatching {
                                withContext(Dispatchers.IO) {
                                    MailAlerts.checkMail(applicationContext, true)
                                }
                            }
                            if (current == session)
                                ui = ui.copy(alerts = MailAlerts.enabled(this@MainActivity))
                        }
                    }
                    if (toRestore != null && rows.any { it.id == toRestore }) {
                        ui = ui.copy(returnTo = toRestore)
                        openMessage(toRestore, restoring = true)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (current != session || turn != generation) return@launch
                    val status = (e as? RelayError)?.status
                    if (continuation && !sibling && status != 401 && status != 403) {
                        ui =
                            old.copy(
                                busy = false,
                                loadingEdge = 0,
                                retryEdge = if (status == 409) 0 else edge,
                                staleWindow = status == 409,
                                notice =
                                    if (status == 409) "Mail changed. Refresh to continue."
                                    else "Could not load more mail.",
                            )
                        return@launch
                    }
                    when (status) {
                        401,
                        403 -> if (!changingLock) expired()
                        409 -> {
                            if (sibling)
                                ui =
                                    old.copy(
                                        busy = false,
                                        notice = "Mail changed. Go back and pull down to refresh.",
                                    )
                            else if (anchor.isNotEmpty()) {
                                snapshot = ""
                                load(
                                    screen,
                                    term,
                                    folderName,
                                    unreadOnly = unreadOnly,
                                    force = true,
                                )
                                announce("Mail changed. Showing the newest messages.")
                            } else
                                ui =
                                    ui.copy(
                                        busy = false,
                                        notice = "Mailbox changed. Pull down to retry.",
                                    )
                        }
                        400 ->
                            ui =
                                ui.copy(
                                    busy = false,
                                    notice =
                                        if (unreadOnly) "Update the relay to use Unread in folders."
                                        else "Could not load mail.",
                                )
                        else ->
                            ui =
                                ui.copy(
                                    busy = false,
                                    notice =
                                        if (screen == "saved") "Could not unlock saved mail."
                                        else "Could not load mail. Pull down to retry.",
                                )
                    }
                }
            }
    }

    private fun openMessage(id: String, restoring: Boolean = false) {
        if (ui.busy || ui.rows.none { it.id == id }) return
        val source =
            (if (ui.screen == "detail") ui.copy(screen = previous, detail = null) else ui).copy(
                loadingEdge = 0,
                retryEdge = 0,
            )
        val turn = ++generation
        pending?.cancel()
        val current = session
        val version = snapshot
        openingTurn = turn
        ui = ui.copy(busy = true, loadingEdge = 0, retryEdge = 0, notice = "")
        pending =
            lifecycleScope.launch {
                try {
                    displayMessage(source, id, version, current, turn, restoring)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (turn != generation || session != current) return@launch
                    ui = ui.copy(busy = false)
                    when ((e as? RelayError)?.status) {
                        401,
                        403 -> if (!changingLock) expired()
                        404,
                        409 -> {
                            load(
                                source.screen,
                                source.query,
                                source.folder,
                                unreadOnly = source.folderUnreadOnly,
                                force = true,
                            )
                            announce("Mail changed. Refreshing the list.")
                        }
                        else ->
                            ui =
                                ui.copy(
                                    notice =
                                        "This message is unavailable. Try again when connected."
                                )
                    }
                } finally {
                    if (openingTurn == turn) openingTurn = null
                }
            }
    }

    private suspend fun displayMessage(
        source: ReaderState,
        id: String,
        version: String,
        current: String,
        turn: Long,
        restoring: Boolean = false,
    ) {
        val (detail, saved) =
            withContext(Dispatchers.IO) {
                if (source.screen == "saved")
                    return@withContext checkNotNull(vault.saved(id)) to true
                val row =
                    runCatching { vault.message(id, version) }.getOrNull()
                        ?: run {
                            val result = Relay.page(current, "detail", id = id, snapshot = version)
                            val received =
                                result.rows.singleOrNull()?.takeIf {
                                    it.id == id && result.snapshot == version
                                } ?: throw RelayError(502)
                            ensureActive()
                            runCatching { vault.putMessage(result) }
                            received
                        }
                row to runCatching { vault.contains(id) }.getOrDefault(false)
            }
        if (turn != generation || session != current) return
        val route =
            withContext(Dispatchers.IO) {
                runCatching { vault.route(source.copy(offset = source.offsetFor(id)), version) }
                    .getOrNull()
            }
        if (turn != generation || session != current) return
        currentRoute = route
        val ordered = source.readingOrder()
        val index = ordered.indexOfFirst { it.id == id }
        check(index >= 0)
        previous = source.screen
        snapshot = version
        ui =
            source.copy(
                screen = "detail",
                detail = detail,
                returnTo = if (ui.screen == "detail" || source.returnTo.isNotEmpty()) id else "",
                saved = saved,
                retryRead = false,
                busy = false,
                notice = "",
                refreshing = false,
                canPrevious = index > 0 || source.offset > 0,
                canNext = index < ordered.lastIndex || source.more,
            )
        // Opening is an explicit user gesture. Previews, list prefetch, saved
        // copies and automatic activity restoration must never change Gmail.
        if (!restoring && entered && source.screen != "saved" && !detail.read) {
            markOpenedRead(detail)
        }
    }

    private fun markOpenedRead(row: MailRow, retry: Boolean = false) {
        val key = phone ?: return
        val current = session
        val parent = previous
        val filtered = ui.filtersUnread(parent)
        ui = ui.copy(markingRead = true, notice = "", retryRead = false)
        readSync =
            lifecycleScope.launch {
                try {
                    // A failed request can still have reached Gmail. Check the latest
                    // relay state before signing another operation.
                    val alreadyRead =
                        if (retry)
                            withContext(Dispatchers.IO) {
                                val latest = Relay.status(current) ?: throw RelayError(503)
                                val page =
                                    Relay.page(current, "detail", id = row.id, snapshot = latest)
                                val found =
                                    page.rows.singleOrNull()?.takeIf { it.id == row.id }
                                        ?: throw RelayError(404)
                                if (found.read) {
                                    runCatching { vault.clearTemporary() }
                                    page.snapshot
                                } else null
                            }
                        else null
                    val revision = alreadyRead ?: writeMessageFlag(key, current, row, "read")
                    if (current != session) return@launch
                    // The user can already be back at the list. Update its lightweight
                    // row, never replace it with an entire message body.
                    if (ui.detail?.id == row.id || ui.screen == parent) {
                        ui = ui.afterRead(row.id, true, filtered)
                        if (filtered && ui.screen == "detail") actionsChanged = true
                        if (revision != null) snapshot = revision
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (current == session) {
                        val problem = "Could not mark read. " + actionError(e, false)
                        if (ui.detail?.id == row.id)
                            ui = ui.copy(notice = problem, retryRead = true)
                        else announce(problem)
                    }
                } finally {
                    if (current == session) ui = ui.copy(markingRead = false)
                }
            }
    }

    private suspend fun writeMessageFlag(
        key: PhoneKey,
        current: String,
        row: MailRow,
        kind: String,
    ): String? {
        val input = org.json.JSONObject().put("Action", kind).put("ID", row.id)
        val response = submitMailAction(this, key, current, input)
        if (!response.optBoolean("OK")) throw RelayError(502)
        return withContext(Dispatchers.IO) {
            runCatching { vault.clearTemporary() }
            // A signed action advances the relay revision. Use it for the
            // next sibling instead of requesting a now-stale detail.
            val latest = runCatching { Relay.status(current) }.getOrNull()
            if (latest != null && kind in listOf("read", "unread")) {
                runCatching {
                    vault.putMessage(Page(latest, 0, emptyList(), listOf(row.afterAction(kind))))
                }
            }
            latest
        }
    }

    private fun extend(direction: Int) {
        val old = ui
        if (
            direction !in listOf(-1, 1) ||
                old.busy ||
                old.loadingEdge != 0 ||
                old.screen == "folders"
        )
            return
        val start = old.adjacentOffset(direction) ?: return
        load(
            if (old.screen == "detail") previous else old.screen,
            old.query,
            old.folder,
            unreadOnly = old.folderUnreadOnly,
            start = start,
            edge = direction,
        )
    }

    private fun step(direction: Int) {
        val old = ui
        if (old.busy || old.screen != "detail") return
        val order = old.copy(screen = previous, detail = null).readingOrder()
        val at = order.indexOfFirst { it.id == old.detail?.id }
        if (at < 0) return
        val sibling = order.getOrNull(at + direction)
        if (sibling != null) openMessage(sibling.id) else extend(direction)
    }

    private fun saveMessage(save: Boolean) {
        val row = ui.detail ?: return
        val turn = ++generation
        ui = ui.copy(busy = true)
        pending =
            lifecycleScope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        if (save) vault.save(row) else vault.remove(row.id)
                    }
                    if (turn != generation) return@launch
                    ui = ui.copy(saved = save, busy = false)
                    announce(if (save) "Saved to device" else "Saved copy removed")
                    if (previous == "saved" && !save) load("saved", start = ui.offsetFor(row.id))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (turn == generation)
                        ui =
                            ui.copy(
                                busy = false,
                                notice = "Could not update the saved copy. Check device storage.",
                            )
                }
            }
    }

    private fun changeMessage(kind: String, row: MailRow) {
        val current = session
        val key = phone ?: return
        if (ui.busy || ui.markingRead || row.id != ui.detail?.id || previous == "saved") return
        val turn = ++generation
        ui = ui.copy(busy = true, notice = "", retryRead = false)
        pending =
            lifecycleScope.launch {
                try {
                    val revision = writeMessageFlag(key, current, row, kind)
                    if (turn != generation || session != current) return@launch
                    if (revision != null) snapshot = revision
                    if (kind == "trash") {
                        snapshot = ""
                        actionsChanged = false
                        load(
                            previous,
                            ui.query,
                            ui.folder,
                            unreadOnly = ui.folderUnreadOnly,
                            force = true,
                        )
                        announce("Moved to Gmail Trash")
                    } else {
                        actionsChanged = true
                        ui =
                            if (kind == "read" || kind == "unread")
                                ui.afterRead(row.id, kind == "read", ui.filtersUnread(previous))
                                    .copy(busy = false)
                            else
                                ui.copy(
                                    detail = row.afterAction(kind),
                                    rows =
                                        ui.rows.map {
                                            if (it.id == row.id) it.afterAction(kind) else it
                                        },
                                    busy = false,
                                )
                        announce(
                            when (kind) {
                                "important" -> "Marked important"
                                "unimportant" -> "Removed importance"
                                "read" -> "Marked read"
                                else -> "Marked unread"
                            }
                        )
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (turn == generation && current == session) {
                        ui = ui.copy(busy = false, notice = actionError(e, false))
                        if ((e as? RelayError)?.status == 401) reopen()
                    }
                }
            }
    }

    private fun handleBack() {
        when {
            settingsOpen -> settingsOpen = false
            draftsOpen -> draftsOpen = false
            checking || session.isEmpty() -> moveTaskToBack(true)
            SystemClock.elapsedRealtime() >= expiry -> expired()
            openingTurn == generation && ui.busy -> {
                // Back during a detail fetch cancels just the open, not the folder.
                generation++
                pending?.cancel()
                ui = ui.copy(busy = false, loadingEdge = 0)
            }
            ui.screen == "detail" -> {
                if (actionsChanged || (ui.markingRead && ui.filtersUnread(previous))) {
                    actionsChanged = false
                    load(
                        previous,
                        ui.query,
                        ui.folder,
                        unreadOnly = ui.folderUnreadOnly,
                        start = ui.offset,
                        force = true,
                    )
                    return
                }
                generation++
                pending?.cancel()
                ui =
                    ui.copy(
                        screen = previous,
                        detail = null,
                        busy = false,
                        notice = "",
                        saved = false,
                    )
            }

            else -> {
                val destination = ui.backTarget
                if (destination == null) {
                    moveTaskToBack(true)
                    return
                }
                load(
                    destination.screen,
                    destination.query,
                    destination.folder,
                    unreadOnly = destination.unreadOnly,
                    start = destination.offset,
                    trail = ui.trail.dropLast(1),
                )
            }
        }
    }

    private fun action(kind: String, value: String) {
        if (kind == "back") {
            handleBack()
            return
        }
        if (session.isEmpty()) return
        if (SystemClock.elapsedRealtime() >= expiry) {
            expired()
            return
        }
        // Keep Back responsive. Serialize sibling fetches and explicit edits
        // behind the read so that an immediate Mark unread always wins.
        val writing = readSync
        if (
            writing?.isActive == true &&
                kind in
                    setOf(
                        "open",
                        "next",
                        "previous",
                        "save",
                        "read",
                        "unread",
                        "important",
                        "unimportant",
                        "trash",
                        "file",
                        "extend",
                    )
        ) {
            val turn = generation
            lifecycleScope.launch {
                writing.join()
                if (turn == generation) action(kind, value)
            }
            return
        }
        when (kind) {
            "retryRead" -> {
                val row = ui.detail ?: return
                if (
                    ui.retryRead &&
                        !ui.busy &&
                        !ui.markingRead &&
                        !row.read &&
                        row.id == value &&
                        previous != "saved"
                )
                    markOpenedRead(row, retry = true)
            }
            "drafts" -> if (!ui.busy) draftsOpen = true
            "new" -> if (!ui.busy || draftsOpen) composer = kind
            "reply",
            "replyAll",
            "forward",
            "trash",
            "read",
            "unread",
            "important",
            "unimportant" -> {
                val row = ui.detail ?: return
                if (ui.busy || previous == "saved" || value != row.id) return
                when (kind) {
                    "trash" -> deleting = true
                    "reply",
                    "replyAll",
                    "forward" -> composer = kind
                    else -> changeMessage(kind, row)
                }
            }
            "file" ->
                if (
                    !ui.busy &&
                        ui.screen != "saved" &&
                        (ui.screen != "detail" || previous != "saved")
                )
                    filingId = value
            "settings" -> settingsOpen = true
            "alerts" -> toggleAlerts()
            "lock" -> changeLock(!lockEnabled)
            "lockNow" -> if (lockEnabled) hide()
            "signOut" -> hide(signOut = true)
            "refresh" ->
                if (!ui.busy && ui.screen != "detail")
                    load(ui.screen, ui.query, ui.folder, manual = true)
            "extend" ->
                if (ui.screen != "detail" && ui.retryEdge == 0)
                    extend(value.toIntOrNull() ?: return)
            "positioned" -> if (ui.returnTo == value) ui = ui.copy(returnTo = "")
            "retryMore" ->
                if (!ui.busy && ui.screen != "detail") {
                    if (ui.staleWindow) load(ui.screen, ui.query, ui.folder, force = true)
                    else extend(ui.retryEdge)
                }
            "previous" -> step(-1)
            "next" -> step(1)
            "save" ->
                if (!ui.busy && ui.detail != null) {
                    if (ui.saved) confirmRemove = true else saveMessage(true)
                }
            "tab" -> if (value != ui.screen) load(value, trail = ui.trailTo(value))
            "query" -> if (value.length <= 120) load("search", term = value)
            "folder" ->
                load("folder", folderName = value, unreadOnly = false, trail = ui.trailTo("folder"))
            "folderFilter" ->
                if (ui.screen == "folder" && (value == "unread") != ui.folderUnreadOnly) {
                    load("folder", folderName = ui.folder, unreadOnly = value == "unread")
                }
            "open" -> openMessage(value)
            "copy" ->
                if (
                    value.isNotBlank() &&
                        (ui.detail?.code == value || ui.rows.any { it.code == value })
                ) {
                    val cm = getSystemService(ClipboardManager::class.java) ?: return
                    val label = "MailCraft " + java.util.UUID.randomUUID()
                    val clip = ClipData.newPlainText(label, value)
                    clip.description.extras =
                        PersistableBundle().apply {
                            putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
                        }
                    runCatching { cm.setPrimaryClip(clip) }
                        .onSuccess {
                            announce("Code copied", COPY_FAILURE)
                            Handler(Looper.getMainLooper())
                                .postDelayed(
                                    {
                                        runCatching {
                                            if (cm.primaryClipDescription?.label == label)
                                                cm.clearPrimaryClip()
                                        }
                                    },
                                    60000,
                                )
                        }
                        .onFailure { ui = ui.copy(notice = COPY_FAILURE) }
                }
        }
    }
}

@Composable
private fun SignIn(
    busy: Boolean,
    notice: String,
    locked: Boolean,
    remembered: Boolean,
    resume: () -> Unit,
    submit: (String, String) -> Unit,
    settings: () -> Unit,
) {
    var pass by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    val keyboard = LocalSoftwareKeyboardController.current
    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.safeDrawingPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(26.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "MailCraft++",
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.headlineLarge,
                )
                SettingsButton(settings)
            }
            Text("Private reader", style = MaterialTheme.typography.titleLarge)
            Text(BuildConfig.ORIGIN)
            if (remembered) {
                FilledTonalButton(
                    onClick = resume,
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(if (locked) "Use fingerprint or face" else "Retry connection")
                }
            }
            OutlinedTextField(
                pass,
                { pass = it },
                Modifier.fillMaxWidth(),
                enabled = !busy,
                singleLine = true,
                label = { Text("Owner password") },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            )
            OutlinedTextField(
                code,
                { code = it },
                Modifier.fillMaxWidth(),
                enabled = !busy,
                singleLine = true,
                label = { Text("Authenticator code if enabled") },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            )
            if (notice.isNotEmpty()) Text(notice, color = MaterialTheme.colorScheme.error)
            Button(
                onClick = {
                    keyboard?.hide()
                    submit(pass, code)
                    pass = ""
                    code = ""
                },
                enabled = !busy && pass.isNotBlank(),
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) {
                Text(if (busy) "Signing in…" else "Unlock")
            }
            Text(
                if (locked) "App lock is on. Leaving the app hides your mail."
                else "This phone stays signed in. Turn on App lock to lock when you leave.",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}
