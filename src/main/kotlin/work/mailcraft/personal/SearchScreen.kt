// SPDX-FileCopyrightText: MailCraft contributors
// SPDX-License-Identifier: MIT OR Apache-2.0

package work.mailcraft.personal

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

private val SampleSearchQueries =
    listOf("code", "invoice", "clinic", "receipt", "travel", "meeting")

@Composable
internal fun SearchContent(
    state: ReaderState,
    palette: ReaderPalette,
    nowSeconds: Long,
    today: CalendarDay,
    action: (String, String) -> Unit,
) {
    val matchingCodes =
        if (state.query.isNotBlank()) {
            state.rows.filter { it.code.isNotBlank() }.take(3)
        } else {
            emptyList()
        }

    Column(modifier = Modifier.fillMaxSize().imePadding()) {
        Column(
            modifier =
                Modifier.fillMaxWidth()
                    .background(palette.bgPaper)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier =
                    Modifier.fillMaxWidth()
                        .height(46.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(palette.bgSurface)
                        .border(
                            width = 1.dp,
                            color =
                                if (state.query.isNotBlank()) palette.accent
                                else palette.borderStrong,
                            shape = RoundedCornerShape(999.dp),
                        )
                        .padding(start = 14.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                GlyphIcon(glyph = LineGlyph.Search, tint = palette.inkMuted, size = 18.dp)

                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (state.query.isEmpty()) {
                        Text(
                            text = "Search people, subjects and previews…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.inkMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    BasicTextField(
                        value = state.query,
                        onValueChange = { action("query", it) },
                        singleLine = true,
                        textStyle =
                            MaterialTheme.typography.bodyMedium.copy(color = palette.inkPrimary),
                        cursorBrush = SolidColor(palette.accent),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions =
                            KeyboardActions(onSearch = { action("query", state.query) }),
                        modifier =
                            Modifier.fillMaxWidth().semantics {
                                contentDescription = "Search mail, deadlines, or codes"
                            },
                    )
                }

                if (state.query.isNotEmpty()) {
                    AccessibleIconAction(
                        glyph = LineGlyph.Close,
                        contentDescription = "Clear search",
                        tint = palette.inkMuted,
                        onClick = { action("query", "") },
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                SampleSearchQueries.forEach { term ->
                    val active = state.query.equals(term, ignoreCase = true)
                    Box(
                        modifier =
                            Modifier.sizeIn(minHeight = 34.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(if (active) palette.bgActiveTint else palette.bgChip)
                                .border(
                                    width = 1.dp,
                                    color = if (active) palette.accent else palette.borderHairline,
                                    shape = RoundedCornerShape(999.dp),
                                )
                                .clickable(role = Role.Button) {
                                    action("query", if (active) "" else term)
                                }
                                .padding(horizontal = 12.dp, vertical = 7.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = term,
                            style =
                                MaterialTheme.typography.labelMedium.copy(
                                    fontWeight =
                                        if (active) FontWeight.SemiBold else FontWeight.Medium
                                ),
                            color = if (active) palette.accent else palette.inkSecondary,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
        HorizontalDivider(thickness = 1.dp, color = palette.borderHairline)

        if (state.busy && state.rows.isEmpty()) PendingRows()
        else
            LazyColumn(
                state = rememberReaderList(state),
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(bottom = 16.dp),
            ) {
                if (matchingCodes.isNotEmpty()) {
                    item(key = "search_codes_band") {
                        RecentCodesBand(
                            rows = matchingCodes,
                            totalCodes = matchingCodes.size,
                            palette = palette,
                            nowSeconds = nowSeconds,
                            showSeeAll = false,
                            title = "MATCHING CODES",
                            action = action,
                        )
                    }
                }

                if (state.rows.isEmpty()) {
                    item(key = "search_empty") {
                        EmptyListState(
                            title =
                                if (state.query.isBlank()) "Search your synced Inbox"
                                else "No matches for \"${state.query}\"",
                            subtitle =
                                if (state.query.isBlank()) {
                                    "Search the relay by sender, subject, category or preview."
                                } else {
                                    "Try another sender, topic, or clear the query."
                                },
                            palette = palette,
                            actionLabel = if (state.query.isNotBlank()) "Clear search" else null,
                            onAction = { action("query", "") },
                        )
                    }
                } else {
                    itemsIndexed(items = state.rows, key = { idx, row -> "s_${idx}_${row.id}" }) {
                        _,
                        row ->
                        ScheduleRailMailRow(
                            row = row,
                            timing = computeRailTiming(row, today),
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
