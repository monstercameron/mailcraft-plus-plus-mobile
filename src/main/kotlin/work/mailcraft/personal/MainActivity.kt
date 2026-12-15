// SPDX-FileCopyrightText: MailCraft contributors
// SPDX-License-Identifier: MIT OR Apache-2.0
package work.mailcraft.personal

import android.Manifest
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
    private var next = 0
    private var previous = "inbox"
    private var generation = 0L
    private var lockedEpoch by mutableStateOf(0)
    private var pending: Job? = null
    private var expiry = 0L
    private var watcher: Job? = null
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
                Box(Modifier.fillMaxSize()) {
                    val covered = settingsOpen && !checking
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
                        } else {
                            BackHandler(enabled = !covered) { action("back", "") }
                            ReaderViews(ui.copy(lockEnabled = lockEnabled), ::action)
                        }
                    }
                    BackHandler(enabled = covered) { settingsOpen = false }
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
                                onBack = { settingsOpen = false },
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
                            !ui.busy &&
                            !settingsOpen &&
                            ui.screen != "detail" &&
                            snapshot.isNotEmpty() &&
                            updated != snapshot
                    ) {
                        // Do not throw away the user's position in a long list.
                        if (ui.rows.size <= 30) load(ui.screen, ui.query, ui.folder)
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

    override fun onResume() {
        super.onResume()
        if (entered) return
        entered = true
        lockEnabled = PhoneKey.lockEnabled(this)
        canResume = PhoneKey.remembered(this)
        when {
            session.isNotEmpty() || canResume -> reopen()
            else -> checking = false
        }
    }

    // Suspend the foreground timer for both modes. A disabled app lock keeps
    // the current view but does not reveal it until the relay validates access.
    override fun onStop() {
        entered = false
        dismissAnnouncement()
        authentication?.cancel()
        watcher?.cancel()
        changingLock = false
        checking = true
        appearanceDialog = false
        if (lockEnabled || session.isEmpty()) hide()
        super.onStop()
    }

    private fun hide(signOut: Boolean = false, notice: String = "") {
        dismissAnnouncement()
        watcher?.cancel()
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
        next = 0
        lockedEpoch++
        ui = ReaderState(notice = notice)
        if (signOut) PhoneKey.forget(this)
        canResume = PhoneKey.remembered(this)
        checking = !entered
        val app = applicationContext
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
        canResume = PhoneKey.remembered(this)
        checking = false
        expiry = readerTokenDeadline(SystemClock.elapsedRealtime())
        if (preserve && ui.busy) {
            pending?.cancel()
            ui = ui.copy(busy = false)
        }
        if (!preserve) load("inbox")
        else if (ui.screen != "detail" && ui.rows.size <= 30 && !settingsOpen)
            load(ui.screen, ui.query, ui.folder)
        watch(token)
    }

    private fun reopen() {
        if (!entered || authentication?.isActive == true) return
        checking = true
        val old = session
        authentication =
            lifecycleScope.launch {
                try {
                    if (old.isNotEmpty() && SystemClock.elapsedRealtime() < expiry) {
                        // The relay may reach its token deadline before the phone.
                        // Try a fresh device proof before asking for credentials.
                        val valid =
                            try {
                                withContext(Dispatchers.IO) { Relay.status(old) }
                                true
                            } catch (e: RelayError) {
                                if (e.status != 401) throw e else false
                            }
                        if (valid) {
                            checking = false
                            if (
                                !ui.busy &&
                                    ui.screen != "detail" &&
                                    ui.rows.size <= 30 &&
                                    !settingsOpen
                            )
                                load(ui.screen, ui.query, ui.folder)
                            watch(old)
                            return@launch
                        }
                    }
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
        if (!lockEnabled && phone != null) reopen() else hide()
    }

    private fun load(
        screen: String,
        term: String = "",
        folderName: String = "",
        id: String = "",
        more: Boolean = false,
        manual: Boolean = false,
        unreadOnly: Boolean =
            screen == "folder" &&
                ui.screen == "folder" &&
                ui.folder == folderName &&
                ui.folderUnreadOnly,
    ) {
        val current = session
        if (current.isEmpty()) return
        val turn = ++generation
        pending?.cancel()
        val anchor = if (more || id.isNotEmpty()) snapshot else ""
        val offset = if (more) next else 0
        val existing = ui
        ui =
            when {
                id.isNotEmpty() ||
                    more ||
                    (existing.screen == screen &&
                        existing.query == term &&
                        existing.folder == folderName &&
                        existing.folderUnreadOnly == unreadOnly) ->
                    existing.copy(busy = true, refreshing = manual, notice = "")
                else ->
                    ReaderState(
                        screen = screen,
                        query = term,
                        folder = folderName,
                        folderUnreadOnly = unreadOnly,
                        busy = true,
                    )
            }
        pending =
            lifecycleScope.launch {
                try {
                    if (screen == "search" && term.isNotEmpty() && !more) delay(320)
                    val scan =
                        if (manual)
                            withContext(Dispatchers.IO) {
                                try {
                                    Relay.refresh(current)
                                } catch (error: RelayError) {
                                    if (error.status != 404) throw error
                                    "paused"
                                }
                            }
                        else null
                    var restarted = false
                    val page =
                        withContext(Dispatchers.IO) {
                            try {
                                Relay.page(
                                    current,
                                    screen,
                                    term,
                                    folderName,
                                    id,
                                    anchor,
                                    offset,
                                    unreadOnly,
                                )
                            } catch (error: RelayError) {
                                if (error.status != 409 || id.isNotEmpty()) throw error
                                // Never append a new revision to older pages.
                                restarted = more
                                Relay.page(
                                    current,
                                    screen,
                                    term,
                                    folderName,
                                    unreadOnly = unreadOnly,
                                )
                            }
                        }
                    if (turn != generation || current != session) return@launch
                    if (id.isNotEmpty()) {
                        val detail =
                            page.rows.singleOrNull()?.takeIf { it.id == id }
                                ?: throw RelayError(502)
                        previous = existing.screen
                        ui =
                            existing.copy(
                                screen = "detail",
                                detail = detail,
                                busy = false,
                                notice = "",
                            )
                    } else {
                        if (screen == "inbox" && !more && MailAlerts.enabled(this@MainActivity)) {
                            lifecycleScope.launch {
                                runCatching {
                                    withContext(Dispatchers.IO) {
                                        MailAlerts.checkMail(applicationContext, true)
                                    }
                                }
                                if (current == session)
                                    ui = ui.copy(alerts = MailAlerts.enabled(applicationContext))
                            }
                        }
                        // Reuse full counts only while viewing the same relay snapshot.
                        val folders =
                            if (
                                screen == "folder" &&
                                    page.snapshot == snapshot &&
                                    (existing.screen == "folder" || existing.screen == "folders")
                            )
                                existing.folders
                            else page.folders
                        snapshot = page.snapshot
                        next = page.next
                        val shown =
                            if (screen == "codes") page.rows.filter { it.code.isNotBlank() }
                            else page.rows
                        val window =
                            if (more && !restarted) (existing.rows + shown).takeLast(120) else shown
                        ui =
                            ui.copy(rows = window, folders = folders, busy = false, more = next > 0)
                        if (restarted) announce("Mail changed. Showing the newest messages.")
                        when (scan) {
                            "paused" ->
                                ui = ui.copy(notice = "Gmail sync is paused. Showing saved mail.")
                            "pending" -> announce("Gmail is still syncing")
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (turn != generation || current != session) return@launch
                    when ((e as? RelayError)?.status) {
                        401,
                        403 -> if (!changingLock) expired()
                        400 ->
                            if (unreadOnly) {
                                ui =
                                    ui.copy(
                                        busy = false,
                                        more = false,
                                        notice = "Update the relay to use Unread in folders.",
                                    )
                            } else
                                ui =
                                    ui.copy(
                                        busy = false,
                                        notice = "Could not read the relay. Please refresh.",
                                    )
                        404,
                        409 -> {
                            snapshot = ""
                            next = 0
                            if (id.isNotEmpty()) {
                                load(existing.screen, existing.query, existing.folder)
                                announce("Mailbox changed. List refreshed.")
                            } else {
                                ui =
                                    ui.copy(
                                        busy = false,
                                        more = false,
                                        notice =
                                            "Mailbox changed or unavailable. Pull down to retry.",
                                    )
                            }
                        }
                        else ->
                            ui =
                                ui.copy(
                                    busy = false,
                                    notice = "Could not read the relay. Please refresh.",
                                )
                    }
                }
            }
    }

    private fun action(kind: String, value: String) {
        if (session.isEmpty()) return
        if (SystemClock.elapsedRealtime() >= expiry) {
            expired()
            return
        }
        when (kind) {
            "settings" -> settingsOpen = true
            "alerts" -> toggleAlerts()
            "lock" -> changeLock(!lockEnabled)
            "lockNow" -> if (lockEnabled) hide()
            "signOut" -> hide(signOut = true)
            "refresh" ->
                if (!ui.busy && ui.screen != "detail")
                    load(ui.screen, ui.query, ui.folder, manual = true)
            "more" -> if (!ui.busy && ui.more) load(ui.screen, ui.query, ui.folder, more = true)
            "tab" -> load(value)
            "query" -> if (value.length <= 120) load("search", term = value)
            "folder" -> load("folder", folderName = value, unreadOnly = false)
            "folderFilter" ->
                if (ui.screen == "folder" && (value == "unread") != ui.folderUnreadOnly) {
                    load("folder", folderName = ui.folder, unreadOnly = value == "unread")
                }
            "open" -> if (!ui.busy) load("detail", id = value)
            "back" ->
                when (ui.screen) {
                    "detail" -> ui = ui.copy(screen = previous, detail = null, notice = "")
                    "folder" -> load("folders")
                    "inbox" -> moveTaskToBack(true)
                    else -> load("inbox")
                }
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
