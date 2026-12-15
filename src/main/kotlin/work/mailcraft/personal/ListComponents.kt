// SPDX-FileCopyrightText: MailCraft contributors
// SPDX-License-Identifier: MIT OR Apache-2.0

package work.mailcraft.personal

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun ListSectionTitle(title: String, palette: ReaderPalette) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelSmall,
        color = palette.inkMuted,
        modifier =
            Modifier.fillMaxWidth()
                .background(palette.bgPaper)
                .padding(start = 14.dp, end = 14.dp, top = 14.dp, bottom = 6.dp)
                .semantics { heading() },
    )
    HorizontalDivider(thickness = 1.dp, color = palette.borderHairline)
}

@Composable
internal fun PlainListRow(
    glyph: LineGlyph,
    glyphTint: Color,
    title: String,
    subtitle: String?,
    trailingText: String?,
    showChevron: Boolean,
    palette: ReaderPalette,
    onClick: () -> Unit,
) {
    Row(
        modifier =
            Modifier.fillMaxWidth()
                .sizeIn(minHeight = 52.dp)
                .background(palette.bgSurface)
                .clickable(role = Role.Button, onClick = onClick)
                .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        GlyphIcon(glyph = glyph, tint = glyphTint, size = 19.dp)

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = palette.inkPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.inkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        if (!trailingText.isNullOrBlank()) {
            Text(
                text = trailingText,
                style = MaterialTheme.typography.labelMedium,
                color = palette.inkMuted,
            )
        }

        if (showChevron) {
            GlyphIcon(glyph = LineGlyph.ChevronRight, tint = palette.inkMuted, size = 16.dp)
        }
    }
    HorizontalDivider(thickness = 1.dp, color = palette.borderHairline)
}

@Composable
internal fun LoadMoreFooter(busy: Boolean, palette: ReaderPalette, onClick: () -> Unit) {
    Box(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        FilledTonalButton(
            onClick = onClick,
            enabled = !busy,
            colors =
                ButtonDefaults.filledTonalButtonColors(
                    containerColor = palette.bgSurfaceSubtle,
                    contentColor = palette.accent,
                ),
            border = BorderStroke(1.dp, palette.borderHairline),
            modifier = Modifier.sizeIn(minHeight = 44.dp),
        ) {
            Text(
                text = if (busy) "Loading…" else "Load more",
                style = MaterialTheme.typography.labelMedium.copy(fontSize = 13.sp),
            )
        }
    }
}

@Composable
internal fun EmptyListState(
    title: String,
    subtitle: String,
    palette: ReaderPalette,
    actionLabel: String?,
    onAction: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp),
            color = palette.inkPrimary,
            textAlign = TextAlign.Center,
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = palette.inkMuted,
            textAlign = TextAlign.Center,
        )
        if (!actionLabel.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(4.dp))
            Button(
                onClick = onAction,
                colors =
                    ButtonDefaults.buttonColors(
                        containerColor = palette.accent,
                        contentColor = palette.accentOn,
                    ),
                modifier = Modifier.sizeIn(minHeight = 44.dp),
            ) {
                Text(
                    text = actionLabel,
                    style = MaterialTheme.typography.labelMedium.copy(fontSize = 13.sp),
                )
            }
        }
    }
}
