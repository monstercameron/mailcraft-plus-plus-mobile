// SPDX-FileCopyrightText: MailCraft contributors
// SPDX-License-Identifier: MIT OR Apache-2.0

package work.mailcraft.personal

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val scheduleRailWidth
    @Composable get() = 16.dp + 54.dp * LocalDensity.current.fontScale.coerceIn(1f, 1.45f)

@Composable
internal fun InboxListContent(
    state: ReaderState,
    palette: ReaderPalette,
    nowSeconds: Long,
    today: CalendarDay,
    action: (String, String) -> Unit,
) {
    val activeFilter =
        when (state.screen) {
            "all" -> "all"
            "unread" -> "unread"
            "important" -> "important"
            else -> "inbox"
        }

    Column(modifier = Modifier.fillMaxSize()) {
        FilterSegmentedStrip(activeFilter = activeFilter, palette = palette, action = action)

        ReaderPages(state, action, Modifier.weight(1f).fillMaxWidth(), filters = true) {
            page,
            dispatch ->
            if (page.screen == "all")
                FolderMessagesContent(page, palette, nowSeconds, today, dispatch)
            else InboxRows(page, palette, nowSeconds, today, dispatch)
        }
    }
}

@Composable
private fun InboxRows(
    state: ReaderState,
    palette: ReaderPalette,
    nowSeconds: Long,
    today: CalendarDay,
    action: (String, String) -> Unit,
) {
    if (state.busy && state.rows.isEmpty()) {
        PendingRows()
        return
    }
    val activeFilter = state.screen
    val compact = LocalDensity.current.fontScale >= 1.25f
    val recentCodes =
        if (activeFilter == "inbox") {
            state.rows
                .filter { it.code.isNotBlank() && nowSeconds - it.date in -300L..3600L }
                .take(if (compact) 1 else 2)
        } else {
            emptyList()
        }

    // Compute each date once per window and calendar day. The list is bounded
    // by the reader and the three sections retain the relay's message order.
    val timing =
        remember(state.rows, today) { state.rows.associateWith { computeRailTiming(it, today) } }
    val (urgentRows, remaining) =
        state.rows.partition { timing.getValue(it).urgency == DeadlineUrgency.Urgent }
    val (priorityRows, calmRows) =
        remaining.partition {
            it.important || timing.getValue(it).urgency == DeadlineUrgency.Scheduled
        }

    LazyColumn(
        state = rememberReaderList(state, action),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 16.dp),
    ) {
        if (recentCodes.isNotEmpty()) {
            item(key = "recent_codes_band") {
                RecentCodesBand(
                    rows = recentCodes,
                    totalCodes =
                        state.rows.count {
                            it.code.isNotBlank() && nowSeconds - it.date in -300L..3600L
                        },
                    palette = palette,
                    nowSeconds = nowSeconds,
                    showSeeAll = true,
                    title = "RECENT CODES",
                    action = action,
                )
            }
        }

        if (state.rows.isEmpty()) {
            item(key = "inbox_empty") {
                EmptyListState(
                    title =
                        when (activeFilter) {
                            "unread" -> "No unread messages"
                            "important" -> "No important messages"
                            else -> "Inbox is clear"
                        },
                    subtitle = "Pull down to check for new mail.",
                    palette = palette,
                    actionLabel = if (!state.busy) "Refresh" else null,
                    onAction = { action("refresh", "") },
                )
            }
        } else {
            if (urgentRows.isNotEmpty()) {
                item(key = "sec_urgent") {
                    RailSectionHeader(
                        railLabel = "DUE",
                        title = "URGENT DEADLINES",
                        count = urgentRows.size,
                        isUrgent = true,
                        palette = palette,
                    )
                }
                itemsIndexed(items = urgentRows, key = { _, row -> row.id }) { _, row ->
                    ScheduleRailMailRow(
                        row = row,
                        timing = timing.getValue(row),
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

            if (priorityRows.isNotEmpty()) {
                item(key = "sec_priority") {
                    RailSectionHeader(
                        railLabel = "TIME",
                        title = "IMPORTANT & SCHEDULED",
                        count = priorityRows.size,
                        isUrgent = false,
                        palette = palette,
                    )
                }
                itemsIndexed(items = priorityRows, key = { _, row -> row.id }) { _, row ->
                    ScheduleRailMailRow(
                        row = row,
                        timing = timing.getValue(row),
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

            if (calmRows.isNotEmpty()) {
                item(key = "sec_calm") {
                    RailSectionHeader(
                        railLabel = "TIME",
                        title =
                            if (urgentRows.isEmpty() && priorityRows.isEmpty()) "MESSAGES"
                            else "OTHER MAIL",
                        count = calmRows.size,
                        isUrgent = false,
                        palette = palette,
                    )
                }
                itemsIndexed(items = calmRows, key = { _, row -> row.id }) { _, row ->
                    ScheduleRailMailRow(
                        row = row,
                        timing = timing.getValue(row),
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
private fun FilterSegmentedStrip(
    activeFilter: String,
    palette: ReaderPalette,
    action: (String, String) -> Unit,
) {
    val tabs =
        listOf(
            "inbox" to "Inbox",
            "unread" to "Unread",
            "important" to "Important",
            "all" to "All Mail",
        )
    BoxWithConstraints(
        Modifier.fillMaxWidth()
            .background(palette.bgPaper)
            .padding(horizontal = 9.dp, vertical = 5.dp)
    ) {
        val perRow = if (maxWidth < 227.dp * LocalDensity.current.fontScale) 2 else 4
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            tabs.chunked(perRow).forEach { group ->
                val shape = RoundedCornerShape(999.dp)
                Row(
                    modifier =
                        Modifier.fillMaxWidth()
                            .clip(shape)
                            .background(palette.bgSurfaceSubtle)
                            .border(1.dp, palette.borderHairline, shape)
                            .padding(2.dp)
                ) {
                    group.forEach { (key, label) ->
                        val space =
                            if (perRow == 2) 1f
                            else
                                when (key) {
                                    "inbox" -> .81f
                                    "important" -> 1.25f
                                    else -> 1f
                                }
                        FilterSegmentPill(
                            label,
                            key == activeFilter,
                            palette,
                            modifier = Modifier.weight(space),
                        ) {
                            action("tab", key)
                        }
                    }
                }
            }
        }
    }
    HorizontalDivider(thickness = 1.dp, color = palette.borderHairline)
}

@Composable
internal fun FilterSegmentPill(
    label: String,
    selected: Boolean,
    palette: ReaderPalette,
    role: Role = Role.Tab,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val fill by
        animateColorAsState(
            if (selected) palette.accent else palette.bgSurfaceSubtle,
            tween(145),
            label = "Filter background",
        )
    val ink by
        animateColorAsState(
            if (selected) palette.accentOn else palette.inkSecondary,
            tween(145),
            label = "Filter text",
        )
    Box(
        modifier =
            modifier
                .sizeIn(minHeight = 42.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(fill)
                .selectable(selected = selected, role = role, onClick = onClick)
                .padding(horizontal = 2.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style =
                MaterialTheme.typography.labelMedium.copy(
                    fontSize = 12.5.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                ),
            color = ink,
            maxLines = 1,
        )
    }
}

@Composable
private fun RailSectionHeader(
    railLabel: String,
    title: String,
    count: Int,
    isUrgent: Boolean,
    palette: ReaderPalette,
) {
    val stackRail = LocalDensity.current.fontScale > 1.45f

    Row(
        modifier =
            Modifier.fillMaxWidth()
                .height(IntrinsicSize.Min)
                .background(palette.bgPaper)
                .semantics { heading() },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (!stackRail) {
            Box(
                modifier =
                    Modifier.width(scheduleRailWidth)
                        .fillMaxHeight()
                        .padding(end = 9.dp, top = 5.dp, bottom = 5.dp),
                contentAlignment = Alignment.CenterEnd,
            ) {
                Text(
                    text = railLabel,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                    color = palette.inkMuted,
                    maxLines = 1,
                )
            }
            Box(modifier = Modifier.width(1.dp).fillMaxHeight().background(palette.borderRail))
        }

        Row(
            modifier = Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = title,
                modifier = Modifier.weight(1f).padding(end = 4.dp),
                style = MaterialTheme.typography.labelSmall,
                color = if (isUrgent) palette.urgentFg else palette.inkMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = if (isUrgent) palette.urgentFg else palette.inkMuted,
            )
        }
    }
    HorizontalDivider(thickness = 1.dp, color = palette.borderHairline)
}

@Composable
internal fun ScheduleRailMailRow(
    row: MailRow,
    timing: RailTiming,
    palette: ReaderPalette,
    currentFolder: String = "",
    chronological: Boolean = false,
    onFile: (() -> Unit)? = null,
    onOpen: () -> Unit,
) {
    val railWidth =
        if (chronological) 16.dp + 36.dp * LocalDensity.current.fontScale.coerceIn(1f, 1.45f)
        else scheduleRailWidth
    val isUrgent = timing.urgency == DeadlineUrgency.Urgent
    val isScheduled = timing.urgency == DeadlineUrgency.Scheduled
    val stackRail = LocalDensity.current.fontScale > 1.45f

    val rowBackground =
        when {
            isUrgent -> palette.bgSurface
            !row.read -> palette.bgSurface
            else -> palette.bgPaper
        }
    val railBackground =
        if (isUrgent) palette.urgentBg else palette.bgSurfaceSubtle.copy(alpha = 0.55f)
    val spineColor = if (isUrgent) palette.urgentDot else palette.borderRail
    val spineWidth = if (isUrgent) 2.dp else 1.dp

    val timeColor =
        when {
            isUrgent -> palette.urgentFg
            isScheduled -> palette.accent
            else -> palette.inkMuted
        }
    val timeWeight = if (isUrgent || isScheduled) FontWeight.Bold else FontWeight.Medium

    val previewText =
        when {
            row.preview.isNotBlank() -> row.preview
            row.summary.isNotBlank() -> row.summary
            else -> row.body.lineSequence().firstOrNull().orEmpty()
        }
    val primaryTag =
        row.categories.firstOrNull { it.isNotBlank() && !it.equals(currentFolder, true) }.orEmpty()

    val spokenSummary = buildString {
        if (isUrgent) append("Urgent deadline ${timing.primaryLabel}. ")
        else if (isScheduled) append("Scheduled ${timing.primaryLabel}. ")
        else append("Received ${timing.primaryLabel}. ")
        if (!row.read) append("Unread. ")
        if (row.important) append("Important. ")
        append(row.sender.ifBlank { row.email })
        append(". ")
        append(row.subject.ifBlank { "No subject" })
    }

    val touch = remember { MutableInteractionSource() }
    val pressed by touch.collectIsPressedAsState()
    val scale by
        animateFloatAsState(
            if (pressed) .984f else 1f,
            tween(if (pressed) 75 else 135),
            label = "Mail press",
        )
    Column(
        modifier =
            Modifier.fillMaxWidth()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .background(rowBackground)
                .combinedClickable(
                    onLongClick = onFile,
                    onLongClickLabel = "File similar",
                    interactionSource = touch,
                    indication = androidx.compose.foundation.LocalIndication.current,
                    role = Role.Button,
                    onClick = onOpen,
                )
                .semantics(mergeDescendants = true) { contentDescription = spokenSummary }
    ) {
        if (stackRail) {
            Column(
                modifier =
                    Modifier.fillMaxWidth()
                        .drawBehind {
                            val x = 12.5.dp.toPx()
                            drawLine(
                                spineColor,
                                Offset(x, 0f),
                                Offset(x, size.height),
                                spineWidth.toPx(),
                            )
                        }
                        .padding(start = 8.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    RailStatusDot(
                        isUrgent = isUrgent,
                        isScheduled = isScheduled,
                        isUnread = !row.read,
                        palette = palette,
                    )
                    Text(
                        text =
                            buildString {
                                append(timing.primaryLabel)
                                if (timing.secondaryLabel.isNotBlank()) {
                                    append(" · ")
                                    append(timing.secondaryLabel)
                                }
                            },
                        style =
                            MaterialTheme.typography.labelMedium.copy(
                                fontWeight = timeWeight,
                                fontFeatureSettings = "tnum",
                            ),
                        color = timeColor,
                    )
                }
                Column(Modifier.padding(start = 15.dp)) {
                    RowMessageBody(
                        row = row,
                        previewText = previewText,
                        primaryTag = primaryTag,
                        urgent = isUrgent,
                        palette = palette,
                    )
                }
            }
        } else {
            Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                Box(
                    modifier =
                        Modifier.width(railWidth)
                            .fillMaxHeight()
                            .background(railBackground)
                            .padding(start = 3.dp, end = 10.dp, top = 10.dp, bottom = 9.dp)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.End,
                    ) {
                        Text(
                            text = timing.primaryLabel,
                            style =
                                MaterialTheme.typography.labelMedium.copy(
                                    fontSize = 11.5.sp,
                                    fontWeight = timeWeight,
                                    fontFeatureSettings = "tnum",
                                ),
                            color = timeColor,
                            maxLines = 1,
                            textAlign = TextAlign.End,
                        )
                        if (timing.secondaryLabel.isNotBlank()) {
                            Text(
                                text = timing.secondaryLabel,
                                style =
                                    MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 9.5.sp,
                                        letterSpacing = 0.2.sp,
                                    ),
                                color = timeColor,
                                maxLines = 1,
                                textAlign = TextAlign.End,
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier.width(spineWidth).fillMaxHeight().background(spineColor),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    Box(
                        modifier =
                            Modifier.padding(top = 4.5.dp + 9.5.dp * LocalDensity.current.fontScale)
                    ) {
                        RailStatusDot(
                            isUrgent = isUrgent,
                            isScheduled = isScheduled,
                            isUnread = !row.read,
                            palette = palette,
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f).padding(horizontal = 10.dp, vertical = 8.dp)
                ) {
                    RowMessageBody(
                        row = row,
                        previewText = previewText,
                        primaryTag = primaryTag,
                        urgent = isUrgent,
                        palette = palette,
                    )
                }
            }
        }
        HorizontalDivider(thickness = 1.dp, color = palette.borderHairline)
    }
}

@Composable
private fun RailStatusDot(
    isUrgent: Boolean,
    isScheduled: Boolean,
    isUnread: Boolean,
    palette: ReaderPalette,
) {
    Canvas(modifier = Modifier.size(9.dp)) {
        val center = Offset(size.width / 2f, size.height / 2f)
        when {
            isUrgent -> {
                drawCircle(color = palette.urgentDot, radius = 4.2.dp.toPx(), center = center)
            }
            isScheduled -> {
                drawCircle(color = palette.bgSurface, radius = 3.6.dp.toPx(), center = center)
                drawCircle(
                    color = palette.accent,
                    radius = 3.6.dp.toPx(),
                    center = center,
                    style = Stroke(width = 1.8.dp.toPx()),
                )
            }
            isUnread -> {
                drawCircle(color = palette.accent, radius = 3.9.dp.toPx(), center = center)
            }
            else -> {
                drawCircle(color = palette.bgPaper, radius = 3.dp.toPx(), center = center)
                drawCircle(
                    color = palette.inkMuted,
                    style = Stroke(width = 1.25.dp.toPx()),
                    radius = 2.8.dp.toPx(),
                    center = center,
                )
            }
        }
    }
}

@Composable
private fun RowMessageBody(
    row: MailRow,
    previewText: String,
    primaryTag: String,
    urgent: Boolean,
    palette: ReaderPalette,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = row.sender.ifBlank { row.email.ifBlank { "Unknown sender" } },
            style =
                MaterialTheme.typography.titleSmall.copy(
                    fontSize = 13.5.sp,
                    fontWeight = if (!row.read) FontWeight.Bold else FontWeight.Medium,
                ),
            color = if (!row.read) palette.inkPrimary else palette.inkSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )

        if (row.code.isNotBlank()) {
            InlineTagPill(label = "Code", highlighted = true, palette = palette)
        } else if (row.important) {
            InlineTagPill(
                label = primaryTag.ifBlank { "Important" },
                highlighted = true,
                palette = palette,
            )
        } else if (primaryTag.isNotBlank()) {
            InlineTagPill(label = primaryTag, highlighted = false, palette = palette)
        }
    }

    Spacer(modifier = Modifier.height(2.dp))

    Text(
        text = row.subject.ifBlank { "(No subject)" },
        style =
            MaterialTheme.typography.bodyMedium.copy(
                fontSize = 13.5.sp,
                lineHeight = 18.sp,
                fontWeight = if (!row.read) FontWeight.SemiBold else FontWeight.Normal,
            ),
        color = palette.inkPrimary,
        maxLines = if (urgent && LocalDensity.current.fontScale >= 1.15f) 2 else 1,
        overflow = TextOverflow.Ellipsis,
    )

    if (previewText.isNotBlank()) {
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = previewText,
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.25.sp),
            color = palette.inkMuted,
            maxLines = if (urgent && LocalDensity.current.fontScale >= 1.15f) 2 else 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun InlineTagPill(label: String, highlighted: Boolean, palette: ReaderPalette) {
    Box(
        modifier =
            Modifier.sizeIn(maxWidth = 88.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(if (highlighted) palette.bgActiveTint else palette.bgSurfaceSubtle)
                .border(
                    width = 1.dp,
                    color = if (highlighted) Color.Transparent else palette.borderHairline,
                    shape = RoundedCornerShape(4.dp),
                )
                .padding(horizontal = 6.dp, vertical = 1.dp)
    ) {
        Text(
            text = label,
            style =
                MaterialTheme.typography.labelSmall.copy(
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.sp,
                ),
            color = if (highlighted) palette.accent else palette.inkSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
