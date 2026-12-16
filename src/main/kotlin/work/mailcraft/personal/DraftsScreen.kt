// SPDX-FileCopyrightText: MailCraft contributors
// SPDX-License-Identifier: MIT OR Apache-2.0
package work.mailcraft.personal

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun DraftsScreen(
    vault: DeviceMail? = null,
    refreshKey: Int = 0,
    onOpen: (MailDraft) -> Unit,
    onBack: () -> Unit,
    onNew: (() -> Unit)? = null,
    onDraftsChanged: () -> Unit = {},
) {
    val palette = paletteFor(LocalAppearance.current.isDark())
    Surface(
        Modifier.fillMaxSize().readerBackSwipe(onBack).semantics { paneTitle = "Drafts" },
        color = palette.bgPaper,
    ) {
        Box(Modifier.safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 560.dp).fillMaxSize()) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 4.dp, end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AccessibleIconAction(
                        LineGlyph.Back,
                        "Back",
                        palette.inkPrimary,
                        onClick = onBack,
                    )
                    Column(Modifier.weight(1f).padding(end = 6.dp)) {
                        Text(
                            "Drafts",
                            Modifier.semantics { heading() },
                            style = MaterialTheme.typography.titleMedium,
                            color = palette.inkPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            "Encrypted on this phone",
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
                            color = palette.inkMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (onNew != null) {
                        AccessibleIconAction(
                            LineGlyph.Write,
                            "New message",
                            palette.accent,
                            onClick = onNew,
                        )
                    }
                }
                HorizontalDivider(thickness = 1.dp, color = palette.borderHairline)
                DraftsContent(
                    palette = palette,
                    vault = vault,
                    refreshKey = refreshKey,
                    onOpen = onOpen,
                    onBack = onBack,
                    onNew = onNew,
                    onDraftsChanged = onDraftsChanged,
                )
            }
        }
    }
}

@Composable
internal fun DraftsContent(
    palette: ReaderPalette,
    vault: DeviceMail? = null,
    refreshKey: Int = 0,
    onOpen: (MailDraft) -> Unit,
    onBack: () -> Unit,
    onNew: (() -> Unit)? = null,
    onDraftsChanged: () -> Unit = {},
) {
    val context = LocalContext.current
    val store = vault ?: remember(context) { DeviceMail.get(context.applicationContext) }
    val scope = rememberCoroutineScope()
    var localReload by remember { mutableIntStateOf(0) }
    var drafts by remember { mutableStateOf<List<DraftSummary>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var openingId by remember { mutableStateOf<String?>(null) }
    var pendingDiscard by remember { mutableStateOf<DraftSummary?>(null) }
    var error by remember { mutableStateOf("") }

    val nowSeconds by
        produceState(System.currentTimeMillis() / 1000L) {
            while (true) {
                delay(30_000)
                value = System.currentTimeMillis() / 1000L
            }
        }

    LaunchedEffect(store, refreshKey, localReload) {
        loading = true
        error = ""
        try {
            drafts = withContext(Dispatchers.IO) { store.listDrafts() }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            error = "Could not unlock saved drafts on this device."
        } finally {
            loading = false
        }
    }

    fun openDraft(summary: DraftSummary) {
        if (openingId != null) return
        openingId = summary.id
        error = ""
        scope.launch {
            try {
                val loaded = withContext(Dispatchers.IO) { store.draft(summary.id) }
                if (loaded != null) {
                    onOpen(loaded)
                } else {
                    localReload++
                    onDraftsChanged()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                error = "Could not open this draft."
            } finally {
                openingId = null
            }
        }
    }

    fun confirmDiscard(summary: DraftSummary) {
        pendingDiscard = null
        error = ""
        scope.launch {
            try {
                withContext(Dispatchers.IO) { store.deleteDraft(summary.id) }
                drafts = drafts.filterNot { it.id == summary.id }
                onDraftsChanged()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                error = "Could not discard draft."
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        if (loading || openingId != null) {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth().height(2.dp),
                color = palette.accent,
                trackColor = palette.borderHairline,
            )
        }
        if (error.isNotBlank()) NoticeBanner(error, palette)
        if (!loading && drafts.isEmpty()) {
            EmptyListState(
                title = "No drafts",
                subtitle = "Unsent messages you edit are saved encrypted on this device.",
                palette = palette,
                actionLabel = if (onNew != null) "New message" else "Back to folders",
                onAction = { if (onNew != null) onNew() else onBack() },
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 20.dp),
            ) {
                items(items = drafts, key = { it.id }) { item ->
                    DraftListRow(
                        draft = item,
                        nowSeconds = nowSeconds,
                        enabled = openingId == null,
                        palette = palette,
                        onOpen = { openDraft(item) },
                        onDiscard = { pendingDiscard = item },
                    )
                }
            }
        }
    }

    pendingDiscard?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDiscard = null },
            title = { Text("Discard draft?") },
            text = { Text("This encrypted draft will be removed from this device.") },
            confirmButton = {
                TextButton(onClick = { confirmDiscard(target) }) {
                    Text("Discard", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { pendingDiscard = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun DraftListRow(
    draft: DraftSummary,
    nowSeconds: Long,
    enabled: Boolean,
    palette: ReaderPalette,
    onOpen: () -> Unit,
    onDiscard: () -> Unit,
) {
    val recipients = draft.displayRecipients()
    val subject = draft.subject.ifBlank { "(No subject)" }
    val age = formatAge(draft.updatedAt / 1000L, nowSeconds)
    val attachmentText = draft.attachmentLabel()
    val rowDescription =
        listOf(draft.kindLabel(), recipients, subject, attachmentText, age)
            .filter { it.isNotBlank() }
            .joinToString(", ")

    Row(
        modifier =
            Modifier.fillMaxWidth()
                .sizeIn(minHeight = 64.dp)
                .background(palette.bgSurface)
                .clickable(enabled = enabled, role = Role.Button, onClick = onOpen)
                .padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(
            modifier =
                Modifier.weight(1f).semantics(mergeDescendants = true) {
                    contentDescription = rowDescription
                },
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = draft.kindLabel(),
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.accent,
                    modifier =
                        Modifier.background(palette.bgChip, RoundedCornerShape(4.dp))
                            .padding(horizontal = 5.dp, vertical = 2.dp),
                )
                Text(
                    text = recipients,
                    style =
                        MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    color = palette.inkPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = age,
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.inkMuted,
                    maxLines = 1,
                )
            }
            Text(
                text = subject,
                style = MaterialTheme.typography.titleSmall,
                color = palette.inkPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (draft.preview.isNotBlank()) {
                Text(
                    text = draft.preview,
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.inkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (attachmentText.isNotBlank()) {
                Text(
                    text = attachmentText,
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.inkSecondary,
                    maxLines = 1,
                )
            }
        }
        AccessibleIconAction(
            glyph = LineGlyph.Trash,
            contentDescription = "Discard draft $subject",
            tint = MaterialTheme.colorScheme.error,
            enabled = enabled,
            onClick = onDiscard,
        )
    }
    HorizontalDivider(thickness = 1.dp, color = palette.borderHairline)
}
