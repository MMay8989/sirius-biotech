package ru.siriusbiotech.app.design

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.zIndex
import kotlin.jvm.JvmName
import kotlinx.coroutines.delay
import ru.siriusbiotech.app.AppFontFamily
import ru.siriusbiotech.app.data.AppNotification
import ru.siriusbiotech.app.data.AppNotificationKind
import ru.siriusbiotech.app.data.AppState
import ru.siriusbiotech.app.data.MainTab
import ru.siriusbiotech.app.data.UpcomingRouteSuggestion
import ru.siriusbiotech.app.data.initialsOf
import ru.siriusbiotech.app.rememberRemoteBitmap

// =============================================================================
// Authentic MSS Shared Components (100% Pure KMP commonMain)
// =============================================================================

/**
 * Exact MSS top app bar (`?attr/actionBarSize = 56dp`, `icon_back_24` `←` with `48dp` target,
 * `titleLargeEmphasized` `20sp/26sp Medium`, `letterSpacing = 0sp`, `contentInsetEnd = 12dp`,
 * and scroll-driven `17dp` `MssScrollElevationShadow` draped cleanly below the bar).
 */
@Composable
fun MssTopBar(
    title: String,
    onBack: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    scrolled: Boolean = false,
    applyStatusBarsPadding: Boolean = true,
    navigationIcon: ImageVector = WireIcons.Back,
    backContentDescription: String = "Назад",
    backgroundColor: Color = SiriusColors.Surface,
    contentColor: Color = SiriusColors.Ink,
    showBottomDivider: Boolean = false,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .zIndex(2f),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(backgroundColor)
                .then(if (applyStatusBarsPadding) Modifier.statusBarsPadding() else Modifier),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(AppSpacing.actionBarSize)
                    .padding(
                        start = if (onBack != null) 4.dp else AppSpacing.viewMargin,
                        end = 12.dp,
                    ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (onBack != null) {
                    Box(
                        modifier = Modifier
                            .size(AppSpacing.touchTarget)
                            .clip(CircleShape)
                            .mssMenuViewPress()
                            .clickable(onClick = onBack),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = navigationIcon,
                            contentDescription = backContentDescription,
                            tint = contentColor,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.Center,
                ) {
                    WireText(
                        text = title,
                        size = 20.sp,
                        lineHeight = 26.sp,
                        weight = FontWeight.Medium,
                        color = contentColor,
                        letterSpacing = 0.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!subtitle.isNullOrBlank()) {
                        WireText(
                            text = subtitle,
                            size = 12.sp,
                            lineHeight = 16.sp,
                            weight = FontWeight.Normal,
                            color = SiriusColors.Muted,
                            letterSpacing = 0.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                actions()
            }
            if (showBottomDivider && !scrolled) {
                MssDivider()
            }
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
 * Exact MSS `48dp` toolbar action icon button (`@dimen/button_width` × `@dimen/button_height`)
 * with `mssMenuViewPress()` feedback and optional `badge.xml` (`10dp` red dot with white halo).
 */
@Composable
fun MssTopBarActionButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tint: Color = SiriusColors.Ink,
    showBadgeDot: Boolean = false,
) {
    Box(
        modifier = modifier
            .size(AppSpacing.touchTarget)
            .clip(CircleShape)
            .mssMenuViewPress(enabled = enabled)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(24.dp),
        )
        if (showBadgeDot) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 10.dp, end = 10.dp)
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(SiriusColors.Danger)
                    .border(1.5.dp, SiriusColors.Surface, CircleShape),
            )
        }
    }
}

/**
 * Exact MSS `res/layout/search_input_view.xml` (`SearchInputView.java`) search input:
 * - Default bar mode (`filledStyle = false`): `56dp` (`?attr/actionBarSize`) tall, `56dp` back/search
 *   leading icon (`#8F9DAD`), `16sp Medium` input text, animated `56dp` clear button (`icon_close_24`),
 *   and bottom `1dp` `MaterialDivider` (`#E9EBEF`).
 * - Filled box mode (`filledStyle = true`): matches `event_search_edit_text_background.xml` / Compose `n1.java`
 *   (`8dp` corners, `#F4F5F7` `surfaceContainerHigh`, `1.5dp` focus border).
 */
@Composable
fun MssSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String = "Поиск",
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    onSearch: (() -> Unit)? = null,
    showDivider: Boolean = true,
    filledStyle: Boolean = false,
    enabled: Boolean = true,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()

    if (filledStyle) {
        val shape = MssShapes.Input
        val borderColor by animateColorAsState(
            targetValue = if (focused) SiriusColors.Accent else Color.Transparent,
            animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
            label = "MssSearchFocusBorder",
        )
        val containerBg by animateColorAsState(
            targetValue = if (focused) SiriusColors.Surface else SiriusColors.SurfaceContainerHigh,
            animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
            label = "MssSearchContainerBg",
        )
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = modifier.fillMaxWidth(),
            enabled = enabled,
            singleLine = true,
            textStyle = TextStyle(
                fontFamily = AppFontFamily,
                fontSize = 15.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.Normal,
                letterSpacing = 0.sp,
                color = if (enabled) SiriusColors.Ink else SiriusColors.Ink.copy(alpha = 0.6f),
            ),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onSearch?.invoke() }),
            interactionSource = interactionSource,
            cursorBrush = SolidColor(SiriusColors.Accent),
            decorationBox = { inner ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = AppSpacing.minInteractive)
                        .clip(shape)
                        .background(containerBg)
                        .then(
                            if (borderColor != Color.Transparent) {
                                Modifier.border(1.5.dp, borderColor, shape)
                            } else {
                                Modifier
                            },
                        )
                        .padding(start = 12.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = WireIcons.InputSearch,
                        contentDescription = null,
                        tint = SiriusColors.Muted,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.width(10.dp))
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (value.isEmpty() && placeholder.isNotBlank()) {
                            WireText(
                                text = placeholder,
                                size = 15.sp,
                                lineHeight = 20.sp,
                                color = SiriusColors.Muted,
                                letterSpacing = 0.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        inner()
                    }
                    AnimatedVisibility(
                        visible = value.isNotEmpty() && enabled,
                        enter = fadeIn(tween(150, easing = MssMotion.Standard)) +
                            scaleIn(tween(150, easing = MssMotion.Standard), initialScale = 0.8f),
                        exit = fadeOut(tween(120, easing = MssMotion.Standard)) +
                            scaleOut(tween(120, easing = MssMotion.Standard), targetScale = 0.8f),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .mssMenuViewPress()
                                .clickable { onValueChange("") },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = WireIcons.Close,
                                contentDescription = "Очистить",
                                tint = SiriusColors.Muted,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            },
        )
        return
    }

    // Exact search_input_view.xml layout (56dp bar + back/search + 16sp medium + animated clear + MaterialDivider)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(SiriusColors.Surface),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(AppSpacing.actionBarSize),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onBack != null) {
                Box(
                    modifier = Modifier
                        .size(AppSpacing.actionBarSize)
                        .clip(CircleShape)
                        .mssMenuViewPress()
                        .clickable(onClick = onBack),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = WireIcons.Back,
                        contentDescription = "Назад",
                        tint = SiriusColors.Muted,
                        modifier = Modifier.size(24.dp),
                    )
                }
            } else {
                Box(
                    modifier = Modifier.size(AppSpacing.touchTarget),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = WireIcons.InputSearch,
                        contentDescription = null,
                        tint = SiriusColors.Muted,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }

            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                enabled = enabled,
                singleLine = true,
                textStyle = TextStyle(
                    fontFamily = AppFontFamily,
                    fontSize = 16.sp,
                    lineHeight = 22.sp,
                    fontWeight = FontWeight.Medium,
                    letterSpacing = 0.sp,
                    color = if (enabled) SiriusColors.Ink else SiriusColors.Ink.copy(alpha = 0.6f),
                ),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearch?.invoke() }),
                interactionSource = interactionSource,
                cursorBrush = SolidColor(SiriusColors.Accent),
                decorationBox = { inner ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(end = if (value.isEmpty()) 16.dp else 0.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        if (value.isEmpty() && placeholder.isNotBlank()) {
                            WireText(
                                text = placeholder,
                                size = 16.sp,
                                lineHeight = 22.sp,
                                weight = FontWeight.Medium,
                                color = SiriusColors.Muted,
                                letterSpacing = 0.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        inner()
                    }
                },
            )

            AnimatedVisibility(
                visible = value.isNotEmpty() && enabled,
                enter = fadeIn(tween(150, easing = MssMotion.Standard)) +
                    scaleIn(tween(150, easing = MssMotion.Standard), initialScale = 0.8f),
                exit = fadeOut(tween(120, easing = MssMotion.Standard)) +
                    scaleOut(tween(120, easing = MssMotion.Standard), targetScale = 0.8f),
            ) {
                Box(
                    modifier = Modifier
                        .size(AppSpacing.actionBarSize)
                        .clip(CircleShape)
                        .mssMenuViewPress()
                        .clickable { onValueChange("") },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = WireIcons.Close,
                        contentDescription = "Очистить",
                        tint = SiriusColors.Muted,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
        }
        if (showDivider) {
            MssDivider()
        }
    }
}

/**
 * Tab descriptor matching `res/layout/tab_item_view.xml` (`icon` + `text1` + `#badgeView`)
 * and Compose `PrimaryTabRow` (`q.A` optional unread dot).
 */
data class MssTabItem(
    val label: String,
    val icon: ImageVector? = null,
    val badgeCount: Int = 0,
    val badgeDot: Boolean = false,
)

