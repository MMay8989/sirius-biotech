package ru.siriusbiotech.app.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.delay
import ru.siriusbiotech.app.MssMenuLogo
import ru.siriusbiotech.app.data.AppState
import ru.siriusbiotech.app.data.MapVenueData
import ru.siriusbiotech.app.design.AppSpacing
import ru.siriusbiotech.app.design.MssBottomSheet
import ru.siriusbiotech.app.design.MssDivider
import ru.siriusbiotech.app.design.MssElevation
import ru.siriusbiotech.app.design.MssMotion
import ru.siriusbiotech.app.design.MssRadii
import ru.siriusbiotech.app.design.MssRouteActionBanner
import ru.siriusbiotech.app.design.MssScrollElevationShadow
import ru.siriusbiotech.app.design.MssTopBarActionButton
import ru.siriusbiotech.app.design.OfflineBanner
import ru.siriusbiotech.app.design.SiriusButton
import ru.siriusbiotech.app.design.SiriusButtonKind
import ru.siriusbiotech.app.design.SiriusColors
import ru.siriusbiotech.app.design.SwipeRefreshBox
import ru.siriusbiotech.app.design.WireIcons
import ru.siriusbiotech.app.design.WireText
import ru.siriusbiotech.app.design.mssMenuViewPress
import ru.siriusbiotech.app.design.mssSpringFromRight

private const val MENU_GRID_COLUMNS = 3
private val MENU_TILE_MAX_WIDTH = 110.dp
private val MENU_GRID_SPACING = 4.dp
private val MENU_HEADER_LOGO_WIDTH = 220.dp
private val MENU_HEADER_LOGO_COMPACT_WIDTH = 196.dp
private val MENU_HEADER_LOGO_MAX_HEIGHT = 120.dp

// Ensures the subtle spring-from-right entrance plays once per session mount
// and never flashes tiles invisible when popping back from sections.
private var homeMenuEntrancePlayed = false

private data class MssMenuItem(
    val id: String,
    val label: String,
    val icon: ImageVector,
    val badgeDot: Boolean = false,
    val badgeCount: Int = 0,
    val onClick: () -> Unit,
)

/**
 * Exact 3-column adaptation of MSS `com.eventicious.menu.n` (`GridCells`):
 * caps every tile at exact `110.dp` width and centers the 3-column block
 * horizontally via `Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally)`,
 * while gracefully shrinking on ultra-narrow viewports (`< 354.dp`) so the
 * 3-column grid never overflows or drops to 2 columns.
 */
private class MssThreeColumnGridCells(
    private val maxTileWidth: Dp = MENU_TILE_MAX_WIDTH,
    private val minSideMargin: Dp = 8.dp,
) : GridCells {
    override fun Density.calculateCrossAxisCellSizes(
        availableSize: Int,
        spacing: Int,
    ): List<Int> {
        val sidePx = minSideMargin.roundToPx() * 2
        val usable = (availableSize - sidePx).coerceAtLeast(0)
        val maxTilePx = maxTileWidth.roundToPx()
        val computedTilePx = ((usable - spacing * (MENU_GRID_COLUMNS - 1)) / MENU_GRID_COLUMNS)
            .coerceAtLeast(1)
        val tilePx = minOf(maxTilePx, computedTilePx)
        return List(MENU_GRID_COLUMNS) { tilePx }
    }

    override fun equals(other: Any?): Boolean =
        other is MssThreeColumnGridCells &&
            maxTileWidth == other.maxTileWidth &&
            minSideMargin == other.minSideMargin

    override fun hashCode(): Int = 31 * maxTileWidth.hashCode() + minSideMargin.hashCode()
}

/**
 * Authentic Moscow Startup Summit (MSS / Eventicious) root Menu screen
 * (`main_view.xml` + `com.eventicious.menu`) branded for Sirius Biotech 2027:
 * - Minimalist `#F2F3F7` canvas (harmonized dark `#10131C` in dark mode)
 * - Floating top-right Settings action (`icon_settings_24`) with scroll-driven
 *   `17.dp` `MssScrollElevationShadow` (`toolbar_shadow_animator.xml`)
 * - Centered `menu_logo_2027` (`220.dp` MSS header banner width)
 * - Exact 3-column open icon grid (`110.dp × 110.dp` tiles, `32.dp` MSS icons,
 *   `13.sp / 15.sp` centered labels, `mssMenuViewPress` & subtle `mssSpringFromRight`,
 *   unread badge pills) separated by a `20%` hairline divider from system items
 * - At most ONE slim MSS-native `MssRouteActionBanner` when user has an upcoming
 *   Floor-2 session or meeting. ZERO extra widgets, ZERO clutter, ZERO bottom bar.
 */
