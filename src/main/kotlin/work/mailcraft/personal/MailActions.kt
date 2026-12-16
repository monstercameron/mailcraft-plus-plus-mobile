// SPDX-FileCopyrightText: MailCraft contributors
// SPDX-License-Identifier: MIT OR Apache-2.0
package work.mailcraft.personal

import android.app.Activity
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import java.util.UUID
import kotlinx.coroutines.*
import org.json.JSONObject

@Composable
internal fun MessageStateActions(
    row: MailRow,
    palette: ReaderPalette,
    enabled: Boolean,
    action: (String, String) -> Unit,
) {
    AccessibleIconAction(
        if (row.important) LineGlyph.Starred else LineGlyph.Star,
        if (row.important) "Remove importance" else "Mark important",
        if (row.important) palette.urgentFg else palette.inkPrimary,
        enabled,
    ) {
        action(if (row.important) "unimportant" else "important", row.id)
    }
    AccessibleIconAction(
        if (row.read) LineGlyph.Envelope else LineGlyph.OpenEnvelope,
        if (row.read) "Mark unread" else "Mark read",
        palette.inkPrimary,
        enabled,
    ) {
        action(if (row.read) "unread" else "read", row.id)
    }
}

@Composable
internal fun MessageActions(
    row: MailRow,
    palette: ReaderPalette,
    enabled: Boolean,
    action: (String, String) -> Unit,
) {
    Surface(color = palette.bgPaper) {
        Column {
            Row(
                Modifier.fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 2.dp)
                    .heightIn(min = 48.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(
                    modifier = Modifier.semantics { contentDescription = "Reply" },
                    enabled = enabled,
                    onClick = { action("reply", row.id) },
                    colors =
                        ButtonDefaults.buttonColors(
                            containerColor = palette.accent,
                            contentColor = palette.accentOn,
                        ),
                    contentPadding = PaddingValues(horizontal = 16.dp),
                ) {
                    GlyphIcon(LineGlyph.Reply, LocalContentColor.current, 19.dp)
                    Spacer(Modifier.width(6.dp))
                    Text("Reply")
                }
                AccessibleIconAction(LineGlyph.ReplyAll, "Reply all", palette.inkPrimary, enabled) {
                    action("replyAll", row.id)
                }
                AccessibleIconAction(LineGlyph.Forward, "Forward", palette.inkPrimary, enabled) {
                    action("forward", row.id)
                }
                VerticalDivider(Modifier.height(22.dp), color = palette.borderStrong)
                AccessibleIconAction(
                    LineGlyph.Trash,
                    "Delete",
                    MaterialTheme.colorScheme.error,
                    enabled,
                ) {
                    action("trash", row.id)
                }
            }
            HorizontalDivider(thickness = 1.dp, color = palette.borderHairline)
        }
    }
}

internal fun MailRow.afterAction(kind: String) =
    MailRow(
        id,
        sender,
        email,
        subject,
        preview,
        body,
        summary,
        folder,
        date,
        when (kind) {
            "important" -> true
            "unimportant" -> false
            else -> important
        },
        when (kind) {
            "read" -> true
            "unread" -> false
            else -> read
        },
        due,
        code,
        excluded,
        categories,
        rich,
    )

internal suspend fun submitMailAction(
    activity: Activity,
    key: PhoneKey,
    token: String,
    input: JSONObject,
    bcc: String = "",
    attachments: List<OutboundFile> = emptyList(),
): JSONObject {
    withContext(Dispatchers.Default) { input.addExtras(bcc, attachments) }
    input
        .put("Nonce", UUID.randomUUID().toString().replace("-", ""))
        .put("At", System.currentTimeMillis() / 1000)
    val payload = withContext(Dispatchers.Default) { input.toString() }
    val proof = key.signMailAction(activity, payload)
    return withContext(Dispatchers.IO) { Relay.mailAction(token, input, proof) }
}