/**
 * Exact MSS `tab_item_view.xml` + `pager_tab_indicator.xml` + Compose `PrimaryTabRow` (`q.A`):
 * - `24dp` optional icon (`8dp` top margin) + `14sp/20sp Medium` label (`letterSpacing = 0sp`).
 * - Circular red badge (`#FB1616`, `1dp` elevation, `4dp` padding) or `6dp` unread dot.
 * - Smooth `3dp` sliding underline indicator (`FastOutExtraSlowIn`, `200ms`) with `2dp` top corners.
 */
@Composable
fun MssTabRow(
    tabs: List<MssTabItem>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    scrollable: Boolean = false,
    indicatorColor: Color = SiriusColors.Accent,
    selectedColor: Color = SiriusColors.Accent,
    unselectedColor: Color = SiriusColors.Muted,
    containerColor: Color = SiriusColors.Surface,
    showDivider: Boolean = true,
) {
    if (tabs.isEmpty()) return
    val clampedIndex = selectedIndex.coerceIn(0, tabs.lastIndex)
    val hasIcons = tabs.any { it.icon != null }
    val tabMinHeight = if (hasIcons) 58.dp else 48.dp
    val indicatorInset = 2.dp

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(containerColor),
    ) {
        if (!scrollable) {
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val tabWidth = maxWidth / tabs.size
                val indicatorTargetX = tabWidth * clampedIndex + indicatorInset
                val animatedIndicatorX by animateDpAsState(
                    targetValue = indicatorTargetX,
                    animationSpec = tween(
                        durationMillis = MssMotion.ShortAnimMs,
                        easing = MssMotion.FastOutExtraSlowIn,
                    ),
                    label = "MssTabIndicatorX",
                )
                val indicatorWidth = (tabWidth - indicatorInset * 2).coerceAtLeast(16.dp)

                Box(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = tabMinHeight),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        tabs.forEachIndexed { index, item ->
                            MssTabCell(
                                item = item,
                                selected = index == clampedIndex,
                                selectedColor = selectedColor,
                                unselectedColor = unselectedColor,
                                minHeight = tabMinHeight,
                                onClick = { onSelect(index) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .offset(x = animatedIndicatorX)
                            .width(indicatorWidth)
                            .height(3.dp)
                            .clip(MssShapes.TabIndicatorTop)
                            .background(indicatorColor),
                    )
                }
            }
        } else {
            val scrollState = rememberScrollState()
            val density = LocalDensity.current
            val bounds = remember(tabs.size) {
                mutableStateListOf<Pair<Float, Float>>().apply {
                    repeat(tabs.size) { add(0f to 0f) }
                }
            }
            val selectedBounds = bounds.getOrElse(clampedIndex) { 0f to 0f }
            val targetX = with(density) { selectedBounds.first.toDp() } + indicatorInset
            val targetW = (with(density) { selectedBounds.second.toDp() } - indicatorInset * 2).coerceAtLeast(0.dp)
            val animatedX by animateDpAsState(
                targetValue = targetX,
                animationSpec = tween(
                    durationMillis = MssMotion.ShortAnimMs,
                    easing = MssMotion.FastOutExtraSlowIn,
                ),
                label = "MssScrollableTabIndicatorX",
            )
            val animatedW by animateDpAsState(
                targetValue = targetW,
                animationSpec = tween(
                    durationMillis = MssMotion.ShortAnimMs,
                    easing = MssMotion.FastOutExtraSlowIn,
                ),
                label = "MssScrollableTabIndicatorW",
            )

            LaunchedEffect(clampedIndex, selectedBounds) {
                val left = selectedBounds.first.toInt()
                val width = selectedBounds.second.toInt()
                if (width > 0) {
                    val targetScroll = (left - width / 2).coerceAtLeast(0)
                    scrollState.animateScrollTo(
                        value = targetScroll.coerceAtMost(scrollState.maxValue),
                        animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.FastOutExtraSlowIn),
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(scrollState),
            ) {
                Row(
                    modifier = Modifier
                        .defaultMinSize(minHeight = tabMinHeight)
                        .padding(horizontal = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    tabs.forEachIndexed { index, item ->
                        MssTabCell(
                            item = item,
                            selected = index == clampedIndex,
                            selectedColor = selectedColor,
                            unselectedColor = unselectedColor,
                            minHeight = tabMinHeight,
                            onClick = { onSelect(index) },
                            modifier = Modifier
                                .padding(horizontal = 10.dp)
                                .onPlaced { coords ->
                                    if (index in bounds.indices) {
                                        bounds[index] = coords.positionInParent().x to coords.size.width.toFloat()
                                    }
                                },
                        )
                    }
                }
                if (animatedW > 0.dp) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .offset(x = animatedX)
                            .width(animatedW)
                            .height(3.dp)
                            .clip(MssShapes.TabIndicatorTop)
                            .background(indicatorColor),
                    )
                }
            }
        }
        if (showDivider) {
            MssDivider()
        }
    }
}

/**
 * Text-only convenience overload for [MssTabRow].
 */
@JvmName("MssTextTabRow")
@Composable
fun MssTabRow(
    titles: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    scrollable: Boolean = false,
    indicatorColor: Color = SiriusColors.Accent,
    selectedColor: Color = SiriusColors.Accent,
    unselectedColor: Color = SiriusColors.Muted,
    containerColor: Color = SiriusColors.Surface,
    showDivider: Boolean = true,
) {
    MssTabRow(
        tabs = remember(titles) { titles.map { MssTabItem(label = it) } },
        selectedIndex = selectedIndex,
        onSelect = onSelect,
        modifier = modifier,
        scrollable = scrollable,
        indicatorColor = indicatorColor,
        selectedColor = selectedColor,
        unselectedColor = unselectedColor,
        containerColor = containerColor,
        showDivider = showDivider,
    )
}

