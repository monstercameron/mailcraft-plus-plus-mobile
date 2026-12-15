// SPDX-FileCopyrightText: MailCraft contributors
// SPDX-License-Identifier: MIT OR Apache-2.0

package work.mailcraft.personal

import androidx.compose.foundation.background
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

@Immutable
internal data class ReaderPalette(
    val bgPaper: Color,
    val bgSurface: Color,
    val bgSurfaceSubtle: Color,
    val bgActiveTint: Color,
    val bgChip: Color,
    val inkPrimary: Color,
    val inkSecondary: Color,
    val inkMuted: Color,
    val borderHairline: Color,
    val borderStrong: Color,
    val borderRail: Color,
    val accent: Color,
    val accentOn: Color,
    // Amber reserved strictly for urgent deadlines
    val urgentFg: Color,
    val urgentDot: Color,
    val urgentBg: Color,
    val urgentBorder: Color,
)

private val CoolPaperLight =
    ReaderPalette(
        bgPaper = Color(0xFFF4F7FA),
        bgSurface = Color(0xFFFFFFFF),
        bgSurfaceSubtle = Color(0xFFEAF0F6),
        bgActiveTint = Color(0xFFDCEBFF),
        bgChip = Color(0xFFE8EEF5),
        inkPrimary = Color(0xFF132030),
        inkSecondary = Color(0xFF415368),
        inkMuted = Color(0xFF53667C),
        borderHairline = Color(0xFFD6E0EB),
        borderStrong = Color(0xFFBCCBE0),
        borderRail = Color(0xFFC3D2E2),
        accent = Color(0xFF185AC6),
        accentOn = Color(0xFFFFFFFF),
        urgentFg = Color(0xFF944A00),
        urgentDot = Color(0xFFD97706),
        urgentBg = Color(0xFFFEF3DC),
        urgentBorder = Color(0xFFE8BD6B),
    )

private val BlueSlateDark =
    ReaderPalette(
        bgPaper = Color(0xFF101720),
        bgSurface = Color(0xFF16202C),
        bgSurfaceSubtle = Color(0xFF1B2736),
        bgActiveTint = Color(0xFF19365E),
        bgChip = Color(0xFF1E2C3C),
        inkPrimary = Color(0xFFE9F0F8),
        inkSecondary = Color(0xFFA9BBD0),
        inkMuted = Color(0xFF869AB1),
        borderHairline = Color(0xFF233244),
        borderStrong = Color(0xFF32465E),
        borderRail = Color(0xFF2C4058),
        accent = Color(0xFF63A1FF),
        accentOn = Color(0xFF081529),
        urgentFg = Color(0xFFF6B44B),
        urgentDot = Color(0xFFF59E0B),
        urgentBg = Color(0xFF2D2111),
        urgentBorder = Color(0xFF7A5318),
    )

private val ReaderTypography =
    Typography(
        titleMedium =
            TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.SemiBold,
                fontSize = 17.sp,
                lineHeight = 22.sp,
                letterSpacing = (-0.2).sp,
            ),
        titleSmall =
            TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp,
                lineHeight = 19.sp,
            ),
        bodyMedium =
            TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.Normal,
                fontSize = 14.sp,
                lineHeight = 20.sp,
            ),
        bodySmall =
            TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.Normal,
                fontSize = 12.5.sp,
                lineHeight = 17.sp,
            ),
        labelMedium =
            TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.SemiBold,
                fontSize = 11.5.sp,
                lineHeight = 15.sp,
            ),
        labelSmall =
            TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.Bold,
                fontSize = 10.5.sp,
                lineHeight = 14.sp,
                letterSpacing = 0.5.sp,
            ),
    )

internal fun paletteFor(dark: Boolean) = if (dark) BlueSlateDark else CoolPaperLight

@Composable
internal fun ReaderTheme(mode: Appearance, content: @Composable () -> Unit) {
    val dark = mode.isDark()
    val palette = paletteFor(dark)
    val colors = if (dark) darkColorScheme() else lightColorScheme()
    val scheme =
        colors.copy(
            primary = palette.accent,
            onPrimary = palette.accentOn,
            primaryContainer = palette.bgActiveTint,
            onPrimaryContainer = palette.accent,
            background = palette.bgPaper,
            onBackground = palette.inkPrimary,
            surface = palette.bgSurface,
            onSurface = palette.inkPrimary,
            surfaceVariant = palette.bgSurfaceSubtle,
            onSurfaceVariant = palette.inkSecondary,
            outline = palette.borderRail,
            outlineVariant = palette.borderHairline,
        )
    androidx.compose.runtime.CompositionLocalProvider(LocalAppearance provides mode) {
        MaterialTheme(colorScheme = scheme, typography = ReaderTypography, content = content)
    }
}
