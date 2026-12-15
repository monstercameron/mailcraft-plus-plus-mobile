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

            item(key = "controls_head") {
                ListSectionTitle(title = "READER & SECURITY", palette = palette)
            }

            item(key = "ctrl_lock") {
                PlainListRow(
                    glyph = LineGlyph.Lock,
                    glyphTint = palette.accent,
                    title = "App lock",
                    subtitle =
                        if (state.lockEnabled) "Lock when leaving the app"
                        else "Stay signed in on this phone",
                    trailingText = null,
                    showChevron = true,
                    palette = palette,
                    onClick = { action("lock", "") },
                )
            }

            item(key = "ctrl_theme") {
                PlainListRow(
                    glyph = LocalAppearance.current.glyph(),
                    glyphTint = palette.inkSecondary,
                    title = "Appearance",
                    subtitle = LocalAppearance.current.label,
                    trailingText = null,
                    showChevron = true,
                    palette = palette,
                    onClick = { action("theme", "") },
                )
            }

            item(key = "ctrl_updates") {
                PlainListRow(
                    glyph = LineGlyph.Update,
                    glyphTint = palette.inkSecondary,
                    title = "Check for updates",
                    subtitle = "MailCraft++ v${BuildConfig.VERSION_NAME}",
                    trailingText = null,
                    showChevron = true,
                    palette = palette,
                    onClick = { action("updates", "") },
                )
            }

            item(key = "ctrl_refresh") {
                PlainListRow(
                    glyph = LineGlyph.Refresh,
                    glyphTint = palette.inkSecondary,
                    title = "Refresh snapshot",
                    subtitle =
                        if (state.busy) "Syncing now…" else "Check for committed Inbox changes",
                    trailingText = null,
                    showChevron = false,
                    palette = palette,
                    onClick = { if (!state.busy) action("refresh", "") },
                )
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
                        title = "No messages in ${state.folder.ifBlank { "this folder" }}",
                        subtitle = "Messages filed to this folder appear here.",
                        palette = palette,
                        actionLabel = "Back to folders",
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
