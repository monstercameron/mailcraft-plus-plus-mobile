// SPDX-FileCopyrightText: MailCraft contributors
// SPDX-License-Identifier: MIT OR Apache-2.0

package work.mailcraft.personal

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun DetailContent(
    detail: MailRow?,
    canFile: Boolean = true,
    palette: ReaderPalette,
    nowSeconds: Long,
    today: CalendarDay,
    action: (String, String) -> Unit,
) {
    if (detail == null) {
        EmptyListState(
            title = "Message unavailable",
            subtitle = "Return to the list to open another message.",
            palette = palette,
            actionLabel = "Back",
            onAction = { action("back", "") },
        )
        return
    }

    val timing = computeRailTiming(detail, today)
    val hasDeadline = timing.urgency != DeadlineUrgency.None
    val isUrgent = timing.urgency == DeadlineUrgency.Urgent
    val initials = senderInitials(detail.sender.ifBlank { detail.email })

    Column(
        modifier =
            Modifier.fillMaxSize()
                .background(palette.bgSurface)
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(bottom = 24.dp)
    ) {
        if (hasDeadline) {
            Row(
                modifier =
                    Modifier.fillMaxWidth()
                        .background(if (isUrgent) palette.urgentBg else palette.bgSurfaceSubtle)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                GlyphIcon(
                    glyph = LineGlyph.Clock,
                    tint = if (isUrgent) palette.urgentFg else palette.accent,
                    size = 16.dp,
                )
                Text(
                    text = timing.detailBannerText,
                    style =
                        MaterialTheme.typography.labelMedium.copy(
                            fontSize = 12.5.sp,
                            fontFeatureSettings = "tnum",
                        ),
                    color = if (isUrgent) palette.urgentFg else palette.accent,
                )
            }
            HorizontalDivider(
                thickness = 1.dp,
                color = if (isUrgent) palette.urgentBorder else palette.borderHairline,
            )
        }

        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 14.dp)) {
            Text(
                text = detail.subject.ifBlank { "(No subject)" },
                style =
                    MaterialTheme.typography.titleMedium.copy(fontSize = 18.sp, lineHeight = 24.sp),
                color = palette.inkPrimary,
            )

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier =
                        Modifier.size(38.dp)
                            .clip(CircleShape)
                            .background(palette.bgSurfaceSubtle)
                            .border(1.dp, palette.borderStrong, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = initials,
                        style =
                            MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = palette.inkSecondary,
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    val addressOnly =
                        detail.sender.isBlank() || detail.sender.equals(detail.email, true)
                    val largeText =
                        addressOnly ||
                            androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.35f
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = detail.sender.ifBlank { detail.email },
                            style = MaterialTheme.typography.titleSmall,
                            color = palette.inkPrimary,
                            maxLines = if (addressOnly) Int.MAX_VALUE else 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).padding(end = 8.dp),
                        )
                        if (!largeText)
                            Text(
                                text = formatDetailDate(detail.date),
                                style =
                                    MaterialTheme.typography.bodySmall.copy(
                                        fontSize = 11.5.sp,
                                        fontFeatureSettings = "tnum",
                                    ),
                                color = palette.inkMuted,
                                maxLines = 1,
                            )
                    }

                    if (detail.email.isNotBlank() && !addressOnly) {
                        Text(
                            text = detail.email,
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.inkMuted,
                        )
                    }
                    if (largeText)
                        Text(
                            formatDetailDate(detail.date),
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.inkMuted,
                        )
                }
            }

            val hasMetaPills =
                detail.folder.isNotBlank() || detail.important || detail.categories.isNotEmpty()
            if (hasMetaPills) {
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (!detail.excluded && canFile) {
                        if (detail.folder.equals("Inbox", true)) {
                            androidx.compose.material3.TextButton(
                                onClick = { action("file", detail.id) },
                                modifier = Modifier.height(48.dp),
                            ) {
                                androidx.compose.material3.Text(
                                    "File similar",
                                    color = palette.accent,
                                )
                            }
                        } else if (
                            detail.folder.isNotBlank() && detail.categories.any { it.isNotBlank() }
                        ) {
                            androidx.compose.material3.TextButton(
                                onClick = { action("file", detail.id) },
                                modifier = Modifier.height(48.dp),
                            ) {
                                androidx.compose.material3.Text(
                                    "Move to Inbox",
                                    color = palette.accent,
                                )
                            }
                        }
                    }
                    if (detail.folder.isNotBlank()) {
                        DetailMetaChip(
                            label = detail.folder,
                            highlighted = false,
                            palette = palette,
                        )
                    }
                    if (detail.important) {
                        DetailMetaChip(label = "Important", highlighted = true, palette = palette)
                    }
                    detail.categories.distinct().forEach { category ->
                        if (
                            category.isNotBlank() &&
                                !category.equals(detail.folder, true) &&
                                !(detail.important && category.equals("Important", true))
                        ) {
                            DetailMetaChip(
                                label = category,
                                highlighted = category.equals("Important", ignoreCase = true),
                                palette = palette,
                            )
                        }
                    }
                }
            }
        }

        HorizontalDivider(thickness = 1.dp, color = palette.borderHairline)

        if (detail.code.isNotBlank()) {
            Row(
                modifier =
                    Modifier.fillMaxWidth()
                        .padding(start = 14.dp, end = 14.dp, top = 12.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(palette.bgSurfaceSubtle)
                        .border(1.dp, palette.borderHairline, RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        GlyphIcon(glyph = LineGlyph.Key, tint = palette.inkMuted, size = 13.dp)
                        Text(
                            text =
                                "VERIFICATION CODE · ${formatAge(detail.date, nowSeconds).uppercase()}",
                            style =
                                MaterialTheme.typography.labelSmall.copy(
                                    fontFeatureSettings = "tnum"
                                ),
                            color = palette.inkMuted,
                        )
                    }
                    if (detail.checkExpiry(nowSeconds))
                        Text(
                            "Check expiry",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.urgentFg,
                        )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = formatCodeForDisplay(detail.code),
                        style =
                            TextStyle(
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 21.sp,
                                letterSpacing = 2.sp,
                                fontFeatureSettings = "tnum",
                            ),
                        color = palette.accent,
                    )
                }

                CopyCodePill(
                    sender = detail.sender,
                    palette = palette,
                    onCopy = { action("copy", detail.code) },
                )
            }
        }

        if (detail.excluded) {
            SummaryBox(
                title = "NEVER-SCAN EXCLUSION",
                trailing = "LOCAL ONLY",
                text =
                    "This sender is on your never-scan exclusion list. Content stays local and is not sent to AI providers.",
                accentBarColor = palette.borderStrong,
                palette = palette,
            )
        } else if (detail.summary.isNotBlank()) {
            SummaryBox(
                title = "AI summary",
                trailing = "Verify with original",
                text = detail.summary,
                accentBarColor = palette.accent,
                palette = palette,
            )
        }

        key(detail.id, detail.rich) { MessageBody(detail) }
    }
}

