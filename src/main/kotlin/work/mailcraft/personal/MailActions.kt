// SPDX-FileCopyrightText: MailCraft contributors
// SPDX-License-Identifier: MIT OR Apache-2.0
package work.mailcraft.personal

import android.app.Activity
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
): JSONObject {
    input
        .put("Nonce", UUID.randomUUID().toString().replace("-", ""))
        .put("At", System.currentTimeMillis() / 1000)
    val proof = key.signMailAction(activity, input.toString())
    return withContext(Dispatchers.IO) { Relay.mailAction(token, input, proof) }
}

internal fun actionError(e: Exception, sending: Boolean): String {
    if (e is UnlockDismissed) return "Confirmation cancelled."
    return when ((e as? RelayError)?.status) {
        401,
        403 -> "Sign in again to use mail controls."
        404 -> "Message unavailable. Return to the list and refresh."
        409 -> "This action expired or was already received. Refresh to check the result."
        413 -> "Message is too long. Shorten the text and try again."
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
    close: (Boolean) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val forward = kind == "forward"
    val replying = kind == "reply" || kind == "replyAll"
    var from by remember { mutableStateOf("") }
    var to by remember { mutableStateOf("") }
    var showCc by remember { mutableStateOf(kind == "replyAll") }
    var cc by remember { mutableStateOf("") }
    var subject by remember { mutableStateOf(subjectFor(kind, row?.subject.orEmpty())) }
    var body by remember {
        mutableStateOf(if (forward && row != null) quotedMessage(row, true) else "")
    }
    var include by remember { mutableStateOf(replying && row?.body?.isNotBlank() == true) }
    var ready by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var discard by remember { mutableStateOf(false) }
    var edited by remember { mutableStateOf(false) }
    var uncertain by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    val title =
        when (kind) {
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
    LaunchedEffect(attempt) {
        error = ""
        try {
            val response =
                withContext(Dispatchers.IO) {
                    Relay.mailAction(
                        token,
                        JSONObject().put("Action", "prepare").put("ID", row?.id.orEmpty()),
                    )
                }
            from = response.getString("From")
            if (replying) to = response.getString("To")
            if (kind == "replyAll") cc = response.getString("Cc")
            ready = response.getBoolean("Ready")
            if (!ready) error = "Connect Gmail sending in MailCraft on the web."
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = actionError(e, false)
        }
    }
    fun send() {
        if (!ready || busy || uncertain) return
        val text =
            if (include && row != null) body.trimEnd() + "\n\n" + quotedMessage(row, false)
            else body
        val input =
            JSONObject()
                .put("Action", kind)
                .put("ID", row?.id.orEmpty())
                .put("From", from)
                .put("To", to.trim())
                .put("Cc", cc.trim())
                .put("Subject", subject)
                .put("Text", text)
        busy = true
        error = ""
        scope.launch {
            try {
                val response = submitMailAction(activity, key, token, input)
                if (response.optString("status") != "sent") throw RelayError(504)
                close(true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = actionError(e, true)
                uncertain = e !is UnlockDismissed && (e !is RelayError || e.status == 504)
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
                    Text(
                        title,
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Button(
                        onClick = { send() },
                        enabled =
                            ready && !busy && !uncertain && to.isNotBlank() && body.isNotBlank(),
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
                        enabled = ready && !busy,
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("To") },
                        trailingIcon =
                            if (!showCc && cc.isEmpty()) {
                                {
                                    TextButton(
                                        onClick = { showCc = true },
                                        enabled = ready && !busy,
                                    ) {
                                        Text("Add Cc")
                                    }
                                }
                            } else null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    )
                    if (showCc || cc.isNotEmpty())
                        OutlinedTextField(
                            value = cc,
                            onValueChange = {
                                cc = it
                                edited = true
                            },
                            enabled = ready && !busy,
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("Cc") },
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
                            "Forwarding visible text only. Attachments and images are omitted.",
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
                    if (replying && row != null && row.body.isNotEmpty()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(include, { include = it }, enabled = !busy)
                            Text("Include original text")
                        }
                        if (include)
                            Text(
                                quotedMessage(row, false),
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
            title = { Text("Discard draft?") },
            text = { Text("Your unsent changes will be lost.") },
            confirmButton = { TextButton(onClick = { close(false) }) { Text("Discard") } },
            dismissButton = { TextButton(onClick = { discard = false }) { Text("Keep editing") } },
        )
}