@Composable
private fun MssTabCell(
    item: MssTabItem,
    selected: Boolean,
    selectedColor: Color,
    unselectedColor: Color,
    minHeight: Dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val contentColor by animateColorAsState(
        targetValue = if (selected) selectedColor else unselectedColor,
        animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
        label = "MssTabTint",
    )
    Column(
        modifier = modifier
            .defaultMinSize(minHeight = minHeight)
            .mssMenuViewPress()
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        if (item.icon != null) {
            Box(
                modifier = Modifier.padding(top = 8.dp),
                contentAlignment = Alignment.TopEnd,
            ) {
                Icon(
                    imageVector = item.icon,
                    contentDescription = item.label,
                    tint = contentColor,
                    modifier = Modifier.size(24.dp),
                )
                if (item.badgeCount > 0) {
                    Box(
                        modifier = Modifier
                            .offset(x = 8.dp, y = (-4).dp)
                            .shadow(MssElevation.Badge, CircleShape)
                            .defaultMinSize(minWidth = 18.dp, minHeight = 18.dp)
                            .clip(CircleShape)
                            .background(SiriusColors.Danger)
                            .padding(horizontal = AppSpacing.badgePadding, vertical = 2.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        WireText(
                            text = if (item.badgeCount > 99) "99+" else item.badgeCount.toString(),
                            size = 11.sp,
                            lineHeight = 12.sp,
                            weight = FontWeight.Medium,
                            color = Color.White,
                            letterSpacing = 0.sp,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                } else if (item.badgeDot) {
                    Box(
                        modifier = Modifier
                            .offset(x = 3.dp, y = (-2).dp)
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(SiriusColors.Danger)
                            .border(1.dp, SiriusColors.Surface, CircleShape),
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            WireText(
                text = item.label,
                size = 14.sp,
                lineHeight = 20.sp,
                weight = FontWeight.Medium,
                color = contentColor,
                letterSpacing = 0.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(bottom = 6.dp),
            )
        } else {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
                modifier = Modifier.padding(vertical = 10.dp),
            ) {
                WireText(
                    text = item.label,
                    size = 14.sp,
                    lineHeight = 20.sp,
                    weight = FontWeight.Medium,
                    color = contentColor,
                    letterSpacing = 0.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (item.badgeCount > 0) {
                    Spacer(Modifier.width(6.dp))
                    Box(
                        modifier = Modifier
                            .defaultMinSize(minWidth = 18.dp, minHeight = 18.dp)
                            .clip(CircleShape)
                            .background(SiriusColors.Danger)
                            .padding(horizontal = 5.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        WireText(
                            text = if (item.badgeCount > 99) "99+" else item.badgeCount.toString(),
                            size = 11.sp,
                            lineHeight = 12.sp,
                            weight = FontWeight.Medium,
                            color = Color.White,
                            letterSpacing = 0.sp,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                } else if (item.badgeDot) {
                    Spacer(Modifier.width(8.dp))
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(SiriusColors.Danger),
                    )
                }
            }
        }
    }
}

/**
 * Authentic MSS filter chip aligned to `location_item_view.xml` (`20dp` pill radius,
 * `16dp` horizontal padding, `4dp..8dp` vertical padding) + `tag_selection_item_view.xml`
 * (`12dp` color dot) with smooth animated selection state and `mssMenuViewPress()`.
 */
@Composable
fun MssFilterChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: ImageVector? = null,
    dotColor: Color? = null,
    count: Int? = null,
    enabled: Boolean = true,
    selectedContainerColor: Color = SiriusColors.Accent,
    selectedContentColor: Color = Color.White,
) {
    val shape = MssShapes.FilterChip
    val containerColor by animateColorAsState(
        targetValue = if (selected) selectedContainerColor else SiriusColors.Surface,
        animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
        label = "MssChipContainer",
    )
    val contentColor by animateColorAsState(
        targetValue = if (selected) selectedContentColor else SiriusColors.Ink,
        animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
        label = "MssChipContent",
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) selectedContainerColor else SiriusColors.OutlineVariant,
        animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
        label = "MssChipBorder",
    )

    Row(
        modifier = modifier
            .defaultMinSize(minHeight = 36.dp)
            .clip(shape)
            .background(containerColor)
            .border(1.dp, borderColor, shape)
            .mssMenuViewPress(enabled = enabled)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (dotColor != null) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(if (selected) selectedContentColor else dotColor),
            )
            Spacer(Modifier.width(7.dp))
        } else if (leadingIcon != null) {
            Icon(
                imageVector = leadingIcon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(15.dp),
            )
            Spacer(Modifier.width(6.dp))
        }
        WireText(
            text = text,
            size = 14.sp,
            lineHeight = 18.sp,
            weight = FontWeight.Medium,
            color = contentColor,
            letterSpacing = 0.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            softWrap = false,
        )
        if (count != null && count > 0) {
            Spacer(Modifier.width(6.dp))
            WireText(
                text = count.toString(),
                size = 12.sp,
                lineHeight = 16.sp,
                weight = FontWeight.Medium,
                color = if (selected) selectedContentColor.copy(alpha = 0.85f) else SiriusColors.Muted,
                letterSpacing = 0.sp,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

/**
 * Exact `res/layout/filters_header_item_view.xml` (`com.eventicious.ui.schedule.tags.e`):
 * `50dp` horizontal margin, `28dp` top/bottom spacing, `16sp Bold` centered title,
 * and `14sp / 22sp` centered description with optional `11dp` `icon_tags_11` glyph.
 */
@Composable
fun MssFiltersHeader(
    title: String,
    description: String? = null,
    modifier: Modifier = Modifier,
    showTagsGlyph: Boolean = false,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 50.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        WireText(
            text = title,
            size = 16.sp,
            lineHeight = 22.sp,
            weight = FontWeight.Bold,
            color = SiriusColors.Ink,
            letterSpacing = 0.sp,
            textAlign = TextAlign.Center,
        )
        if (!description.isNullOrBlank()) {
            Spacer(Modifier.height(8.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                if (showTagsGlyph) {
                    Icon(
                        imageVector = WireIcons.TagsSmall,
                        contentDescription = null,
                        tint = Color.Unspecified,
                        modifier = Modifier.size(11.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                }
                WireText(
                    text = description,
                    size = 14.sp,
                    lineHeight = 22.sp,
                    weight = FontWeight.Normal,
                    color = SiriusColors.Muted,
                    letterSpacing = 0.sp,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/**
 * Exact MSS section/content card supporting both:
 * - Standard MSS card (`sheetStyle = false`): `12dp` radius (`MssShapes.Control`), `#FFFFFF` surface,
 *   `1dp` `#E9EBEF` hairline border, `1dp` `shadowElevation`.
 * - MSS `Widget.Eventicious.ContentCard` / Compose `q.i` (`sheetStyle = true`): `10dp` horizontal outer margin,
 *   top-only `6dp` corners, `1dp` shadow elevation, `12dp` inner content padding.
 */
@Composable
fun MssSectionCard(
    modifier: Modifier = Modifier,
    title: String? = null,
    actionText: String? = null,
    onAction: (() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    shape: Shape = MssShapes.Control,
    containerColor: Color = SiriusColors.Surface,
    borderColor: Color = SiriusColors.OutlineVariant,
    elevation: Dp = MssElevation.ContentCard,
    sheetStyle: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val resolvedShape = if (sheetStyle) MssShapes.ContentCardTop else shape
    val resolvedPadding = if (sheetStyle && contentPadding == PaddingValues(16.dp)) {
        PaddingValues(AppSpacing.contentCardPadding)
    } else {
        contentPadding
    }
    val outerModifier = if (sheetStyle) {
        modifier
            .fillMaxWidth()
            .padding(start = AppSpacing.contentCardMarginH, end = AppSpacing.contentCardMarginH, top = 1.dp)
    } else {
        modifier.fillMaxWidth()
    }

    var cardModifier = outerModifier
        .then(if (elevation > 0.dp && !SiriusColors.isDark) Modifier.shadow(elevation, resolvedShape) else Modifier)
        .clip(resolvedShape)
        .background(containerColor)
    if (borderColor != Color.Transparent) {
        cardModifier = cardModifier.border(1.dp, borderColor, resolvedShape)
    }
    if (onClick != null) {
        cardModifier = cardModifier
            .mssMenuViewPress()
            .clickable(onClick = onClick)
    }

    Column(modifier = cardModifier.padding(resolvedPadding)) {
        if (!title.isNullOrBlank()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                WireText(
                    text = title,
                    size = 16.sp,
                    lineHeight = 24.sp,
                    weight = FontWeight.Medium,
                    color = SiriusColors.Ink,
                    letterSpacing = 0.sp,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!actionText.isNullOrBlank() && onAction != null) {
                    WireText(
                        text = actionText,
                        size = 14.sp,
                        lineHeight = 20.sp,
                        weight = FontWeight.Medium,
                        color = SiriusColors.Accent,
                        letterSpacing = 0.sp,
                        modifier = Modifier
                            .clip(MssShapes.Badge)
                            .mssMenuViewPress()
                            .clickable(onClick = onAction)
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
        content()
    }
}

/**
 * Exact MSS `MaterialDivider` (`1dp` height, `ev_sys_outlineVariant` `#E9EBEF`).
 */
@Composable
fun MssDivider(
    modifier: Modifier = Modifier,
    color: Color = SiriusColors.OutlineVariant,
    thickness: Dp = AppSpacing.dividerThickness,
    startIndent: Dp = 0.dp,
    endIndent: Dp = 0.dp,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = startIndent, end = endIndent)
            .height(thickness)
            .background(color),
    )
}

/**
 * Authentic MSS circular avatar (`56dp` default per `attendee_item.xml`, `#EBF1FC` placeholder,
 * `300ms` smooth remote photo fade-in, optional `attendee_item_auth_indicator.xml` online badge).
 */
@Composable
fun MssAvatar(
    name: String,
    avatarUrl: String? = null,
    size: Dp = 56.dp,
    modifier: Modifier = Modifier,
    online: Boolean? = null,
    borderColor: Color = SiriusColors.OutlineVariant,
    onClick: (() -> Unit)? = null,
) {
    val bitmap = rememberRemoteBitmap(avatarUrl.orEmpty())
    val imageAlpha by animateFloatAsState(
        targetValue = if (bitmap != null) 1f else 0f,
        animationSpec = tween(MssMotion.ImageFadeMs, easing = MssMotion.Standard),
        label = "MssAvatarBitmapAlpha",
    )
    val initials = remember(name) { initialsOf(name) }
    val indicatorSize = (size.value * 0.28f).coerceIn(10f, 16.dp.value).dp

    Box(modifier = modifier.size(size)) {
        var circleModifier = Modifier
            .fillMaxSize()
            .clip(CircleShape)
            .background(SiriusColors.AvatarPlaceholderBg)
        if (borderColor != Color.Transparent) {
            circleModifier = circleModifier.border(1.dp, borderColor, CircleShape)
        }
        if (onClick != null) {
            circleModifier = circleModifier
                .mssMenuViewPress()
                .clickable(onClick = onClick)
        }
        Box(
            modifier = circleModifier,
            contentAlignment = Alignment.Center,
        ) {
            if (initials == "?" || name.isBlank()) {
                Icon(
                    imageVector = WireIcons.User,
                    contentDescription = null,
                    tint = SiriusColors.Muted,
                    modifier = Modifier.size(size * 0.50f),
                )
            } else {
                WireText(
                    text = initials,
                    size = (size.value * 0.34f).coerceIn(10f, 26f).sp,
                    lineHeight = (size.value * 0.40f).coerceIn(12f, 30f).sp,
                    weight = FontWeight.Medium,
                    color = SiriusColors.AvatarPlaceholderInk,
                    letterSpacing = 0.sp,
                    maxLines = 1,
                    softWrap = false,
                )
            }
            if (bitmap != null) {
                Image(
                    bitmap = bitmap,
                    contentDescription = name.takeIf { it.isNotBlank() },
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { alpha = imageAlpha },
                )
            }
        }
        if (online != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(indicatorSize)
                    .clip(CircleShape)
                    .background(if (online) SiriusColors.Green else SiriusColors.Outline)
                    .border(2.dp, SiriusColors.Surface, CircleShape),
            )
        }
    }
}

/**
 * Exact MSS action bottom sheet (`res/layout/bottom_sheet_view.xml` + Compose `q.r` / `q.e`)
 * wired directly to `MssBottomSheetScrimAndPanel` from `MssMotion.kt` (scrim fade,
 * `FastOutExtraSlowIn` slide, `32dp × 4dp` swipe-to-dismiss drag handle, scrollable body).
 */
@Composable
fun MssBottomSheet(
    visible: Boolean = true,
    onDismiss: () -> Unit,
    title: String? = null,
    showCloseButton: Boolean = false,
    useDialog: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    val sheetBody: @Composable ColumnScope.() -> Unit = {
        if (!title.isNullOrBlank() || showCloseButton) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                if (!title.isNullOrBlank()) {
                    WireText(
                        text = title,
                        size = 18.sp,
                        lineHeight = 24.sp,
                        weight = FontWeight.Medium,
                        color = SiriusColors.Ink,
                        letterSpacing = 0.sp,
                        maxLines = 10,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .padding(8.dp),
                    )
                } else {
                    Spacer(Modifier.weight(1f))
                }
                if (showCloseButton) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .mssMenuViewPress()
                            .clickable(onClick = onDismiss),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = WireIcons.Close,
                            contentDescription = "Закрыть",
                            tint = SiriusColors.Ink,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
            }
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState()),
            content = content,
        )
    }

    if (!useDialog) {
        MssBottomSheetScrimAndPanel(
            visible = visible,
            onDismiss = onDismiss,
            content = sheetBody,
        )
        return
    }

    var showDialog by remember { mutableStateOf(visible) }
    var panelVisible by remember { mutableStateOf(visible) }

    LaunchedEffect(visible) {
        if (visible) {
            showDialog = true
            panelVisible = true
        } else if (showDialog) {
            panelVisible = false
            delay(MssMotion.BottomSheetExitMs.toLong() + 30L)
            showDialog = false
        }
    }

    if (!showDialog) return

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        MssBottomSheetScrimAndPanel(
            visible = panelVisible,
            onDismiss = onDismiss,
            content = sheetBody,
        )
    }
}

/**
 * Exact MSS `res/layout/bottom_sheet_item_view.xml` row:
 * - `minHeight = 56dp`, `paddingHorizontal = 16dp`, `paddingVertical = 8dp`.
 * - `16sp / 24sp Normal` (`textAppearanceBodyLarge`, `letterSpacing = 0sp`), `colorOnSurface`.
 * - Optional leading `24dp` icon with `16dp` `drawablePadding`, optional `selected` checkmark.
 */
@Composable
fun MssBottomSheetItem(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    subtitle: String? = null,
    selected: Boolean = false,
    destructive: Boolean = false,
    enabled: Boolean = true,
    iconTint: Color = if (destructive) SiriusColors.Danger else SiriusColors.Ink,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    val textColor = when {
        !enabled -> SiriusColors.Ink.copy(alpha = MssMotion.DisabledAlpha)
        destructive -> SiriusColors.Danger
        else -> SiriusColors.Ink
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 56.dp)
            .mssMenuViewPress(enabled = enabled)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (enabled) iconTint else iconTint.copy(alpha = MssMotion.DisabledAlpha),
                modifier = Modifier.size(24.dp),
            )
            Spacer(Modifier.width(16.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            WireText(
                text = text,
                size = 16.sp,
                lineHeight = 24.sp,
                weight = FontWeight.Normal,
                color = textColor,
                letterSpacing = 0.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                WireText(
                    text = subtitle,
                    size = 13.sp,
                    lineHeight = 18.sp,
                    weight = FontWeight.Normal,
                    color = SiriusColors.Muted,
                    letterSpacing = 0.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (trailing != null) {
            Spacer(Modifier.width(12.dp))
            trailing()
        } else if (selected) {
            Spacer(Modifier.width(12.dp))
            Icon(
                imageVector = WireIcons.Check,
                contentDescription = null,
                tint = SiriusColors.Accent,
                modifier = Modifier.size(24.dp),
            )
        }
    }
}

/**
 * Exact MSS `res/layout/empty_layout.xml` & Compose `EmptyView` (`q.k` / `q.l`):
 * Displays ONLY ONE crisp MSS sentence (`Widget.Eventicious.Text.Placeholder`: `14sp/20sp`,
 * `colorOnSurfaceVariant` `#8F9DAD`, `letterSpacing = 0sp`) + optional single borderless action button.
 */
@Composable
fun MssEmptyState(
    message: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = WireIcons.EmptyContent,
    iconSize: Dp = 88.dp,
    iconTint: Color? = null,
    actionText: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 32.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        if (icon != null) {
            if (iconTint != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(iconSize),
                )
            } else {
                Image(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(iconSize),
                )
            }
            Spacer(Modifier.height(12.dp))
        }
        WireText(
            text = message,
            size = 14.sp,
            lineHeight = 20.sp,
            weight = FontWeight.Normal,
            color = SiriusColors.Muted,
            letterSpacing = 0.sp,
            textAlign = TextAlign.Center,
        )
        if (!actionText.isNullOrBlank() && onAction != null) {
            Spacer(Modifier.height(4.dp))
            MssBorderlessAction(text = actionText, onClick = onAction)
        }
    }
}

/**
 * Exact MSS `res/layout/error_view.xml` & Compose `ErrorView` (`q.n`):
 * Centered state icon, single crisp `14sp/20sp` `#8F9DAD` sentence, and borderless «Обновить» button.
 */
@Composable
fun MssErrorState(
    message: String = "Не удалось загрузить данные",
    onRetry: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    retryText: String = "Обновить",
    isNetworkError: Boolean = false,
    icon: ImageVector? = null,
) {
    val resolvedIcon = icon ?: if (isNetworkError) WireIcons.NoConnection else WireIcons.Attention
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 32.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            modifier = Modifier
                .size(64.dp)
                .clip(CircleShape)
                .background(SiriusColors.SurfaceContainerHighest),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = resolvedIcon,
                contentDescription = null,
                tint = SiriusColors.Muted,
                modifier = Modifier.size(28.dp),
            )
        }
        Spacer(Modifier.height(12.dp))
        WireText(
            text = message,
            size = 14.sp,
            lineHeight = 20.sp,
            weight = FontWeight.Normal,
            color = SiriusColors.Muted,
            letterSpacing = 0.sp,
            textAlign = TextAlign.Center,
        )
        if (onRetry != null) {
            Spacer(Modifier.height(4.dp))
            MssBorderlessAction(text = retryText, onClick = onRetry)
        }
    }
}

/**
 * Exact MSS `res/layout/unauthorized_layout.xml` & Compose `UnauthorizedView` (`q.C`):
 * Centered lock emblem (`#EBF1FC` circle), single crisp `14sp/20sp` `#8F9DAD` sentence,
 * and borderless «Войти» action.
 */
@Composable
fun MssUnauthorizedState(
    onLogin: () -> Unit,
    modifier: Modifier = Modifier,
    message: String = "Войдите, чтобы открыть раздел",
    loginText: String = "Войти",
    icon: ImageVector = WireIcons.Lock,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 32.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            modifier = Modifier
                .size(64.dp)
                .clip(CircleShape)
                .background(SiriusColors.AvatarPlaceholderBg),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = SiriusColors.Accent,
                modifier = Modifier.size(28.dp),
            )
        }
        Spacer(Modifier.height(12.dp))
        WireText(
            text = message,
            size = 14.sp,
            lineHeight = 20.sp,
            weight = FontWeight.Normal,
            color = SiriusColors.Muted,
            letterSpacing = 0.sp,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(4.dp))
        MssBorderlessAction(text = loginText, onClick = onLogin)
    }
}

@Composable
private fun MssBorderlessAction(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = SiriusColors.Accent,
) {
    Box(
        modifier = modifier
            .defaultMinSize(minHeight = AppSpacing.minInteractive)
            .clip(MssShapes.Control)
            .mssMenuViewPress()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        WireText(
            text = text,
            size = 14.sp,
            lineHeight = 20.sp,
            weight = FontWeight.Medium,
            color = color,
            letterSpacing = 0.sp,
            maxLines = 1,
            softWrap = false,
        )
    }
}

/**
 * Clean, slim, 100% MSS-native row for Floor-2 enrolled-event / meeting route suggestions.
 * Matches MSS surface card + `#EBF1FC` circular pin emblem + single-line destination summary
 * + `#356AFF` route chevron action with `mssMenuViewPress()` tactile feedback.
 */
@Composable
fun MssRouteActionBanner(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    actionLabel: String = "Маршрут",
    icon: ImageVector = WireIcons.Pin,
) {
    val shape = MssShapes.Control
    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 52.dp)
            .clip(shape)
            .background(SiriusColors.Surface)
            .border(1.dp, SiriusColors.OutlineVariant, shape)
            .mssMenuViewPress()
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(CircleShape)
                .background(SiriusColors.AvatarPlaceholderBg),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = SiriusColors.Accent,
                modifier = Modifier.size(16.dp),
            )
        }
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            WireText(
                text = title,
                size = 14.sp,
                lineHeight = 19.sp,
                weight = FontWeight.Medium,
                color = SiriusColors.Ink,
                letterSpacing = 0.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                WireText(
                    text = subtitle,
                    size = 12.sp,
                    lineHeight = 16.sp,
                    weight = FontWeight.Normal,
                    color = SiriusColors.Muted,
                    letterSpacing = 0.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            WireText(
                text = actionLabel,
                size = 13.sp,
                lineHeight = 16.sp,
                weight = FontWeight.Medium,
                color = SiriusColors.Accent,
                letterSpacing = 0.sp,
                maxLines = 1,
                softWrap = false,
            )
            Spacer(Modifier.width(2.dp))
            Icon(
                imageVector = WireIcons.ChevronRightSmall,
                contentDescription = null,
                tint = SiriusColors.Accent,
                modifier = Modifier.size(14.dp),
            )
        }
    }
}

/**
 * Convenience overload of [MssRouteActionBanner] bound directly to [UpcomingRouteSuggestion].
 */
@Composable
fun MssRouteActionBanner(
    suggestion: UpcomingRouteSuggestion,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    ru: Boolean = true,
) {
    val shortTime = remember(suggestion.timeLabel) {
        val raw = suggestion.timeLabel.trim()
        val afterComma = raw.substringAfter(',', "").trim()
        when {
            afterComma.isNotBlank() -> afterComma.substringBefore('–').trim()
            raw.isNotBlank() -> raw.substringBefore('–').trim()
            else -> ""
        }
    }
    val venue = suggestion.venueLabel.ifBlank { suggestion.poiTitle }
    val primary = remember(shortTime, venue, suggestion.title) {
        val target = venue.ifBlank { suggestion.title }
        listOf(shortTime, target).filter { it.isNotBlank() }.joinToString(" · ")
    }
    val secondary = remember(suggestion.title, venue, primary) {
        suggestion.title.takeIf { it.isNotBlank() && it != venue && !primary.contains(it) }
    }
    MssRouteActionBanner(
        title = primary,
        subtitle = secondary,
        actionLabel = if (ru) "Маршрут" else "Route",
        onClick = onClick,
        modifier = modifier,
    )
}

// =============================================================================
// Backwards-Compatible Shared UI Components (100% MSS Aligned)
// =============================================================================

enum class SiriusButtonKind { Primary, Secondary, Danger, Ghost }

@Composable
fun WireText(
    text: String,
    size: TextUnit,
    modifier: Modifier = Modifier,
    lineHeight: TextUnit = TextUnit.Unspecified,
    weight: FontWeight = FontWeight.Normal,
    color: Color = SiriusColors.Ink,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip,
    textAlign: TextAlign = TextAlign.Start,
    softWrap: Boolean = true,
    textDecoration: TextDecoration? = null,
) {
    Text(
        text = text,
        modifier = modifier,
        color = color,
        fontSize = size,
        lineHeight = lineHeight,
        fontWeight = weight,
        fontFamily = AppFontFamily,
        letterSpacing = letterSpacing,
        maxLines = maxLines,
        overflow = overflow,
        textAlign = textAlign,
        softWrap = softWrap,
        textDecoration = textDecoration,
    )
}

@Composable
fun SiriusButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
    kind: SiriusButtonKind = SiriusButtonKind.Primary,
    height: Dp = 52.dp,
    onDark: Boolean = false,
) {
    val active = enabled && !loading
    val container = if (onDark) {
        if (active) Color.White else Color.White.copy(alpha = 0.52f)
    } else when (kind) {
        SiriusButtonKind.Primary -> if (active) SiriusColors.Dark else SiriusColors.Ink.copy(alpha = 0.12f)
        SiriusButtonKind.Secondary -> if (active) SiriusColors.PrimaryContainer else SiriusColors.Ink.copy(alpha = 0.08f)
        SiriusButtonKind.Danger -> SiriusColors.ErrorContainer
        SiriusButtonKind.Ghost -> Color.Transparent
    }
    val content = if (onDark) {
        if (active) SiriusColors.TealDeep else SiriusColors.TealDeep.copy(alpha = 0.55f)
    } else when (kind) {
        SiriusButtonKind.Primary -> if (active) Color.White else SiriusColors.Ink.copy(alpha = MssMotion.DisabledAlpha)
        SiriusButtonKind.Secondary -> if (active) SiriusColors.Accent else SiriusColors.Ink.copy(alpha = MssMotion.DisabledAlpha)
        SiriusButtonKind.Danger -> SiriusColors.OnErrorContainer
        SiriusButtonKind.Ghost -> SiriusColors.Accent
    }
    val borderColor = if (onDark) {
        Color.Transparent
    } else when (kind) {
        SiriusButtonKind.Primary -> Color.Transparent
        SiriusButtonKind.Secondary -> SiriusColors.OutlineVariant
        SiriusButtonKind.Danger -> SiriusColors.DangerLine.copy(alpha = 0.55f)
        SiriusButtonKind.Ghost -> Color.Transparent
    }
    val shape = if (onDark) SiriusShape else MssShapes.Control
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(shape)
            .background(container)
            .then(if (borderColor != Color.Transparent) Modifier.border(1.dp, borderColor, shape) else Modifier)
            .mssMenuViewPress(enabled = active)
            .clickable(enabled = active, onClick = onClick)
            .padding(horizontal = 24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            if (loading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    color = content,
                    strokeWidth = 2.dp,
                )
                Spacer(Modifier.width(8.dp))
            }
            WireText(
                text = text,
                size = 14.sp,
                lineHeight = 20.sp,
                weight = FontWeight.Medium,
                color = content,
                letterSpacing = 0.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun WireCheckbox(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    onDark: Boolean = false,
) {
    val shape = if (onDark) SiriusShape else MssShapes.Checkbox
    val fill by animateColorAsState(
        targetValue = when {
            onDark && checked -> Color.White
            onDark -> Color.White.copy(alpha = 0.14f)
            checked -> SiriusColors.Accent
            else -> SiriusColors.Surface
        },
        animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
        label = "MssCheckboxFill",
    )
    val stroke by animateColorAsState(
        targetValue = when {
            onDark && checked -> Color.White
            onDark -> Color.White.copy(alpha = 0.72f)
            checked -> SiriusColors.Accent
            else -> SiriusColors.Outline
        },
        animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
        label = "MssCheckboxStroke",
    )
    Box(
        modifier = modifier
            .size(20.dp)
            .clip(shape)
            .background(fill)
            .border(1.dp, stroke, shape)
            .mssMenuViewPress()
            .clickable { onCheckedChange(!checked) },
        contentAlignment = Alignment.Center,
    ) {
        if (checked) {
            val tickColor = if (onDark) SiriusColors.TealDark else Color.White
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                drawLine(
                    color = tickColor,
                    start = Offset(w * 0.24f, h * 0.52f),
                    end = Offset(w * 0.43f, h * 0.71f),
                    strokeWidth = 1.9.dp.toPx(),
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = tickColor,
                    start = Offset(w * 0.43f, h * 0.71f),
                    end = Offset(w * 0.77f, h * 0.30f),
                    strokeWidth = 1.9.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            }
        }
    }
}

@Composable
fun SiriusTextField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String = "",
    modifier: Modifier = Modifier,
    keyboardType: KeyboardType = KeyboardType.Text,
    isPassword: Boolean = false,
    singleLine: Boolean = true,
    enabled: Boolean = true,
    onDark: Boolean = false,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        val interactionSource = remember { MutableInteractionSource() }
        val focused by interactionSource.collectIsFocusedAsState()
        val labelColor by animateColorAsState(
            targetValue = if (onDark) Color.White.copy(alpha = 0.92f) else if (focused) SiriusColors.Accent else SiriusColors.Muted,
            animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
            label = "MssInputLabelColor",
        )
        if (label.isNotBlank()) {
            WireText(
                text = label,
                size = 12.sp,
                lineHeight = 16.sp,
                weight = FontWeight.Medium,
                color = labelColor,
                letterSpacing = 0.sp,
                modifier = Modifier.padding(start = 2.dp, bottom = 6.dp),
            )
        }
        var passwordVisible by remember { mutableStateOf(false) }
        val shape = if (onDark) SiriusShape else MssShapes.Input
        val hidden = isPassword && !passwordVisible
        val containerColor by animateColorAsState(
            targetValue = if (onDark) {
                if (enabled) Color.White else Color.White.copy(alpha = 0.86f)
            } else when {
                !enabled -> SiriusColors.SurfaceContainerHigh.copy(alpha = 0.65f)
                focused -> SiriusColors.Surface
                else -> SiriusColors.SurfaceContainerHigh
            },
            animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
            label = "MssInputContainerBg",
        )
        val borderColor by animateColorAsState(
            targetValue = if (onDark) Color.Transparent else if (focused) SiriusColors.Accent else Color.Transparent,
            animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
            label = "MssInputBorderColor",
        )
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.fillMaxWidth(),
            enabled = enabled,
            singleLine = singleLine,
            textStyle = TextStyle(
                fontFamily = AppFontFamily,
                fontSize = 16.sp,
                lineHeight = 20.sp,
                letterSpacing = 0.sp,
                color = if (enabled) SiriusColors.Ink else SiriusColors.Ink.copy(alpha = 0.6f),
            ),
            keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
            visualTransformation = if (hidden) PasswordVisualTransformation() else VisualTransformation.None,
            interactionSource = interactionSource,
            cursorBrush = SolidColor(SiriusColors.Accent),
            decorationBox = { inner ->
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 52.dp)
                        .clip(shape)
                        .background(containerColor)
                        .then(
                            if (borderColor != Color.Transparent) {
                                Modifier.border(1.5.dp, borderColor, shape)
                            } else {
                                Modifier
                            },
                        ),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(
                                start = 16.dp,
                                end = if (isPassword) 48.dp else 16.dp,
                                top = 15.dp,
                                bottom = 15.dp,
                            ),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        if (value.isEmpty() && placeholder.isNotBlank()) {
                            WireText(
                                text = placeholder,
                                size = 16.sp,
                                lineHeight = 20.sp,
                                color = if (onDark) SiriusColors.Muted else SiriusColors.Muted.copy(alpha = 0.7f),
                                letterSpacing = 0.sp,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        inner()
                    }
                    if (isPassword) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .padding(end = 6.dp)
                                .size(40.dp)
                                .clip(CircleShape)
                                .mssMenuViewPress(enabled = enabled)
                                .clickable(enabled = enabled) { passwordVisible = !passwordVisible },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = if (passwordVisible) WireIcons.EyeOff else WireIcons.Eye,
                                contentDescription = if (passwordVisible) "Скрыть пароль" else "Показать пароль",
                                tint = SiriusColors.Muted,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                }
            },
        )
    }
}

