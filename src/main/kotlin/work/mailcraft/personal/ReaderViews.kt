// SPDX-FileCopyrightText: MailCraft contributors
// SPDX-License-Identifier: MIT OR Apache-2.0

package work.mailcraft.personal

import androidx.compose.animation.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.pullToRefresh
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal fun Appearance.glyph() =
    when (this) {
        Appearance.System -> LineGlyph.SystemTheme
        Appearance.Light -> LineGlyph.Sun
        Appearance.Dark -> LineGlyph.Moon
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderViews(state: ReaderState, action: (String, String) -> Unit) {
    val palette = paletteFor(LocalAppearance.current.isDark())
    val nowSeconds by
        androidx.compose.runtime.produceState(System.currentTimeMillis() / 1000L) {
            while (true) {
                kotlinx.coroutines.delay(30_000)
                value = System.currentTimeMillis() / 1000L
            }
        }
    val today = currentCalendarDay(nowSeconds)
    val isDetail = state.screen == "detail"
    val positions = remember { ListPositions() }
    val selectedTab = if (state.folderShortcut) "folders" else state.screen
    var lastTab by remember { mutableStateOf(selectedTab) }
    if (!isDetail) SideEffect { lastTab = selectedTab }

    Box(
        modifier = Modifier.fillMaxSize().background(palette.bgPaper),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier.fillMaxSize().widthIn(max = 560.dp).background(palette.bgPaper)
        ) {
            ReaderTopBar(state = state, palette = palette, action = action)

            AnimatedContent(
                targetState = state.notice,
                transitionSpec = {
                    (fadeIn(tween(135)) +
                        expandVertically(tween(160), expandFrom = Alignment.Top)) togetherWith
                        (fadeOut(tween(85)) +
                            shrinkVertically(tween(120), shrinkTowards = Alignment.Top))
                },
                label = "Reader notice",
            ) { notice ->
                if (notice.isNotBlank())
                    Column {
                        NoticeBanner(notice, palette)
                        if (state.screen == "detail" && state.retryRead && state.detail != null)
                            androidx.compose.material3.TextButton(
                                enabled = !state.busy && !state.markingRead,
                                onClick = { action("retryRead", state.detail.id) },
                            ) {
                                Text("Retry marking read")
                            }
                        if (state.retryEdge != 0 || state.staleWindow)
                            androidx.compose.material3.TextButton(
                                onClick = { action("retryMore", "") }
                            ) {
                                Text(
                                    if (state.staleWindow) "Refresh mail" else "Retry loading mail"
                                )
                            }
                    }
            }

            CompositionLocalProvider(LocalListPositions provides positions) {
                val pull = rememberPullToRefreshState()
                val refreshing = state.busy && state.refreshing
                Box(
                    Modifier.weight(1f)
                        .fillMaxWidth()
                        .pullToRefresh(
                            isRefreshing = refreshing,
                            state = pull,
                            enabled = !isDetail && !state.busy,
                            onRefresh = { if (!state.busy && !isDetail) action("refresh", "") },
                        )
                ) {
                    ReaderPages(state, action, Modifier.fillMaxSize()) { page, dispatch ->
                        when (page.screen) {
                            "detail" ->
                                DetailContent(
                                    detail = page.detail,
                                    canFile = page.canFile,
                                    palette = palette,
                                    nowSeconds = nowSeconds,
                                    today = today,
                                    action = dispatch,
                                )
                            "codes" ->
                                CodesContent(
                                    state = page,
                                    palette = palette,
                                    nowSeconds = nowSeconds,
                                    action = dispatch,
                                )
                            "search" ->
                                SearchContent(
                                    state = page,
                                    palette = palette,
                                    nowSeconds = nowSeconds,
                                    today = today,
                                    action = dispatch,
                                )
                            "folders" ->
                                FoldersContent(state = page, palette = palette, action = dispatch)
                            "saved",
                            "folder" ->
                                FolderMessagesContent(
                                    state = page,
                                    palette = palette,
                                    nowSeconds = nowSeconds,
                                    today = today,
                                    action = dispatch,
                                )
                            else ->
                                InboxListContent(
                                    state = page,
                                    palette = palette,
                                    nowSeconds = nowSeconds,
                                    today = today,
                                    action = dispatch,
                                )
                        }
                    }
                    if (!isDetail)
                        PullToRefreshDefaults.Indicator(
                            state = pull,
                            isRefreshing = refreshing,
                            modifier = Modifier.align(Alignment.TopCenter),
                            color = palette.accent,
                            containerColor = palette.bgSurface,
                        )
                }
            }
            if (isDetail) MessageNavigation(state, palette, action)
            AnimatedVisibility(
                visible = !isDetail,
                enter =
                    expandVertically(tween(190), expandFrom = Alignment.Bottom) +
                        fadeIn(tween(145)),
                exit =
                    shrinkVertically(tween(155), shrinkTowards = Alignment.Bottom) +
                        fadeOut(tween(90)),
            ) {
                ReaderBottomNav(
                    screen = if (isDetail) lastTab else selectedTab,
                    palette = palette,
                    action = if (isDetail) { _, _ -> } else action,
                )
            }
        }
    }
}

