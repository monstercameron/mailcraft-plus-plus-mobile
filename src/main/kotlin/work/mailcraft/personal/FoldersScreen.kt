// SPDX-FileCopyrightText: MailCraft contributors
// SPDX-License-Identifier: MIT OR Apache-2.0

package work.mailcraft.personal

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

@Composable
internal fun FoldersContent(
    state: ReaderState,
    palette: ReaderPalette,
    action: (String, String) -> Unit,
) {
    if (state.busy && state.folders.isEmpty()) PendingRows()
    else
        LazyColumn(
            state = rememberReaderList(state),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 20.dp),
        ) {
            item(key = "folders_head") { ListSectionTitle(title = "SHORTCUTS", palette = palette) }

            item(key = "all_mail") {
                PlainListRow(
                    LineGlyph.Inbox,
                    palette.accent,
                    "All Mail",
                    "Inbox and filed mail, newest first",
                    null,
                    true,
                    palette,
                ) {
                    action("tab", "all")
                }
            }

            item(key = "drafts") {
                PlainListRow(
                    LineGlyph.Write,
                    palette.accent,
                    "Drafts",
                    "Unsent mail on this device",
                    null,
                    true,
                    palette,
                ) {
                    action("drafts", "")
                }
            }
            item(key = "learned") {
                PlainListRow(
                    LineGlyph.Star,
                    palette.accent,
                    "Learned Filing",
                    "Manage or undo matches",
                    null,
                    true,
                    palette,
                ) {
                    action("file", "")
                }
            }
            item(key = "saved_device") {
                PlainListRow(
                    LineGlyph.Lock,
                    palette.accent,
                    "Saved on device",
                    "Encrypted on this phone",
                    null,
                    true,
                    palette,
                ) {
                    action("tab", "saved")
                }
            }
            item(key = "private_folders") {
                ListSectionTitle(title = "PRIVATE FOLDERS", palette = palette)
            }
            if (state.folders.isEmpty()) {
                item(key = "folders_empty") {
                    EmptyListState(
                        title = "No folders available",
                        subtitle = "Pull down to sync your private MailCraft folders.",
                        palette = palette,
                        actionLabel = if (!state.busy) "Refresh" else null,
                        onAction = { action("refresh", "") },
                    )
                }
            } else {
                itemsIndexed(
                    items = state.folders,
                    key = { idx, folder -> "fld_${idx}_${folder.name}" },
                ) { _, folder ->
                    PlainListRow(
                        glyph =
                            if (folder.name.equals("inbox", true)) LineGlyph.Inbox
                            else LineGlyph.Folder,
                        glyphTint = palette.accent,
                        title = folder.name,
                        subtitle = folder.counts?.label,
                        trailingText = null,
                        showChevron = true,
                        palette = palette,
                        onClick = { action("folder", folder.name) },
                    )
                }
            }
        }
}

@Composable
internal fun FolderMessagesContent(
    state: ReaderState,
    palette: ReaderPalette,
    nowSeconds: Long,
    today: CalendarDay,
    action: (String, String) -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        if (state.screen == "folder") {
            val shape = RoundedCornerShape(999.dp)
            Row(
                Modifier.fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp)
                    .selectableGroup()
                    .background(palette.bgSurfaceSubtle, shape)
                    .border(1.dp, palette.borderHairline, shape)
                    .padding(3.dp)
            ) {
                FilterSegmentPill(
                    "All",
                    !state.folderUnreadOnly,
                    palette,
                    Role.RadioButton,
                    Modifier.weight(1f),
                ) {
                    action("folderFilter", "all")
                }
                FilterSegmentPill(
                    "Unread",
                    state.folderUnreadOnly,
                    palette,
                    Role.RadioButton,
                    Modifier.weight(1f),
                ) {
                    action("folderFilter", "unread")
                }
            }
        }
        if (state.busy && state.rows.isEmpty()) PendingRows()
        else
            LazyColumn(
                state = rememberReaderList(state, action),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 16.dp),
            ) {
                if (state.rows.isEmpty()) {
                    item(key = "folder_empty") {
                        if (state.screen == "saved") {
                            EmptyListState(
                                "No saved messages",
                                "Open a message and tap Save to device to keep a copy here.",
                                palette,
                                "Back to folders",
                            ) {
                                action("back", "")
                            }
                        } else if (state.folderUnreadOnly) {
                            EmptyListState(
                                title =
                                    if (state.notice.isEmpty() || state.refreshing)
                                        "No unread messages"
                                    else "Unread messages unavailable",
                                subtitle = "Choose All to see every message in this folder.",
                                palette = palette,
                                actionLabel = "Show all messages",
                                onAction = { action("folderFilter", "all") },
                            )
                        } else
                            EmptyListState(
                                title =
                                    if (state.screen == "all") "No synced mail"
                                    else "No messages in ${state.folder.ifBlank { "this folder" }}",
                                subtitle =
                                    if (state.screen == "all") "Pull down to check for mail."
                                    else "Messages filed to this folder appear here.",
                                palette = palette,
                                actionLabel =
                                    when (state.backTarget?.screen) {
                                        "folders" -> "Back to folders"
                                        "inbox" -> "Back to Inbox"
                                        else -> "Back"
                                    },
                                onAction = { action("back", "") },
                            )
                    }
                } else {
                    itemsIndexed(items = state.rows, key = { _, row -> row.id }) { _, row ->
                        ScheduleRailMailRow(
                            row = row,
                            timing =
                                computeRailTiming(
                                    row,
                                    today,
                                    chronological = state.screen == "all",
                                ),
                            chronological = state.screen == "all",
                            currentFolder = if (state.screen == "folder") state.folder else "",
                            palette = palette,
                            onFile =
                                if (
                                    state.screen != "saved" &&
                                        !row.excluded &&
                                        row.folder.equals("Inbox", true)
                                ) {
                                    { action("file", row.id) }
                                } else null,
                            onOpen = { action("open", row.id) },
                        )
                    }
                }
            }
    }
}
