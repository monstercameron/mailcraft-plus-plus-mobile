// SPDX-FileCopyrightText: MailCraft contributors
// SPDX-License-Identifier: MIT OR Apache-2.0

package work.mailcraft.personal

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun RecentCodesBand(
    rows: List<MailRow>,
    totalCodes: Int,
    palette: ReaderPalette,
    nowSeconds: Long,
    showSeeAll: Boolean,
    title: String,
    action: (String, String) -> Unit,
) {
    Column(
        modifier =
            Modifier.fillMaxWidth()
                .background(palette.bgSurfaceSubtle)
                .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                GlyphIcon(glyph = LineGlyph.Key, tint = palette.inkMuted, size = 14.dp)
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.inkMuted,
                    modifier = Modifier.semantics { heading() },
                )
            }
            if (showSeeAll) {
                Text(
                    text = "All $totalCodes ›",
                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                    color = palette.accent,
                    modifier =
                        Modifier.clip(RoundedCornerShape(6.dp))
                            .clickable(role = Role.Button) { action("tab", "codes") }
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                )
            }
        }

        Column(
            modifier =
                Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(palette.bgSurface)
                    .border(1.dp, palette.borderHairline, RoundedCornerShape(10.dp))
        ) {
            rows.forEachIndexed { idx, row ->
                val checkExpiry = row.checkExpiry(nowSeconds)
                Row(
                    modifier =
                        Modifier.fillMaxWidth()
                            .sizeIn(minHeight = 48.dp)
                            .padding(start = 10.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(
                        modifier =
                            Modifier.weight(1f)
                                .clip(RoundedCornerShape(6.dp))
                                .clickable(role = Role.Button) { action("open", row.id) }
                                .padding(vertical = 4.dp)
                    ) {
                        Text(
                            text = row.sender.ifBlank { row.email },
                            style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.5.sp),
                            color = palette.inkPrimary,
                            maxLines =
                                if (
                                    androidx.compose.ui.platform.LocalDensity.current.fontScale >
                                        1.25f
                                )
                                    2
                                else 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text =
                                formatAge(row.date, nowSeconds) +
                                    if (checkExpiry) " · Check expiry" else "",
                            style =
                                MaterialTheme.typography.bodySmall.copy(
                                    fontSize = 11.sp,
                                    fontFeatureSettings = "tnum",
                                ),
                            color = if (checkExpiry) palette.urgentFg else palette.inkMuted,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    Text(
                        text = formatCodeForDisplay(row.code),
                        style =
                            TextStyle(
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.5.sp,
                                letterSpacing = 1.sp,
                                fontFeatureSettings = "tnum",
                            ),
                        color = if (checkExpiry) palette.inkSecondary else palette.accent,
                        maxLines = 1,
                    )

                    CopyCodePill(
                        sender = row.sender,
                        palette = palette,
                        onCopy = { action("copy", row.code) },
                    )
                }

                if (idx < rows.lastIndex) {
                    HorizontalDivider(thickness = 1.dp, color = palette.borderHairline)
                }
            }
        }
    }
    HorizontalDivider(thickness = 1.dp, color = palette.borderHairline)
}

@Composable
internal fun CopyCodePill(sender: String, palette: ReaderPalette, onCopy: () -> Unit) {
    val compact = androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.45f
    val labelTarget = sender.ifBlank { "message" }
    Box(
        modifier =
            Modifier.sizeIn(minWidth = if (compact) 48.dp else 68.dp, minHeight = 48.dp)
                .clickable(
                    role = Role.Button,
                    onClickLabel = "Copy verification code for $labelTarget",
                    onClick = onCopy,
                )
                .clearAndSetSemantics {
                    role = Role.Button
                    contentDescription = "Copy verification code for $labelTarget"
                },
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier =
                Modifier.height(34.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(palette.bgActiveTint)
                    .padding(horizontal = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            GlyphIcon(
                glyph = LineGlyph.Copy,
                tint = palette.accent,
                size = if (compact) 19.dp else 14.dp,
            )
            if (!compact)
                Text(
                    text = "Copy",
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.accent,
                    maxLines = 1,
                )
        }
    }
}

@Composable
internal fun CodesContent(
    state: ReaderState,
    palette: ReaderPalette,
    nowSeconds: Long,
    action: (String, String) -> Unit,
) {
    val listState = rememberReaderList(state, action)
    val codeRows = state.rows.filter { it.code.isNotBlank() }

    Column(modifier = Modifier.fillMaxSize()) {
        if (state.lockEnabled)
            Row(
                modifier =
                    Modifier.fillMaxWidth()
                        .background(palette.bgSurfaceSubtle)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    GlyphIcon(glyph = LineGlyph.Shield, tint = palette.inkMuted, size = 15.dp)
                    Text(
                        text = "On-device codes",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.inkMuted,
                    )
                }
                Text(
                    text = "Lock now",
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.accent,
                    modifier =
                        Modifier.clip(RoundedCornerShape(6.dp))
                            .clickable(role = Role.Button) { action("lockNow", "") }
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
        HorizontalDivider(thickness = 1.dp, color = palette.borderHairline)

        if ((state.busy || (state.more && state.retryEdge == 0)) && codeRows.isEmpty()) {
            PendingRows()
        } else if (codeRows.isEmpty()) {
            EmptyListState(
                title = "No recent verification codes",
                subtitle = "Codes from the last hour appear here for one-tap copy.",
                palette = palette,
                actionLabel = if (state.busy || state.more) null else "Refresh",
                onAction = { action("refresh", "") },
            )
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(bottom = 16.dp),
            ) {
                itemsIndexed(items = codeRows, key = { _, row -> row.id }) { _, row ->
                    Column(
                        modifier =
                            Modifier.fillMaxWidth()
                                .background(palette.bgSurface)
                                .padding(horizontal = 14.dp, vertical = 13.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(
                                    text = row.sender.ifBlank { row.email },
                                    style = MaterialTheme.typography.titleSmall,
                                    color = palette.inkPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = row.subject.ifBlank { row.preview },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = palette.inkMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (row.checkExpiry(nowSeconds))
                                    Text(
                                        "Check expiry",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = palette.urgentFg,
                                    )
                            }

                            Box(
                                modifier =
                                    Modifier.clip(RoundedCornerShape(999.dp))
                                        .background(palette.bgSurfaceSubtle)
                                        .border(
                                            1.dp,
                                            palette.borderHairline,
                                            RoundedCornerShape(999.dp),
                                        )
                                        .padding(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = formatAge(row.date, nowSeconds),
                                    style =
                                        MaterialTheme.typography.labelMedium.copy(
                                            fontSize = 11.sp,
                                            fontFeatureSettings = "tnum",
                                        ),
                                    color = palette.inkSecondary,
                                    maxLines = 1,
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = formatCodeForDisplay(row.code),
                                style =
                                    TextStyle(
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 22.sp,
                                        letterSpacing = 2.sp,
                                        fontFeatureSettings = "tnum",
                                    ),
                                color =
                                    if (row.checkExpiry(nowSeconds)) palette.inkSecondary
                                    else palette.accent,
                                maxLines = 1,
                            )

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                TextButton(
                                    onClick = { action("open", row.id) },
                                    contentPadding =
                                        PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                ) {
                                    Text(
                                        text = "Open",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = palette.inkSecondary,
                                    )
                                }
                                CopyCodePill(
                                    sender = row.sender,
                                    palette = palette,
                                    onCopy = { action("copy", row.code) },
                                )
                            }
                        }
                    }
                    HorizontalDivider(thickness = 1.dp, color = palette.borderHairline)
                }
            }
        }
    }
}