@Composable
fun HomeScreen(state: AppState) {
    val ru = state.lang != "en"
    val dark = SiriusColors.isDark
    val canvasColor = if (dark) SiriusColors.Background else Color(0xFFF2F3F7)
    val inkColor = if (dark) SiriusColors.Ink else Color(0xFF2A333D)
    val mutedColor = if (dark) SiriusColors.Muted else Color(0xFF8F9DAD)
    val dividerColor = inkColor.copy(alpha = 0.20f)
    val badgeRed = SiriusColors.Danger
    val badgeHalo = if (dark) canvasColor else SiriusColors.Surface
    val badgeOutline = SiriusColors.OutlineVariant

    var confirmLogout by remember { mutableStateOf(false) }

    val gridState = rememberLazyGridState()
    val scrolled by remember {
        derivedStateOf {
            gridState.firstVisibleItemIndex > 0 || gridState.firstVisibleItemScrollOffset > 0
        }
    }

    val shouldAnimateOnThisMount = remember { !homeMenuEntrancePlayed }
    val animatedTileIds = remember { mutableSetOf<String>() }
    var mountWindowOpen by remember { mutableStateOf(shouldAnimateOnThisMount) }

    LaunchedEffect(shouldAnimateOnThisMount) {
        if (shouldAnimateOnThisMount) {
            delay(1350L)
            homeMenuEntrancePlayed = true
            mountWindowOpen = false
        }
    }

    val unreadChats = if (state.isGuest) 0 else state.unreadChats
    val incomingPendingCount = if (state.isGuest) 0 else state.incomingPending.size
    val hasSavedProgram = !state.isGuest && (
        state.favoriteSessionIds.isNotEmpty() || state.sessions.any { it.scheduled }
    )
    val hasActiveMeetings = !state.isGuest && (
        state.meetings.any { it.status !in setOf("cancelled", "declined") } ||
            state.bookedPartnerSlots.isNotEmpty()
    )

    val nextFloor2Route = remember(
        state.sessions,
        state.favorites,
        state.meetings,
        state.bookedPartnerSlots,
        state.people,
        state.partners,
        state.profile,
    ) {
        val suggestions = state.upcomingRouteSuggestions()
        suggestions.firstOrNull { MapVenueData.poiMetaById(it.poiId) != null }
            ?: suggestions.firstOrNull()
    }

    // Minimalist MSS mainItems: show «Моя программа» only if user actually has favorited/enrolled
    // sessions, and show «Встречи» only if user actually has active meetings/booth bookings.
    val mainItems = buildList {
        add(
            MssMenuItem(
                id = "program",
                label = if (ru) "Программа" else "Program",
                icon = WireIcons.Calendar,
                onClick = { state.openProgram() },
            ),
        )
        if (hasSavedProgram) {
            add(
                MssMenuItem(
                    id = "my_schedule",
                    label = if (ru) "Моя программа" else "My schedule",
                    icon = WireIcons.Star,
                    onClick = { state.openMySchedule() },
                ),
            )
        }
        add(
            MssMenuItem(
                id = "people",
                label = if (ru) "Участники" else "People",
                icon = WireIcons.People,
                onClick = { state.openPeopleSearch() },
            ),
        )
        add(
            MssMenuItem(
                id = "chats",
                label = if (ru) "Сообщения" else "Messages",
                icon = WireIcons.Message,
                badgeCount = unreadChats,
                onClick = { state.openChats() },
            ),
        )
        if (hasActiveMeetings) {
            add(
                MssMenuItem(
                    id = "meetings",
                    label = if (ru) "Встречи" else "Meetings",
                    icon = WireIcons.Meeting,
                    badgeCount = incomingPendingCount,
                    onClick = { state.openMeetingsHub() },
                ),
            )
        }
        add(
            MssMenuItem(
                id = "map",
                label = if (ru) "Карта\nплощадки" else "Venue\nmap",
                icon = WireIcons.Map,
                onClick = { state.openMap() },
            ),
        )
        add(
            MssMenuItem(
                id = "news",
                label = if (ru) "Новости" else "News",
                icon = WireIcons.News,
                onClick = { state.openNewsFeed() },
            ),
        )
        add(
            MssMenuItem(
                id = "partners",
                label = if (ru) "Партнёры" else "Partners",
                icon = WireIcons.Hand,
                onClick = { state.openPartners() },
            ),
        )
    }

    // Exact MSS systemItems (Profile, Sign out / Sign in below hairline divider)
    val systemItems = listOf(
        MssMenuItem(
            id = "profile",
            label = if (ru) "Профиль" else "Profile",
            icon = WireIcons.Profile,
            onClick = { state.openProfile() },
        ),
        MssMenuItem(
            id = "auth_action",
            label = if (state.isGuest) {
                if (ru) "Войти" else "Sign in"
            } else {
                if (ru) "Выход" else "Sign out"
            },
            icon = WireIcons.Exit,
            onClick = {
                if (state.isGuest) {
                    homeMenuEntrancePlayed = false
                    state.openGuestLogin()
                } else {
                    confirmLogout = true
                }
            },
        ),
    )

    val gridCells = remember { MssThreeColumnGridCells() }
    val navBottomPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(canvasColor),
    ) {
        if (state.isOffline) {
            Box(modifier = Modifier.statusBarsPadding()) {
                OfflineBanner(lastSyncAt = state.lastSyncAt, onRetry = { state.refreshAll() })
            }
        }

        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .then(if (state.isOffline) Modifier else Modifier.statusBarsPadding()),
        ) {
            val compact = maxWidth < 340.dp
            val logoWidth = if (compact) MENU_HEADER_LOGO_COMPACT_WIDTH else MENU_HEADER_LOGO_WIDTH

            SwipeRefreshBox(
                refreshing = state.refreshing,
                onRefresh = { state.refreshAll() },
                modifier = Modifier.fillMaxSize(),
            ) {
                LazyVerticalGrid(
                    columns = gridCells,
                    state = gridState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        top = AppSpacing.actionBarSize,
                        bottom = navBottomPadding + 28.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(
                        space = MENU_GRID_SPACING,
                        alignment = Alignment.CenterVertically,
                    ),
                    horizontalArrangement = Arrangement.spacedBy(
                        space = MENU_GRID_SPACING,
                        alignment = Alignment.CenterHorizontally,
                    ),
                ) {
                    // 1. Centered MSS header logo (menu_logo_2027, 220dp banner width)
                    item(
                        key = "header",
                        contentType = "header",
                        span = { GridItemSpan(maxLineSpan) },
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 6.dp, bottom = if (compact) 16.dp else 22.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            MssMenuLogo(
                                size = logoWidth,
                                modifier = Modifier.heightIn(max = MENU_HEADER_LOGO_MAX_HEIGHT),
                            )
                        }
                    }

                    // 2. Primary 3-column MSS open icon grid
                    itemsIndexed(
                        items = mainItems,
                        key = { _, item -> item.id },
                        contentType = { _, _ -> "menu_tile" },
                    ) { index, item ->
                        val waveIndex = (index / MENU_GRID_COLUMNS) + (index % MENU_GRID_COLUMNS)
                        val animateEntrance = remember(item.id) {
                            mountWindowOpen && animatedTileIds.add(item.id)
                        }
                        MssMenuGridTile(
                            item = item,
                            inkColor = inkColor,
                            badgeColor = badgeRed,
                            badgeHaloColor = badgeHalo,
                            badgeOutlineColor = badgeOutline,
                            entranceIndex = waveIndex,
                            animateEntrance = animateEntrance,
                        )
                    }

                    // 3. Exact MSS hairline divider (16dp horizontal inset, 20% foreground ink)
                    item(
                        key = "divider",
                        contentType = "divider",
                        span = { GridItemSpan(maxLineSpan) },
                    ) {
                        MssDivider(
                            color = dividerColor,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                    }

                    // 4. Secondary system row (Profile | Exit / Sign in)
                    itemsIndexed(
                        items = systemItems,
                        key = { _, item -> item.id },
                        contentType = { _, _ -> "menu_tile" },
                    ) { index, item ->
                        val waveIndex = MENU_GRID_COLUMNS + index
                        val animateEntrance = remember(item.id) {
                            mountWindowOpen && animatedTileIds.add(item.id)
                        }
                        MssMenuGridTile(
                            item = item,
                            inkColor = inkColor,
                            badgeColor = badgeRed,
                            badgeHaloColor = badgeHalo,
                            badgeOutlineColor = badgeOutline,
                            entranceIndex = waveIndex,
                            animateEntrance = animateEntrance,
                        )
                    }

                    // 5. ONLY ONE slim MSS-native Floor-2 route banner when user has an upcoming session/meeting
                    if (nextFloor2Route != null) {
                        item(
                            key = "floor2_route_banner",
                            contentType = "route_banner",
                            span = { GridItemSpan(maxLineSpan) },
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 14.dp, start = 4.dp, end = 4.dp),
                            ) {
                                MssRouteActionBanner(
                                    suggestion = nextFloor2Route,
                                    ru = ru,
                                    onClick = {
                                        state.openMapWithRouteTo(
                                            poiId = nextFloor2Route.poiId,
                                            title = nextFloor2Route.title,
                                            subtitle = listOf(
                                                nextFloor2Route.timeLabel,
                                                nextFloor2Route.venueLabel,
                                            )
                                                .filter { it.isNotBlank() }
                                                .joinToString(" · "),
                                        )
                                    },
                                )
                            }
                        }
                    }
                }
            }

            // Floating MSS Settings TopAppBar + scroll-driven 17dp MssScrollElevationShadow
            MssMenuFloatingTopBar(
                scrolled = scrolled,
                canvasColor = canvasColor,
                inkColor = inkColor,
                settingsContentDescription = if (ru) "Настройки" else "Settings",
                onSettingsClick = { state.openSettings() },
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .zIndex(2f),
            )
        }
    }

    // Authentic MSS logout confirmation bottom sheet
    MssBottomSheet(
        visible = confirmLogout,
        onDismiss = { confirmLogout = false },
        useDialog = true,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            WireText(
                text = if (ru) "Выйти из аккаунта?" else "Sign out?",
                size = 18.sp,
                lineHeight = 24.sp,
                weight = FontWeight.Medium,
                color = inkColor,
                letterSpacing = 0.sp,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(8.dp))
            WireText(
                text = if (ru) {
                    "Вы сможете снова войти по коду участника или электронной почте."
                } else {
                    "You can sign back in anytime using your participant code or email."
                },
                size = 14.sp,
                lineHeight = 20.sp,
                color = mutedColor,
                letterSpacing = 0.sp,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(20.dp))
            SiriusButton(
                text = if (ru) "Выйти" else "Sign out",
                onClick = {
                    confirmLogout = false
                    homeMenuEntrancePlayed = false
                    state.logout()
                },
                kind = SiriusButtonKind.Primary,
                height = 52.dp,
            )
            Spacer(Modifier.height(8.dp))
            SiriusButton(
                text = if (ru) "Отмена" else "Cancel",
                onClick = { confirmLogout = false },
                kind = SiriusButtonKind.Secondary,
                height = 48.dp,
            )
        }
    }
}