internal fun actionError(e: Exception, sending: Boolean): String {
    if (e is UnlockDismissed) return "Confirmation cancelled."
    return when ((e as? RelayError)?.status) {
        401,
        403 -> "Sign in again to use mail controls."
        404 -> "Message unavailable. Return to the list and refresh."
        409 ->
            if (sending) "Send status unknown. Check Gmail Sent before trying again."
            else "Gmail couldn’t confirm this message. Pull down to refresh the list."
        410 -> "The message is no longer in Gmail Inbox. Pull down to refresh the list."
        413 -> "Message is too large. Remove a file or shorten the text."
        422,
        400 -> "Check the recipient addresses and subject."
        428 ->
            if (sending) "Connect Gmail sending in the web app."
            else "Reconnect Gmail in the web app."
        429 -> "Too many requests. Please try again shortly."
        502 ->
            if (sending)
                "Gmail could not authorize sending. Check the connection in MailCraft on the web."
            else "Gmail could not confirm the change. Refresh to check."
        else ->
            if (sending) "Delivery uncertain. Check Gmail Sent before sending again."
            else "Could not confirm the change. Refresh to check."
    }
}

internal fun subjectFor(kind: String, source: String): String {
    val prefix =
        when (kind) {
            "new" -> return ""
            "forward" -> "Fwd:"
            else -> "Re:"
        }
    val clean = source.replace('\r', ' ').replace('\n', ' ').trim()
    return if (clean.startsWith(prefix, true)) clean else "$prefix $clean"
}

internal fun quotedMessage(row: MailRow, forward: Boolean): String {
    val source = row.body
    if (forward)
        return "---------- Forwarded message ----------\nFrom: " +
            row.email +
            "\nSubject: " +
            row.subject +
            "\n\n" +
            source
    return row.email + " wrote:\n" + source.lineSequence().joinToString("\n") { "> $it" }
}