@Composable
private fun ReaderTopBar(
    state: ReaderState,
    palette: ReaderPalette,
    action: (String, String) -> Unit,
) {
    val showBack = state.screen != "inbox"
    val title =
        when (state.screen) {
            "detail" -> state.detail?.folder?.ifBlank { "Inbox" } ?: "Message"
            "folder" -> state.folder.ifBlank { "Folder" }
            "codes" -> "Verification Codes"
            "search" -> "Search"
            "folders" -> "Folders"
            "saved" -> "Saved on device"
            "all" -> "All Mail"
            "unread" -> "MailCraft++"
            "important" -> "MailCraft++"
            else -> "MailCraft++"
        }
    val count = state.rows.size.toString() + if (state.more || state.offset > 0) "+" else ""
    val subtitle =
        when {
            state.busy -> "Updating…"
            state.screen == "detail" -> {
                val row = state.detail
                when {
                    row == null -> "Unavailable"
                    state.markingRead -> "Marking read…"
                    row.read -> "Read"
                    else -> "Unread"
                }
            }
            state.screen == "folder" ->
                state.folders.firstOrNull { it.name == state.folder }?.counts?.label
                    ?: "${state.rows.size} loaded"
            state.screen == "codes" -> {
                val codeCount = state.rows.count { it.code.isNotBlank() }
                if (codeCount == 1) "1 recent code" else "$codeCount recent codes"
            }
            state.screen == "search" ->
                if (state.query.isBlank()) "Mail, deadlines & codes"
                else if (count == "1") "1 result" else "$count results"
            state.screen == "saved" -> "Encrypted on this phone"
            state.screen == "all" -> "Newest first"
            state.screen == "folders" -> "${state.folders.size} folders"
            state.screen == "unread" -> "$count unread"
            state.screen == "important" -> "$count important"
            else -> "$count in Inbox"
        }

    Surface(color = palette.bgPaper, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.statusBarsPadding()) {
            Row(
                modifier =
                    Modifier.fillMaxWidth()
                        .sizeIn(minHeight = 56.dp)
                        .padding(start = if (showBack) 4.dp else 14.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AnimatedVisibility(
                    visible = showBack,
                    enter =
                        expandHorizontally(tween(180), expandFrom = Alignment.Start) +
                            fadeIn(tween(140)),
                    exit =
                        shrinkHorizontally(tween(150), shrinkTowards = Alignment.Start) +
                            fadeOut(tween(85)),
                ) {
                    AccessibleIconAction(
                        glyph = LineGlyph.Back,
                        contentDescription = "Back",
                        tint = palette.inkPrimary,
                        onClick = { if (showBack) action("back", "") },
                    )
                }

                Column(modifier = Modifier.weight(1f).padding(end = 6.dp)) {
                    AnimatedContent(
                        targetState = title,
                        transitionSpec = {
                            (fadeIn(tween(115, 65)) +
                                slideInVertically(tween(115, 65)) { it / 3 }) togetherWith
                                (fadeOut(tween(65)) + slideOutVertically(tween(65)) { -it / 4 })
                        },
                        label = "Reader title",
                    ) { heading ->
                        Text(
                            text = heading,
                            style = MaterialTheme.typography.titleMedium,
                            color = palette.inkPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        text = subtitle,
                        style =
                            MaterialTheme.typography.bodySmall.copy(
                                fontSize = 11.5.sp,
                                fontFeatureSettings = "tnum",
                            ),
                        color = palette.inkMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                if (state.screen != "detail")
                    AccessibleIconAction(
                        LineGlyph.Write,
                        "New message",
                        palette.accent,
                        !state.busy,
                    ) {
                        action("new", "")
                    }
                if (state.screen == "detail" && state.canFile)
                    state.detail?.let {
                        MessageStateActions(it, palette, !state.busy && !state.markingRead, action)
                    }
                SettingsButton { action("settings", "") }
            }

            if (state.busy || state.loadingEdge != 0) {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth().height(2.dp),
                    color = palette.accent,
                    trackColor = palette.borderHairline,
                )
            } else {
                HorizontalDivider(thickness = 1.dp, color = palette.borderHairline)
            }
        }
    }
}

@Composable
internal fun NoticeBanner(notice: String, palette: ReaderPalette) {
    Row(
        modifier =
            Modifier.fillMaxWidth()
                .background(palette.bgActiveTint)
                .padding(horizontal = 14.dp, vertical = 9.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = notice,
            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
            color = palette.inkPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
    HorizontalDivider(thickness = 1.dp, color = palette.borderHairline)
}

@Composable
private fun ReaderBottomNav(
    screen: String,
    palette: ReaderPalette,
    action: (String, String) -> Unit,
) {
    val inboxSelected =
        screen == "all" || screen == "inbox" || screen == "unread" || screen == "important"
    val codesSelected = screen == "codes"
    val searchSelected = screen == "search"
    val foldersSelected = screen == "folders" || screen == "folder" || screen == "saved"

    Surface(color = palette.bgSurface, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.navigationBarsPadding()) {
            HorizontalDivider(thickness = 1.dp, color = palette.borderHairline)
            Row(
                modifier =
                    Modifier.fillMaxWidth()
                        .height(66.dp)
                        .padding(horizontal = 6.dp)
                        .tabHighlight(screen, palette.bgActiveTint),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BottomNavItem(
                    label = "Inbox",
                    glyph = LineGlyph.Inbox,
                    selected = inboxSelected,
                    palette = palette,
                    modifier = Modifier.weight(1f),
                    onClick = { action("tab", "inbox") },
                )
                BottomNavItem(
                    label = "Codes",
                    glyph = LineGlyph.Key,
                    selected = codesSelected,
                    palette = palette,
                    modifier = Modifier.weight(1f),
                    onClick = { action("tab", "codes") },
                )
                BottomNavItem(
                    label = "Search",
                    glyph = LineGlyph.Search,
                    selected = searchSelected,
                    palette = palette,
                    modifier = Modifier.weight(1f),
                    onClick = { action("tab", "search") },
                )
                BottomNavItem(
                    label = "Folders",
                    glyph = LineGlyph.Folder,
                    selected = foldersSelected,
                    palette = palette,
                    modifier = Modifier.weight(1f),
                    onClick = { action("tab", "folders") },
                )
            }
        }
    }
}

@Composable
private fun BottomNavItem(
    label: String,
    glyph: LineGlyph,
    selected: Boolean,
    palette: ReaderPalette,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val contentColor by
        animateColorAsState(
            if (selected) palette.accent else palette.inkMuted,
            tween(150),
            label = "Tab tint",
        )
    val size by animateFloatAsState(if (selected) 1.08f else 1f, tween(170), label = "Tab emphasis")

    Column(
        modifier =
            modifier
                .sizeIn(minHeight = 52.dp)
                .clickable(role = Role.Tab, onClick = onClick)
                .semantics(mergeDescendants = true) {
                    this.selected = selected
                    role = Role.Tab
                    contentDescription = label
                },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            modifier =
                Modifier.width(54.dp).height(30.dp).graphicsLayer {
                    scaleX = size
                    scaleY = size
                },
            contentAlignment = Alignment.Center,
        ) {
            GlyphIcon(glyph = glyph, tint = contentColor, size = 20.dp)
        }
        Spacer(modifier = Modifier.height(3.dp))
        Text(
            text = label,
            style =
                MaterialTheme.typography.labelMedium.copy(
                    fontSize = 11.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                ),
            color = contentColor,
            maxLines = 1,
        )
    }
}

@Composable
private fun MessageNavigation(
    state: ReaderState,
    palette: ReaderPalette,
    action: (String, String) -> Unit,
) {
    Surface(color = palette.bgSurface) {
        Column(Modifier.navigationBarsPadding()) {
            HorizontalDivider(thickness = 1.dp, color = palette.borderHairline)
            if (state.canFile)
                state.detail?.let { MessageActions(it, palette, !state.busy, action) }
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val compact =
                    maxWidth < 240.dp * androidx.compose.ui.platform.LocalDensity.current.fontScale
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    androidx.compose.material3.TextButton(
                        enabled = !state.busy && state.canPrevious,
                        onClick = { action("previous", "") },
                    ) {
                        if (compact)
                            Box(
                                Modifier.graphicsLayer { rotationZ = 180f }
                                    .semantics { contentDescription = "Previous" }
                            ) {
                                GlyphIcon(
                                    LineGlyph.ChevronRight,
                                    androidx.compose.material3.LocalContentColor.current,
                                    24.dp,
                                )
                            }
                        else Text("Previous")
                    }
                    androidx.compose.material3.TextButton(
                        modifier = Modifier.weight(1f, fill = false),
                        enabled = !state.busy && state.detail != null,
                        onClick = { action("save", "") },
                    ) {
                        Text(if (state.saved) "Saved \u2713" else "Save to device")
                    }
                    androidx.compose.material3.TextButton(
                        enabled = !state.busy && state.canNext,
                        onClick = { action("next", "") },
                    ) {
                        if (compact)
                            Box(Modifier.semantics { contentDescription = "Next" }) {
                                GlyphIcon(
                                    LineGlyph.ChevronRight,
                                    androidx.compose.material3.LocalContentColor.current,
                                    24.dp,
                                )
                            }
                        else Text("Next")
                    }
                }
            }
        }
    }
}