@Composable
private fun MssMenuFloatingTopBar(
    scrolled: Boolean,
    canvasColor: Color,
    inkColor: Color,
    settingsContentDescription: String,
    onSettingsClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val barBgAlpha by animateFloatAsState(
        targetValue = if (scrolled) 0.96f else 0f,
        animationSpec = tween(
            durationMillis = if (scrolled) MssMotion.ToolbarShadowInMs else MssMotion.ToolbarShadowOutMs,
            easing = MssMotion.Standard,
        ),
        label = "MssMenuTopBarBgAlpha",
    )

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(AppSpacing.actionBarSize)
                .background(canvasColor.copy(alpha = barBgAlpha))
                .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MssTopBarActionButton(
                icon = WireIcons.Settings,
                contentDescription = settingsContentDescription,
                tint = inkColor,
                onClick = onSettingsClick,
            )
        }
        // Zero-layout-height overlay slot for the exact 17dp MSS toolbar drop shadow
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .layout { measurable, constraints ->
                    val placeable = measurable.measure(constraints.copy(minHeight = 0))
                    layout(placeable.width, 0) {
                        placeable.place(0, 0)
                    }
                },
        ) {
            MssScrollElevationShadow(scrolled = scrolled)
        }
    }
}

/**
 * Exact MSS menu tile (`com/eventicious/menu/components/a.java`):
 * - `110.dp × 110.dp` (`aspectRatio(1f)`), clipped `RoundedCornerShape(6.dp)`, `6.dp` horizontal padding.
 * - Split into two equal `weight(1f)` halves:
 *   - Top half: `32.dp × 32.dp` icon aligned `BottomCenter` + unread badge pill / dot at `TopEnd`.
 *   - Bottom half: `10.dp` top padding + `13.sp / 15.sp` regular centered label (`maxLines = 2`, `letterSpacing = 0.sp`).
 */