@Composable
fun SearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    minHeight: Dp = 48.dp,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val shape = MssShapes.Input
    val compactField = minHeight < 46.dp
    val bg by animateColorAsState(
        targetValue = if (focused) SiriusColors.Surface else SiriusColors.SurfaceContainerHigh,
        animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
        label = "SearchFieldBg",
    )
    val borderColor by animateColorAsState(
        targetValue = if (focused) SiriusColors.Accent else Color.Transparent,
        animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
        label = "SearchFieldBorder",
    )
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth(),
        singleLine = true,
        textStyle = TextStyle(
            fontFamily = AppFontFamily,
            fontSize = if (compactField) 14.sp else 15.sp,
            lineHeight = if (compactField) 18.sp else 20.sp,
            letterSpacing = 0.sp,
            color = SiriusColors.Ink,
        ),
        interactionSource = interactionSource,
        cursorBrush = SolidColor(SiriusColors.Accent),
        decorationBox = { inner ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = minHeight)
                    .clip(shape)
                    .background(bg)
                    .then(
                        if (borderColor != Color.Transparent) {
                            Modifier.border(1.5.dp, borderColor, shape)
                        } else {
                            Modifier
                        },
                    )
                    .padding(horizontal = if (compactField) 12.dp else 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = WireIcons.InputSearch,
                    contentDescription = null,
                    tint = SiriusColors.Muted,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(9.dp))
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty() && placeholder.isNotBlank()) {
                        WireText(
                            text = placeholder,
                            size = if (compactField) 14.sp else 15.sp,
                            color = SiriusColors.Muted,
                            letterSpacing = 0.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    inner()
                }
                AnimatedVisibility(
                    visible = value.isNotEmpty(),
                    enter = fadeIn(tween(150)) + scaleIn(tween(150), initialScale = 0.8f),
                    exit = fadeOut(tween(120)) + scaleOut(tween(120), targetScale = 0.8f),
                ) {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .mssMenuViewPress()
                            .clickable { onValueChange("") },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = WireIcons.Close,
                            contentDescription = "Очистить",
                            tint = SiriusColors.Muted,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        },
    )
}

