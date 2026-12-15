// SPDX-FileCopyrightText: MailCraft contributors
// SPDX-License-Identifier: MIT OR Apache-2.0
package work.mailcraft.personal

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp

@Composable
internal fun SettingsButton(open: () -> Unit) {
    val focus = LocalFocusManager.current
    AccessibleIconAction(
        LineGlyph.Settings,
        "Settings",
        paletteFor(LocalAppearance.current.isDark()).inkSecondary,
    ) {
        focus.clearFocus()
        open()
    }
}

@Composable
internal fun SettingsScreen(
    signedIn: Boolean,
    alerts: Boolean = false,
    lockEnabled: Boolean = false,
    canScan: Boolean = false,
    changingAlerts: Boolean = false,
    changingLock: Boolean = false,
    error: String = "",
    onBack: () -> Unit,
    action: (String) -> Unit,
) {
    val mode = LocalAppearance.current
    val palette = paletteFor(mode.isDark())
    var confirmSignOut by remember(signedIn) { mutableStateOf(false) }
    Surface(Modifier.fillMaxSize().semantics { paneTitle = "Settings" }, color = palette.bgPaper) {
        Box(Modifier.safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 560.dp).fillMaxSize()) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AccessibleIconAction(
                        LineGlyph.Back,
                        "Back",
                        palette.inkPrimary,
                        onClick = onBack,
                    )
                    Text(
                        "Settings",
                        Modifier.semantics { heading() },
                        style = MaterialTheme.typography.titleMedium,
                        color = palette.inkPrimary,
                    )
                }
                HorizontalDivider(color = palette.borderHairline)
                if (signedIn && error.isNotBlank()) NoticeBanner(error, palette)
                Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 20.dp)) {
                    ListSectionTitle("READER", palette)
                    PlainListRow(
                        glyph = mode.glyph(),
                        glyphTint = palette.accent,
                        title = "Appearance",
                        subtitle =
                            if (mode == Appearance.System)
                                "System default (" + (if (mode.isDark()) "dark" else "light") + ")"
                            else mode.label,
                        trailingText = null,
                        showChevron = true,
                        palette = palette,
                    ) {
                        action("theme")
                    }
                    if (signedIn) {
                        SettingSwitch(
                            LineGlyph.Bell,
                            "Mail alerts",
                            "Check for mail about every 15 minutes. Notifications hide senders and message text.",
                            alerts,
                            changingAlerts,
                            palette,
                        ) {
                            action("alerts")
                        }

                        ListSectionTitle("SECURITY", palette)
                        SettingSwitch(
                            LineGlyph.Lock,
                            "App lock",
                            when {
                                !lockEnabled -> "Turn on to lock your mail when you leave the app."
                                canScan ->
                                    "Lock when you leave. Unlock with your fingerprint, face or password."
                                else -> "Lock when you leave. Sign in again to open your mail."
                            },
                            lockEnabled,
                            changingLock,
                            palette,
                        ) {
                            action("lock")
                        }
                        if (lockEnabled) {
                            PlainListRow(
                                LineGlyph.Shield,
                                palette.accent,
                                "Lock now",
                                null,
                                null,
                                false,
                                palette,
                            ) {
                                if (!changingLock) action("lockNow")
                            }
                        }
                    }

                    ListSectionTitle("APP", palette)
                    PlainListRow(
                        LineGlyph.Update,
                        palette.accent,
                        "Check for updates",
                        "MailCraft++ v${BuildConfig.VERSION_NAME}",
                        null,
                        true,
                        palette,
                    ) {
                        action("updates")
                    }
                    if (signedIn) {
                        PlainListRow(
                            LineGlyph.SignOut,
                            palette.inkSecondary,
                            "Sign out",
                            "Remove access on this phone",
                            null,
                            true,
                            palette,
                        ) {
                            if (!changingLock && !changingAlerts) confirmSignOut = true
                        }
                    } else {
                        Text(
                            "Unlock MailCraft++ to manage mail alerts and app lock.",
                            Modifier.padding(16.dp),
                            color = palette.inkMuted,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }
    }
    if (signedIn && confirmSignOut) {
        AlertDialog(
            onDismissRequest = { confirmSignOut = false },
            title = { Text("Sign out on this phone?") },
            text = { Text("Mail alerts will stop. You will need your password to sign in again.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmSignOut = false
                        action("signOut")
                    }
                ) {
                    Text("Sign out", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirmSignOut = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun SettingSwitch(
    glyph: LineGlyph,
    title: String,
    description: String,
    checked: Boolean,
    busy: Boolean,
    palette: ReaderPalette,
    toggle: () -> Unit,
) {
    Surface(color = palette.bgSurface) {
        Row(
            Modifier.fillMaxWidth()
                .toggleable(
                    checked,
                    enabled = !busy,
                    role = Role.Switch,
                    onValueChange = { toggle() },
                )
                .padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(Modifier.padding(top = 1.dp)) { GlyphIcon(glyph, palette.accent, 19.dp) }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.Medium,
                    color = palette.inkPrimary,
                )
                Text(
                    description,
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.inkMuted,
                )
            }
            Switch(
                checked = checked,
                colors =
                    SwitchDefaults.colors(
                        uncheckedThumbColor = palette.inkSecondary,
                        uncheckedBorderColor = palette.inkMuted,
                        uncheckedTrackColor = palette.bgSurfaceSubtle,
                    ),
                onCheckedChange = null,
                enabled = !busy,
                modifier = Modifier.align(Alignment.CenterVertically),
            )
        }
    }
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = palette.accent)
    else HorizontalDivider(color = palette.borderHairline)
}