@Composable
private fun MssMenuGridTile(
    item: MssMenuItem,
    inkColor: Color,
    badgeColor: Color,
    badgeHaloColor: Color,
    badgeOutlineColor: Color,
    entranceIndex: Int,
    animateEntrance: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .mssSpringFromRight(index = entranceIndex, enabled = animateEntrance)
            .mssMenuViewPress()
            .aspectRatio(1f)
            .clip(RoundedCornerShape(MssRadii.ContentCard))
            .clickable(onClick = item.onClick)
            .padding(horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentAlignment = Alignment.BottomCenter,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = item.icon,
                    contentDescription = item.label.replace('\n', ' '),
                    tint = inkColor,
                    modifier = Modifier.size(32.dp),
                )
                MssMenuTileBadge(
                    badgeCount = item.badgeCount,
                    badgeDot = item.badgeDot,
                    badgeColor = badgeColor,
                    haloColor = badgeHaloColor,
                    outlineColor = badgeOutlineColor,
                    modifier = Modifier.align(Alignment.TopEnd),
                )
            }
        }
        WireText(
            text = item.label,
            size = 13.sp,
            lineHeight = 15.sp,
            weight = FontWeight.Normal,
            color = inkColor,
            letterSpacing = 0.sp,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .padding(top = 10.dp),
        )
    }
}