@Composable
fun AppCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    padding: PaddingValues = PaddingValues(16.dp),
    shape: RoundedCornerShape = SiriusShape,
    background: Color = SiriusColors.Surface,
    borderColor: Color = SiriusColors.Line,
    content: @Composable ColumnScope.() -> Unit,
) {
    var base = modifier
        .fillMaxWidth()
        .clip(shape)
        .background(background)
    if (borderColor != Color.Transparent) {
        base = base.border(1.5.dp, borderColor, shape)
    }
    if (onClick != null) {
        base = base
            .mssMenuViewPress()
            .clickable(onClick = onClick)
    }
    Column(modifier = base.padding(padding), content = content)
}

@Composable
fun Avatar(
    name: String,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    fontSize: Int = (size.value * 0.34f).toInt().coerceAtLeast(10),
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(SiriusColors.AvatarPlaceholderBg),
        contentAlignment = Alignment.Center,
    ) {
        WireText(
            text = initialsOf(name),
            size = fontSize.sp,
            weight = FontWeight.Medium,
            color = SiriusColors.AvatarPlaceholderInk,
            letterSpacing = 0.sp,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
fun PhotoPlaceholder(
    modifier: Modifier = Modifier,
    size: Dp = 36.dp,
) {
    val bgColor = SiriusColors.AvatarPlaceholderBg
    val fgColor = SiriusColors.Muted.copy(alpha = 0.45f)
    Canvas(
        modifier = modifier
            .size(size)
            .clip(CircleShape),
    ) {
        val w = this.size.width
        val h = this.size.height
        drawRect(color = bgColor)
        drawCircle(
            color = fgColor,
            radius = w * 0.17f,
            center = Offset(w * 0.5f, h * 0.37f),
        )
        drawOval(
            color = fgColor,
            topLeft = Offset(w * 0.19f, h * 0.60f),
            size = Size(w * 0.62f, h * 0.48f),
        )
    }
}

@Composable
fun RemotePhoto(
    url: String?,
    size: Dp,
    modifier: Modifier = Modifier,
) {
    val bitmap = rememberRemoteBitmap(url.orEmpty())
    val imageAlpha by animateFloatAsState(
        targetValue = if (bitmap != null) 1f else 0f,
        animationSpec = tween(MssMotion.ImageFadeMs, easing = MssMotion.Standard),
        label = "RemotePhotoAlpha",
    )
    Box(modifier = modifier.size(size)) {
        PhotoPlaceholder(size = size)
        if (bitmap != null) {
            Image(
                bitmap = bitmap,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .clip(CircleShape)
                    .graphicsLayer { alpha = imageAlpha },
            )
        }
    }
}

@Composable
fun PresenceAvatar(
    url: String?,
    size: Dp,
    online: Boolean? = null,
    modifier: Modifier = Modifier,
) {
    val dotSize = (size.value * 0.26f).coerceIn(10f, 14f).dp
    Box(modifier = modifier.size(size)) {
        RemotePhoto(url = url, size = size)
        if (online != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(dotSize)
                    .clip(CircleShape)
                    .background(if (online) SiriusColors.Green else SiriusColors.Outline)
                    .border(2.dp, SiriusColors.Surface, CircleShape),
            )
        }
    }
}

@Composable
fun GuestPromptCard(
    state: AppState,
    title: String,
    text: String,
    modifier: Modifier = Modifier,
) {
    MssUnauthorizedState(
        message = text.ifBlank { title },
        loginText = "Войти",
        onLogin = { state.openGuestLogin() },
        modifier = modifier,
    )
}

@Composable
fun ArchiveBanner(modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(SiriusColors.Dark)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        WireText(
            text = "Саммит завершён. Доступен только архив",
            size = 13.sp,
            lineHeight = 18.sp,
            weight = FontWeight.Medium,
            color = Color.White,
            letterSpacing = 0.sp,
        )
    }
}