@Composable
private fun SummaryBox(
    title: String,
    trailing: String,
    text: String,
    accentBarColor: Color,
    palette: ReaderPalette,
) {
    Row(
        modifier =
            Modifier.fillMaxWidth()
                .padding(start = 14.dp, end = 14.dp, top = 12.dp)
                .height(IntrinsicSize.Min)
                .clip(RoundedCornerShape(10.dp))
                .background(palette.bgPaper)
                .border(1.dp, palette.borderHairline, RoundedCornerShape(10.dp))
    ) {
        Box(modifier = Modifier.width(3.dp).fillMaxHeight().background(accentBarColor))
        Column(
            modifier = Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.inkMuted,
                )
                Text(
                    text = trailing,
                    modifier = Modifier.weight(1f, fill = false).padding(start = 8.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.inkMuted,
                )
            }
            SelectionContainer {
                Text(
                    text = text,
                    style =
                        MaterialTheme.typography.bodySmall.copy(
                            fontSize = 13.sp,
                            lineHeight = 19.sp,
                        ),
                    color = palette.inkSecondary,
                )
            }
        }
    }
}

@Composable
private fun DetailMetaChip(label: String, highlighted: Boolean, palette: ReaderPalette) {
    Box(
        modifier =
            Modifier.clip(RoundedCornerShape(5.dp))
                .background(if (highlighted) palette.bgActiveTint else palette.bgSurfaceSubtle)
                .border(
                    width = 1.dp,
                    color = if (highlighted) Color.Transparent else palette.borderHairline,
                    shape = RoundedCornerShape(5.dp),
                )
                .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(
            text = label,
            style =
                MaterialTheme.typography.labelMedium.copy(
                    fontSize = 11.sp,
                    fontWeight = if (highlighted) FontWeight.SemiBold else FontWeight.Medium,
                ),
            color = if (highlighted) palette.accent else palette.inkSecondary,
            maxLines = 1,
        )
    }
}
