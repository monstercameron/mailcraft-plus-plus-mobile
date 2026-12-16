// SPDX-FileCopyrightText: MailCraft contributors
// SPDX-License-Identifier: MIT OR Apache-2.0
package work.mailcraft.personal

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import android.text.format.Formatter
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject

internal const val MAX_FILE_BYTES = 5 * 1024 * 1024
internal const val MAX_FILE_COUNT = 5

internal class OutboundFile(val name: String, val type: String, val data: ByteArray)

internal fun JSONObject.addExtras(bcc: String, files: List<OutboundFile>) {
    if (bcc.isNotBlank()) put("Bcc", bcc.trim())
    if (files.isEmpty()) return
    require(files.size <= MAX_FILE_COUNT && files.sumOf { it.data.size.toLong() } <= MAX_FILE_BYTES)
    val parts = JSONArray()
    for (file in files) {
        parts.put(
            JSONObject()
                .put("Name", file.name)
                .put("Type", file.type)
                .put("Data", Base64.encodeToString(file.data, Base64.NO_WRAP))
        )
    }
    put("Attachments", parts)
}

internal fun ContentResolver.pickFile(uri: Uri, remaining: Int): OutboundFile {
    require(uri.scheme == ContentResolver.SCHEME_CONTENT)
    val name =
        query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
            ?.trim()
            .orEmpty()
            .ifBlank { "attachment" }
    require(
        name != "." &&
            name != ".." &&
            name.toByteArray().size <= 180 &&
            name.none {
                it.category == CharCategory.FORMAT || it.isISOControl() || it == '/' || it == '\\'
            }
    )
    val type =
        getType(uri)?.takeIf { it.matches(Regex("[A-Za-z0-9.+_-]{1,50}/[A-Za-z0-9.+_-]{1,80}")) }
            ?: "application/octet-stream"
    val data = checkNotNull(openInputStream(uri)).use { it.readNBytes(remaining + 1) }
    require(data.isNotEmpty() && data.size <= remaining)
    return OutboundFile(name, type, data)
}

@Composable
internal fun OutboundFiles(
    files: List<OutboundFile>,
    enabled: Boolean,
    onLoading: (Boolean) -> Unit,
    pickAfterSave: (() -> Unit)?,
    onChange: (List<OutboundFile>) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val remaining = MAX_FILE_BYTES - files.sumOf { it.data.size }
    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null && enabled && !loading) {
                onLoading(true)
                loading = true
                error = ""
                scope.launch {
                    try {
                        val next =
                            withContext(Dispatchers.IO) {
                                context.contentResolver.pickFile(uri, remaining)
                            }
                        onChange(files + next)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        error = "Couldn’t add file. Check its name, access and size (5 MB total)."
                    } finally {
                        loading = false
                        onLoading(false)
                    }
                }
            }
        }
    Column(Modifier.fillMaxWidth()) {
        files.forEachIndexed { index, file ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(file.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        Formatter.formatShortFileSize(context, file.data.size.toLong()),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                TextButton(
                    enabled = enabled && !loading,
                    onClick = {
                        error = ""
                        onChange(files.filterIndexed { i, _ -> i != index })
                    },
                ) {
                    Text("Remove")
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(
                enabled = enabled && !loading && files.size < MAX_FILE_COUNT && remaining > 0,
                onClick = pickAfterSave ?: { picker.launch(arrayOf("*/*")) },
            ) {
                Text(if (loading) "Adding…" else "Attach file")
            }
            Spacer(Modifier.width(8.dp))
            Text("5 files · 5 MB total", style = MaterialTheme.typography.bodySmall)
        }
        if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
    }
}