@Composable
fun OfflineBanner(
    lastSyncAt: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bannerBg = if (SiriusColors.isDark) Color(0xFF2E2414) else Color(0xFFFFF8D6)
    val bannerInk = if (SiriusColors.isDark) Color(0xFFFDE68A) else Color(0xFF7A4F01)
    val bannerLine = if (SiriusColors.isDark) Color(0xFF47371D) else Color(0xFFF2DFBA)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(bannerBg),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 36.dp)
                .padding(start = 16.dp, end = 10.dp, top = 7.dp, bottom = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = WireIcons.NoConnection,
                contentDescription = null,
                tint = bannerInk,
                modifier = Modifier.size(15.dp),
            )
            Spacer(Modifier.width(6.dp))
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                WireText(
                    text = "Нет соединения.",
                    size = 12.sp,
                    lineHeight = 16.sp,
                    weight = FontWeight.Medium,
                    color = bannerInk,
                    letterSpacing = 0.sp,
                    maxLines = 1,
                    softWrap = false,
                )
                Spacer(Modifier.width(4.dp))
                WireText(
                    text = if (lastSyncAt.isBlank()) "Показаны сохранённые данные" else "Данные от $lastSyncAt",
                    size = 12.sp,
                    lineHeight = 16.sp,
                    color = bannerInk,
                    letterSpacing = 0.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(Modifier.width(6.dp))
            WireText(
                text = "Повторить",
                size = 12.sp,
                lineHeight = 16.sp,
                weight = FontWeight.Medium,
                color = bannerInk,
                letterSpacing = 0.sp,
                textDecoration = TextDecoration.Underline,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier
                    .clip(MssShapes.Badge)
                    .mssMenuViewPress()
                    .clickable(onClick = onRetry)
                    .padding(horizontal = 6.dp, vertical = 4.dp),
            )
        }
        MssDivider(color = bannerLine)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SwipeRefreshBox(
    refreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    PullToRefreshBox(
        isRefreshing = refreshing,
        onRefresh = onRefresh,
        modifier = modifier,
        content = content,
    )
}

@Composable
fun GroupAvatar(
    url: String?,
    title: String,
    size: Dp,
    modifier: Modifier = Modifier,
) {
    MssAvatar(
        name = title.ifBlank { "Группа" },
        avatarUrl = url,
        size = size,
        modifier = modifier,
    )
}

