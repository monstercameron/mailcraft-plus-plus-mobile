// SPDX-FileCopyrightText: MailCraft contributors
// SPDX-License-Identifier: MIT OR Apache-2.0

package work.mailcraft.personal

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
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
            item(key = "folders_head") {
                ListSectionTitle(title = "PRIVATE FOLDERS", palette = palette)
            }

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

            if (state.folders.isEmpty()) {
                item(key = "folders_empty") {
                    EmptyListState(
                        title = "No folders available",
                        subtitle = "Refresh to sync your private MailCraft folders.",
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
                        glyph = LineGlyph.Folder,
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
    if (state.busy && state.rows.isEmpty()) PendingRows()
    else
        LazyColumn(
            state = rememberReaderList(state),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 16.dp),
        ) {
            if (state.rows.isEmpty()) {
                item(key = "folder_empty") {
                    EmptyListState(
                        title =
                            if (state.screen == "all") "No synced mail"
                            else "No messages in ${state.folder.ifBlank { "this folder" }}",
                        subtitle =
                            if (state.screen == "all") "Pull down to check for mail."
                            else "Messages filed to this folder appear here.",
                        palette = palette,
                        actionLabel =
                            if (state.screen == "all") "Back to Inbox" else "Back to folders",
                        onAction = { action("back", "") },
                    )
                }
            } else {
                itemsIndexed(items = state.rows, key = { idx, row -> "fm_${idx}_${row.id}" }) {
                    _,
                    row ->
                    ScheduleRailMailRow(
                        row = row,
                        timing = computeRailTiming(row, today),
                        palette = palette,
                        onOpen = { action("open", row.id) },
                    )
                }

                if (state.more) {
                    item(key = "folder_load_more") {
                        LoadMoreFooter(
                            busy = state.busy,
                            palette = palette,
                            onClick = { action("more", "") },
                        )
                    }
                }
            }
        }
}