@Composable
private fun MssMenuTileBadge(
    badgeCount: Int,
    badgeDot: Boolean,
    badgeColor: Color,
    haloColor: Color,
    outlineColor: Color,
    modifier: Modifier = Modifier,
) {
    val showPill = badgeCount > 0
    val showDot = !showPill && badgeDot

    AnimatedVisibility(
        visible = showPill,
        enter = scaleIn(
            animationSpec = tween(MssMotion.CrossfadeMs, easing = MssMotion.Standard),
            initialScale = 0f,
        ) + fadeIn(tween(MssMotion.CrossfadeMs, easing = MssMotion.Standard)),
        exit = scaleOut(
            animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
            targetScale = 0f,
        ) + fadeOut(tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard)),
        modifier = modifier.offset(x = 8.dp, y = (-6).dp),
    ) {
        Box(
            modifier = Modifier
                .shadow(MssElevation.Badge, CircleShape)
                .defaultMinSize(minWidth = 18.dp, minHeight = 18.dp)
                .clip(CircleShape)
                .background(badgeColor)
                .border(1.5.dp, haloColor, CircleShape)
                .padding(horizontal = 5.dp, vertical = 1.dp),
            contentAlignment = Alignment.Center,
        ) {
            WireText(
                text = if (badgeCount > 99) "99+" else badgeCount.toString(),
                size = 10.sp,
                lineHeight = 12.sp,
                weight = FontWeight.Bold,
                color = Color.White,
                letterSpacing = 0.sp,
                maxLines = 1,
                softWrap = false,
            )
        }
    }

    // Exact MSS com.eventicious.compose.q.t unread dot (10dp halo, 7dp core, 0.2dp outline)
    AnimatedVisibility(
        visible = showDot,
        enter = scaleIn(
            animationSpec = tween(MssMotion.CrossfadeMs, easing = MssMotion.Standard),
            initialScale = 0f,
        ) + fadeIn(tween(MssMotion.CrossfadeMs, easing = MssMotion.Standard)),
        exit = scaleOut(
            animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
            targetScale = 0f,
        ) + fadeOut(tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard)),
        modifier = modifier.offset(x = 6.dp, y = (-6).dp),
    ) {
        Canvas(modifier = Modifier.size(10.dp)) {
            drawCircle(
                color = haloColor,
                radius = 5.dp.toPx(),
            )
            drawCircle(
                color = badgeColor,
                radius = 3.5.dp.toPx(),
            )
            drawCircle(
                color = outlineColor,
                radius = 5.dp.toPx(),
                style = Stroke(width = 0.2.dp.toPx()),
            )
        }
    }
}
