// SPDX-FileCopyrightText: MailCraft contributors
// SPDX-License-Identifier: MIT OR Apache-2.0
package work.mailcraft.personal

import android.app.Activity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import org.json.JSONObject

@Composable
internal fun FilingDialog(
    id: String,
    token: String,
    key: PhoneKey,
    activity: Activity,
    dismiss: (Boolean) -> Unit,
    expired: () -> Unit,
) {
    val jobs = rememberCoroutineScope()
    var options by remember { mutableStateOf<JSONObject?>(null) }
    var preview by remember { mutableStateOf<JSONObject?>(null) }
    var approvedInput by remember { mutableStateOf<JSONObject?>(null) }
    var changed by remember { mutableStateOf(false) }
    var movedToInbox by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("") }
    var keep by remember { mutableStateOf(false) }
    var scope by remember { mutableStateOf("one") }
    var existing by remember { mutableStateOf(false) }
    var future by remember { mutableStateOf(false) }
    var phrase by remember { mutableStateOf("") }
    var expanded by remember { mutableStateOf(false) }
    val editing = id.isNotBlank() && !changed
    val filedFolder = options?.optString("Folder").orEmpty()
    val movingToInbox = editing && filedFolder.isNotEmpty()
    fun request(action: String, pattern: String = "") {
        if (busy) return
        val input =
            when (action) {
                "preview" ->
                    JSONObject()
                        .put("ID", id)
                        .put("Scope", if (movingToInbox) "one" else scope)
                        .put("Category", if (movingToInbox) "" else category)
                        .put("Phrase", if (movingToInbox) "" else phrase)
                        .put("Keep", if (movingToInbox) true else keep)
                        .put("Existing", !movingToInbox && existing && scope != "one")
                        .put("Future", !movingToInbox && future && scope != "one")
                "apply" -> {
                    val approved = approvedInput ?: return
                    val stamp = preview?.optString("Stamp").orEmpty()
                    if (stamp.isEmpty()) return
                    JSONObject(approved.toString()).put("Stamp", stamp)
                }
                "forget",
                "undo" -> {
                    val stamp = options?.optString("Stamp").orEmpty()
                    if (stamp.isEmpty()) return
                    JSONObject().put("ID", pattern).put("Stamp", stamp)
                }
                else -> JSONObject().put("ID", if (editing) id else "")
            }.put("Action", action)
        val returning = action == "apply" && movingToInbox
        busy = true
        notice = ""
        jobs.launch {
            try {
                val write = action != "preview" && action != "options"
                val signature = if (write) key.signFiling(activity, input.toString()) else null
                val result = withContext(Dispatchers.IO) { Relay.filing(token, input, signature) }
                when (action) {
                    "options" -> {
                        val folder = result.optString("Folder")
                        if (editing && folder.isNotEmpty()) {
                            category = ""
                            keep = true
                            scope = "one"
                            existing = false
                            future = false
                            phrase = ""
                            val previewInput =
                                JSONObject()
                                    .put("Action", "preview")
                                    .put("ID", id)
                                    .put("Scope", "one")
                                    .put("Category", "")
                                    .put("Phrase", "")
                                    .put("Keep", true)
                                    .put("Existing", false)
                                    .put("Future", false)
                            val previewResult =
                                withContext(Dispatchers.IO) {
                                    Relay.filing(token, previewInput, null)
                                }
                            options = result
                            approvedInput = previewInput
                            preview = previewResult
                        } else {
                            options = result
                            category = result.optJSONArray("Categories")?.optString(0).orEmpty()
                            keep = category.isEmpty()
                        }
                    }
                    "preview" -> {
                        approvedInput = input
                        preview = result
                    }
                    else -> {
                        changed = true
                        preview = null
                        approvedInput = null
                        if (returning) {
                            movedToInbox = true
                            notice = "Moved to Inbox."
                        } else {
                            options = null
                            notice =
                                when (action) {
                                    "undo" -> "Last batch undone."
                                    "forget" -> "Future match removed. Filed mail stays in place."
                                    else -> "Filing saved."
                                }
                            options =
                                withContext(Dispatchers.IO) {
                                    Relay.filing(token, JSONObject().put("Action", "options"))
                                }
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: UnlockDismissed) {
                notice = "Confirmation cancelled."
            } catch (e: RelayError) {
                preview = null
                approvedInput = null
                if (returning) options = null
                notice =
                    when (e.status) {
                        401 -> {
                            expired()
                            ""
                        }
                        409 -> {
                            options = null
                            if (action == "options" && editing)
                                "This message cannot be moved or filed here. Reload to retry."
                            else "Mail or rules changed. Reload and preview again."
                        }
                        422 -> "Check the sender or subject. Thread matching needs message IDs."
                        403 -> "Sign in again to confirm with this phone."
                        else -> "Filing unavailable. Try again shortly."
                    }
            } catch (_: Exception) {
                notice = "Connection interrupted. Check your folders before retrying."
            } finally {
                busy = false
            }
        }
    }
    LaunchedEffect(id) { request("options") }
    val result = preview
    val data = options
    val count = result?.optInt("Matches") ?: 0
    AlertDialog(
        onDismissRequest = { if (!busy) dismiss(changed) },
        title = { Text(if (movingToInbox || movedToInbox) "Move to Inbox" else "Learned Filing") },
        text = {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (notice.isNotEmpty()) Text(notice, color = MaterialTheme.colorScheme.primary)
                when {
                    busy -> LinearProgressIndicator(Modifier.fillMaxWidth())
                    movedToInbox -> {
                        Text(
                            "Only this message moved privately to Inbox. Rules, other mail and Gmail stay unchanged.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    data == null ->
                        TextButton(onClick = { request("options") }) { Text("Reload choices") }
                    result != null -> {
                        if (movingToInbox) {
                            Text(
                                "1 message: $filedFolder \u2192 Inbox",
                                style = MaterialTheme.typography.titleMedium,
                            )
                        } else {
                            val destination = if (keep) "Inbox" else category
                            Text(
                                if (count == 1) "1 Inbox match \u2192 $destination"
                                else "$count Inbox matches \u2192 $destination",
                                style = MaterialTheme.typography.titleMedium,
                            )
                            if (scope != "one" && future) Text("Remember for new arrivals")
                        }
                        val samples = result.optJSONArray("Examples")
                        for (i in 0 until (samples?.length() ?: 0)) {
                            val example = samples?.optJSONObject(i) ?: continue
                            HorizontalDivider()
                            Text(
                                example.optString("Subject"),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                example.optString("Sender"),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        if (movingToInbox) {
                            Text(
                                "Only this message moves privately to Inbox. Rules, other mail and Gmail stay unchanged.",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        } else {
                            if (count > 5) Text("Showing 5 of $count.")
                            if (count > 500) Text("Narrow this match to 500 messages or fewer.")
                        }
                    }
                    movingToInbox ->
                        TextButton(onClick = { request("options") }) { Text("Reload choices") }
                    editing -> {
                        Text(data.optString("Sender"), style = MaterialTheme.typography.labelLarge)
                        Text(
                            data.optString("Subject"),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text("Destination", style = MaterialTheme.typography.labelMedium)
                        Box {
                            OutlinedButton(onClick = { expanded = true }) {
                                Text(if (keep) "Keep in Inbox" else category)
                            }
                            DropdownMenu(
                                expanded = expanded,
                                onDismissRequest = { expanded = false },
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Keep in Inbox") },
                                    onClick = {
                                        keep = true
                                        expanded = false
                                    },
                                )
                                val names = data.optJSONArray("Categories")
                                for (i in 0 until (names?.length() ?: 0)) {
                                    val name = names?.optString(i) ?: continue
                                    DropdownMenuItem(
                                        text = { Text(name) },
                                        onClick = {
                                            category = name
                                            keep = false
                                            expanded = false
                                        },
                                    )
                                }
                            }
                        }
                        listOf(
                                "one" to "This message",
                                "thread" to "Thread",
                                "sender" to "Sender",
                                "similar" to "Sender + subject",
                            )
                            .chunked(2)
                            .forEach { pair ->
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    pair.forEach { (value, label) ->
                                        FilterChip(
                                            selected = scope == value,
                                            onClick = { scope = value },
                                            label = { Text(label) },
                                        )
                                    }
                                }
                            }
                        if (scope == "similar")
                            OutlinedTextField(
                                value = phrase,
                                onValueChange = { phrase = it.take(120) },
                                singleLine = true,
                                label = { Text("Subject contains") },
                            )
                        if (scope != "one") {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(existing, { existing = it })
                                Text("Include other Inbox matches")
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(future, { future = it })
                                Text("Remember for future mail")
                            }
                            if (future)
                                Text(
                                    "Runs with automatic filtering in the web app.",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                        }
                        Text(
                            "Only unfiled Inbox mail. Gmail stays unchanged. No AI credits for this preview.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    else -> {
                        if (data.optBoolean("Undo"))
                            OutlinedButton(onClick = { request("undo") }) {
                                Text("Undo last batch")
                            }
                        Text("Future matches", style = MaterialTheme.typography.titleSmall)
                        val patterns = data.optJSONArray("Patterns")
                        if (patterns == null || patterns.length() == 0)
                            Text("No saved matches yet.")
                        for (i in 0 until (patterns?.length() ?: 0)) {
                            val rule = patterns?.optJSONObject(i) ?: continue
                            val target = rule.getJSONObject("Target")
                            val destination =
                                if (target.getBoolean("Keep")) "Inbox" else target.getString("Name")
                            val sender = rule.optString("Sender")
                            val match =
                                when (rule.optString("Scope")) {
                                    "thread" -> "Thread with $sender"
                                    "similar" -> sender + " containing " + rule.optString("Phrase")
                                    else -> sender
                                }
                            Text("$match \u2192 $destination")
                            TextButton(onClick = { request("forget", rule.getString("ID")) }) {
                                Text("Forget")
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (!busy && editing && data != null) {
                if (result == null && !movingToInbox)
                    Button(
                        enabled = scope != "similar" || phrase.trim().length >= 3,
                        onClick = { request("preview") },
                    ) {
                        Text("Preview matches")
                    }
                else if (movingToInbox && result != null)
                    Button(enabled = count == 1, onClick = { request("apply") }) {
                        Text("Move to Inbox")
                    }
                else if (result != null)
                    Button(enabled = count in 1..500, onClick = { request("apply") }) {
                        Text("Apply to $count")
                    }
                else TextButton(onClick = { dismiss(changed) }) { Text("Done") }
            } else TextButton(enabled = !busy, onClick = { dismiss(changed) }) { Text("Done") }
        },
        dismissButton = {
            if (editing && !busy && data != null)
                TextButton(
                    onClick = {
                        if (result == null || movingToInbox) dismiss(changed) else preview = null
                    }
                ) {
                    Text(if (result == null || movingToInbox) "Cancel" else "Edit match")
                }
        },
    )
}