@Composable
fun Tag(
    text: String,
    background: Color = SiriusColors.SecondaryContainer,
    color: Color = SiriusColors.OnSecondaryContainer,
    modifier: Modifier = Modifier,
    fontSize: TextUnit = 12.sp,
) {
    Box(
        modifier = modifier
            .clip(MssShapes.Badge)
            .background(background)
            .padding(horizontal = 8.dp, vertical = 5.dp),
    ) {
        WireText(
            text = text,
            size = fontSize,
            lineHeight = (fontSize.value * 1.33f).sp,
            weight = FontWeight.SemiBold,
            color = color,
            letterSpacing = 0.2.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun StatusPill(text: String, active: Boolean) {
    Tag(
        text = text,
        background = if (active) SiriusColors.TertiaryContainer else SiriusColors.WarnBg,
        color = if (active) SiriusColors.OnTertiaryContainer else SiriusColors.Warn,
    )
}

enum class WireStatusTone { Warn, Ok, Bad, Neutral }

@Composable
fun WireStatus(text: String, tone: WireStatusTone) {
    val background = when (tone) {
        WireStatusTone.Warn -> SiriusColors.WarnBg
        WireStatusTone.Ok -> SiriusColors.TertiaryContainer
        WireStatusTone.Bad -> SiriusColors.ErrorContainer
        WireStatusTone.Neutral -> SiriusColors.SecondaryContainer
    }
    val color = when (tone) {
        WireStatusTone.Warn -> SiriusColors.Warn
        WireStatusTone.Ok -> SiriusColors.OnTertiaryContainer
        WireStatusTone.Bad -> SiriusColors.OnErrorContainer
        WireStatusTone.Neutral -> SiriusColors.OnSecondaryContainer
    }
    Tag(text = text, background = background, color = color)
}

@Composable
fun PillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = true,
    enabled: Boolean = true,
    loading: Boolean = false,
    height: Dp = 44.dp,
    horizontalPadding: Dp = 16.dp,
    fontSize: TextUnit = 14.sp,
) {
    val shape = MssShapes.Control
    val active = enabled && !loading
    val bg = when {
        !active -> SiriusColors.Ink.copy(alpha = 0.12f)
        primary -> SiriusColors.Dark
        else -> SiriusColors.PrimaryContainer
    }
    val fg = when {
        !active -> SiriusColors.Ink.copy(alpha = MssMotion.DisabledAlpha)
        primary -> Color.White
        else -> SiriusColors.Accent
    }
    Box(
        modifier = modifier
            .height(height)
            .clip(shape)
            .background(bg)
            .then(
                if (!primary && active) {
                    Modifier.border(1.dp, SiriusColors.OutlineVariant, shape)
                } else {
                    Modifier
                },
            )
            .mssMenuViewPress(enabled = active)
            .clickable(enabled = active, onClick = onClick)
            .padding(horizontal = horizontalPadding),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            if (loading) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), color = fg, strokeWidth = 2.dp)
                Spacer(Modifier.width(6.dp))
            }
            WireText(
                text = text,
                size = fontSize,
                lineHeight = fontSize * 1.25f,
                weight = FontWeight.Medium,
                color = fg,
                letterSpacing = 0.sp,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
fun DividerLine(modifier: Modifier = Modifier, color: Color = SiriusColors.Line) {
    MssDivider(modifier = modifier, color = color)
}

@Composable
fun BrandWordmark(
    light: Boolean = false,
    compact: Boolean = false,
    modifier: Modifier = Modifier,
    underlined: Boolean = light,
) {
    val size = if (compact) 17.sp else 21.sp
    val spacing = if (compact) (-0.42).sp else (-0.46).sp
    val yearColor = if (light) Color.White.copy(alpha = 0.9f) else SiriusColors.Muted
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        WireText("Сириус", size = size, lineHeight = (size.value * 1.1f).sp, weight = FontWeight.Bold, color = if (light) Color.White else SiriusColors.Ink, letterSpacing = spacing, softWrap = false)
        WireText(".", size = size, lineHeight = (size.value * 1.1f).sp, weight = FontWeight.Bold, color = if (light) Color.White.copy(alpha = 0.85f) else SiriusColors.Teal, letterSpacing = spacing, softWrap = false)
        WireText("БИОТЕХ", size = size, lineHeight = (size.value * 1.1f).sp, weight = FontWeight.Bold, color = if (light) Color.White else SiriusColors.Ink, letterSpacing = spacing, softWrap = false)
        Spacer(Modifier.width(3.dp))
        WireText(
            "2027",
            size = size,
            lineHeight = (size.value * 1.1f).sp,
            weight = FontWeight.Light,
            color = yearColor,
            letterSpacing = 0.sp,
            softWrap = false,
            modifier = if (underlined) {
                Modifier.yearUnderline(
                    color = if (light) Color.White.copy(alpha = 0.94f) else SiriusColors.Teal,
                    lineYFraction = 0.842f,
                )
            } else {
                Modifier
            },
        )
    }
}

@Composable
fun SharedHeader(state: AppState) {
    val foreground = Color.White
    val headerBase = SiriusColors.HeaderGradientColors.first()
    Column(modifier = Modifier.fillMaxWidth().background(headerBase)) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .brandGradientMesh(
                    colors = SiriusColors.HeaderGradientColors,
                    meshAlpha = 0.065f,
                    meshVariant = 2,
                )
                .statusBarsPadding(),
        ) {
            val compact = maxWidth < 300.dp
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 17.dp, end = 17.dp, top = 14.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BrandWordmark(compact = compact, light = true, underlined = true)
                Spacer(Modifier.weight(1f))
                Box(contentAlignment = Alignment.TopEnd) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(SiriusShape)
                            .background(Color.White.copy(alpha = 0.14f))
                            .border(1.5.dp, Color.White.copy(alpha = 0.4f), SiriusShape)
                            .clickable { state.openNotifications() },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = WireIcons.Bell,
                            contentDescription = "Уведомления",
                            tint = foreground,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    val badgeCount = state.unreadNotificationsCount
                    if (badgeCount > 0) {
                        Box(
                            modifier = Modifier
                                .offset(x = 6.dp, y = (-5).dp)
                                .heightIn(min = 19.dp)
                                .widthIn(min = 19.dp)
                                .clip(SiriusShape)
                                .background(Color.White)
                                .border(
                                    1.5.dp,
                                    if (SiriusColors.isDark) Color(0xFF0B1A1C) else Color(0xFF007D9D),
                                    SiriusShape,
                                )
                                .padding(horizontal = 4.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            WireText(
                                text = if (badgeCount > 99) "99+" else badgeCount.toString(),
                                size = 10.5.sp,
                                lineHeight = 12.sp,
                                weight = FontWeight.SemiBold,
                                color = if (SiriusColors.isDark) Color(0xFF0F6D72) else Color(0xFF005E62),
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
                Spacer(Modifier.width(10.dp))
                val avatarUrl = state.profile?.avatarUrl.orEmpty()
                if (avatarUrl.isNotBlank()) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .border(1.5.dp, Color.White.copy(alpha = 0.6f), CircleShape)
                            .padding(2.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        RemotePhoto(
                            url = avatarUrl,
                            size = 40.dp,
                            modifier = Modifier.clickable { state.openProfile() },
                        )
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(SiriusShape)
                            .background(Color.White.copy(alpha = 0.18f))
                            .border(1.5.dp, Color.White.copy(alpha = 0.4f), SiriusShape)
                            .clickable { state.openProfile() },
                        contentAlignment = Alignment.Center,
                    ) {
                        WireText(
                            text = state.initialsForCurrentUser(),
                            size = 13.sp,
                            lineHeight = 15.sp,
                            weight = FontWeight.ExtraBold,
                            color = Color.White,
                            letterSpacing = (-0.2).sp,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(Color.White.copy(alpha = 0.16f)),
        )
        if (state.isOffline) {
            OfflineBanner(lastSyncAt = state.lastSyncAt, onRetry = { state.refreshAll() })
        }
    }
}

@Composable
fun DetailTopBar(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    applyStatusBarsPadding: Boolean = true,
    onDark: Boolean = false,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    val foreground = if (onDark) Color.White else SiriusColors.Ink
    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(if (applyStatusBarsPadding) Modifier.statusBarsPadding() else Modifier)
            .padding(start = 17.dp, end = 17.dp, top = 14.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(SiriusShape)
                .background(if (onDark) Color.White.copy(alpha = 0.14f) else SiriusColors.Surface)
                .border(1.5.dp, if (onDark) Color.White.copy(alpha = 0.38f) else SiriusColors.Line, SiriusShape)
                .clickable(onClick = onBack),
            contentAlignment = Alignment.Center,
        ) {
            WireText("←", size = 20.sp, lineHeight = 22.sp, color = foreground, softWrap = false)
        }
        Spacer(Modifier.width(10.dp))
        WireText(
            text = title,
            size = 19.sp,
            lineHeight = 23.sp,
            weight = FontWeight.Bold,
            color = foreground,
            letterSpacing = (-0.38).sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        trailing()
    }
}

fun tabIcon(tab: MainTab): ImageVector = when (tab) {
    MainTab.Home -> WireIcons.Home
    MainTab.Schedule -> WireIcons.Calendar
    MainTab.People -> WireIcons.People
    MainTab.Chats -> WireIcons.Chat
    MainTab.Map -> WireIcons.Map
}

val TabBarCapsuleHeight = 72.dp
val TabBarCompactHeight = 68.dp
val TabBarSideMargin = 18.dp
val MainTabBarClearance = 92.dp

/**
 * Space that keeps the last scrollable content above the floating tab bar
 * (capsule + its glass fade + system navigation inset).
 */
@Composable
fun mainTabBottomClearance(extra: Dp = 0.dp): Dp {
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    return navBottom + MainTabBarClearance + extra
}

@Composable
fun MainTabBottomSpacer(
    extra: Dp = 12.dp,
    modifier: Modifier = Modifier,
) {
    Spacer(modifier.fillMaxWidth().height(mainTabBottomClearance(extra)))
}

@Composable
fun BottomTabBar(
    selected: MainTab,
    onSelect: (MainTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val compact = maxWidth < 340.dp
        val barShape = RoundedCornerShape(percent = 50)
        val glass = SiriusColors.TabBarGlass
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        colorStops = arrayOf(
                            0f to Color.Transparent,
                            0.30f to glass.copy(alpha = 0.42f),
                            0.62f to glass.copy(alpha = 0.80f),
                            1f to glass.copy(alpha = 0.96f),
                        ),
                    ),
                )
                .navigationBarsPadding()
                .padding(
                    start = TabBarSideMargin,
                    end = TabBarSideMargin,
                    top = 18.dp,
                    bottom = 8.dp,
                ),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(if (compact) TabBarCompactHeight else TabBarCapsuleHeight)
                    .shadow(
                        elevation = 8.dp,
                        shape = barShape,
                        clip = false,
                        ambientColor = Color(0x180F1F21),
                        spotColor = Color(0x180F1F21),
                    )
                    .clip(barShape)
                    .background(SiriusColors.Surface.copy(alpha = 0.90f))
                    .border(1.5.dp, SiriusColors.Line.copy(alpha = 0.85f), barShape)
                    .padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MainTab.entries.forEach { tab ->
                    val active = tab == selected
                    val color = if (active) SiriusColors.Ink else SiriusColors.Muted
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clickable { onSelect(tab) }
                            .padding(vertical = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .width(if (compact) 42.dp else 46.dp)
                                .height(if (compact) 26.dp else 28.dp)
                                .clip(barShape)
                                .background(if (active) SiriusColors.AccentSoft else Color.Transparent),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = tabIcon(tab),
                                contentDescription = tab.label,
                                tint = color,
                                modifier = Modifier.size(19.dp),
                            )
                        }
                        Spacer(Modifier.height(3.dp))
                        WireText(
                            text = if (compact) tab.compactLabel else tab.label,
                            size = if (compact) 9.sp else 9.4.sp,
                            lineHeight = 12.sp,
                            weight = if (active) FontWeight.Bold else FontWeight.Medium,
                            color = color,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun SegmentedTabs(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    onDark: Boolean = false,
) {
    val outer = SiriusShape
    val inner = SiriusShape
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(outer)
            .background(
                if (onDark) {
                    Brush.verticalGradient(
                        listOf(
                            Color.White.copy(alpha = 0.13f),
                            Color.White.copy(alpha = 0.045f),
                        ),
                    )
                } else {
                    Brush.verticalGradient(listOf(SiriusColors.SoftBg, SiriusColors.SoftBg))
                },
            )
            .border(
                1.5.dp,
                if (onDark) Color.White.copy(alpha = 0.24f) else SiriusColors.Line,
                outer,
            )
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        options.forEachIndexed { index, label ->
            val selected = index == selectedIndex
            val segmentBackground = when {
                selected && onDark -> Modifier.background(Color.White)
                selected -> Modifier.background(SiriusColors.Surface)
                else -> Modifier
            }
            val segmentBorder = if (selected) {
                Modifier.border(
                    1.5.dp,
                    if (onDark) Color.White else SiriusColors.Line,
                    inner,
                )
            } else {
                Modifier
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(inner)
                    .then(segmentBackground)
                    .then(segmentBorder)
                    .clickable { onSelect(index) }
                    .padding(horizontal = 4.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                WireText(
                    text = label,
                    size = 12.5.sp,
                    lineHeight = 15.5.sp,
                    weight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    color = when {
                        onDark && selected -> SiriusColors.TealDark
                        onDark -> Color.White.copy(alpha = 0.9f)
                        selected -> SiriusColors.Ink
                        else -> SiriusColors.Muted
                    },
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    softWrap = false,
                )
            }
        }
    }
}

@Composable
fun SectionTitle(
    title: String,
    modifier: Modifier = Modifier,
    action: String? = null,
    onAction: (() -> Unit)? = null,
    subtitle: String? = null,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            WireText(
                text = title,
                size = 16.sp,
                lineHeight = 24.sp,
                weight = FontWeight.Medium,
                color = SiriusColors.Ink,
                letterSpacing = 0.sp,
            )
            if (!subtitle.isNullOrBlank()) {
                WireText(
                    text = subtitle,
                    size = 12.sp,
                    lineHeight = 16.sp,
                    color = SiriusColors.Muted,
                    letterSpacing = 0.sp,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        if (action != null && onAction != null) {
            WireText(
                text = action,
                size = 14.sp,
                lineHeight = 20.sp,
                weight = FontWeight.Medium,
                color = SiriusColors.Accent,
                letterSpacing = 0.sp,
                modifier = Modifier
                    .clip(MssShapes.Badge)
                    .mssMenuViewPress()
                    .clickable(onClick = onAction)
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
fun EmptyState(
    title: String,
    text: String,
    modifier: Modifier = Modifier,
    actionText: String? = null,
    onAction: (() -> Unit)? = null,
) {
    // Crisp single-sentence MSS empty state matching empty_layout.xml (no verbose clutter)
    val crispMessage = title.trim().ifBlank { text.trim() }
    MssEmptyState(
        message = crispMessage,
        modifier = modifier,
        actionText = actionText,
        onAction = onAction,
    )
}

@Composable
fun LoadingBlock(text: String = "Загрузка…", modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxWidth().padding(vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CircularProgressIndicator(
            color = SiriusColors.Accent,
            strokeWidth = 3.dp,
            modifier = Modifier.size(36.dp),
        )
        if (text.isNotBlank()) {
            Spacer(Modifier.height(12.dp))
            WireText(
                text = text,
                size = 14.sp,
                lineHeight = 20.sp,
                color = SiriusColors.Muted,
                letterSpacing = 0.sp,
            )
        }
    }
}

@Composable
fun InAppNotificationBanner(
    item: AppNotification,
    onClick: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val icon = when (item.kind) {
        AppNotificationKind.Meeting -> WireIcons.Meeting
        AppNotificationKind.Chat -> WireIcons.Message
        AppNotificationKind.Program -> WireIcons.Calendar
        AppNotificationKind.News -> WireIcons.News
    }
    val shape = MssShapes.Control
    Row(
        modifier = modifier
            .fillMaxWidth()
            .shadow(MssElevation.View, shape)
            .clip(shape)
            .background(SiriusColors.Surface)
            .border(1.dp, SiriusColors.OutlineVariant, shape)
            .mssMenuViewPress()
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(SiriusColors.AvatarPlaceholderBg),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = SiriusColors.Accent, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            WireText(
                item.title,
                size = 14.sp,
                lineHeight = 20.sp,
                weight = FontWeight.Medium,
                color = SiriusColors.Ink,
                letterSpacing = 0.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (item.body.isNotBlank()) {
                WireText(
                    item.body,
                    size = 13.sp,
                    lineHeight = 18.sp,
                    color = SiriusColors.Muted,
                    letterSpacing = 0.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        Spacer(Modifier.width(6.dp))
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(CircleShape)
                .mssMenuViewPress()
                .clickable(onClick = onDismiss),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = WireIcons.Close,
                contentDescription = "Закрыть",
                tint = SiriusColors.Muted,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

@Composable
fun Toast(message: String, modifier: Modifier = Modifier) {
    val toastBg = if (SiriusColors.isDark) Color(0xFF2D324A) else Color(0xFF2A333D)
    Box(
        modifier = modifier
            .clip(MssShapes.Control)
            .background(toastBg)
            .padding(horizontal = 18.dp, vertical = 12.dp),
    ) {
        WireText(
            text = message,
            size = 14.sp,
            lineHeight = 20.sp,
            weight = FontWeight.Medium,
            color = Color.White,
            letterSpacing = 0.sp,
            textAlign = TextAlign.Center,
            maxLines = 2,
        )
    }
}

@Composable
fun IconCircleButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    background: Color = SiriusColors.Surface,
    tint: Color = SiriusColors.Ink,
) {
    Box(
        modifier = modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(background)
            .then(
                if (background == SiriusColors.Surface) {
                    Modifier.border(1.dp, SiriusColors.OutlineVariant, CircleShape)
                } else {
                    Modifier
                },
            )
            .mssMenuViewPress()
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = contentDescription, tint = tint, modifier = Modifier.size(20.dp))
    }
}

@Composable
fun CloseButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(SiriusColors.SurfaceContainerHigh)
            .mssMenuViewPress()
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = WireIcons.Close,
            contentDescription = "Закрыть",
            tint = SiriusColors.Ink,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
fun DialogActionButton(
    text: String,
    color: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .defaultMinSize(minHeight = AppSpacing.minInteractive)
            .clip(MssShapes.Control)
            .mssMenuViewPress()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        WireText(
            text = text,
            size = 14.sp,
            lineHeight = 20.sp,
            weight = FontWeight.Medium,
            color = color,
            letterSpacing = 0.sp,
        )
    }
}

@Composable
fun BodyText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = SiriusColors.Ink,
    style: TextStyle = MaterialTheme.typography.bodyMedium,
    textAlign: TextAlign = TextAlign.Start,
) {
    Text(text = text, modifier = modifier, color = color, style = style, textAlign = textAlign)
}

@Composable
fun PhotoHero(
    modifier: Modifier = Modifier,
    darkenBottom: Boolean = true,
    imageUrl: String? = null,
    content: @Composable BoxScope.() -> Unit = {},
) {
    val bitmap = rememberRemoteBitmap(imageUrl.orEmpty())
    Box(modifier = modifier.background(SiriusColors.HeroGradient)) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize(),
            )
        } else {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val shortSide = if (w < h) w else h
                drawCircle(
                    color = Color.White.copy(alpha = 0.12f),
                    radius = shortSide * 0.24f,
                    center = Offset(w * 0.5f, h * 0.34f),
                )
                drawOval(
                    color = Color.White.copy(alpha = 0.10f),
                    topLeft = Offset(w * 0.22f, h * 0.56f),
                    size = Size(w * 0.56f, h * 0.46f),
                )
            }
        }
        if (darkenBottom) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                Color.Black.copy(alpha = 0.04f),
                                Color.Black.copy(alpha = 0.18f),
                                Color.Black.copy(alpha = 0.58f),
                            ),
                        ),
                    ),
            )
        }
        content()
    }
}

@Composable
fun GradientHero(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(MssShapes.Control)
            .background(SiriusColors.HeroGradient),
        content = content,
    )
}

@Composable
fun WireChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    MssFilterChip(
        text = text,
        selected = selected,
        onClick = onClick,
        modifier = modifier,
        selectedContainerColor = SiriusColors.Dark,
        selectedContentColor = Color.White,
    )
}

@Composable
fun DashedAddButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onDark: Boolean = false,
) {
    val shape = if (onDark) SiriusShape else MssShapes.Control
    Box(
        modifier = modifier
            .clip(shape)
            .drawBehind {
                val stroke = 1.dp.toPx()
                drawRoundRect(
                    color = if (onDark) Color.White.copy(alpha = 0.6f) else SiriusColors.Outline,
                    topLeft = Offset(stroke / 2f, stroke / 2f),
                    size = Size(size.width - stroke, size.height - stroke),
                    cornerRadius = CornerRadius(12.dp.toPx(), 12.dp.toPx()),
                    style = Stroke(
                        width = stroke,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx())),
                    ),
                )
            }
            .mssMenuViewPress()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        WireText(
            text = text,
            size = 13.sp,
            lineHeight = 16.sp,
            weight = FontWeight.Medium,
            color = if (onDark) Color.White else SiriusColors.Accent,
            letterSpacing = 0.sp,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FilterChipFlow(
    options: List<String?>,
    selected: String?,
    allLabel: String = "Все",
    onSelect: (String?) -> Unit,
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        options.forEach { option ->
            WireChip(
                text = option ?: allLabel,
                selected = selected == option,
                onClick = { onSelect(option) },
            )
        }
    }
}

@Composable
fun WireBottomSheet(
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    MssBottomSheet(
        visible = true,
        onDismiss = onDismiss,
        useDialog = true,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 12.dp),
            content = content,
        )
    }
}
