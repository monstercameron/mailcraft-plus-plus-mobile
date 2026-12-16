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
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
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
    val parsed = remember(state.query) { parseSearchQuery(state.query) }
    var editingField by remember { mutableStateOf<SearchFilterField?>(null) }
    var draftValue by remember { mutableStateOf("") }
    var draftError by remember { mutableStateOf("") }

    fun openFilterEditor(field: SearchFilterField) {
        if (editingField == field) {
            editingField = null
            draftValue = ""
            draftError = ""
            return
        }
        editingField = field
        draftError = ""
        draftValue =
            when (field) {
                SearchFilterField.From -> parsed.from.lastOrNull().orEmpty()
                SearchFilterField.Subject -> parsed.subject.lastOrNull().orEmpty()
                SearchFilterField.After -> parsed.after ?: parsed.rawAfter.orEmpty()
                SearchFilterField.Before -> parsed.before ?: parsed.rawBefore.orEmpty()
            }
    }

    fun applyFilterDraft(field: SearchFilterField, value: String) {
        val clean = value.trim()
        val isDateField = field == SearchFilterField.After || field == SearchFilterField.Before
        if (clean.isNotEmpty() && isDateField && parseIsoSearchDate(clean) == null) {
            draftError = "Use YYYY-MM-DD (for example $today)."
            return
        }
        val next = setSearchFilter(state.query, field, clean)
        if (next == null) {
            draftError = "Query limit is $MAX_SEARCH_QUERY_LENGTH characters."
            return
        }
        editingField = null
        draftValue = ""
        draftError = ""
        if (next != state.query) action("query", next)
    }

    fun clearAll() {
        editingField = null
        draftValue = ""
        draftError = ""
        action("query", "")
    }

    val matchingCodes =
        if (state.query.isNotBlank()) {
            state.rows.filter { it.code.isNotBlank() }.take(3)
        } else {
            emptyList()
        }

    val unreadActive = parsed.readFilter == SearchReadFilter.Unread && !parsed.conflictingRead
    val readActive = parsed.readFilter == SearchReadFilter.Read && !parsed.conflictingRead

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
                            text = "Search mail, from:, subject:, is:unread…",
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
                        onClick = ::clearAll,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                SearchPill(
                    label = "Unread",
                    active = unreadActive,
                    palette = palette,
                    onClick = {
                        val next = toggleReadFilter(state.query, SearchReadFilter.Unread)
                        if (next != state.query) action("query", next)
                    },
                )
                SearchPill(
                    label = "Read",
                    active = readActive,
                    palette = palette,
                    onClick = {
                        val next = toggleReadFilter(state.query, SearchReadFilter.Read)
                        if (next != state.query) action("query", next)
                    },
                )
                SearchPill(
                    label = formatSearchFilterChipLabel("From", parsed.from),
                    active = parsed.from.isNotEmpty() || editingField == SearchFilterField.From,
                    palette = palette,
                    onClick = { openFilterEditor(SearchFilterField.From) },
                )
                SearchPill(
                    label = formatSearchFilterChipLabel("Subject", parsed.subject),
                    active =
                        parsed.subject.isNotEmpty() || editingField == SearchFilterField.Subject,
                    palette = palette,
                    onClick = { openFilterEditor(SearchFilterField.Subject) },
                )
                SearchPill(
                    label = formatSearchDateChipLabel("After", parsed.after ?: parsed.rawAfter),
                    active =
                        parsed.after != null ||
                            parsed.rawAfter != null ||
                            editingField == SearchFilterField.After,
                    palette = palette,
                    onClick = { openFilterEditor(SearchFilterField.After) },
                )
                SearchPill(
                    label = formatSearchDateChipLabel("Before", parsed.before ?: parsed.rawBefore),
                    active =
                        parsed.before != null ||
                            parsed.rawBefore != null ||
                            editingField == SearchFilterField.Before,
                    palette = palette,
                    onClick = { openFilterEditor(SearchFilterField.Before) },
                )
            }

            editingField?.let { activeField ->
                val hasActiveValue =
                    when (activeField) {
                        SearchFilterField.From -> parsed.from.isNotEmpty()
                        SearchFilterField.Subject -> parsed.subject.isNotEmpty()
                        SearchFilterField.After -> parsed.after != null || parsed.rawAfter != null
                        SearchFilterField.Before ->
                            parsed.before != null || parsed.rawBefore != null
                    }
                SearchFilterEditor(
                    field = activeField,
                    value = draftValue,
                    error = draftError,
                    hasActiveValue = hasActiveValue,
                    today = today,
                    palette = palette,
                    onValueChange = {
                        draftValue = it
                        draftError = ""
                    },
                    onPreset = { presetDate -> applyFilterDraft(activeField, presetDate) },
                    onApply = { applyFilterDraft(activeField, draftValue) },
                    onRemove = {
                        val next = clearSearchFilter(state.query, activeField)
                        editingField = null
                        draftValue = ""
                        draftError = ""
                        if (next != state.query) action("query", next)
                    },
                    onDismiss = {
                        editingField = null
                        draftValue = ""
                        draftError = ""
                    },
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                SampleSearchQueries.forEach { term ->
                    val active = parsed.plainText.equals(term, ignoreCase = true)
                    SearchPill(
                        label = term,
                        active = active,
                        palette = palette,
                        onClick = {
                            val next = toggleQuickChip(state.query, term)
                            if (next != state.query) action("query", next)
                        },
                    )
                }
            }
        }
        HorizontalDivider(thickness = 1.dp, color = palette.borderHairline)

        if (state.busy && state.rows.isEmpty()) PendingRows()
        else
            LazyColumn(
                state = rememberReaderList(state, action),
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
                        val emptySubtitle =
                            when {
                                state.query.isBlank() ->
                                    "Search senders, subjects and previews, or combine from:, subject:, after:, before: and is:unread."
                                parsed.invalidDate ->
                                    "Check that date filters use YYYY-MM-DD, or clear the search."
                                parsed.invalidDateRange ->
                                    "Choose an after: date earlier than before:, or clear the search."
                                parsed.conflictingRead ->
                                    "Choose either is:unread or is:read, or clear the search."
                                else ->
                                    "Try another sender, subject, date filter, or clear the query."
                            }
                        EmptyListState(
                            title =
                                if (state.query.isBlank()) "Search your synced Inbox"
                                else "No matches for \"${state.query}\"",
                            subtitle = emptySubtitle,
                            palette = palette,
                            actionLabel = if (state.query.isNotBlank()) "Clear search" else null,
                            onAction = ::clearAll,
                        )
                    }
                } else {
                    itemsIndexed(items = state.rows, key = { _, row -> row.id }) { _, row ->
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

@Composable
private fun SearchPill(
    label: String,
    active: Boolean,
    palette: ReaderPalette,
    onClick: () -> Unit,
) {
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
                .clickable(role = Role.Button, onClick = onClick)
                .semantics {
                    role = Role.Button
                    selected = active
                }
                .padding(horizontal = 12.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style =
                MaterialTheme.typography.labelMedium.copy(
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium
                ),
            color = if (active) palette.accent else palette.inkSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SearchFilterEditor(
    field: SearchFilterField,
    value: String,
    error: String,
    hasActiveValue: Boolean,
    today: CalendarDay,
    palette: ReaderPalette,
    onValueChange: (String) -> Unit,
    onPreset: (String) -> Unit,
    onApply: () -> Unit,
    onRemove: () -> Unit,
    onDismiss: () -> Unit,
) {
    val heading =
        when (field) {
            SearchFilterField.From -> "From sender or address"
            SearchFilterField.Subject -> "Subject contains"
            SearchFilterField.After -> "On or after date (UTC)"
            SearchFilterField.Before -> "Before date (UTC)"
        }
    val placeholder =
        when (field) {
            SearchFilterField.From -> "Name or email"
            SearchFilterField.Subject -> "Subject text"
            SearchFilterField.After,
            SearchFilterField.Before -> "YYYY-MM-DD"
        }
    val presets = remember(field, today) { searchDatePresets(field, today) }

    Column(
        modifier =
            Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(palette.bgSurface)
                .border(1.dp, palette.borderStrong, RoundedCornerShape(14.dp))
                .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = heading,
                style = MaterialTheme.typography.labelMedium,
                color = palette.inkSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Box(
                modifier =
                    Modifier.sizeIn(minWidth = 32.dp, minHeight = 32.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .clickable(role = Role.Button, onClick = onDismiss)
                        .semantics {
                            role = Role.Button
                            contentDescription = "Close filter"
                        },
                contentAlignment = Alignment.Center,
            ) {
                GlyphIcon(glyph = LineGlyph.Close, tint = palette.inkMuted, size = 16.dp)
            }
        }

        if (presets.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                presets.forEach { (presetLabel, isoDate) ->
                    SearchPill(
                        label = presetLabel,
                        active = value.trim() == isoDate,
                        palette = palette,
                        onClick = { onPreset(isoDate) },
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier =
                    Modifier.weight(1f)
                        .height(38.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(palette.bgPaper)
                        .border(1.dp, palette.borderHairline, RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (value.isEmpty()) {
                    Text(
                        text = placeholder,
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.inkMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodySmall.copy(color = palette.inkPrimary),
                    cursorBrush = SolidColor(palette.accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { onApply() }),
                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = heading },
                )
            }

            if (hasActiveValue) {
                Box(
                    modifier =
                        Modifier.sizeIn(minHeight = 38.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(palette.bgChip)
                            .border(1.dp, palette.borderHairline, RoundedCornerShape(10.dp))
                            .clickable(role = Role.Button, onClick = onRemove)
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "Remove",
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.inkSecondary,
                        maxLines = 1,
                    )
                }
            }

            Box(
                modifier =
                    Modifier.sizeIn(minHeight = 38.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(palette.accent)
                        .clickable(role = Role.Button, onClick = onApply)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "Apply",
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.accentOn,
                    maxLines = 1,
                )
            }
        }

        if (error.isNotEmpty()) {
            Text(
                text = error,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