@Composable
internal fun MailEditor(
    kind: String,
    row: MailRow?,
    token: String,
    key: PhoneKey,
    activity: Activity,
    draft: MailDraft? = null,
    lockedPicker: ((String) -> Unit)? = null,
    onDraftsChanged: () -> Unit = {},
    close: (Boolean) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val draftId = remember(draft?.id) { draft?.id?.takeIf { it.isNotBlank() } ?: newDraftId() }
    val effectiveKind =
        remember(kind, draftId) { draft?.kind?.takeIf { it in VALID_DRAFT_KINDS } ?: kind }
    val forward = effectiveKind == "forward"
    val replying = effectiveKind == "reply" || effectiveKind == "replyAll"
    val targetId =
        remember(row?.id, draftId) {
            draft?.replyToId?.ifEmpty { row?.id.orEmpty() } ?: row?.id.orEmpty()
        }
    val vault = remember(activity) { DeviceMail.get(activity.applicationContext) }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    val latestDraftsChanged by rememberUpdatedState(onDraftsChanged)
    fun notifyDraftsChanged() {
        mainHandler.post { latestDraftsChanged() }
    }
    val persister =
        remember(draftId) {
            DraftPersister(vault, draftId, initial = draft, enqueue = vault::enqueueDraftWork)
        }

    var from by remember(draftId) { mutableStateOf(draft?.from.orEmpty()) }
    var to by remember(draftId) { mutableStateOf(draft?.to.orEmpty()) }
    var cc by remember(draftId) { mutableStateOf(draft?.cc.orEmpty()) }
    var bcc by remember(draftId) { mutableStateOf(draft?.bcc.orEmpty()) }
    var showCc by
        remember(draftId) {
            mutableStateOf(effectiveKind == "replyAll" || draft?.cc?.isNotEmpty() == true)
        }
    var showBcc by remember(draftId) { mutableStateOf(draft?.bcc?.isNotEmpty() == true) }
    var subject by
        remember(draftId) {
            mutableStateOf(draft?.subject ?: subjectFor(effectiveKind, row?.subject.orEmpty()))
        }
    var body by
        remember(draftId) {
            mutableStateOf(
                draft?.body ?: (if (forward && row != null) quotedMessage(row, true) else "")
            )
        }
    val quotedOriginal =
        remember(draftId, row?.id) {
            draft?.quotedOriginal?.ifEmpty {
                if (replying && row != null && row.body.isNotEmpty()) quotedMessage(row, false)
                else ""
            }
                ?: if (replying && row != null && row.body.isNotEmpty()) quotedMessage(row, false)
                else ""
        }
    var include by
        remember(draftId) {
            mutableStateOf(draft?.includeOriginal ?: (replying && quotedOriginal.isNotEmpty()))
        }
    var attachments by remember(draftId) { mutableStateOf(draft?.attachments ?: emptyList()) }
    var attachmentsVersion by remember(draftId) { mutableIntStateOf(0) }
    var ready by remember(draftId) { mutableStateOf(false) }
    var busy by remember(draftId) { mutableStateOf(false) }
    var error by remember(draftId) { mutableStateOf("") }
    var draftError by remember(draftId) { mutableStateOf("") }
    var discard by remember(draftId) { mutableStateOf(false) }
    var confirmDiscardOnly by remember(draftId) { mutableStateOf(false) }
    var edited by remember(draftId) { mutableStateOf(false) }
    var savedInStore by remember(draftId) { mutableStateOf(draft != null) }
    var savingDraft by remember(draftId) { mutableStateOf(false) }
    var uncertain by remember(draftId) { mutableStateOf(false) }
    var attempt by remember(draftId) { mutableIntStateOf(0) }

    fun buildSnapshot(files: List<OutboundFile> = attachments) =
        MailDraft(
            id = draftId,
            kind = effectiveKind,
            replyToId = targetId,
            from = from,
            to = to,
            cc = cc,
            bcc = bcc,
            subject = subject,
            body = body,
            includeOriginal = include,
            quotedOriginal = quotedOriginal,
            attachments = files,
        )

    val overLimit =
        remember(
            effectiveKind,
            targetId,
            from,
            to,
            cc,
            bcc,
            subject,
            body,
            quotedOriginal,
            attachmentsVersion,
        ) {
            buildSnapshot().exceedsLimit()
        }
    var addingFile by remember(draftId) { mutableStateOf(false) }
    val hasRecipient = to.isNotBlank() || cc.isNotBlank() || bcc.isNotBlank()
    val hasContent = body.isNotBlank() || attachments.isNotEmpty()
    val recipientEnabled = !busy && (ready || draft != null || !replying)

    val title =
        when (effectiveKind) {
            "reply" -> "Reply"
            "replyAll" -> "Reply all"
            "forward" -> "Forward"
            else -> "New message"
        }

    fun dismiss() {
        if (!busy) {
            if (edited) discard = true else close(false)
        }
    }

    fun saveDraftAndClose(pick: ((String) -> Unit)? = null) {
        if (busy || overLimit) return
        val snap = buildSnapshot()
        if (snap.exceedsLimit()) {
            draftError = DRAFT_TOO_LARGE
            discard = false
            return
        }
        busy = true
        discard = false
        draftError = ""
        scope.launch {
            try {
                withContext(NonCancellable + Dispatchers.IO) { persister.saveNow(snap) }
                savedInStore = true
                notifyDraftsChanged()
                pick?.invoke(snap.id)
                close(false)
            } catch (e: CancellationException) {
                throw e
            } catch (_: DraftTooLargeException) {
                draftError = DRAFT_TOO_LARGE
            } catch (_: Exception) {
                draftError = "Could not save draft on this device."
            } finally {
                busy = false
            }
        }
    }

    fun discardAndClose() {
        if (busy) return
        busy = true
        discard = false
        confirmDiscardOnly = false
        draftError = ""
        scope.launch {
            try {
                withContext(NonCancellable + Dispatchers.IO) { persister.finalizeAndDelete() }
                notifyDraftsChanged()
                close(false)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                draftError = "Could not discard draft on this device."
            } finally {
                busy = false
            }
        }
    }

    LaunchedEffect(
        draftId,
        edited,
        from,
        to,
        cc,
        bcc,
        subject,
        body,
        include,
        quotedOriginal,
        attachmentsVersion,
        overLimit,
    ) {
        if (!edited || persister.isFinalized || overLimit) return@LaunchedEffect
        delay(700L)
        val snap = buildSnapshot()
        if (persister.isFinalized || snap.exceedsLimit()) {
            return@LaunchedEffect
        }
        savingDraft = true
        try {
            val (saved, changed) = withContext(Dispatchers.IO) { persister.saveIfChanged(snap) }
            if (saved != null) {
                savedInStore = true
                draftError = ""
                if (changed) notifyDraftsChanged()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: DraftTooLargeException) {
            draftError = DRAFT_TOO_LARGE
        } catch (_: Exception) {
            draftError = "Could not autosave draft on this device."
        } finally {
            savingDraft = false
        }
    }

    val latestFlush by rememberUpdatedState {
        if ((edited || savedInStore) && !persister.isFinalized) {
            val snap = buildSnapshot()
            if (!snap.exceedsLimit()) {
                persister.enqueueFlush(snap) { notifyDraftsChanged() }
            }
        }
    }
    DisposableEffect(activity, draftId) {
        val lifecycle = (activity as? LifecycleOwner)?.lifecycle
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                latestFlush()
            }
        }
        lifecycle?.addObserver(observer)
        onDispose {
            lifecycle?.removeObserver(observer)
            latestFlush()
        }
    }

    LaunchedEffect(draftId, attempt) {
        error = ""
        try {
            val response =
                withContext(Dispatchers.IO) {
                    Relay.mailAction(
                        token,
                        JSONObject().put("Action", "prepare").put("ID", targetId),
                    )
                }
            from = response.getString("From")
            if (draft == null && !edited) {
                if (replying && to.isEmpty()) to = response.getString("To")
                if (effectiveKind == "replyAll" && cc.isEmpty()) cc = response.getString("Cc")
            }
            ready = response.getBoolean("Ready")
            if (!ready) error = "Connect Gmail sending in MailCraft on the web."
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = actionError(e, false)
        }
    }

    fun send() {
        if (!ready || busy || addingFile || uncertain || overLimit) return
        val text =
            if (include && quotedOriginal.isNotEmpty()) body.trimEnd() + "\n\n" + quotedOriginal
            else body
        val input =
            JSONObject()
                .put("Action", effectiveKind)
                .put("ID", targetId)
                .put("From", from)
                .put("To", to.trim())
                .put("Cc", cc.trim())
                .put("Subject", subject)
                .put("Text", text)
        val snap = buildSnapshot()
        busy = true
        error = ""
        scope.launch {
            try {
                if ((edited || savedInStore) && !snap.exceedsLimit()) {
                    val (saved, changed) =
                        withContext(Dispatchers.IO) {
                            runCatching { persister.saveIfChanged(snap) }
                                .getOrDefault(null to false)
                        }
                    if (saved != null) {
                        savedInStore = true
                        if (changed) notifyDraftsChanged()
                    }
                }
                val response =
                    submitMailAction(
                        activity,
                        key,
                        token,
                        input,
                        bcc = bcc.trim(),
                        attachments = attachments,
                    )
                if (response.optString("status") != "sent") throw RelayError(504)
                withContext(NonCancellable + Dispatchers.IO) {
                    runCatching { persister.finalizeAndDelete() }
                }
                notifyDraftsChanged()
                close(true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = actionError(e, true)
                uncertain =
                    e !is UnlockDismissed &&
                        (e !is RelayError || e.status == 504 || e.status == 409)
            } finally {
                busy = false
            }
        }
    }

    Dialog(
        onDismissRequest = { dismiss() },
        properties =
            DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false),
    ) {
        Surface(
            Modifier.fillMaxSize().readerBackSwipe { dismiss() },
            color = MaterialTheme.colorScheme.surface,
        ) {
            Column(Modifier.safeDrawingPadding().imePadding()) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 6.dp, end = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AccessibleIconAction(
                        LineGlyph.Close,
                        "Close draft",
                        MaterialTheme.colorScheme.onSurface,
                        !busy,
                    ) {
                        dismiss()
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            title,
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (savingDraft || savedInStore) {
                            Text(
                                if (savingDraft) "Saving draft…" else "Draft saved",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    if (savedInStore && !busy) {
                        AccessibleIconAction(
                            LineGlyph.Trash,
                            "Discard draft",
                            MaterialTheme.colorScheme.error,
                            true,
                        ) {
                            confirmDiscardOnly = true
                        }
                    }
                    Button(
                        onClick = { send() },
                        enabled =
                            ready &&
                                !busy &&
                                !addingFile &&
                                !uncertain &&
                                !overLimit &&
                                hasRecipient &&
                                hasContent,
                    ) {
                        Text(if (busy) "Sending…" else "Send")
                    }
                }
                if (busy || (!ready && error.isEmpty()))
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                if (error.isNotBlank()) {
                    Text(
                        error,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                    if (!ready) TextButton(onClick = { attempt++ }) { Text("Retry") }
                }
                val visibleDraftError = if (overLimit) DRAFT_TOO_LARGE else draftError
                if (visibleDraftError.isNotBlank()) {
                    Text(
                        visibleDraftError,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
                    )
                }
                Column(
                    Modifier.fillMaxWidth()
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    if (from.isNotEmpty())
                        Text("From  $from", style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(
                        value = to,
                        onValueChange = {
                            to = it
                            edited = true
                        },
                        enabled = recipientEnabled,
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("To") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    )
                    if ((!showCc && cc.isEmpty()) || (!showBcc && bcc.isEmpty())) {
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (!showCc && cc.isEmpty()) {
                                TextButton(
                                    onClick = { showCc = true },
                                    enabled = recipientEnabled,
                                ) {
                                    Text("Add Cc")
                                }
                            }
                            if (!showBcc && bcc.isEmpty()) {
                                TextButton(
                                    onClick = { showBcc = true },
                                    enabled = recipientEnabled,
                                ) {
                                    Text("Add Bcc")
                                }
                            }
                        }
                    }
                    if (showCc || cc.isNotEmpty())
                        OutlinedTextField(
                            value = cc,
                            onValueChange = {
                                cc = it
                                edited = true
                            },
                            enabled = recipientEnabled,
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("Cc") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                        )
                    if (showBcc || bcc.isNotEmpty())
                        OutlinedTextField(
                            value = bcc,
                            onValueChange = {
                                bcc = it
                                edited = true
                            },
                            enabled = recipientEnabled,
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("Bcc") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                        )
                    OutlinedTextField(
                        value = subject,
                        onValueChange = {
                            subject = it
                            edited = true
                        },
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Subject") },
                        singleLine = true,
                    )
                    if (forward)
                        Text(
                            "Original files and images are omitted. Attach any files you want to forward.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    OutlinedTextField(
                        value = body,
                        onValueChange = {
                            body = it
                            edited = true
                        },
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Message") },
                        minLines = 5,
                        keyboardOptions =
                            KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    )
                    OutboundFiles(
                        files = attachments,
                        enabled = !busy,
                        onLoading = { addingFile = it },
                        pickAfterSave = lockedPicker?.let { pick -> { saveDraftAndClose(pick) } },
                        onChange = { nextFiles ->
                            val candidate = buildSnapshot(files = nextFiles)
                            if (nextFiles.size > attachments.size && candidate.exceedsLimit()) {
                                draftError = DRAFT_TOO_LARGE
                            } else {
                                draftError = ""
                                attachments = nextFiles
                                attachmentsVersion++
                                edited = true
                            }
                        },
                    )
                    if (replying && quotedOriginal.isNotEmpty()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                include,
                                {
                                    include = it
                                    edited = true
                                },
                                enabled = !busy,
                            )
                            Text("Include original text")
                        }
                        if (include)
                            Text(
                                quotedOriginal,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                    }
                }
            }
        }
    }
    if (discard)
        AlertDialog(
            onDismissRequest = { discard = false },
            title = { Text("Save draft?") },
            text = {
                Text("Save your encrypted draft on this device to finish later, or discard it.")
            },
            confirmButton = {
                TextButton(onClick = { discardAndClose() }) {
                    Text("Discard", color = MaterialTheme.colorScheme.error)
                }
                TextButton(enabled = !overLimit, onClick = { saveDraftAndClose() }) {
                    Text("Save draft")
                }
            },
            dismissButton = { TextButton(onClick = { discard = false }) { Text("Keep editing") } },
        )
    if (confirmDiscardOnly)
        AlertDialog(
            onDismissRequest = { confirmDiscardOnly = false },
            title = { Text("Discard draft?") },
            text = { Text("This encrypted draft will be removed from this device.") },
            confirmButton = {
                TextButton(onClick = { discardAndClose() }) {
                    Text("Discard", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDiscardOnly = false }) { Text("Keep editing") }
            },
        )
}
