package ru.siriusbiotech.app.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import ru.siriusbiotech.app.AppFontFamily
import ru.siriusbiotech.app.data.AppState
import ru.siriusbiotech.app.data.BOOKING_TABLE_COUNT
import ru.siriusbiotech.app.data.BOOKING_TIME_SLOTS
import ru.siriusbiotech.app.data.BOOKING_UNAVAILABLE_TABLES
import ru.siriusbiotech.app.data.MapVenueData
import ru.siriusbiotech.app.data.Meeting
import ru.siriusbiotech.app.data.MeetingOptions
import ru.siriusbiotech.app.data.Person
import ru.siriusbiotech.app.data.addMinutesToClock
import ru.siriusbiotech.app.data.bookingSlotEnabled
import ru.siriusbiotech.app.data.formatDayMonth
import ru.siriusbiotech.app.data.formatDayMonthYear
import ru.siriusbiotech.app.data.isoMoscowClock
import ru.siriusbiotech.app.data.isoMoscowDate
import ru.siriusbiotech.app.data.meetingSlotIso
import ru.siriusbiotech.app.data.slotAllowedByAvailability
import ru.siriusbiotech.app.data.slotIsBusy
import ru.siriusbiotech.app.data.summitBookingDates
import ru.siriusbiotech.app.design.AppSpacing
import ru.siriusbiotech.app.design.MssAttendeesLoadingSkeleton
import ru.siriusbiotech.app.design.MssAvatar
import ru.siriusbiotech.app.design.MssBottomSheet
import ru.siriusbiotech.app.design.MssBottomSheetItem
import ru.siriusbiotech.app.design.MssDivider
import ru.siriusbiotech.app.design.MssElevation
import ru.siriusbiotech.app.design.MssEmptyState
import ru.siriusbiotech.app.design.MssHourglassAnimation
import ru.siriusbiotech.app.design.MssMotion
import ru.siriusbiotech.app.design.MssSearchField
import ru.siriusbiotech.app.design.MssShapes
import ru.siriusbiotech.app.design.MssTopBar
import ru.siriusbiotech.app.design.MssTopBarActionButton
import ru.siriusbiotech.app.design.MssUnauthorizedState
import ru.siriusbiotech.app.design.OfflineBanner
import ru.siriusbiotech.app.design.SiriusButton
import ru.siriusbiotech.app.design.SiriusColors
import ru.siriusbiotech.app.design.SwipeRefreshBox
import ru.siriusbiotech.app.design.WireIcons
import ru.siriusbiotech.app.design.WireText
import ru.siriusbiotech.app.design.mssMenuViewPress
import kotlin.math.abs
import kotlin.math.roundToInt

// ---------------------------------------------------------------------------
// Shared Authentic MSS Comms Primitives (used by Booking, Chats, Groups, Avail)
// ---------------------------------------------------------------------------

internal object MssCommsStyle {
    // Exact MSS Widget.Eventicious.ContentCard (6dp top corners) & Button/Card (12dp)
    val sheetShape: RoundedCornerShape = MssShapes.ContentCardTop
    val cardShape: RoundedCornerShape = MssShapes.Control
    val pillShape: RoundedCornerShape = MssShapes.Control
    val attendeeMeetingCardShape: RoundedCornerShape = RoundedCornerShape(8.dp)
    val bubbleMineShape: RoundedCornerShape = MssShapes.ChatBubbleOutgoing
    val bubblePeerShape: RoundedCornerShape = MssShapes.ChatBubbleIncoming

    val softPillBg: Color
        get() = if (SiriusColors.isDark) Color(0xFF232C44) else Color(0xFFE9EBEF)

    val avatarBg: Color
        get() = SiriusColors.AvatarPlaceholderBg

    val outgoingBubbleBg: Color
        get() = if (SiriusColors.isDark) Color(0xFF243154) else Color(0xFFEBF1FC)

    val incomingBubbleBg: Color
        get() = SiriusColors.Surface

    val azureDot: Color
        get() = SiriusColors.Info

    val confirmedGreen: Color
        get() = SiriusColors.Green

    val hairline: Color
        get() = SiriusColors.OutlineVariant

    val softInputBg: Color
        get() = SiriusColors.SurfaceContainerHigh
}

/**
 * Exact MSS `res/drawable/icon_paragraph_16.xml` vector path (48×48 viewport, 16dp).
 */
internal val MssParagraphIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "mss_icon_paragraph_16",
        defaultWidth = 16.dp,
        defaultHeight = 16.dp,
        viewportWidth = 48f,
        viewportHeight = 48f,
    ).apply {
        addPath(
            pathData = PathParser()
                .parsePathString(
                    "M9.244 21.986l-1.455 2.908a2 2 0 1 1-3.578-1.788l8-16c0.737-1.475 2.84-1.475 3.578 0l8 16a2 2 0 0 1-3.578 1.788l-1.45-2.901-9.517-0.007z" +
                        "m7.516-3.995l-2.758-5.515-2.758 5.512 5.516 0.003z" +
                        "M28 24c0-1.105 0.895-2 1.994-2h12.012c1.101 0 1.994 0.888 1.994 2 0 1.105-0.895 2-1.994 2H29.994A1.992 1.992 0 0 1 28 24z" +
                        "M4 32c0-1.105 0.892-2 1.997-2h36.006c1.103 0 1.997 0.888 1.997 2 0 1.105-0.892 2-1.997 2H5.997A1.994 1.994 0 0 1 4 32z" +
                        "m0 8c0-1.105 0.892-2 1.997-2h36.006c1.103 0 1.997 0.888 1.997 2 0 1.105-0.892 2-1.997 2H5.997A1.994 1.994 0 0 1 4 40z" +
                        "m24-24c0-1.105 0.895-2 1.994-2h12.012c1.101 0 1.994 0.888 1.994 2 0 1.105-0.895 2-1.994 2H29.994A1.992 1.992 0 0 1 28 16z" +
                        "m0-8c0-1.105 0.895-2 1.994-2h12.012C43.107 6 44 6.888 44 8c0 1.105-0.895 2-1.994 2H29.994A1.992 1.992 0 0 1 28 8z",
                )
                .toNodes(),
            pathFillType = PathFillType.EvenOdd,
            fill = SolidColor(Color.White),
        )
    }.build()
}

@Composable
internal fun MssCommsTopBar(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    scrolled: Boolean = false,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    MssTopBar(
        title = title,
        onBack = onBack,
        modifier = modifier,
        scrolled = scrolled,
        backgroundColor = SiriusColors.Background,
        contentColor = SiriusColors.Ink,
        actions = trailing,
    )
}

@Composable
internal fun MssCommsAvatar(
    url: String?,
    name: String,
    size: Dp = 56.dp,
    online: Boolean? = null,
    modifier: Modifier = Modifier,
) {
    MssAvatar(
        name = name,
        avatarUrl = url,
        size = size,
        online = online,
        borderColor = Color.Transparent,
        modifier = modifier,
    )
}

/**
 * Exact MSS `Widget.Eventicious.ContentCard`:
 * `marginHorizontal = 10dp`, `marginTop = 1dp`, `cornerRadius = 6dp` (top-only),
 * `elevation = 1dp`, `background = ?attr/colorSurface`.
 */
@Composable
internal fun MssCommsSheet(
    modifier: Modifier = Modifier,
    shape: RoundedCornerShape = MssCommsStyle.sheetShape,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = AppSpacing.contentCardMarginH, end = AppSpacing.contentCardMarginH, top = 1.dp)
            .then(if (!SiriusColors.isDark) Modifier.shadow(MssElevation.ContentCard, shape) else Modifier)
            .clip(shape)
            .background(SiriusColors.Surface),
        content = content,
    )
}

@Composable
internal fun MssHairlineDivider(
    modifier: Modifier = Modifier,
    startIndent: Dp = 0.dp,
    endIndent: Dp = 0.dp,
) {
    MssDivider(
        modifier = modifier,
        color = SiriusColors.OutlineVariant,
        thickness = 1.dp,
        startIndent = startIndent,
        endIndent = endIndent,
    )
}

/**
 * Exact MSS `Widget.Eventicious.Icon.Round.Grey` with `@color/icon_background_tint_activated`
 * & `@color/icon_tint_activated`:
 * - Inactive: `24×24dp` circle `#4D8F9DAD` (`secondary @ 30%`) + `14dp` `#8F9DAD` glyph.
 * - Activated (changed / auto-selected): `#356AFF` (`colorPrimary`) circle + `#FFFFFF` glyph.
 */
@Composable
internal fun MssRoundFieldIcon(
    icon: ImageVector,
    activated: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val bgColor by animateColorAsState(
        targetValue = if (activated) {
            SiriusColors.Primary
        } else {
            SiriusColors.Muted.copy(alpha = 0.30f)
        },
        animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
        label = "MssRoundIconBg",
    )
    val iconColor by animateColorAsState(
        targetValue = if (activated) Color.White else SiriusColors.Muted,
        animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
        label = "MssRoundIconTint",
    )
    Box(
        modifier = modifier
            .size(24.dp)
            .clip(CircleShape)
            .background(bgColor),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconColor,
            modifier = Modifier.size(14.dp),
        )
    }
}

/**
 * Exact MSS `meetings_settings_item_view.xml` secondary filled button:
 * `colorSurfaceVariant` (`#E9EBEF`) fill, `12dp` radius, `minHeight = 52dp`,
 * `16dp` icon + `16sp Medium` `?attr/colorPrimary` (`#356AFF`) label.
 */
@Composable
internal fun MssSurfaceVariantActionButton(
    text: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val container = if (SiriusColors.isDark) SiriusColors.SurfaceContainerHigh else Color(0xFFE9EBEF)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 52.dp)
            .clip(MssShapes.Control)
            .background(container)
            .mssMenuViewPress(enabled = enabled)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = SiriusColors.Primary,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(8.dp))
            WireText(
                text = text,
                size = 16.sp,
                lineHeight = 20.sp,
                weight = FontWeight.Medium,
                color = SiriusColors.Primary,
                letterSpacing = 0.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                softWrap = false,
            )
        }
    }
}

/**
 * Exact MSS `?attr/borderlessButtonStyle` (`Widget.Eventicious.Button.TextButton`) action button.
 */
@Composable
internal fun MssBorderlessMeetingButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = SiriusColors.Primary,
    enabled: Boolean = true,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .clip(MssShapes.Control)
            .mssMenuViewPress(enabled = enabled)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        WireText(
            text = text,
            size = 14.sp,
            lineHeight = 20.sp,
            weight = FontWeight.Medium,
            color = if (enabled) color else SiriusColors.Muted.copy(alpha = MssMotion.DisabledAlpha),
            letterSpacing = 0.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            softWrap = false,
        )
    }
}

/**
 * MSS-styled «Маршрут на карте» action row matching `meeting_details_location.xml`
 * and Floor-2 navigation aesthetics (`24dp` round `#356AFF` pin emblem + concise destination + chevron).
 */
@Composable
fun MssMeetingRouteActionRow(
    locationLabel: String,
    tableNumber: Int?,
    ru: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val label = if (ru) "Маршрут на карте" else "Route on map"
    val destination = when {
        tableNumber != null -> if (ru) "Партнёринг · Стол $tableNumber · 2 этаж" else "Partnering · Table $tableNumber · Floor 2"
        locationLabel.isNotBlank() -> locationLabel
        else -> if (ru) "Зона партнёринга · 2 этаж" else "Partnering zone · Floor 2"
    }
    val shape = MssShapes.Control
    val containerBg = if (SiriusColors.isDark) SiriusColors.SurfaceContainerHigh else SiriusColors.PrimaryContainer
    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 52.dp)
            .clip(shape)
            .background(containerBg)
            .mssMenuViewPress()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MssRoundFieldIcon(icon = WireIcons.PinSmall, activated = true)
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            WireText(
                text = label,
                size = 14.sp,
                lineHeight = 19.sp,
                weight = FontWeight.Medium,
                color = SiriusColors.Primary,
                letterSpacing = 0.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            WireText(
                text = destination,
                size = 12.sp,
                lineHeight = 16.sp,
                weight = FontWeight.Normal,
                color = SiriusColors.Muted,
                letterSpacing = 0.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        Icon(
            imageVector = WireIcons.ChevronRightSmall,
            contentDescription = null,
            tint = SiriusColors.Primary,
            modifier = Modifier.size(16.dp),
        )
    }
}

// ---------------------------------------------------------------------------
// Free Partnering Table Model (supports GET /api/v1/meetings/tables/available)
// ---------------------------------------------------------------------------

data class MeetingTableOption(
    val number: Int,
    val label: String = "Стол $number",
    val zone: String = "Партнёринг",
    val available: Boolean = true,
)

// ---------------------------------------------------------------------------
// Exact MSS 5-Status Meeting Model (Meeting$Status ordinal order)
// ---------------------------------------------------------------------------

enum class MssMeetingStatusBucket(val ordinalOrder: Int) {
    NeedConfirmation(0),
    Confirmed(1),
    WaitingForConfirmation(2),
    Canceled(3),
    Finished(4),
}

fun resolveMssStatusBucket(meeting: Meeting, currentUserId: String): MssMeetingStatusBucket = when (meeting.status.lowercase()) {
    "accepted", "confirmed" -> MssMeetingStatusBucket.Confirmed
    "pending" -> if (meeting.isIncoming(currentUserId)) {
        MssMeetingStatusBucket.NeedConfirmation
    } else {
        MssMeetingStatusBucket.WaitingForConfirmation
    }
    "finished", "completed" -> MssMeetingStatusBucket.Finished
    else -> MssMeetingStatusBucket.Canceled
}

private fun MssMeetingStatusBucket.sectionHeader(ru: Boolean): String = when (this) {
    MssMeetingStatusBucket.NeedConfirmation -> if (ru) "Подтвердите встречу" else "Confirm the meeting"
    MssMeetingStatusBucket.Confirmed -> if (ru) "Подтвержденные" else "Confirmed"
    MssMeetingStatusBucket.WaitingForConfirmation -> if (ru) "Рассматриваются" else "Sent for approval"
    MssMeetingStatusBucket.Canceled -> if (ru) "Отмененные" else "Cancelled"
    MssMeetingStatusBucket.Finished -> if (ru) "Завершённые" else "Finished"
}

// ---------------------------------------------------------------------------
// ALL 7 Authentic MSS Attendee Meeting Item Variants (attendee_meeting_item_*.xml)
// ---------------------------------------------------------------------------

enum class MssAttendeeMeetingVariant {
    Confirmed,
    WaitConfirmation,
    NeedConfirmation,
    NeedReconfirmation,
    Canceled,
    Finished,
    Empty,
}

fun resolveAttendeeMeetingVariant(
    meeting: Meeting?,
    currentUserId: String,
    isReconfirmation: Boolean = false,
): MssAttendeeMeetingVariant {
    if (meeting == null) return MssAttendeeMeetingVariant.Empty
    return when (meeting.status.lowercase()) {
        "accepted", "confirmed" -> MssAttendeeMeetingVariant.Confirmed
        "pending" -> if (meeting.isIncoming(currentUserId)) {
            if (isReconfirmation || meeting.startsAt.isNotBlank()) {
                if (isReconfirmation) MssAttendeeMeetingVariant.NeedReconfirmation
                else MssAttendeeMeetingVariant.NeedConfirmation
            } else {
                MssAttendeeMeetingVariant.NeedConfirmation
            }
        } else {
            MssAttendeeMeetingVariant.WaitConfirmation
        }
        "finished", "completed" -> MssAttendeeMeetingVariant.Finished
        else -> MssAttendeeMeetingVariant.Canceled
    }
}

/**
 * 100% pixel-faithful Compose replica of ALL 7 MSS `attendee_meeting_item_*.xml` layouts:
 * 1. `attendee_meeting_item_confirmed.xml` (`colorTertiary` `#0FC42E` banner + `icon_check_outlined_24` + `icon_chevron_16`)
 * 2. `attendee_meeting_item_wait_confirmation.xml` (`colorSecondary` `#8F9DAD` banner + live `MssHourglassAnimation` + `icon_more_options_24`)
 * 3. `attendee_meeting_item_need_confirmation.xml` (full `colorPrimary` `#356AFF` card + 24dp avatar + `0.7f` subject + `0.1f` divider + «Ответить на приглашение»)
 * 4. `attendee_meeting_item_need_reconfirmation.xml` (`colorPrimary` `#356AFF` banner + `icon_meeting_24` + activated `#356AFF` changed date/location highlights)
 * 5. `attendee_meeting_item_canceled.xml` (`colorSurfaceDim` card + `icon_delete_24` `#8F9DAD` + optional `#EEF0F3` divider & subject + trailing invite CTA)
 * 6. `attendee_meeting_item_finished.xml` (`colorSurfaceDim` card + `icon_check_outlined_24` `#8F9DAD` + optional `#EEF0F3` divider & subject + trailing invite CTA)
 * 7. `attendee_meeting_item_empty.xml` (transparent centered single sentence + centered invite CTA)
 */
@Composable
fun MssAttendeeMeetingCard(
    variant: MssAttendeeMeetingVariant,
    peerName: String,
    peerAvatarUrl: String?,
    subject: String,
    dateTimeText: String,
    locationText: String,
    ru: Boolean = true,
    startTimeChanged: Boolean = false,
    locationChanged: Boolean = false,
    onCardClick: (() -> Unit)? = null,
    onMoreOptionsClick: (() -> Unit)? = null,
    onInviteClick: (() -> Unit)? = null,
    onRouteClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val cardShape = MssCommsStyle.attendeeMeetingCardShape
    val surfaceDim = SiriusColors.SurfaceDim
    val secondaryContainer = SiriusColors.SecondaryContainer
    val cleanSubject = subject.trim()
    val cleanDate = dateTimeText.trim()
    val cleanLocation = locationText.trim()

    when (variant) {
        // Variant 1: attendee_meeting_item_confirmed.xml
        MssAttendeeMeetingVariant.Confirmed -> {
            Column(
                modifier = modifier
                    .fillMaxWidth()
                    .clip(cardShape)
                    .background(surfaceDim)
                    .then(
                        if (onCardClick != null) {
                            Modifier.mssMenuViewPress().clickable(onClick = onCardClick)
                        } else {
                            Modifier
                        },
                    ),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(SiriusColors.Green)
                        .padding(start = 16.dp, end = 12.dp, top = 20.dp, bottom = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = WireIcons.CheckOutlined,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(24.dp),
                    )
                    Spacer(Modifier.width(12.dp))
                    WireText(
                        text = if (ru) "Встреча согласована" else "Meeting scheduled",
                        size = 16.sp,
                        lineHeight = 20.sp,
                        weight = FontWeight.Medium,
                        color = Color.White,
                        letterSpacing = 0.sp,
                        modifier = Modifier.weight(1f),
                    )
                    if (onCardClick != null) {
                        Spacer(Modifier.width(8.dp))
                        Icon(
                            imageVector = WireIcons.ChevronRightSmall,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
                MssAttendeeCardBodyRows(
                    subject = cleanSubject,
                    date = cleanDate,
                    location = cleanLocation,
                    dateActivated = false,
                    locationActivated = false,
                )
                if (onRouteClick != null) {
                    MssDivider(color = secondaryContainer)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .mssMenuViewPress()
                            .clickable(onClick = onRouteClick)
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        MssRoundFieldIcon(icon = WireIcons.PinSmall, activated = true)
                        Spacer(Modifier.width(12.dp))
                        WireText(
                            text = if (ru) "Маршрут на карте" else "Route on map",
                            size = 14.sp,
                            lineHeight = 18.sp,
                            weight = FontWeight.Medium,
                            color = SiriusColors.Primary,
                            letterSpacing = 0.sp,
                            modifier = Modifier.weight(1f),
                        )
                        Icon(
                            imageVector = WireIcons.ChevronRightSmall,
                            contentDescription = null,
                            tint = SiriusColors.Primary,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        }

        // Variant 2: attendee_meeting_item_wait_confirmation.xml (with MssHourglassAnimation!)
        MssAttendeeMeetingVariant.WaitConfirmation -> {
            Column(
                modifier = modifier
                    .fillMaxWidth()
                    .clip(cardShape)
                    .background(surfaceDim)
                    .then(
                        if (onMoreOptionsClick != null || onCardClick != null) {
                            Modifier
                                .mssMenuViewPress()
                                .clickable(onClick = onMoreOptionsClick ?: onCardClick ?: {})
                        } else {
                            Modifier
                        },
                    ),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(SiriusColors.Muted)
                        .padding(start = 16.dp, end = 12.dp, top = 20.dp, bottom = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MssHourglassAnimation(
                        modifier = Modifier.size(26.dp),
                        tint = Color.White,
                    )
                    Spacer(Modifier.width(12.dp))
                    WireText(
                        text = if (ru) "Встреча рассматривается" else "Awaiting confirmation",
                        size = 16.sp,
                        lineHeight = 20.sp,
                        weight = FontWeight.Medium,
                        color = Color.White,
                        letterSpacing = 0.sp,
                        modifier = Modifier.weight(1f),
                    )
                    if (onMoreOptionsClick != null) {
                        Spacer(Modifier.width(8.dp))
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .clickable(onClick = onMoreOptionsClick),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = WireIcons.MoreOptions,
                                contentDescription = if (ru) "Дополнительно" else "More",
                                tint = Color.White,
                                modifier = Modifier.size(24.dp),
                            )
                        }
                    }
                }
                MssAttendeeCardBodyRows(
                    subject = cleanSubject,
                    date = cleanDate,
                    location = cleanLocation,
                    dateActivated = false,
                    locationActivated = false,
                )
            }
        }

        // Variant 3: attendee_meeting_item_need_confirmation.xml
        MssAttendeeMeetingVariant.NeedConfirmation -> {
            val inviteTitle = if (ru) {
                "${peerName.ifBlank { "Участник" }} приглашает вас на встречу"
            } else {
                "${peerName.ifBlank { "Participant" }} invites you to a meeting"
            }
            Column(
                modifier = modifier
                    .fillMaxWidth()
                    .clip(cardShape)
                    .background(SiriusColors.Primary)
                    .then(
                        if (onCardClick != null) {
                            Modifier.mssMenuViewPress().clickable(onClick = onCardClick)
                        } else {
                            Modifier
                        },
                    ),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 14.dp, top = 12.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    MssAvatar(
                        name = peerName,
                        avatarUrl = peerAvatarUrl,
                        size = 24.dp,
                        borderColor = Color.Transparent,
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        WireText(
                            text = inviteTitle,
                            size = 16.sp,
                            lineHeight = 21.sp,
                            weight = FontWeight.Medium,
                            color = Color.White,
                            letterSpacing = 0.sp,
                        )
                        if (cleanSubject.isNotBlank()) {
                            Spacer(Modifier.height(8.dp))
                            WireText(
                                text = cleanSubject,
                                size = 13.sp,
                                lineHeight = 18.sp,
                                weight = FontWeight.Normal,
                                color = Color.White.copy(alpha = 0.7f),
                                letterSpacing = 0.sp,
                            )
                        }
                        if (cleanDate.isNotBlank() || cleanLocation.isNotBlank()) {
                            Spacer(Modifier.height(6.dp))
                            WireText(
                                text = listOf(cleanDate, cleanLocation).filter { it.isNotBlank() }.joinToString(" · "),
                                size = 13.sp,
                                lineHeight = 18.sp,
                                weight = FontWeight.Normal,
                                color = Color.White.copy(alpha = 0.85f),
                                letterSpacing = 0.sp,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(20.dp))
                MssDivider(color = Color.White.copy(alpha = 0.1f))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 24.dp, end = 24.dp, top = 16.dp, bottom = 20.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    WireText(
                        text = if (ru) "Ответить на приглашение" else "Respond",
                        size = 16.sp,
                        lineHeight = 20.sp,
                        weight = FontWeight.Medium,
                        color = Color.White,
                        letterSpacing = 0.sp,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }

        // Variant 4: attendee_meeting_item_need_reconfirmation.xml
        MssAttendeeMeetingVariant.NeedReconfirmation -> {
            Column(
                modifier = modifier
                    .fillMaxWidth()
                    .clip(cardShape)
                    .background(surfaceDim)
                    .then(
                        if (onCardClick != null) {
                            Modifier.mssMenuViewPress().clickable(onClick = onCardClick)
                        } else {
                            Modifier
                        },
                    ),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(SiriusColors.Primary)
                        .padding(start = 16.dp, end = 12.dp, top = 20.dp, bottom = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = WireIcons.Meeting,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(24.dp),
                    )
                    Spacer(Modifier.width(12.dp))
                    WireText(
                        text = if (ru) "Подтвердите изменения" else "Confirm changes",
                        size = 16.sp,
                        lineHeight = 20.sp,
                        weight = FontWeight.Medium,
                        color = Color.White,
                        letterSpacing = 0.sp,
                        modifier = Modifier.weight(1f),
                    )
                    if (onCardClick != null) {
                        Spacer(Modifier.width(8.dp))
                        Icon(
                            imageVector = WireIcons.ChevronRightSmall,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
                MssAttendeeCardBodyRows(
                    subject = cleanSubject,
                    date = cleanDate,
                    location = cleanLocation,
                    dateActivated = startTimeChanged,
                    locationActivated = locationChanged,
                )
            }
        }

        // Variant 5: attendee_meeting_item_canceled.xml (+ optional trailing invite CTA)
        MssAttendeeMeetingVariant.Canceled -> {
            Column(modifier = modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(cardShape)
                        .background(surfaceDim),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 12.dp, top = 20.dp, bottom = 20.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = WireIcons.DeleteCircle,
                            contentDescription = null,
                            tint = SiriusColors.Muted,
                            modifier = Modifier.size(24.dp),
                        )
                        Spacer(Modifier.width(12.dp))
                        WireText(
                            text = if (ru) "Встреча отменена" else "Meeting cancelled",
                            size = 16.sp,
                            lineHeight = 20.sp,
                            weight = FontWeight.Medium,
                            color = SiriusColors.Ink,
                            letterSpacing = 0.sp,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (cleanSubject.isNotBlank()) {
                        MssDivider(color = secondaryContainer)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp, end = 12.dp, top = 16.dp, bottom = 20.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            MssRoundFieldIcon(icon = MssParagraphIcon, activated = false)
                            Spacer(Modifier.width(12.dp))
                            WireText(
                                text = cleanSubject,
                                size = 14.sp,
                                lineHeight = 20.sp,
                                weight = FontWeight.Normal,
                                color = SiriusColors.Ink,
                                letterSpacing = 0.sp,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
                if (onInviteClick != null) {
                    Spacer(Modifier.height(16.dp))
                    SiriusButton(
                        text = if (ru) "Пригласить на встречу" else "Schedule a meeting",
                        onClick = onInviteClick,
                        height = 52.dp,
                    )
                }
            }
        }

        // Variant 6: attendee_meeting_item_finished.xml (+ optional trailing invite CTA)
        MssAttendeeMeetingVariant.Finished -> {
            Column(modifier = modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(cardShape)
                        .background(surfaceDim),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 12.dp, top = 20.dp, bottom = 20.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = WireIcons.CheckOutlined,
                            contentDescription = null,
                            tint = SiriusColors.Muted,
                            modifier = Modifier.size(24.dp),
                        )
                        Spacer(Modifier.width(12.dp))
                        WireText(
                            text = if (ru) "Встреча завершена" else "Meeting finished",
                            size = 16.sp,
                            lineHeight = 20.sp,
                            weight = FontWeight.Medium,
                            color = SiriusColors.Ink,
                            letterSpacing = 0.sp,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (cleanSubject.isNotBlank()) {
                        MssDivider(color = secondaryContainer)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp, end = 12.dp, top = 16.dp, bottom = 20.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            MssRoundFieldIcon(icon = MssParagraphIcon, activated = false)
                            Spacer(Modifier.width(12.dp))
                            WireText(
                                text = cleanSubject,
                                size = 14.sp,
                                lineHeight = 20.sp,
                                weight = FontWeight.Normal,
                                color = SiriusColors.Ink,
                                letterSpacing = 0.sp,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
                if (onInviteClick != null) {
                    Spacer(Modifier.height(16.dp))
                    SiriusButton(
                        text = if (ru) "Пригласить на встречу" else "Schedule a meeting",
                        onClick = onInviteClick,
                        height = 52.dp,
                    )
                }
            }
        }

        // Variant 7: attendee_meeting_item_empty.xml (crisp single sentence + invite button)
        MssAttendeeMeetingVariant.Empty -> {
            Column(
                modifier = modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Spacer(Modifier.height(32.dp))
                WireText(
                    text = if (ru) "Пригласите участника на встречу" else "Invite this attendee to a meeting",
                    size = 14.sp,
                    lineHeight = 20.sp,
                    weight = FontWeight.Normal,
                    color = SiriusColors.Ink,
                    letterSpacing = 0.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.widthIn(max = 260.dp),
                )
                if (onInviteClick != null) {
                    Spacer(Modifier.height(12.dp))
                    Box(
                        modifier = Modifier
                            .padding(vertical = 12.dp)
                            .defaultMinSize(minHeight = 52.dp)
                            .clip(MssShapes.Control)
                            .background(SiriusColors.Dark)
                            .mssMenuViewPress()
                            .clickable(onClick = onInviteClick)
                            .padding(horizontal = 24.dp, vertical = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        WireText(
                            text = if (ru) "Пригласить на встречу" else "Schedule a meeting",
                            size = 14.sp,
                            lineHeight = 20.sp,
                            weight = FontWeight.Medium,
                            color = Color.White,
                            letterSpacing = 0.sp,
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
private fun MssAttendeeCardBodyRows(
    subject: String,
    date: String,
    location: String,
    dateActivated: Boolean,
    locationActivated: Boolean,
) {
    val rows = buildList {
        if (subject.isNotBlank()) add(Triple(MssParagraphIcon, subject, false))
        if (date.isNotBlank()) add(Triple(WireIcons.ClockAlarm, date, dateActivated))
        if (location.isNotBlank()) add(Triple(WireIcons.PinSmall, location, locationActivated))
    }
    if (rows.isEmpty()) return
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 20.dp),
    ) {
        rows.forEach { (icon, text, activated) ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 12.dp, top = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MssRoundFieldIcon(icon = icon, activated = activated)
                Spacer(Modifier.width(12.dp))
                WireText(
                    text = text,
                    size = 14.sp,
                    lineHeight = 20.sp,
                    weight = if (activated) FontWeight.Medium else FontWeight.Normal,
                    color = if (activated) SiriusColors.Primary else SiriusColors.Ink,
                    letterSpacing = 0.sp,
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 24.dp),
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Authentic MSS Meetings List Screen (`meetings_view.xml`)
// ---------------------------------------------------------------------------

@Composable
fun MeetingsScreen(state: AppState) {
    val ru = state.lang != "en"
    var pickerOpen by remember { mutableStateOf(false) }
    var listScrolled by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SiriusColors.Background),
    ) {
        MssTopBar(
            title = if (ru) "Встречи" else "Meetings",
            onBack = { state.handleBack() },
            scrolled = listScrolled,
            backgroundColor = SiriusColors.Background,
            contentColor = SiriusColors.Ink,
            actions = {
                MssTopBarActionButton(
                    icon = WireIcons.Plus,
                    contentDescription = if (ru) "Назначить новую встречу" else "Set up a new meeting",
                    onClick = {
                        if (state.isGuest) state.openGuestLogin() else pickerOpen = true
                    },
                )
            },
        )
        if (state.isOffline) {
            OfflineBanner(lastSyncAt = state.lastSyncAt, onRetry = { state.refreshAll() })
        }
        SwipeRefreshBox(
            refreshing = state.refreshing,
            onRefresh = { state.refreshAll() },
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            MssMeetingsListContent(
                state = state,
                modifier = Modifier.fillMaxSize(),
                onRequestNewMeeting = {
                    if (state.isGuest) state.openGuestLogin() else pickerOpen = true
                },
                onScrolledChange = { listScrolled = it },
            )
        }
    }

    if (pickerOpen) {
        MeetingParticipantPickerSheet(
            state = state,
            onDismiss = { pickerOpen = false },
            onSelectPerson = { person ->
                pickerOpen = false
                state.openBooking(person.id)
            },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MssMeetingsListContent(
    state: AppState,
    modifier: Modifier = Modifier,
    onRequestNewMeeting: () -> Unit = {},
    onScrolledChange: ((Boolean) -> Unit)? = null,
) {
    val ru = state.lang != "en"
    val me = state.profile?.id.orEmpty()
    val peopleById = remember(state.people) { state.people.associateBy { it.id } }

    val groupedSections = remember(state.meetings, me, peopleById) {
        val mine = state.meetings.filter { me.isBlank() || it.ownerId == me || it.personId == me }
        val grouped = mine.groupBy { resolveMssStatusBucket(it, me) }
        MssMeetingStatusBucket.entries.mapNotNull { bucket ->
            val items = grouped[bucket].orEmpty()
            if (items.isEmpty()) {
                null
            } else {
                val sorted = when (bucket) {
                    MssMeetingStatusBucket.Confirmed -> items.sortedWith(
                        compareBy<Meeting> { it.startsAt }
                            .thenBy { meetingPeerName(it, me, peopleById) },
                    )
                    else -> items.sortedWith(
                        compareByDescending<Meeting> { it.startsAt }
                            .thenBy { meetingPeerName(it, me, peopleById) },
                    )
                }
                bucket to sorted
            }
        }
    }

    LaunchedEffect(state.meetings, me) {
        if (!state.isGuest && me.isNotBlank()) {
            val peerIds = state.meetings
                .mapNotNull { m ->
                    when {
                        m.ownerId == me -> m.personId
                        m.personId == me -> m.ownerId
                        else -> null
                    }
                }
                .filter { it.isNotBlank() }
                .distinct()
            if (peerIds.isNotEmpty()) {
                state.refreshPresence(peerIds)
            }
        }
    }

    val listState = rememberLazyListState()
    val isScrolled by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 4
        }
    }
    LaunchedEffect(isScrolled) {
        onScrolledChange?.invoke(isScrolled)
    }

    MssCommsSheet(modifier = modifier.fillMaxSize()) {
        if (state.isGuest) {
            MssUnauthorizedState(
                message = if (ru) "Войдите, чтобы назначать встречи" else "Please log in to schedule meetings",
                loginText = if (ru) "Войти" else "Log in",
                onLogin = { state.openGuestLogin() },
                modifier = Modifier.weight(1f),
            )
        } else if (state.refreshing && groupedSections.isEmpty()) {
            MssSurfaceVariantActionButton(
                text = if (ru) "Время для встреч" else "Time for meetings",
                icon = WireIcons.Hourglass,
                onClick = { state.openMeetingAvailability() },
                modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 6.dp),
            )
            MssAttendeesLoadingSkeleton(count = 6)
        } else if (groupedSections.isEmpty()) {
            // Exact meetings_view.xml emptyView: pinned top settings button + centered icon + 1 crisp sentence + CTA
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .navigationBarsPadding(),
            ) {
                MssSurfaceVariantActionButton(
                    text = if (ru) "Время для встреч" else "Time for meetings",
                    icon = WireIcons.Hourglass,
                    onClick = { state.openMeetingAvailability() },
                    modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 12.dp),
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        imageVector = WireIcons.Meeting,
                        contentDescription = null,
                        tint = SiriusColors.Muted,
                        modifier = Modifier.size(48.dp),
                    )
                    Spacer(Modifier.height(8.dp))
                    WireText(
                        text = if (ru) "У вас пока нет встреч" else "You do not have any appointments yet",
                        size = 14.sp,
                        lineHeight = 20.sp,
                        weight = FontWeight.Normal,
                        color = SiriusColors.Muted,
                        letterSpacing = 0.sp,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(12.dp))
                    Box(
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .clip(MssShapes.Control)
                            .background(SiriusColors.Dark)
                            .mssMenuViewPress()
                            .clickable(onClick = onRequestNewMeeting)
                            .padding(horizontal = 24.dp, vertical = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        WireText(
                            text = if (ru) "Найти собеседника" else "Invite someone",
                            size = 14.sp,
                            lineHeight = 20.sp,
                            weight = FontWeight.Medium,
                            color = Color.White,
                            letterSpacing = 0.sp,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                    Spacer(Modifier.height(48.dp))
                }
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .navigationBarsPadding(),
                contentPadding = PaddingValues(bottom = 16.dp),
            ) {
                // Item 0: exact meetings_settings_item_view.xml
                item(key = "meetings_settings_button") {
                    MssSurfaceVariantActionButton(
                        text = if (ru) "Время для встреч" else "Time for meetings",
                        icon = WireIcons.Hourglass,
                        onClick = { state.openMeetingAvailability() },
                        modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 12.dp),
                    )
                }

                groupedSections.forEach { (bucket, items) ->
                    stickyHeader(key = "section_${bucket.name}") {
                        MssMeetingsSectionHeader(title = bucket.sectionHeader(ru))
                    }
                    itemsIndexed(items, key = { _, item -> item.id }) { index, meeting ->
                        val otherId = if (meeting.ownerId == me) meeting.personId else meeting.ownerId
                        val peer = peopleById[otherId]
                        val peerOnline = otherId.isNotBlank() && state.presence[otherId]?.online == true
                        val isConfirmed = bucket == MssMeetingStatusBucket.Confirmed
                        val isUnseen = bucket == MssMeetingStatusBucket.NeedConfirmation
                        MssMeetingListRow(
                            meeting = meeting,
                            peer = peer,
                            online = peerOnline,
                            bucket = bucket,
                            unseen = isUnseen,
                            ru = ru,
                            onClick = { state.openMeeting(meeting.id) },
                            onRouteClick = if (isConfirmed) {
                                { launchMeetingNavigatorRoute(state, meeting) }
                            } else {
                                null
                            },
                        )
                        if (index < items.lastIndex) {
                            MssDivider(
                                color = SiriusColors.OutlineVariant,
                                thickness = 0.5.dp,
                                startIndent = 80.dp,
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun meetingPeerName(meeting: Meeting, me: String, peopleById: Map<String, Person>): String {
    val otherId = if (meeting.ownerId == me) meeting.personId else meeting.ownerId
    return peopleById[otherId]?.name.orEmpty()
}

/**
 * Exact MSS sticky section header (`com.eventicious.ui.recycler.f` + `e.java`):
 * `colorSurfaceVariant` (`#E9EBEF`) fill, `36dp` height, `14sp Medium` `#2A333D`,
 * `14dp` top spacing and `6dp` bottom spacing.
 */
@Composable
private fun MssMeetingsSectionHeader(title: String) {
    val bg = if (SiriusColors.isDark) SiriusColors.SurfaceContainerHigh else Color(0xFFE9EBEF)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(SiriusColors.Surface)
            .padding(top = 14.dp, bottom = 6.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(36.dp)
                .background(bg)
                .padding(horizontal = 16.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            WireText(
                text = title,
                size = 14.sp,
                lineHeight = 18.sp,
                weight = FontWeight.Medium,
                color = SiriusColors.Ink,
                letterSpacing = 0.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * Exact MSS `meetings_item_view.xml` + `MeetingAttendeeInfoView.java`:
 * - `56×56dp` avatar (`marginStart=12dp, marginV=10dp`) + optional green auth dot.
 * - First name (`15sp Medium`) + Last name (`15sp Bold`) inline.
 * - Confirmed rows show `[icon_calendar_16] date + 16dp + [icon_clock_16] time` + compact «Маршрут ›».
 * - Non-confirmed rows show company / position / topic in `13sp Medium` `#8F9DAD`.
 * - Right `16×16dp` status icon (`marginEnd=12dp`) + top-right `6×6dp` red unseen dot (`8dp` inset).
 */
@Composable
private fun MssMeetingListRow(
    meeting: Meeting,
    peer: Person?,
    online: Boolean,
    bucket: MssMeetingStatusBucket,
    unseen: Boolean,
    ru: Boolean,
    onClick: () -> Unit,
    onRouteClick: (() -> Unit)?,
) {
    val peerName = peer?.name?.ifBlank { null } ?: if (ru) "Участник" else "Participant"
    val splitName = remember(peerName) { splitFirstAndLastName(peerName) }
    val tableNumber = remember(meeting.location) { parseTableNumber(meeting.location) }
    val companyLine = peer?.company.orEmpty().ifBlank { meeting.title }
    val positionLine = peer?.position.orEmpty().ifBlank {
        if (companyLine != meeting.title) meeting.title else ""
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .mssMenuViewPress()
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MssCommsAvatar(
                url = peer?.avatarUrl,
                name = peerName,
                size = 56.dp,
                online = if (online) true else null,
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                val styledName = remember(splitName, SiriusColors.Ink) {
                    buildAnnotatedString {
                        withStyle(SpanStyle(fontWeight = FontWeight.Medium, color = SiriusColors.Ink)) {
                            append(splitName.first)
                        }
                        if (splitName.second.isNotBlank()) {
                            append(" ")
                            withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = SiriusColors.Ink)) {
                                append(splitName.second)
                            }
                        }
                    }
                }
                androidx.compose.material3.Text(
                    text = styledName,
                    fontFamily = AppFontFamily,
                    fontSize = 15.sp,
                    lineHeight = 20.sp,
                    letterSpacing = 0.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (companyLine.isNotBlank()) {
                    WireText(
                        text = companyLine,
                        size = 13.sp,
                        lineHeight = 17.sp,
                        weight = FontWeight.Medium,
                        color = SiriusColors.Muted,
                        letterSpacing = 0.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 1.dp),
                    )
                }
                if (bucket == MssMeetingStatusBucket.Confirmed) {
                    Spacer(Modifier.height(4.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(
                            imageVector = WireIcons.Calendar,
                            contentDescription = null,
                            tint = SiriusColors.Muted,
                            modifier = Modifier.size(14.dp),
                        )
                        Spacer(Modifier.width(3.dp))
                        WireText(
                            text = meeting.dayLabel,
                            size = 13.sp,
                            lineHeight = 16.sp,
                            weight = FontWeight.Medium,
                            color = SiriusColors.Muted,
                            letterSpacing = 0.sp,
                            maxLines = 1,
                            softWrap = false,
                        )
                        Spacer(Modifier.width(14.dp))
                        Icon(
                            imageVector = WireIcons.ClockAlarm,
                            contentDescription = null,
                            tint = SiriusColors.Muted,
                            modifier = Modifier.size(14.dp),
                        )
                        Spacer(Modifier.width(3.dp))
                        WireText(
                            text = meeting.startClock,
                            size = 13.sp,
                            lineHeight = 16.sp,
                            weight = FontWeight.Medium,
                            color = SiriusColors.Muted,
                            letterSpacing = 0.sp,
                            maxLines = 1,
                            softWrap = false,
                        )
                        if (onRouteClick != null) {
                            Spacer(Modifier.width(10.dp))
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .mssMenuViewPress()
                                    .clickable(onClick = onRouteClick)
                                    .padding(horizontal = 4.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                WireText(
                                    text = if (tableNumber != null) {
                                        if (ru) "Стол $tableNumber · Маршрут" else "Table $tableNumber · Route"
                                    } else {
                                        if (ru) "Маршрут" else "Route"
                                    },
                                    size = 12.sp,
                                    lineHeight = 15.sp,
                                    weight = FontWeight.Medium,
                                    color = SiriusColors.Primary,
                                    letterSpacing = 0.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Spacer(Modifier.width(2.dp))
                                Icon(
                                    imageVector = WireIcons.ChevronRightSmall,
                                    contentDescription = null,
                                    tint = SiriusColors.Primary,
                                    modifier = Modifier.size(11.dp),
                                )
                            }
                        }
                    }
                } else if (positionLine.isNotBlank()) {
                    WireText(
                        text = positionLine,
                        size = 13.sp,
                        lineHeight = 17.sp,
                        weight = FontWeight.Medium,
                        color = SiriusColors.Muted,
                        letterSpacing = 0.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 1.dp),
                    )
                }
            }
            Spacer(Modifier.width(10.dp))
            MssMeetingStatusGlyph(bucket = bucket)
        }

        // Exact unseenIndicatorView: 6×6dp colorError circle, top-right 8dp inset
        if (unseen) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 8.dp, end = 8.dp)
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(SiriusColors.Danger),
            )
        }
    }
}

private fun splitFirstAndLastName(fullName: String): Pair<String, String> {
    val parts = fullName.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
    return when {
        parts.isEmpty() -> "" to ""
        parts.size == 1 -> parts[0] to ""
        else -> parts[0] to parts.drop(1).joinToString(" ")
    }
}

/**
 * Exact MSS 16×16dp meeting status icon matrix (`meetings_item_view.xml`):
 * - `NeedConfirmation`: `icon_meeting_16` tinted `#356AFF`
 * - `Confirmed`: `icon_check_outlined_16` tinted `#0FC42E`
 * - `WaitingForConfirmation`: `icon_time_16` (hourglass) tinted `#356AFF`
 * - `Canceled`: `icon_delete_16` tinted `#FB1616`
 * - `Finished`: `icon_check_outlined_16` tinted `#8F9DAD`
 */
@Composable
private fun MssMeetingStatusGlyph(bucket: MssMeetingStatusBucket) {
    val (icon, tint) = when (bucket) {
        MssMeetingStatusBucket.NeedConfirmation -> WireIcons.Meeting to SiriusColors.Primary
        MssMeetingStatusBucket.Confirmed -> WireIcons.CheckOutlined to SiriusColors.Green
        MssMeetingStatusBucket.WaitingForConfirmation -> WireIcons.Hourglass to SiriusColors.Primary
        MssMeetingStatusBucket.Canceled -> WireIcons.DeleteCircle to SiriusColors.Danger
        MssMeetingStatusBucket.Finished -> WireIcons.CheckOutlined to SiriusColors.Muted
    }
    Icon(
        imageVector = icon,
        contentDescription = null,
        tint = tint,
        modifier = Modifier.size(16.dp),
    )
}

@Composable
private fun MeetingParticipantPickerSheet(
    state: AppState,
    onDismiss: () -> Unit,
    onSelectPerson: (Person) -> Unit,
) {
    val ru = state.lang != "en"
    var query by remember { mutableStateOf("") }
    val me = state.profile?.id.orEmpty()
    val candidates = remember(state.people, query, me) {
        val q = query.trim()
        state.people.filter { person ->
            person.id != me &&
                person.role != "speaker_archive2026" &&
                (
                    q.isBlank() ||
                        person.name.contains(q, ignoreCase = true) ||
                        person.company.contains(q, ignoreCase = true) ||
                        person.position.contains(q, ignoreCase = true)
                    )
        }
    }

    MssBottomSheet(
        visible = true,
        onDismiss = onDismiss,
        title = if (ru) "Назначить новую встречу" else "Set up a new meeting",
        showCloseButton = true,
    ) {
        Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
            MssSearchField(
                value = query,
                onValueChange = { query = it },
                placeholder = if (ru) "Поиск участника" else "Search participant",
                filledStyle = true,
            )
        }
        Spacer(Modifier.height(8.dp))
        if (candidates.isEmpty()) {
            MssEmptyState(
                message = if (ru) "Участники не найдены" else "No participants found",
                icon = null,
                modifier = Modifier.padding(vertical = 8.dp),
            )
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 380.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                val visibleList = candidates.take(40)
                visibleList.forEachIndexed { index, person ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .mssMenuViewPress()
                            .clickable { onSelectPerson(person) }
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        MssAvatar(name = person.name, avatarUrl = person.avatarUrl, size = 44.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            WireText(
                                text = person.name,
                                size = 15.sp,
                                lineHeight = 20.sp,
                                weight = FontWeight.Medium,
                                color = SiriusColors.Ink,
                                letterSpacing = 0.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val sub = person.subtitle.ifBlank { person.categoryLabel }
                            if (sub.isNotBlank()) {
                                WireText(
                                    text = sub,
                                    size = 13.sp,
                                    lineHeight = 17.sp,
                                    color = SiriusColors.Muted,
                                    letterSpacing = 0.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(top = 1.dp),
                                )
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        Icon(
                            imageVector = WireIcons.ChevronRightSmall,
                            contentDescription = null,
                            tint = SiriusColors.Muted,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    if (index < visibleList.lastIndex) {
                        MssDivider(startIndent = 72.dp, thickness = 0.5.dp)
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

// ---------------------------------------------------------------------------
// Authentic MSS BulletDivider + Dual-Wheel Date Picker + Interval Picker
// (`meeting_date_selection_view.xml`, `meeting_date_picker.xml`,
//  `meetings_interval_selection_view.xml`, `meetings_interval_picker.xml`)
// ---------------------------------------------------------------------------

enum class MssBulletAlignment { Left, Center }

/**
 * Exact Compose port of `com.eventicious.meetings.ui.common.BulletDivider`:
 * Renders `bigCount = 7` pill ticks (`12×3dp`) spaced `48dp` center-to-center,
 * with `smallCount = 2` pill ticks (`6×3dp`) evenly spaced between adjacent big ticks.
 * - `meeting_date_picker.xml`: `alignment = MssBulletAlignment.Left`
 * - `meetings_interval_picker.xml`: `alignment = MssBulletAlignment.Center`
 */
@Composable
fun MssBulletDivider(
    alignment: MssBulletAlignment,
    modifier: Modifier = Modifier,
    bigCount: Int = 7,
    smallCount: Int = 2,
    bigWidth: Dp = 12.dp,
    smallWidth: Dp = 6.dp,
    bulletHeight: Dp = 3.dp,
    distance: Dp = 48.dp,
    color: Color = SiriusColors.OutlineVariant,
) {
    Canvas(modifier = modifier.width(bigWidth)) {
        val bigW = bigWidth.toPx()
        val smallW = smallWidth.toPx()
        val h = bulletHeight.toPx()
        val r = CornerRadius(h / 2f, h / 2f)
        val step = distance.toPx()
        val totalSpan = (bigCount - 1).coerceAtLeast(1) * step
        val startY = (size.height - totalSpan) / 2f

        for (i in 0 until bigCount) {
            val cy = startY + i * step
            val bx = if (alignment == MssBulletAlignment.Center) (size.width - bigW) / 2f else 0f
            drawRoundRect(
                color = color,
                topLeft = Offset(bx, cy - h / 2f),
                size = Size(bigW, h),
                cornerRadius = r,
            )
            if (i < bigCount - 1 && smallCount > 0) {
                val subStep = step / (smallCount + 1)
                for (s in 1..smallCount) {
                    val sy = cy + s * subStep
                    val sx = if (alignment == MssBulletAlignment.Center) (size.width - smallW) / 2f else 0f
                    drawRoundRect(
                        color = color,
                        topLeft = Offset(sx, sy - h / 2f),
                        size = Size(smallW, h),
                        cornerRadius = r,
                    )
                }
            }
        }
    }
}

enum class MssSlotStatus {
    Available,
    AvailableCurrentMeeting,
    UnavailableByUser,
    UnavailableByAttendee,
    ScheduledByUser,
    ScheduledByAttendee,
}

data class MssTimeSlotEntry(
    val slotRange: String,
    val startClock: String,
    val status: MssSlotStatus,
    val conflictPerson: Person? = null,
)

private fun excludeMeetingSlotFromOptions(
    options: MeetingOptions?,
    meeting: Meeting?,
): MeetingOptions? {
    if (options == null || meeting == null) return options
    val targetDate = meeting.moscowDate
    val targetClock = meeting.startClock
    if (targetDate.length != 10 || targetClock.length != 5) return options
    // P1-59: Remove at most one busy entry matching the countered meeting's own slot so
    // changing only the location at the same time is allowed, while real second conflicts stay blocked.
    var removed = false
    val filteredBusy = options.busy.filter { busy ->
        if (!removed && isoMoscowDate(busy.start) == targetDate && isoMoscowClock(busy.start) == targetClock) {
            removed = true
            false
        } else {
            true
        }
    }
    return if (removed) options.copy(busy = filteredBusy) else options
}

private fun slotConflictMessage(status: MssSlotStatus, ru: Boolean): String = when (status) {
    MssSlotStatus.ScheduledByUser -> if (ru) {
        "На это время у вас уже назначена встреча. Выберите другое доступное время."
    } else {
        "You already have a meeting scheduled at this time. Choose another available time."
    }
    MssSlotStatus.ScheduledByAttendee -> if (ru) {
        "Это время уже занято другой встречей. Выберите другое доступное время."
    } else {
        "This time is already taken by another meeting. Please select another available time."
    }
    MssSlotStatus.UnavailableByUser -> if (ru) {
        "Вы отметили это время как недоступное. Измените «Время для встреч» или выберите другой слот."
    } else {
        "You marked this time as unavailable. Update your availability or choose another slot."
    }
    MssSlotStatus.UnavailableByAttendee -> if (ru) {
        "Участник недоступен для встреч в это время. Выберите другой доступный слот."
    } else {
        "This participant is unavailable at this time. Please choose another available slot."
    }
    else -> ""
}

private fun evaluateSlotEntriesForDate(
    state: AppState,
    date: String,
    options: MeetingOptions?,
    excludeMeetingId: String? = null,
): List<MssTimeSlotEntry> {
    val me = state.profile?.id.orEmpty()
    val peopleById = state.people.associateBy { it.id }
    val excludedMeeting = excludeMeetingId?.let { id -> state.meetings.firstOrNull { it.id == id } }
    val effectiveOptions = excludeMeetingSlotFromOptions(options, excludedMeeting)

    return BOOKING_TIME_SLOTS.map { slotRange ->
        val startClock = slotRange.substringBefore('–')
        val existingMeeting = state.meetings.firstOrNull { m ->
            m.id != excludeMeetingId &&
                m.status in setOf("accepted", "confirmed") &&
                (m.ownerId == me || m.personId == me) &&
                m.moscowDate == date &&
                m.startClock == startClock
        }
        val selfBusy = existingMeeting != null
        val apiBusy = slotIsBusy(date, slotRange, effectiveOptions)
        val selfAvailable = effectiveOptions == null || (
            !effectiveOptions.selfUnavailableAll && (
                effectiveOptions.selfAvailability.isEmpty() ||
                    slotAllowedByAvailability(
                        date,
                        slotRange,
                        effectiveOptions.copy(peerAvailability = emptyList(), peerUnavailableAll = false),
                    )
                )
            )
        val peerAvailable = effectiveOptions == null || (
            !effectiveOptions.peerUnavailableAll && (
                effectiveOptions.peerAvailability.isEmpty() ||
                    slotAllowedByAvailability(
                        date,
                        slotRange,
                        effectiveOptions.copy(selfAvailability = emptyList(), selfUnavailableAll = false),
                    )
                )
            )
        val isCurrentMeetingSlot = excludedMeeting != null &&
            excludedMeeting.moscowDate == date &&
            excludedMeeting.startClock == startClock

        val status = when {
            selfBusy -> MssSlotStatus.ScheduledByUser
            apiBusy -> MssSlotStatus.ScheduledByAttendee
            !selfAvailable -> MssSlotStatus.UnavailableByUser
            !peerAvailable -> MssSlotStatus.UnavailableByAttendee
            isCurrentMeetingSlot -> MssSlotStatus.AvailableCurrentMeeting
            else -> MssSlotStatus.Available
        }
        val conflictPeer = existingMeeting?.let { m ->
            val otherId = if (m.ownerId == me) m.personId else m.ownerId
            peopleById[otherId]
        }
        MssTimeSlotEntry(
            slotRange = slotRange,
            startClock = startClock,
            status = status,
            conflictPerson = conflictPeer,
        )
    }
}

/**
 * Exact Compose port of `meeting_date_picker.xml` (`MeetingDatePicker` + `WheelPicker`):
 * - `48dp` item height (`wheel_item_height="48dp"`), `18sp` text, atmospheric distance-based alpha fade.
 * - Centered `48dp` capsule pill (`?attr/colorPrimary` `#356AFF`, `cornerRadius = 24dp`, `marginH = 16dp`).
 * - Centered `MssBulletDivider(Left)` behind wheels.
 * - Center `32dp` partner avatar fading in (`300ms`) when scrolled onto a `ScheduledByUser` slot.
 * - Right time wheel renders `12dp` status icon (`Blocked` / `Meeting`) tinted `#FFFFFF` inside pill & `#B1BAC6` outside.
 */
@Composable
fun MssMeetingDatePicker(
    dates: List<String>,
    dateIndex: Int,
    timeEntries: List<MssTimeSlotEntry>,
    timeIndex: Int,
    ru: Boolean,
    onDateSelected: (Int) -> Unit,
    onTimeSelected: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val selectedEntry = timeEntries.getOrNull(timeIndex.coerceIn(0, (timeEntries.size - 1).coerceAtLeast(0)))
    val conflictPerson = selectedEntry?.conflictPerson
    val showAvatar = selectedEntry?.status == MssSlotStatus.ScheduledByUser && conflictPerson != null
    val avatarAlpha by animateFloatAsState(
        targetValue = if (showAvatar) 1f else 0f,
        animationSpec = tween(MssMotion.StandardTransitionMs, easing = MssMotion.Standard),
        label = "MssDatePickerConflictAvatarAlpha",
    )

    val dayLabels = remember(dates, ru) {
        dates.map { formatShortDayLabel(it, ru) }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(240.dp),
        contentAlignment = Alignment.Center,
    ) {
        // BulletDivider (left-aligned per meeting_date_picker.xml)
        MssBulletDivider(
            alignment = MssBulletAlignment.Left,
            bigCount = 5,
            modifier = Modifier
                .align(Alignment.Center)
                .height(240.dp),
        )

        // Centered full-capsule selected pill (48dp height, 24dp corner radius, colorPrimary #356AFF)
        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .height(48.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(SiriusColors.Primary),
        )

        // Dual wheels split around 50% vertical center with 20dp avatar clearance on each side
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MssWheelColumn(
                count = dayLabels.size,
                selectedIndex = dateIndex,
                onSelected = onDateSelected,
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 18.dp),
            ) { index, isSelected, itemAlpha ->
                WireText(
                    text = dayLabels[index],
                    size = 18.sp,
                    lineHeight = 22.sp,
                    weight = if (isSelected) FontWeight.Medium else FontWeight.Normal,
                    color = if (isSelected) Color.White else SiriusColors.Outline.copy(alpha = itemAlpha),
                    letterSpacing = 0.sp,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    softWrap = false,
                )
            }

            MssWheelColumn(
                count = timeEntries.size,
                selectedIndex = timeIndex,
                onSelected = onTimeSelected,
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 18.dp),
            ) { index, isSelected, itemAlpha ->
                val entry = timeEntries[index]
                val tint = if (isSelected) Color.White else SiriusColors.Outline.copy(alpha = itemAlpha)
                val statusIcon: ImageVector? = when (entry.status) {
                    MssSlotStatus.Available -> null
                    MssSlotStatus.AvailableCurrentMeeting,
                    MssSlotStatus.ScheduledByUser,
                    MssSlotStatus.ScheduledByAttendee -> WireIcons.Meeting
                    MssSlotStatus.UnavailableByUser,
                    MssSlotStatus.UnavailableByAttendee -> WireIcons.Blocked
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    if (statusIcon != null) {
                        Icon(
                            imageVector = statusIcon,
                            contentDescription = null,
                            tint = tint,
                            modifier = Modifier.size(12.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                    }
                    WireText(
                        text = entry.startClock,
                        size = 18.sp,
                        lineHeight = 22.sp,
                        weight = if (isSelected) FontWeight.Medium else FontWeight.Normal,
                        color = tint,
                        letterSpacing = 0.sp,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }

        // Center 32dp meeting-partner avatar inside the capsule on ScheduledByUser conflict
        if (avatarAlpha > 0.01f && conflictPerson != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .graphicsLayer { alpha = avatarAlpha },
            ) {
                MssAvatar(
                    name = conflictPerson.name,
                    avatarUrl = conflictPerson.avatarUrl,
                    size = 32.dp,
                    borderColor = Color.White,
                )
            }
        }
    }
}

/**
 * Exact Compose port of `meeting_date_selection_view.xml` inside `MssBottomSheet`:
 * - Top conflict/warning banner (`colorSurfaceContainerHighest` `#F2F3F5`, `icon_blocked_24`
 *   tinted `#8F9DAD` on soft warning or `#FB1616` on hard conflict).
 * - Center `MssMeetingDatePicker` dual-wheel picker.
 * - Borderless «Скрыть недоступное время» / «Показать недоступное время» button.
 * - Filled primary «Выбрать» button (disabled on hard scheduled conflicts).
 */
@Composable
fun MssDateSelectionSheet(
    state: AppState,
    peerName: String,
    dates: List<String>,
    initialDateIndex: Int,
    initialTimeIndex: Int,
    options: MeetingOptions?,
    ru: Boolean,
    excludeMeetingId: String? = null,
    onDismiss: () -> Unit,
    onConfirm: (dateIndex: Int, timeIndex: Int) -> Unit,
) {
    var draftDateIndex by remember(initialDateIndex) { mutableIntStateOf(initialDateIndex.coerceIn(0, (dates.size - 1).coerceAtLeast(0))) }
    var showUnavailable by remember { mutableStateOf(true) }

    val activeDate = dates.getOrElse(draftDateIndex) { dates.firstOrNull().orEmpty() }
    val allEntries = remember(state.meetings, activeDate, options, excludeMeetingId) {
        evaluateSlotEntriesForDate(state, activeDate, options, excludeMeetingId)
    }
    val hasUnavailableSlots = remember(allEntries) {
        allEntries.any { it.status != MssSlotStatus.Available && it.status != MssSlotStatus.AvailableCurrentMeeting }
    }
    val hasAvailableSlots = remember(allEntries) {
        allEntries.any { it.status == MssSlotStatus.Available || it.status == MssSlotStatus.AvailableCurrentMeeting }
    }
    val visibleEntries = remember(allEntries, showUnavailable, hasAvailableSlots) {
        if (!showUnavailable && hasAvailableSlots) {
            allEntries.filter { it.status == MssSlotStatus.Available || it.status == MssSlotStatus.AvailableCurrentMeeting }
        } else {
            allEntries
        }
    }

    val initialSlotRange = BOOKING_TIME_SLOTS.getOrNull(initialTimeIndex)
    var draftVisibleTimeIndex by remember(draftDateIndex, showUnavailable) {
        val matched = initialSlotRange?.let { target ->
            visibleEntries.indexOfFirst { it.slotRange == target }
        } ?: -1
        mutableIntStateOf(if (matched >= 0) matched else 0)
    }

    val currentEntry = visibleEntries.getOrNull(draftVisibleTimeIndex.coerceIn(0, (visibleEntries.size - 1).coerceAtLeast(0)))
    val status = currentEntry?.status ?: MssSlotStatus.Available
    // P1-60: Backend rejects slots outside availability with 409; keep picker consistent with form & server.
    val isHardConflict = status != MssSlotStatus.Available && status != MssSlotStatus.AvailableCurrentMeeting
    val hintText = when (status) {
        MssSlotStatus.UnavailableByUser -> if (ru) {
            "Вы отметили это время как недоступное. Измените расписание доступности или выберите другое время."
        } else {
            "You marked this time as unavailable. Update your availability schedule or choose another time."
        }
        MssSlotStatus.UnavailableByAttendee -> if (ru) {
            "Участник отметил это время как недоступное для встреч. Выберите другое доступное время."
        } else {
            "The other participant marked this time as unavailable for meetings. Choose another available time."
        }
        MssSlotStatus.ScheduledByUser -> if (ru) {
            "На это время у вас уже назначена встреча. Выберите другое удобное вам время."
        } else {
            "You already have a meeting scheduled for this time. Choose another time convenient to you."
        }
        MssSlotStatus.ScheduledByAttendee -> if (ru) {
            "На это время у участника уже назначена встреча. Выберите другое удобное вам время."
        } else {
            "The other participant already has a meeting scheduled for this time. Choose another time convenient to you."
        }
        else -> null
    }

    MssBottomSheet(
        visible = true,
        onDismiss = onDismiss,
        title = peerName.ifBlank { if (ru) "Выбрать время" else "Choose time" },
        showCloseButton = true,
    ) {
        // Top conflict/warning banner (`meeting_date_selection_view.xml`: colorSurfaceContainerHighest #F2F3F5)
        AnimatedVisibility(
            visible = hintText != null,
            enter = fadeIn(tween(MssMotion.StandardTransitionMs, easing = MssMotion.Standard)),
            exit = fadeOut(tween(MssMotion.StandardTransitionMs, easing = MssMotion.Standard)),
        ) {
            if (hintText != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(SiriusColors.SurfaceContainerHighest)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Icon(
                        imageVector = WireIcons.Blocked,
                        contentDescription = null,
                        tint = if (isHardConflict) SiriusColors.Danger else SiriusColors.Muted,
                        modifier = Modifier
                            .padding(top = 1.dp)
                            .size(22.dp),
                    )
                    Spacer(Modifier.width(12.dp))
                    WireText(
                        text = hintText,
                        size = 13.5.sp,
                        lineHeight = 19.sp,
                        weight = FontWeight.Normal,
                        color = SiriusColors.Ink,
                        letterSpacing = 0.sp,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        MssMeetingDatePicker(
            dates = dates,
            dateIndex = draftDateIndex,
            timeEntries = visibleEntries,
            timeIndex = draftVisibleTimeIndex,
            ru = ru,
            onDateSelected = { draftDateIndex = it },
            onTimeSelected = { draftVisibleTimeIndex = it },
        )

        Spacer(Modifier.height(8.dp))

        // Borderless toggle for unavailable dates (invisible placeholder keeps height stable per spec)
        val canToggleUnavailable = hasUnavailableSlots && hasAvailableSlots
        MssBorderlessMeetingButton(
            text = if (showUnavailable) {
                if (ru) "Скрыть недоступное время" else "Hide unavailable time"
            } else {
                if (ru) "Показать недоступное время" else "Show unavailable time"
            },
            onClick = { showUnavailable = !showUnavailable },
            enabled = canToggleUnavailable,
            modifier = Modifier
                .padding(horizontal = 16.dp)
                .alpha(if (canToggleUnavailable) 1f else 0f),
        )

        Spacer(Modifier.height(4.dp))

        Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            SiriusButton(
                text = if (ru) "Выбрать" else "Select",
                onClick = {
                    val chosen = currentEntry ?: return@SiriusButton
                    val fullIndex = BOOKING_TIME_SLOTS.indexOf(chosen.slotRange).coerceAtLeast(0)
                    onConfirm(draftDateIndex, fullIndex)
                },
                enabled = currentEntry != null && !isHardConflict,
                height = 52.dp,
            )
        }
    }
}

/**
 * Exact Compose port of `meetings_interval_picker.xml` (`IntervalPicker`):
 * - `MssBulletDivider(Center)` (`bullet_alignment` omitted => center).
 * - Centered `48dp` `#356AFF` capsule (`24dp` corner radius).
 * - `startTimePicker` and `endTimePicker` (`18sp`, `48dp` item height, 30-minute increments).
 */
@Composable
fun MssIntervalPicker(
    timePoints: List<String>,
    startIndex: Int,
    endIndex: Int,
    onStartSelected: (Int) -> Unit,
    onEndSelected: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (timePoints.size < 2) return
    val startItems = remember(timePoints) { timePoints.dropLast(1) }
    val endItems = remember(timePoints) { timePoints.drop(1) }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(240.dp),
        contentAlignment = Alignment.Center,
    ) {
        MssBulletDivider(
            alignment = MssBulletAlignment.Center,
            bigCount = 5,
            modifier = Modifier
                .align(Alignment.Center)
                .height(240.dp),
        )
        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .height(48.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(SiriusColors.Primary),
        )
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 32.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MssWheelColumn(
                count = startItems.size,
                selectedIndex = startIndex.coerceIn(0, startItems.lastIndex),
                onSelected = onStartSelected,
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 16.dp),
            ) { index, isSelected, itemAlpha ->
                WireText(
                    text = startItems[index],
                    size = 18.sp,
                    lineHeight = 22.sp,
                    weight = if (isSelected) FontWeight.Medium else FontWeight.Normal,
                    color = if (isSelected) Color.White else SiriusColors.Outline.copy(alpha = itemAlpha),
                    letterSpacing = 0.sp,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    softWrap = false,
                )
            }
            MssWheelColumn(
                count = endItems.size,
                selectedIndex = endIndex.coerceIn(0, endItems.lastIndex),
                onSelected = onEndSelected,
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 16.dp),
            ) { index, isSelected, itemAlpha ->
                WireText(
                    text = endItems[index],
                    size = 18.sp,
                    lineHeight = 22.sp,
                    weight = if (isSelected) FontWeight.Medium else FontWeight.Normal,
                    color = if (isSelected) Color.White else SiriusColors.Outline.copy(alpha = itemAlpha),
                    letterSpacing = 0.sp,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

/**
 * Exact Compose port of `meetings_interval_selection_view.xml` inside `MssBottomSheet`.
 */
@Composable
fun MssIntervalPickerSheet(
    dayTitle: String,
    initialStartClock: String = "09:30",
    initialEndClock: String = "18:30",
    isEditingExisting: Boolean = false,
    ru: Boolean = true,
    onDelete: (() -> Unit)? = null,
    onDismiss: () -> Unit,
    onSave: (startClock: String, endClock: String) -> Unit,
) {
    val timePoints = remember {
        (0..19).map { idx ->
            val mins = 9 * 60 + idx * 30
            "${(mins / 60).toString().padStart(2, '0')}:${(mins % 60).toString().padStart(2, '0')}"
        }
    }
    val startItems = remember(timePoints) { timePoints.dropLast(1) }
    val endItems = remember(timePoints) { timePoints.drop(1) }

    var startIdx by remember(initialStartClock) {
        mutableIntStateOf(startItems.indexOf(initialStartClock).coerceAtLeast(0))
    }
    var endIdx by remember(initialEndClock) {
        mutableIntStateOf(endItems.indexOf(initialEndClock).let { if (it >= 0) it else endItems.lastIndex })
    }

    val chosenStart = startItems[startIdx.coerceIn(0, startItems.lastIndex)]
    val chosenEnd = endItems[endIdx.coerceIn(0, endItems.lastIndex)]
    val canSave = chosenStart != chosenEnd

    MssBottomSheet(
        visible = true,
        onDismiss = onDismiss,
        title = dayTitle,
        showCloseButton = true,
    ) {
        if (isEditingExisting && onDelete != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.End,
            ) {
                Row(
                    modifier = Modifier
                        .clip(MssShapes.Badge)
                        .mssMenuViewPress()
                        .clickable(onClick = onDelete)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = WireIcons.Trash,
                        contentDescription = null,
                        tint = SiriusColors.Danger,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    WireText(
                        text = if (ru) "Удалить" else "Delete",
                        size = 14.sp,
                        lineHeight = 18.sp,
                        weight = FontWeight.Medium,
                        color = SiriusColors.Danger,
                        letterSpacing = 0.sp,
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        MssIntervalPicker(
            timePoints = timePoints,
            startIndex = startIdx,
            endIndex = endIdx,
            onStartSelected = { startIdx = it },
            onEndSelected = { endIdx = it },
        )
        Spacer(Modifier.height(12.dp))

        // Exact meetings_interval_selection_view.xml borderless saveButton (auto-normalizes start > end)
        MssBorderlessMeetingButton(
            text = if (ru) "Сохранить" else "Save",
            enabled = canSave,
            onClick = {
                val (normStart, normEnd) = if (chosenStart <= chosenEnd) {
                    chosenStart to chosenEnd
                } else {
                    chosenEnd to chosenStart
                }
                onSave(normStart, normEnd)
            },
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
        )
    }
}

/**
 * Shared MSS 48dp-row wheel picker column (`WheelPicker` with `wheel_atmospheric="true"`).
 */
@Composable
private fun MssWheelColumn(
    count: Int,
    selectedIndex: Int,
    onSelected: (Int) -> Unit,
    modifier: Modifier = Modifier,
    itemContent: @Composable (index: Int, isSelected: Boolean, atmosphericAlpha: Float) -> Unit,
) {
    if (count <= 0) return
    val safeSelected = selectedIndex.coerceIn(0, count - 1)
    val listState = rememberLazyListState()
    val flingBehavior = rememberSnapFlingBehavior(
        lazyListState = listState,
        snapPosition = SnapPosition.Center,
    )
    val scope = rememberCoroutineScope()
    val itemHeight = 48.dp

    val centeredIndex by remember(count) {
        derivedStateOf {
            val info = listState.layoutInfo
            val center = (info.viewportStartOffset + info.viewportEndOffset) / 2f
            info.visibleItemsInfo.minByOrNull { item ->
                abs((item.offset + item.size / 2f) - center)
            }?.index?.coerceIn(0, count - 1) ?: safeSelected
        }
    }
    val currentOnSelected by rememberUpdatedState(onSelected)
    val currentSelected by rememberUpdatedState(safeSelected)
    var initialized by remember(count) { mutableStateOf(false) }

    LaunchedEffect(count) {
        listState.scrollToItem(safeSelected)
        initialized = true
    }
    LaunchedEffect(listState, count) {
        snapshotFlow { listState.isScrollInProgress }.collect { scrolling ->
            if (!scrolling && initialized) {
                val idx = centeredIndex.coerceIn(0, count - 1)
                if (idx != currentSelected) currentOnSelected(idx)
            }
        }
    }
    LaunchedEffect(safeSelected, initialized) {
        if (!initialized || listState.isScrollInProgress) return@LaunchedEffect
        if (centeredIndex != safeSelected) {
            listState.animateScrollToItem(safeSelected)
        }
    }

    Box(modifier = modifier.height(240.dp).clipToBounds()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            flingBehavior = flingBehavior,
            contentPadding = PaddingValues(vertical = 96.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            items(count) { index ->
                val dist = abs(index - centeredIndex)
                val isSelected = dist == 0
                // Exact wheel_atmospheric linear distance-based fade toward edges
                val atmosphericAlpha = when (dist) {
                    0 -> 1.0f
                    1 -> 0.78f
                    2 -> 0.42f
                    else -> 0.20f
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(itemHeight)
                        .clickable {
                            onSelected(index)
                            scope.launch { listState.animateScrollToItem(index) }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    itemContent(index, isSelected, atmosphericAlpha)
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Authentic MSS Location Selector & Custom Location Editor
// (`meetings_locations_view.xml`, `meetings_locations_header_*.xml`,
//  `meetings_locations_item_view.xml`, `meetings_edit_location_view.xml`)
// ---------------------------------------------------------------------------

@Composable
fun MssLocationSelectorSheet(
    tables: List<MeetingTableOption>,
    selectedTable: Int?,
    customLocation: String,
    usingCustomLocation: Boolean,
    suggestedLocation: String? = null,
    tablesLoading: Boolean = false,
    ru: Boolean = true,
    onSelectTable: (Int) -> Unit,
    onSaveCustomLocation: (String) -> Unit,
    onSelectCustomLocation: () -> Unit,
    onOpenMapPreview: (() -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    var editingCustom by remember { mutableStateOf(false) }
    var customDraft by remember(customLocation) { mutableStateOf(customLocation) }
    val freeCount = remember(tables) { tables.count { it.available } }
    val sectionBg = if (SiriusColors.isDark) SiriusColors.SurfaceContainerHigh else Color(0xFFE9EBEF)

    MssBottomSheet(
        visible = true,
        onDismiss = {
            if (editingCustom) editingCustom = false else onDismiss()
        },
        title = null,
        showCloseButton = false,
    ) {
        AnimatedContent(
            targetState = editingCustom,
            transitionSpec = {
                fadeIn(tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard)) togetherWith
                    fadeOut(tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard))
            },
            label = "MssLocationSheetMode",
        ) { isEditing ->
            if (isEditing) {
                // Exact meetings_edit_location_view.xml
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .mssMenuViewPress()
                                .clickable { editingCustom = false },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = WireIcons.Back,
                                contentDescription = if (ru) "Назад" else "Back",
                                tint = SiriusColors.Ink,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                        Spacer(Modifier.width(6.dp))
                        WireText(
                            text = if (ru) "Новая локация" else "New meeting place",
                            size = 18.sp,
                            lineHeight = 24.sp,
                            weight = FontWeight.Medium,
                            color = SiriusColors.Ink,
                            letterSpacing = 0.sp,
                            modifier = Modifier.weight(1f),
                        )
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .mssMenuViewPress(enabled = customDraft.trim().isNotEmpty())
                                .clickable(enabled = customDraft.trim().isNotEmpty()) {
                                    onSaveCustomLocation(customDraft.trim())
                                    editingCustom = false
                                    onDismiss()
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = WireIcons.Check,
                                contentDescription = if (ru) "Применить" else "Apply",
                                tint = if (customDraft.trim().isNotEmpty()) SiriusColors.Primary else SiriusColors.Muted,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                    MssDivider()
                    BasicTextField(
                        value = customDraft,
                        onValueChange = { if (it.length <= 250) customDraft = it },
                        textStyle = TextStyle(
                            fontFamily = AppFontFamily,
                            fontSize = 16.sp,
                            lineHeight = 22.sp,
                            color = SiriusColors.Ink,
                            letterSpacing = 0.sp,
                        ),
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.Sentences,
                            imeAction = ImeAction.Done,
                        ),
                        cursorBrush = SolidColor(SiriusColors.Primary),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 140.dp)
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        decorationBox = { inner ->
                            Box {
                                if (customDraft.isEmpty()) {
                                    WireText(
                                        text = if (ru) "Укажите место встречи (например, лобби 2 этажа)" else "Enter meeting place",
                                        size = 16.sp,
                                        lineHeight = 22.sp,
                                        color = SiriusColors.Muted,
                                        letterSpacing = 0.sp,
                                    )
                                }
                                inner()
                            }
                        },
                    )
                    Spacer(Modifier.height(12.dp))
                }
            } else {
                // Exact meetings_locations_view.xml
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        WireText(
                            text = if (ru) "Выбрать место" else "Choose place",
                            size = 18.sp,
                            lineHeight = 24.sp,
                            weight = FontWeight.Medium,
                            color = SiriusColors.Ink,
                            letterSpacing = 0.sp,
                            modifier = Modifier.weight(1f),
                        )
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
                                contentDescription = if (ru) "Закрыть" else "Close",
                                tint = SiriusColors.Ink,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 420.dp)
                            .verticalScroll(rememberScrollState()),
                    ) {
                        // Section 1: meetings_locations_header_main.xml
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(sectionBg)
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            WireText(
                                text = if (ru) "Основные локации" else "Main places",
                                size = 14.sp,
                                lineHeight = 18.sp,
                                weight = FontWeight.Medium,
                                color = SiriusColors.Ink,
                                letterSpacing = 0.sp,
                                modifier = Modifier.weight(1f),
                            )
                            WireText(
                                text = when {
                                    tablesLoading -> if (ru) "Проверяем…" else "Checking…"
                                    ru -> "Свободно $freeCount из ${tables.size}"
                                    else -> "$freeCount of ${tables.size} free"
                                },
                                size = 12.sp,
                                lineHeight = 16.sp,
                                weight = FontWeight.Medium,
                                color = SiriusColors.Primary,
                                letterSpacing = 0.sp,
                            )
                        }

                        tables.forEachIndexed { index, option ->
                            val isSelected = !usingCustomLocation && selectedTable == option.number && option.available
                            val titleText = if (ru) {
                                "${option.zone}, Стол ${option.number}"
                            } else {
                                "Partnering, Table ${option.number}"
                            }
                            MssLocationListRow(
                                label = titleText,
                                subtitle = if (!option.available) {
                                    if (ru) "Занят на это время" else "Unavailable for this slot"
                                } else {
                                    null
                                },
                                selected = isSelected,
                                enabled = option.available,
                                onClick = {
                                    onSelectTable(option.number)
                                    onDismiss()
                                },
                            )
                            if (index < tables.lastIndex) {
                                MssDivider(
                                    color = SiriusColors.OutlineVariant,
                                    thickness = 0.5.dp,
                                    startIndent = 16.dp,
                                )
                            }
                        }

                        // Section 2: meetings_locations_header_suggested.xml (only when other participant suggested a place)
                        if (!suggestedLocation.isNullOrBlank() && suggestedLocation != customLocation) {
                            Spacer(Modifier.height(16.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(sectionBg)
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                            ) {
                                WireText(
                                    text = if (ru) "Предложено другим участником" else "Suggested by the other participant",
                                    size = 14.sp,
                                    lineHeight = 18.sp,
                                    weight = FontWeight.Medium,
                                    color = SiriusColors.Ink,
                                    letterSpacing = 0.sp,
                                )
                            }
                            val parsedNum = parseTableNumber(suggestedLocation)
                            val isSuggestedSelected = parsedNum != null && !usingCustomLocation && selectedTable == parsedNum
                            MssLocationListRow(
                                label = suggestedLocation,
                                subtitle = null,
                                selected = isSuggestedSelected,
                                enabled = true,
                                onClick = {
                                    if (parsedNum != null) {
                                        onSelectTable(parsedNum)
                                    } else {
                                        onSaveCustomLocation(suggestedLocation)
                                    }
                                    onDismiss()
                                },
                            )
                        }

                        // Section 3: meetings_locations_header_local.xml ("Другое" + optional "Редактировать")
                        Spacer(Modifier.height(16.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(sectionBg)
                                .padding(start = 16.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            WireText(
                                text = if (ru) "Другое" else "Other",
                                size = 14.sp,
                                lineHeight = 18.sp,
                                weight = FontWeight.Medium,
                                color = SiriusColors.Ink,
                                letterSpacing = 0.sp,
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(vertical = 10.dp),
                            )
                            if (customLocation.isNotBlank()) {
                                Box(
                                    modifier = Modifier
                                        .clip(MssShapes.Badge)
                                        .mssMenuViewPress()
                                        .clickable {
                                            customDraft = customLocation
                                            editingCustom = true
                                        }
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                ) {
                                    WireText(
                                        text = if (ru) "Редактировать" else "Edit",
                                        size = 14.sp,
                                        lineHeight = 18.sp,
                                        weight = FontWeight.Medium,
                                        color = SiriusColors.Primary,
                                        letterSpacing = 0.sp,
                                    )
                                }
                            }
                        }

                        if (customLocation.isBlank()) {
                            // Exact meetings_locations_add_item_view.xml
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .mssMenuViewPress()
                                    .clickable {
                                        customDraft = ""
                                        editingCustom = true
                                    }
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                            ) {
                                WireText(
                                    text = if (ru) "Добавить локацию" else "Add",
                                    size = 16.sp,
                                    lineHeight = 22.sp,
                                    weight = FontWeight.Normal,
                                    color = SiriusColors.Primary,
                                    letterSpacing = 0.sp,
                                )
                            }
                        } else {
                            MssLocationListRow(
                                label = customLocation,
                                subtitle = null,
                                selected = usingCustomLocation,
                                enabled = true,
                                onClick = {
                                    onSelectCustomLocation()
                                    onDismiss()
                                },
                            )
                        }

                        if (onOpenMapPreview != null) {
                            Spacer(Modifier.height(12.dp))
                            Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                                val previewCustom = usingCustomLocation && customLocation.isNotBlank()
                                MssMeetingRouteActionRow(
                                    locationLabel = if (previewCustom) {
                                        customLocation
                                    } else {
                                        if (ru) "Партнёринг · 2 этаж" else "Partnering · Floor 2"
                                    },
                                    tableNumber = if (previewCustom) parseTableNumber(customLocation) else selectedTable,
                                    ru = ru,
                                    onClick = {
                                        onDismiss()
                                        onOpenMapPreview()
                                    },
                                )
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                    }
                }
            }
        }
    }
}

/**
 * Exact MSS `meetings_locations_item_view.xml`:
 * `16sp Regular` `#2A333D`, `marginV=12dp, marginH=16dp`, right `16dp` `icon_complete_16`
 * tinted `?attr/colorPrimary` when selected.
 */
@Composable
private fun MssLocationListRow(
    label: String,
    subtitle: String?,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .mssMenuViewPress(enabled = enabled)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            WireText(
                text = label,
                size = 16.sp,
                lineHeight = 22.sp,
                weight = FontWeight.Normal,
                color = if (enabled) SiriusColors.Ink else SiriusColors.Muted.copy(alpha = 0.65f),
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
        Spacer(Modifier.width(12.dp))
        Icon(
            imageVector = WireIcons.Complete,
            contentDescription = null,
            tint = SiriusColors.Primary,
            modifier = Modifier
                .size(16.dp)
                .alpha(if (selected) 1f else 0f),
        )
    }
}

// ---------------------------------------------------------------------------
// Authentic MSS Meeting Details Row Primitives (`meeting_details_date.xml` / `_location.xml`)
// ---------------------------------------------------------------------------

@Composable
private fun MssMeetingDetailsFieldRow(
    icon: ImageVector,
    text: String,
    activated: Boolean,
    onClick: () -> Unit,
    trailingBadge: String? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .mssMenuViewPress()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MssRoundFieldIcon(icon = icon, activated = activated)
        Spacer(Modifier.width(12.dp))
        WireText(
            text = text,
            size = 16.sp,
            lineHeight = 22.sp,
            weight = if (activated) FontWeight.Medium else FontWeight.Normal,
            color = if (activated) SiriusColors.Primary else SiriusColors.Ink,
            letterSpacing = 0.sp,
            modifier = Modifier.weight(1f),
        )
        if (!trailingBadge.isNullOrBlank()) {
            Spacer(Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .clip(MssShapes.Badge)
                    .background(SiriusColors.PrimaryContainer)
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            ) {
                WireText(
                    text = trailingBadge,
                    size = 11.sp,
                    lineHeight = 14.sp,
                    weight = FontWeight.Medium,
                    color = SiriusColors.Primary,
                    letterSpacing = 0.sp,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        Icon(
            imageVector = WireIcons.ChevronRightSmall,
            contentDescription = null,
            tint = SiriusColors.Muted,
            modifier = Modifier.size(16.dp),
        )
    }
}

private fun openBookingLocationOnMap(
    state: AppState,
    usingCustomLocation: Boolean,
    customLocation: String,
    resolvedTable: Int,
    ru: Boolean,
) {
    val cleanCustom = customLocation.trim()
    if (usingCustomLocation && cleanCustom.isNotBlank()) {
        val poiId = MapVenueData.resolvePoiForVenue(cleanCustom, fallbackKind = "meeting")
        val zone = MapVenueData.zoneById(poiId)
        val subtitle = listOfNotNull(
            zone?.name?.takeIf { it.isNotBlank() && !it.equals(cleanCustom, ignoreCase = true) },
            if (ru) "2 этаж" else "Floor 2",
        ).joinToString(" · ")
        state.openMapWithRouteTo(
            poiId = poiId,
            title = cleanCustom,
            subtitle = subtitle,
            tableNumber = parseTableNumber(cleanCustom),
        )
    } else {
        state.openMapWithRouteTo(
            poiId = MapVenueData.resolvePoiForVenue("партнёринг", fallbackKind = "meeting"),
            title = if (resolvedTable > 0) {
                if (ru) "Партнёринг · Стол $resolvedTable" else "Partnering · Table $resolvedTable"
            } else {
                if (ru) "Зона партнёринга" else "Partnering zone"
            },
            subtitle = if (ru) "2 этаж" else "Floor 2",
            tableNumber = resolvedTable.takeIf { it > 0 },
        )
    }
}

private fun launchMeetingNavigatorRoute(state: AppState, meeting: Meeting) {
    val poiId = MapVenueData.resolvePoiForVenue(
        location = meeting.location.ifBlank { meeting.title },
        fallbackKind = "meeting",
    )
    val tableNumber = parseTableNumber(meeting.tableId) ?: parseTableNumber(meeting.location)
    state.openMapWithRouteTo(
        poiId = poiId,
        title = meeting.title,
        subtitle = listOf(
            meeting.dayLabel,
            "${meeting.startClock}–${meeting.endClock}",
            meeting.location,
        ).filter { it.isNotBlank() }.joinToString(" · "),
        tableNumber = tableNumber,
    )
}

private fun resolveTableOptionsForSlot(
    state: AppState,
    date: String,
    slotRange: String,
    serverTables: List<MeetingTableOption>?,
    conflictRejected: Set<Pair<String, Int>>,
    excludeMeetingId: String? = null,
): List<MeetingTableOption> {
    val startClock = slotRange.substringBefore('–')
    val slotKey = "$date|$startClock"
    val locallyBooked = state.meetings
        .filter { m ->
            m.id != excludeMeetingId &&
                m.status in setOf("pending", "accepted", "confirmed") &&
                m.moscowDate == date &&
                m.startClock == startClock
        }
        .mapNotNull { m -> parseTableNumber(m.tableId) ?: parseTableNumber(m.location) }
        .toSet()

    val base = if (!serverTables.isNullOrEmpty()) {
        serverTables
    } else {
        (1..BOOKING_TABLE_COUNT).map { num ->
            MeetingTableOption(
                number = num,
                label = "Стол $num",
                zone = "Партнёринг",
                available = num !in BOOKING_UNAVAILABLE_TABLES,
            )
        }
    }
    return base.map { opt ->
        val isFree = opt.available &&
            opt.number !in BOOKING_UNAVAILABLE_TABLES &&
            opt.number !in locallyBooked &&
            (slotKey to opt.number) !in conflictRejected
        opt.copy(available = isFree)
    }
}

// ---------------------------------------------------------------------------
// PPL-05: New Meeting (`meeting_details_view.xml` — Invite Mode)
// ---------------------------------------------------------------------------

@Composable
fun BookingScreen(
    state: AppState,
    personId: String,
    availableTables: List<MeetingTableOption>? = null,
    tablesLoading: Boolean = false,
    onSlotSelected: ((String) -> Unit)? = null,
) {
    val ru = state.lang != "en"
    val person = state.people.firstOrNull { it.id == personId }
    if (person == null) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(SiriusColors.Background),
        ) {
            MssTopBar(
                title = if (ru) "Детали встречи" else "Meeting details",
                onBack = { state.handleBack() },
                backgroundColor = SiriusColors.Background,
            )
            MssCommsSheet(modifier = Modifier.weight(1f)) {
                MssEmptyState(
                    message = if (ru) "Участник не найден" else "Participant not found",
                    modifier = Modifier.weight(1f),
                )
            }
        }
        return
    }

    val dates = remember { summitBookingDates() }
    var dateIndex by rememberSaveable(personId) { mutableIntStateOf(0) }
    var timeIndex by rememberSaveable(personId) { mutableIntStateOf(6) }
    var dateInteracted by rememberSaveable(personId) { mutableStateOf(false) }
    var locationInteracted by rememberSaveable(personId) { mutableStateOf(false) }
    var table by rememberSaveable(personId) { mutableIntStateOf(5) }
    var customLocation by rememberSaveable(personId) { mutableStateOf("") }
    var usingCustomLocation by rememberSaveable(personId) { mutableStateOf(false) }
    var title by rememberSaveable(personId) { mutableStateOf("") }
    var message by rememberSaveable(personId) { mutableStateOf("") }
    var dateSheetOpen by remember { mutableStateOf(false) }
    var locationSheetOpen by remember { mutableStateOf(false) }
    var confirmOpen by remember { mutableStateOf(false) }
    var conflictRejectedTables by remember(personId) { mutableStateOf<Set<Pair<String, Int>>>(emptySet()) }

    val options = state.meetingOptions[personId]
    val optionsLoading = state.meetingOptionsLoading[personId] == true
    val date = dates[dateIndex.coerceIn(dates.indices)]
    val slot = BOOKING_TIME_SLOTS[timeIndex.coerceIn(BOOKING_TIME_SLOTS.indices)]
    val startClock = slot.substringBefore('–')
    val slotKey = "$date|$startClock"
    val slotStatus = remember(state.meetings, date, slot, options) {
        evaluateSlotEntriesForDate(state, date, options)
            .firstOrNull { it.slotRange == slot }
            ?.status ?: MssSlotStatus.Available
    }
    val slotEnabled = slotStatus == MssSlotStatus.Available || slotStatus == MssSlotStatus.AvailableCurrentMeeting

    val tableOptions = remember(state.meetings, date, slot, availableTables, conflictRejectedTables) {
        resolveTableOptionsForSlot(
            state = state,
            date = date,
            slotRange = slot,
            serverTables = availableTables,
            conflictRejected = conflictRejectedTables,
        )
    }
    val freeTablesCount = remember(tableOptions) { tableOptions.count { it.available } }
    val selectedTableAvailable = tableOptions.any { it.number == table && it.available }
    val resolvedTable = if (selectedTableAvailable && table > 0) table else (tableOptions.firstOrNull { it.available }?.number ?: 0)
    val effectiveLocationLabel = when {
        usingCustomLocation && customLocation.isNotBlank() -> customLocation
        resolvedTable > 0 -> if (ru) "Партнёринг, Стол $resolvedTable" else "Partnering, Table $resolvedTable"
        else -> ""
    }

    LaunchedEffect(personId) {
        state.clearBookingError()
        state.loadMeetingOptions(personId, force = true)
    }
    // P2-40: Auto-pick the first free slot across summit days until the user picks manually.
    LaunchedEffect(options, state.meetings, dateInteracted) {
        if (dateInteracted) return@LaunchedEffect
        val currentDate = dates[dateIndex.coerceIn(dates.indices)]
        val currentSlot = BOOKING_TIME_SLOTS[timeIndex.coerceIn(BOOKING_TIME_SLOTS.indices)]
        val currentAvailable = evaluateSlotEntriesForDate(state, currentDate, options)
            .firstOrNull { it.slotRange == currentSlot }
            ?.status == MssSlotStatus.Available
        if (!currentAvailable) {
            for (dIdx in dates.indices) {
                val freeEntry = evaluateSlotEntriesForDate(state, dates[dIdx], options)
                    .firstOrNull { it.status == MssSlotStatus.Available }
                if (freeEntry != null) {
                    val tIdx = BOOKING_TIME_SLOTS.indexOf(freeEntry.slotRange)
                    if (tIdx >= 0) {
                        dateIndex = dIdx
                        timeIndex = tIdx
                        break
                    }
                }
            }
        }
    }
    LaunchedEffect(date, startClock) {
        onSlotSelected?.invoke(meetingSlotIso(date, startClock))
    }
    LaunchedEffect(tableOptions) {
        if (!tableOptions.any { it.number == table && it.available }) {
            val nextFree = tableOptions.firstOrNull { it.available }?.number ?: 0
            if (nextFree != table) table = nextFree
        }
    }
    LaunchedEffect(state.bookingError) {
        val err = state.bookingError.orEmpty()
        if (err.contains("стол", ignoreCase = true) || err.contains("table", ignoreCase = true)) {
            if (table > 0 && !usingCustomLocation) {
                conflictRejectedTables = conflictRejectedTables + (slotKey to table)
            }
            state.loadAvailableTables(date, startClock, force = true)
        }
    }

    val scrollState = rememberScrollState()
    val scrolled by remember { derivedStateOf { scrollState.value > 4 } }
    val cleanTitle = title.trim().ifBlank { if (ru) "Обсудить сотрудничество" else "Discuss collaboration" }
    val hasLocation = (usingCustomLocation && customLocation.isNotBlank()) || resolvedTable > 0
    val canSubmit = slotEnabled && hasLocation && !state.bookingSubmitting

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SiriusColors.Background),
    ) {
        MssTopBar(
            title = if (ru) "Детали встречи" else "Meeting details",
            onBack = { state.handleBack() },
            scrolled = scrolled,
            backgroundColor = SiriusColors.Background,
            contentColor = SiriusColors.Ink,
        )

        MssCommsSheet(modifier = Modifier.weight(1f)) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(scrollState),
            ) {
                // Centered Attendee Header (exact meeting_details_view.xml: 56dp avatar, 28dp top, 16sp Medium name)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 28.dp, start = 16.dp, end = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    MssAvatar(
                        name = person.name,
                        avatarUrl = person.avatarUrl,
                        size = 56.dp,
                    )
                    Spacer(Modifier.height(8.dp))
                    WireText(
                        text = person.name,
                        size = 16.sp,
                        lineHeight = 22.sp,
                        weight = FontWeight.Medium,
                        color = SiriusColors.Ink,
                        letterSpacing = 0.sp,
                        textAlign = TextAlign.Center,
                    )
                    val sub = person.subtitle.ifBlank { person.categoryLabel }
                    if (sub.isNotBlank()) {
                        WireText(
                            text = sub,
                            size = 13.sp,
                            lineHeight = 18.sp,
                            color = SiriusColors.Muted,
                            letterSpacing = 0.sp,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                }

                // Subject Section (`themeTitleView`, `themeInputView`, `themeDivider`)
                WireText(
                    text = if (ru) "Тема встречи" else "Subject",
                    size = 12.sp,
                    lineHeight = 16.sp,
                    weight = FontWeight.Medium,
                    color = SiriusColors.Muted,
                    letterSpacing = 0.sp,
                    modifier = Modifier.padding(start = 16.dp, top = 28.dp),
                )
                BasicTextField(
                    value = title,
                    onValueChange = { if (it.length <= 200) title = it },
                    textStyle = TextStyle(
                        fontFamily = AppFontFamily,
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                        color = SiriusColors.Ink,
                        letterSpacing = 0.sp,
                    ),
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Sentences,
                        imeAction = ImeAction.Done,
                    ),
                    cursorBrush = SolidColor(SiriusColors.Primary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    decorationBox = { inner ->
                        Box(modifier = Modifier.defaultMinSize(minHeight = 24.dp)) {
                            if (title.isEmpty()) {
                                WireText(
                                    text = if (ru) "Добавьте тему для встречи" else "Specify a subject for your meeting",
                                    size = 14.sp,
                                    lineHeight = 20.sp,
                                    color = SiriusColors.Primary,
                                    letterSpacing = 0.sp,
                                )
                            }
                            inner()
                        }
                    },
                )
                MssDivider(startIndent = 16.dp, modifier = Modifier.padding(top = 6.dp))

                // Date & Time Section (`dateTitleView`, `meeting_details_date.xml`, `dateHintView`)
                WireText(
                    text = if (ru) "Дата и время" else "Date and time",
                    size = 12.sp,
                    lineHeight = 16.sp,
                    weight = FontWeight.Medium,
                    color = SiriusColors.Muted,
                    letterSpacing = 0.sp,
                    modifier = Modifier.padding(start = 16.dp, top = 12.dp),
                )
                Spacer(Modifier.height(4.dp))
                MssMeetingDetailsFieldRow(
                    icon = WireIcons.ClockAlarm,
                    text = "${formatDayMonth(date)}, $slot",
                    activated = !dateInteracted,
                    onClick = { dateSheetOpen = true },
                )
                if (!dateInteracted && slotEnabled) {
                    WireText(
                        text = if (ru) {
                            "Время встречи подбирается автоматически из доступного времени обоих участников"
                        } else {
                            "The meeting time has been automatically selected from the available time of both participants."
                        },
                        size = 12.sp,
                        lineHeight = 16.sp,
                        color = SiriusColors.Muted,
                        letterSpacing = 0.sp,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp),
                    )
                }
                if (optionsLoading && options == null) {
                    WireText(
                        text = if (ru) "Проверяем доступность…" else "Checking availability…",
                        size = 12.sp,
                        lineHeight = 16.sp,
                        color = SiriusColors.Muted,
                        letterSpacing = 0.sp,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp),
                    )
                } else if (!slotEnabled) {
                    MssInlineConflictBanner(
                        text = state.bookingError ?: slotConflictMessage(slotStatus, ru),
                        isError = true,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    )
                }

                MssDivider(startIndent = 16.dp, modifier = Modifier.padding(top = 12.dp))

                // Location Section (`locationTitleView`, `meeting_details_location.xml`, `emptyLocationView`)
                WireText(
                    text = if (ru) "Место" else "Meeting place",
                    size = 12.sp,
                    lineHeight = 16.sp,
                    weight = FontWeight.Medium,
                    color = SiriusColors.Muted,
                    letterSpacing = 0.sp,
                    modifier = Modifier.padding(start = 16.dp, top = 12.dp),
                )
                Spacer(Modifier.height(4.dp))
                if (effectiveLocationLabel.isNotBlank()) {
                    MssMeetingDetailsFieldRow(
                        icon = WireIcons.PinSmall,
                        text = effectiveLocationLabel,
                        activated = locationInteracted,
                        trailingBadge = if (tablesLoading) {
                            "…"
                        } else if (ru) {
                            "$freeTablesCount/${tableOptions.size}"
                        } else {
                            "$freeTablesCount free"
                        },
                        onClick = { locationSheetOpen = true },
                    )
                } else {
                    MssSurfaceVariantActionButton(
                        text = if (ru) "Место встречи" else "Meeting places",
                        icon = WireIcons.PinSmall,
                        onClick = { locationSheetOpen = true },
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                }

                // MSS-styled Floor-2 map preview action
                Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    MssMeetingRouteActionRow(
                        locationLabel = effectiveLocationLabel,
                        tableNumber = resolvedTable.takeIf { it > 0 && !usingCustomLocation },
                        ru = ru,
                        onClick = {
                            openBookingLocationOnMap(
                                state = state,
                                usingCustomLocation = usingCustomLocation,
                                customLocation = customLocation,
                                resolvedTable = resolvedTable,
                                ru = ru,
                            )
                        },
                    )
                }

                MssDivider(startIndent = 16.dp, modifier = Modifier.padding(top = 4.dp))

                // Optional short message field (clean MSS transparent EditText matching themeInputView)
                WireText(
                    text = if (ru) "Комментарий" else "Note",
                    size = 12.sp,
                    lineHeight = 16.sp,
                    weight = FontWeight.Medium,
                    color = SiriusColors.Muted,
                    letterSpacing = 0.sp,
                    modifier = Modifier.padding(start = 16.dp, top = 12.dp),
                )
                BasicTextField(
                    value = message,
                    onValueChange = { if (it.length <= 600) message = it },
                    textStyle = TextStyle(
                        fontFamily = AppFontFamily,
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                        color = SiriusColors.Ink,
                        letterSpacing = 0.sp,
                    ),
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Sentences,
                    ),
                    cursorBrush = SolidColor(SiriusColors.Primary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    decorationBox = { inner ->
                        Box(modifier = Modifier.defaultMinSize(minHeight = 24.dp)) {
                            if (message.isEmpty()) {
                                WireText(
                                    text = if (ru) "Что хотите обсудить (необязательно)" else "Optional note",
                                    size = 14.sp,
                                    lineHeight = 20.sp,
                                    color = SiriusColors.Muted,
                                    letterSpacing = 0.sp,
                                )
                            }
                            inner()
                        }
                    },
                )

                state.bookingError?.takeIf { slotEnabled }?.let { err ->
                    MssInlineConflictBanner(
                        text = err,
                        isError = true,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }

                Spacer(Modifier.height(20.dp))
            }

            // Bottom Sticky Action Bar (`meeting_details_view.xml`: solid colorSurface, 16dp horizontal, 52dp button)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(SiriusColors.Surface)
                    .navigationBarsPadding(),
            ) {
                MssDivider()
                Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    SiriusButton(
                        text = if (ru) "Пригласить" else "Invite to a meeting",
                        onClick = { confirmOpen = true },
                        enabled = canSubmit,
                        loading = state.bookingSubmitting,
                        height = 52.dp,
                    )
                }
            }
        }
    }

    if (dateSheetOpen) {
        MssDateSelectionSheet(
            state = state,
            peerName = person.name,
            dates = dates,
            initialDateIndex = dateIndex,
            initialTimeIndex = timeIndex,
            options = options,
            ru = ru,
            onDismiss = { dateSheetOpen = false },
            onConfirm = { newDateIdx, newTimeIdx ->
                dateIndex = newDateIdx
                timeIndex = newTimeIdx
                dateInteracted = true
                dateSheetOpen = false
                state.clearBookingError()
            },
        )
    }

    if (locationSheetOpen) {
        MssLocationSelectorSheet(
            tables = tableOptions,
            selectedTable = resolvedTable.takeIf { it > 0 },
            customLocation = customLocation,
            usingCustomLocation = usingCustomLocation,
            tablesLoading = tablesLoading,
            ru = ru,
            onSelectTable = { chosen ->
                table = chosen
                usingCustomLocation = false
                locationInteracted = true
                state.clearBookingError()
            },
            onSaveCustomLocation = { saved ->
                customLocation = saved
                usingCustomLocation = true
                locationInteracted = true
                state.clearBookingError()
            },
            onSelectCustomLocation = {
                usingCustomLocation = true
                locationInteracted = true
            },
            onOpenMapPreview = {
                openBookingLocationOnMap(
                    state = state,
                    usingCustomLocation = usingCustomLocation,
                    customLocation = customLocation,
                    resolvedTable = resolvedTable,
                    ru = ru,
                )
            },
            onDismiss = { locationSheetOpen = false },
        )
    }

    if (confirmOpen) {
        val activeCustomLocation = if (usingCustomLocation) customLocation.trim() else ""
        BookingCorrectnessModal(
            state = state,
            person = person,
            date = date,
            slotRange = slot,
            table = if (activeCustomLocation.isNotBlank()) null else resolvedTable.takeIf { it > 0 },
            topic = cleanTitle,
            message = message.trim().takeIf { it.isNotBlank() },
            loading = state.bookingSubmitting,
            error = state.bookingError,
            onDismiss = {
                if (!state.bookingSubmitting) {
                    confirmOpen = false
                    state.clearBookingError()
                }
            },
            onConfirm = {
                state.createBooking(
                    personId = person.id,
                    date = date,
                    slotRange = slot,
                    table = if (activeCustomLocation.isNotBlank()) 0 else resolvedTable,
                    title = cleanTitle,
                    message = message,
                    customLocation = activeCustomLocation,
                ) { }
            },
            customLocation = activeCustomLocation.takeIf { it.isNotBlank() },
        )
    }
}

// ---------------------------------------------------------------------------
// PPL-08: Sent Invitation / Counter-Offer Success (`WaitConfirmation` card)
// ---------------------------------------------------------------------------

@Composable
fun BookingSuccessScreen(state: AppState, meetingId: String, isCounter: Boolean) {
    val ru = state.lang != "en"
    val meeting = state.meetings.firstOrNull { it.id == meetingId }
    if (meeting == null) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(SiriusColors.Background),
        ) {
            MssTopBar(
                title = if (ru) "Успешно отправлено" else "Sent",
                onBack = { state.backToMeetingsOutgoing() },
                backgroundColor = SiriusColors.Background,
            )
            MssCommsSheet(modifier = Modifier.weight(1f)) {
                MssEmptyState(
                    message = if (ru) "Встреча не найдена" else "Meeting not found",
                    modifier = Modifier.weight(1f),
                )
            }
        }
        return
    }
    val me = state.profile?.id.orEmpty()
    val otherId = if (meeting.ownerId == me) meeting.personId else meeting.ownerId
    val other = state.people.firstOrNull { it.id == otherId }
    val otherName = other?.name.orEmpty().ifBlank { if (ru) "Участник" else "Participant" }
    val tableNumber = parseTableNumber(meeting.tableId) ?: parseTableNumber(meeting.location)
    val scrollState = rememberScrollState()
    val scrolled by remember { derivedStateOf { scrollState.value > 4 } }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SiriusColors.Background),
    ) {
        MssTopBar(
            title = if (ru) {
                if (isCounter) "Предложение отправлено" else "Приглашение отправлено"
            } else {
                if (isCounter) "Proposal sent" else "Invitation sent"
            },
            onBack = { state.backToMeetingsOutgoing() },
            scrolled = scrolled,
            backgroundColor = SiriusColors.Background,
        )

        MssCommsSheet(modifier = Modifier.weight(1f)) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(scrollState)
                    .padding(horizontal = 16.dp, vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Image(
                    imageVector = WireIcons.AuthComplete,
                    contentDescription = null,
                    modifier = Modifier.size(84.dp),
                )
                Spacer(Modifier.height(14.dp))
                WireText(
                    text = if (ru) {
                        if (isCounter) "Предложение отправлено" else "Приглашение отправлено"
                    } else {
                        if (isCounter) "New time offered" else "Invitation sent"
                    },
                    size = 20.sp,
                    lineHeight = 26.sp,
                    weight = FontWeight.Medium,
                    color = SiriusColors.Ink,
                    letterSpacing = 0.sp,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(6.dp))
                WireText(
                    text = if (ru) {
                        "Ожидайте подтверждения от ${personDative(otherId, otherName)}"
                    } else {
                        "Awaiting confirmation from $otherName"
                    },
                    size = 14.sp,
                    lineHeight = 20.sp,
                    color = SiriusColors.Muted,
                    letterSpacing = 0.sp,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(20.dp))

                // Authentic attendee_meeting_item_wait_confirmation.xml card with MssHourglassAnimation
                MssAttendeeMeetingCard(
                    variant = MssAttendeeMeetingVariant.WaitConfirmation,
                    peerName = otherName,
                    peerAvatarUrl = other?.avatarUrl,
                    subject = meeting.title,
                    dateTimeText = "${formatDayMonthYear(meeting.moscowDate)}, ${meeting.startClock}–${meeting.endClock}",
                    locationText = meeting.location.ifBlank { if (ru) "Партнёринг" else "Partnering" },
                    ru = ru,
                )

                Spacer(Modifier.height(14.dp))
                MssMeetingRouteActionRow(
                    locationLabel = meeting.location,
                    tableNumber = tableNumber,
                    ru = ru,
                    onClick = { launchMeetingNavigatorRoute(state, meeting) },
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(SiriusColors.Surface)
                    .navigationBarsPadding(),
            ) {
                MssDivider()
                Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    SiriusButton(
                        text = if (ru) "Готово" else "Done",
                        onClick = { state.openMeetingFromSuccess(meetingId) },
                        height = 52.dp,
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// PPL-09: Meeting Details (`meeting_details_view.xml` + ALL 7 Attendee Cards)
// ---------------------------------------------------------------------------

@Composable
fun MeetingDetailScreen(state: AppState, meetingId: String, fromSuccess: Boolean) {
    val ru = state.lang != "en"
    val meeting = state.meetings.firstOrNull { it.id == meetingId }
    if (meeting == null) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(SiriusColors.Background),
        ) {
            MssTopBar(
                title = if (ru) "Детали встречи" else "Meeting details",
                onBack = { state.handleBack() },
                backgroundColor = SiriusColors.Background,
            )
            MssCommsSheet(modifier = Modifier.weight(1f)) {
                MssEmptyState(
                    message = if (ru) "Встреча не найдена" else "Meeting not found",
                    modifier = Modifier.weight(1f),
                )
            }
        }
        return
    }

    val me = state.profile?.id.orEmpty()
    val owner = meeting.ownerId == me
    val incoming = meeting.isIncoming(me)
    val otherId = if (owner) meeting.personId else meeting.ownerId
    val other = state.people.firstOrNull { it.id == otherId }
    val otherOnline = otherId.isNotBlank() && state.presence[otherId]?.online == true
    val otherName = other?.name?.ifBlank { null } ?: if (ru) "Участник" else "Participant"

    LaunchedEffect(otherId) {
        if (!state.isGuest && otherId.isNotBlank()) {
            state.refreshPresence(listOf(otherId))
        }
    }

    var cancelOpen by remember { mutableStateOf(false) }
    var acceptOpen by remember { mutableStateOf(false) }
    var declineOpen by remember { mutableStateOf(false) }
    var moreSheetOpen by remember { mutableStateOf(false) }

    val actionBusy = state.meetingActionId == meeting.id
    val tableNumber = remember(meeting.tableId, meeting.location) {
        parseTableNumber(meeting.tableId) ?: parseTableNumber(meeting.location)
    }
    val canShowRoute = meeting.status in setOf("accepted", "confirmed", "pending")
    val isReconfirm = incoming && meeting.status == "pending" && meeting.reason.contains("время", ignoreCase = true)
    val cardVariant = remember(meeting, me, isReconfirm) {
        resolveAttendeeMeetingVariant(meeting, me, isReconfirmation = isReconfirm)
    }

    val scrollState = rememberScrollState()
    val scrolled by remember { derivedStateOf { scrollState.value > 4 } }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SiriusColors.Background),
    ) {
        MssTopBar(
            title = if (ru) "Детали встречи" else "Meeting details",
            onBack = { state.handleBack() },
            scrolled = scrolled,
            backgroundColor = SiriusColors.Background,
            contentColor = SiriusColors.Ink,
        )

        MssCommsSheet(modifier = Modifier.weight(1f)) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(scrollState)
                    .padding(horizontal = 16.dp, vertical = 16.dp),
            ) {
                // Attendee profile row (56dp avatar, 16sp Medium name, taps to profile)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MssShapes.Control)
                        .mssMenuViewPress()
                        .clickable { state.openPerson(otherId) }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MssAvatar(
                        name = otherName,
                        avatarUrl = other?.avatarUrl,
                        size = 56.dp,
                        online = if (otherOnline) true else null,
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        WireText(
                            text = otherName,
                            size = 16.sp,
                            lineHeight = 22.sp,
                            weight = FontWeight.Medium,
                            color = SiriusColors.Ink,
                            letterSpacing = 0.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val sub = other?.subtitle.orEmpty().ifBlank { other?.position.orEmpty() }
                        if (sub.isNotBlank()) {
                            WireText(
                                text = sub,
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
                    Spacer(Modifier.width(8.dp))
                    Icon(
                        imageVector = WireIcons.ChevronRightSmall,
                        contentDescription = null,
                        tint = SiriusColors.Muted,
                        modifier = Modifier.size(16.dp),
                    )
                }

                Spacer(Modifier.height(16.dp))

                // Exact MSS Attendee Meeting Card matching the meeting's live status
                MssAttendeeMeetingCard(
                    variant = cardVariant,
                    peerName = otherName,
                    peerAvatarUrl = other?.avatarUrl,
                    subject = meeting.title,
                    dateTimeText = "${formatDayMonthYear(meeting.moscowDate)}, ${meeting.startClock}–${meeting.endClock}",
                    locationText = meeting.location.ifBlank { if (ru) "Партнёринг" else "Partnering" },
                    ru = ru,
                    startTimeChanged = isReconfirm,
                    locationChanged = false,
                    onCardClick = when (cardVariant) {
                        MssAttendeeMeetingVariant.NeedConfirmation,
                        MssAttendeeMeetingVariant.NeedReconfirmation -> {
                            { acceptOpen = true }
                        }
                        else -> null
                    },
                    onMoreOptionsClick = if (cardVariant == MssAttendeeMeetingVariant.WaitConfirmation) {
                        { moreSheetOpen = true }
                    } else {
                        null
                    },
                    onInviteClick = if (cardVariant == MssAttendeeMeetingVariant.Canceled || cardVariant == MssAttendeeMeetingVariant.Finished) {
                        { state.openBooking(otherId) }
                    } else {
                        null
                    },
                    onRouteClick = if (cardVariant == MssAttendeeMeetingVariant.Confirmed) {
                        { launchMeetingNavigatorRoute(state, meeting) }
                    } else {
                        null
                    },
                )

                // MSS-styled «Маршрут на карте» action for non-confirmed active meetings too
                if (canShowRoute && cardVariant != MssAttendeeMeetingVariant.Confirmed) {
                    Spacer(Modifier.height(14.dp))
                    MssMeetingRouteActionRow(
                        locationLabel = meeting.location,
                        tableNumber = tableNumber,
                        ru = ru,
                        onClick = { launchMeetingNavigatorRoute(state, meeting) },
                    )
                }

                if (meeting.message.isNotBlank()) {
                    MssDivider(modifier = Modifier.padding(vertical = 16.dp))
                    WireText(
                        text = if (ru) "Сообщение" else "Message",
                        size = 12.sp,
                        lineHeight = 16.sp,
                        weight = FontWeight.Medium,
                        color = SiriusColors.Muted,
                        letterSpacing = 0.sp,
                    )
                    Spacer(Modifier.height(4.dp))
                    WireText(
                        text = meeting.message,
                        size = 14.sp,
                        lineHeight = 20.sp,
                        color = SiriusColors.Ink,
                        letterSpacing = 0.sp,
                    )
                }

                val effectiveReason = meeting.reason.ifBlank { meeting.cancelReason }
                if (effectiveReason.isNotBlank()) {
                    MssDivider(modifier = Modifier.padding(vertical = 16.dp))
                    WireText(
                        text = if (ru) "Причина" else "Reason",
                        size = 12.sp,
                        lineHeight = 16.sp,
                        weight = FontWeight.Medium,
                        color = SiriusColors.Muted,
                        letterSpacing = 0.sp,
                    )
                    Spacer(Modifier.height(4.dp))
                    WireText(
                        text = effectiveReason,
                        size = 14.sp,
                        lineHeight = 20.sp,
                        color = SiriusColors.Ink,
                        letterSpacing = 0.sp,
                    )
                }

                Spacer(Modifier.height(20.dp))
            }

            // Bottom Sticky Action Bar (`meeting_details_view.xml`: primary CTA + borderless "Дополнительно")
            val showBottomBar = meeting.status in setOf("pending", "accepted", "confirmed")
            if (showBottomBar) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(SiriusColors.Surface)
                        .navigationBarsPadding(),
                ) {
                    MssDivider()
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 8.dp),
                    ) {
                        when {
                            meeting.status == "pending" && incoming -> {
                                SiriusButton(
                                    text = if (ru) "Подтвердить" else "Confirm meeting",
                                    onClick = { acceptOpen = true },
                                    enabled = state.meetingActionId == null,
                                    loading = actionBusy,
                                    height = 52.dp,
                                )
                                Spacer(Modifier.height(4.dp))
                                MssBorderlessMeetingButton(
                                    text = if (ru) "Дополнительно" else "More",
                                    onClick = { moreSheetOpen = true },
                                    enabled = state.meetingActionId == null,
                                )
                            }
                            meeting.status == "pending" && owner -> {
                                MssBorderlessMeetingButton(
                                    text = if (ru) "Дополнительно" else "More",
                                    onClick = { moreSheetOpen = true },
                                    enabled = state.meetingActionId == null,
                                )
                            }
                            meeting.status == "accepted" || meeting.status == "confirmed" -> {
                                MssBorderlessMeetingButton(
                                    text = if (ru) "Дополнительно" else "More",
                                    onClick = { moreSheetOpen = true },
                                    enabled = state.meetingActionId == null,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // Authentic MSS "Дополнительно" Action Bottom Sheet (`MeetingDetailsPresenter$onAdvancedClick$1`)
    if (moreSheetOpen) {
        MssBottomSheet(
            visible = true,
            onDismiss = { moreSheetOpen = false },
            title = if (ru) "Дополнительно" else "More",
            showCloseButton = true,
        ) {
            if (other != null) {
                MssBottomSheetItem(
                    text = if (ru) "Написать в чат" else "Send message",
                    icon = WireIcons.Message,
                    onClick = {
                        moreSheetOpen = false
                        // Rule #5: opens clean empty chat directly (no starter-message templates)
                        state.startChatWithPerson(other)
                    },
                )
            }
            if (meeting.status == "pending" && incoming) {
                MssBottomSheetItem(
                    text = if (ru) "Предложить другое время" else "Offer another time",
                    icon = WireIcons.ClockAlarm,
                    onClick = {
                        moreSheetOpen = false
                        state.openCounterOffer(meeting.id)
                    },
                )
            }
            if (canShowRoute) {
                MssBottomSheetItem(
                    text = if (ru) "Маршрут на карте" else "Route on map",
                    icon = WireIcons.Pin,
                    onClick = {
                        moreSheetOpen = false
                        launchMeetingNavigatorRoute(state, meeting)
                    },
                )
            }
            MssDivider()
            val destructiveLabel = when {
                meeting.status == "pending" && incoming -> if (ru) "Отказаться от встречи" else "Reject meeting"
                else -> if (ru) "Отказаться от встречи" else "Cancel meeting"
            }
            MssBottomSheetItem(
                text = destructiveLabel,
                icon = WireIcons.DeleteCircle,
                destructive = true,
                onClick = {
                    moreSheetOpen = false
                    when {
                        meeting.status == "pending" && incoming -> declineOpen = true
                        meeting.status == "pending" && owner -> state.respondMeeting(meeting.id, "cancelled")
                        else -> cancelOpen = true
                    }
                },
            )
            Spacer(Modifier.height(8.dp))
        }
    }

    if (acceptOpen) {
        AcceptMeetingConfirmModal(
            state = state,
            meeting = meeting,
            onDismiss = { acceptOpen = false },
        )
    }

    if (declineOpen) {
        DeclineMeetingConfirmModal(
            state = state,
            meeting = meeting,
            onDismiss = { declineOpen = false },
        )
    }

    if (cancelOpen) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val compact = maxWidth < 340.dp
            CancelMeetingSheet(
                state = state,
                meeting = meeting,
                compact = compact,
                loading = actionBusy,
                onDismiss = { if (state.meetingActionId == null) cancelOpen = false },
                onConfirm = { reason ->
                    state.cancelScheduledMeeting(meeting.id, reason) { cancelOpen = false }
                },
            )
        }
    }
}

// ---------------------------------------------------------------------------
// PPL-10: Counter-Offer (`meeting_details_view.xml` — Reply / Change Mode)
// ---------------------------------------------------------------------------

@Composable
fun CounterOfferScreen(
    state: AppState,
    meetingId: String,
    availableTables: List<MeetingTableOption>? = null,
    tablesLoading: Boolean = false,
    onSlotSelected: ((String) -> Unit)? = null,
) {
    val ru = state.lang != "en"
    val original = state.meetings.firstOrNull { it.id == meetingId }
    if (original == null) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(SiriusColors.Background),
        ) {
            MssTopBar(
                title = if (ru) "Другое время" else "Offer another time",
                onBack = { state.handleBack() },
                backgroundColor = SiriusColors.Background,
            )
            MssCommsSheet(modifier = Modifier.weight(1f)) {
                MssEmptyState(
                    message = if (ru) "Встреча не найдена" else "Meeting not found",
                    modifier = Modifier.weight(1f),
                )
            }
        }
        return
    }

    val me = state.profile?.id.orEmpty()
    val otherId = if (original.ownerId == me) original.personId else original.ownerId
    val other = state.people.firstOrNull { it.id == otherId }
    val otherName = other?.name?.ifBlank { null } ?: if (ru) "Участник" else "Participant"

    val dates = remember { summitBookingDates() }
    val initialDateIndex = dates.indexOf(original.moscowDate).coerceAtLeast(0)
    val initialTimeIndex = BOOKING_TIME_SLOTS.indexOfFirst { it.substringBefore('–') == original.startClock }.coerceAtLeast(0)
    val parsedTable = parseTableNumber(original.tableId) ?: parseTableNumber(original.location)
    val initialCustomLocation = if (parsedTable == null && original.location.isNotBlank()) original.location else ""
    val initialTable = when {
        parsedTable != null && parsedTable !in BOOKING_UNAVAILABLE_TABLES -> parsedTable
        5 !in BOOKING_UNAVAILABLE_TABLES -> 5
        else -> 1
    }

    var dateIndex by rememberSaveable(meetingId) { mutableIntStateOf(initialDateIndex) }
    var timeIndex by rememberSaveable(meetingId) { mutableIntStateOf(initialTimeIndex) }
    var table by rememberSaveable(meetingId) { mutableIntStateOf(initialTable) }
    var customLocation by rememberSaveable(meetingId) { mutableStateOf(initialCustomLocation) }
    var usingCustomLocation by rememberSaveable(meetingId) { mutableStateOf(initialCustomLocation.isNotBlank()) }
    var dateSheetOpen by remember { mutableStateOf(false) }
    var locationSheetOpen by remember { mutableStateOf(false) }
    var confirmOpen by remember { mutableStateOf(false) }
    var conflictRejectedTables by remember(meetingId) { mutableStateOf<Set<Pair<String, Int>>>(emptySet()) }

    val options = state.meetingOptions[otherId]
    val effectiveOptions = remember(options, original.moscowDate, original.startClock) {
        excludeMeetingSlotFromOptions(options, original)
    }
    val optionsLoading = state.meetingOptionsLoading[otherId] == true
    val date = dates[dateIndex.coerceIn(dates.indices)]
    val slot = BOOKING_TIME_SLOTS[timeIndex.coerceIn(BOOKING_TIME_SLOTS.indices)]
    val startClock = slot.substringBefore('–')
    val slotKey = "$date|$startClock"
    val slotStatus = remember(state.meetings, date, slot, effectiveOptions, original.id) {
        evaluateSlotEntriesForDate(state, date, effectiveOptions, excludeMeetingId = original.id)
            .firstOrNull { it.slotRange == slot }
            ?.status ?: MssSlotStatus.Available
    }
    val slotEnabled = slotStatus == MssSlotStatus.Available || slotStatus == MssSlotStatus.AvailableCurrentMeeting

    val tableOptions = remember(state.meetings, date, slot, availableTables, conflictRejectedTables) {
        resolveTableOptionsForSlot(
            state = state,
            date = date,
            slotRange = slot,
            serverTables = availableTables,
            conflictRejected = conflictRejectedTables,
            excludeMeetingId = original.id,
        )
    }
    val freeTablesCount = remember(tableOptions) { tableOptions.count { it.available } }
    val selectedTableAvailable = tableOptions.any { it.number == table && it.available }
    val resolvedTable = if (selectedTableAvailable && table > 0) table else (tableOptions.firstOrNull { it.available }?.number ?: 0)
    val effectiveLocationLabel = when {
        usingCustomLocation && customLocation.isNotBlank() -> customLocation
        resolvedTable > 0 -> if (ru) "Партнёринг, Стол $resolvedTable" else "Partnering, Table $resolvedTable"
        else -> ""
    }

    val dateChanged = dateIndex != initialDateIndex || timeIndex != initialTimeIndex
    val locationChanged = if (usingCustomLocation) {
        customLocation.trim() != initialCustomLocation
    } else {
        initialCustomLocation.isNotBlank() || resolvedTable != initialTable
    }
    val hasLocation = (usingCustomLocation && customLocation.isNotBlank()) || resolvedTable > 0
    val canSubmit = slotEnabled && hasLocation && !state.bookingSubmitting

    LaunchedEffect(meetingId, otherId) {
        state.clearBookingError()
        state.loadMeetingOptions(otherId, force = true)
    }
    LaunchedEffect(date, startClock) {
        onSlotSelected?.invoke(meetingSlotIso(date, startClock))
    }
    LaunchedEffect(tableOptions) {
        if (!tableOptions.any { it.number == table && it.available }) {
            val nextFree = tableOptions.firstOrNull { it.available }?.number ?: 0
            if (nextFree != table) table = nextFree
        }
    }
    LaunchedEffect(state.bookingError) {
        val err = state.bookingError.orEmpty()
        if (err.contains("стол", ignoreCase = true) || err.contains("table", ignoreCase = true)) {
            if (table > 0 && !usingCustomLocation) {
                conflictRejectedTables = conflictRejectedTables + (slotKey to table)
            }
            state.loadAvailableTables(date, startClock, force = true)
        }
    }

    val scrollState = rememberScrollState()
    val scrolled by remember { derivedStateOf { scrollState.value > 4 } }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SiriusColors.Background),
    ) {
        MssTopBar(
            title = if (ru) "Детали встречи" else "Meeting details",
            onBack = { state.handleBack() },
            scrolled = scrolled,
            backgroundColor = SiriusColors.Background,
            contentColor = SiriusColors.Ink,
        )

        MssCommsSheet(modifier = Modifier.weight(1f)) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(scrollState),
            ) {
                // Centered Attendee Header
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 24.dp, start = 16.dp, end = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    MssAvatar(
                        name = otherName,
                        avatarUrl = other?.avatarUrl,
                        size = 56.dp,
                    )
                    Spacer(Modifier.height(8.dp))
                    WireText(
                        text = otherName,
                        size = 16.sp,
                        lineHeight = 22.sp,
                        weight = FontWeight.Medium,
                        color = SiriusColors.Ink,
                        letterSpacing = 0.sp,
                        textAlign = TextAlign.Center,
                    )
                }

                // Read-only Subject (matching meeting_details_view.xml in REPLY / CHANGE mode)
                if (original.title.isNotBlank()) {
                    WireText(
                        text = if (ru) "Тема встречи" else "Subject",
                        size = 12.sp,
                        lineHeight = 16.sp,
                        weight = FontWeight.Medium,
                        color = SiriusColors.Muted,
                        letterSpacing = 0.sp,
                        modifier = Modifier.padding(start = 16.dp, top = 24.dp),
                    )
                    WireText(
                        text = original.title,
                        size = 14.sp,
                        lineHeight = 20.sp,
                        color = SiriusColors.Ink,
                        letterSpacing = 0.sp,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp),
                    )
                    MssDivider(startIndent = 16.dp, modifier = Modifier.padding(top = 12.dp))
                }

                // Date & Time (activated #356AFF highlight when modified from original proposal!)
                WireText(
                    text = if (ru) "Дата и время" else "Date and time",
                    size = 12.sp,
                    lineHeight = 16.sp,
                    weight = FontWeight.Medium,
                    color = SiriusColors.Muted,
                    letterSpacing = 0.sp,
                    modifier = Modifier.padding(start = 16.dp, top = 12.dp),
                )
                Spacer(Modifier.height(4.dp))
                MssMeetingDetailsFieldRow(
                    icon = WireIcons.ClockAlarm,
                    text = "${formatDayMonth(date)}, $slot",
                    activated = dateChanged,
                    onClick = { dateSheetOpen = true },
                )
                if (optionsLoading && options == null) {
                    WireText(
                        text = if (ru) "Проверяем доступность…" else "Checking availability…",
                        size = 12.sp,
                        lineHeight = 16.sp,
                        color = SiriusColors.Muted,
                        letterSpacing = 0.sp,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp),
                    )
                } else if (!slotEnabled) {
                    MssInlineConflictBanner(
                        text = state.bookingError ?: slotConflictMessage(slotStatus, ru),
                        isError = true,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    )
                }

                MssDivider(startIndent = 16.dp, modifier = Modifier.padding(top = 12.dp))

                // Location (activated #356AFF highlight when modified!)
                WireText(
                    text = if (ru) "Место" else "Meeting place",
                    size = 12.sp,
                    lineHeight = 16.sp,
                    weight = FontWeight.Medium,
                    color = SiriusColors.Muted,
                    letterSpacing = 0.sp,
                    modifier = Modifier.padding(start = 16.dp, top = 12.dp),
                )
                Spacer(Modifier.height(4.dp))
                if (effectiveLocationLabel.isNotBlank()) {
                    MssMeetingDetailsFieldRow(
                        icon = WireIcons.PinSmall,
                        text = effectiveLocationLabel,
                        activated = locationChanged,
                        trailingBadge = if (tablesLoading) {
                            "…"
                        } else if (ru) {
                            "$freeTablesCount/${tableOptions.size}"
                        } else {
                            "$freeTablesCount free"
                        },
                        onClick = { locationSheetOpen = true },
                    )
                } else {
                    MssSurfaceVariantActionButton(
                        text = if (ru) "Место встречи" else "Meeting places",
                        icon = WireIcons.PinSmall,
                        onClick = { locationSheetOpen = true },
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                }

                // Live preview of NeedReconfirmation card when user changed time/location
                if (dateChanged || locationChanged) {
                    Spacer(Modifier.height(16.dp))
                    Box(modifier = Modifier.padding(horizontal = 16.dp)) {
                        MssAttendeeMeetingCard(
                            variant = MssAttendeeMeetingVariant.NeedReconfirmation,
                            peerName = otherName,
                            peerAvatarUrl = other?.avatarUrl,
                            subject = original.title,
                            dateTimeText = "${formatDayMonthYear(date)}, $slot",
                            locationText = effectiveLocationLabel,
                            ru = ru,
                            startTimeChanged = dateChanged,
                            locationChanged = locationChanged,
                        )
                    }
                }

                state.bookingError?.takeIf { slotEnabled }?.let { err ->
                    MssInlineConflictBanner(
                        text = err,
                        isError = true,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    )
                }

                Spacer(Modifier.height(20.dp))
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(SiriusColors.Surface)
                    .navigationBarsPadding(),
            ) {
                MssDivider()
                Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    SiriusButton(
                        text = if (ru) "Предложить" else "Offer",
                        onClick = { confirmOpen = true },
                        enabled = canSubmit,
                        loading = state.bookingSubmitting,
                        height = 52.dp,
                    )
                }
            }
        }
    }

    if (dateSheetOpen) {
        MssDateSelectionSheet(
            state = state,
            peerName = otherName,
            dates = dates,
            initialDateIndex = dateIndex,
            initialTimeIndex = timeIndex,
            options = effectiveOptions,
            ru = ru,
            excludeMeetingId = original.id,
            onDismiss = { dateSheetOpen = false },
            onConfirm = { newDateIdx, newTimeIdx ->
                dateIndex = newDateIdx
                timeIndex = newTimeIdx
                dateSheetOpen = false
                state.clearBookingError()
            },
        )
    }

    if (locationSheetOpen) {
        MssLocationSelectorSheet(
            tables = tableOptions,
            selectedTable = resolvedTable.takeIf { it > 0 },
            customLocation = customLocation,
            usingCustomLocation = usingCustomLocation,
            suggestedLocation = original.location.takeIf { it.isNotBlank() },
            tablesLoading = tablesLoading,
            ru = ru,
            onSelectTable = { chosen ->
                table = chosen
                usingCustomLocation = false
                state.clearBookingError()
            },
            onSaveCustomLocation = { saved ->
                customLocation = saved
                usingCustomLocation = true
                state.clearBookingError()
            },
            onSelectCustomLocation = {
                usingCustomLocation = true
            },
            onOpenMapPreview = {
                openBookingLocationOnMap(
                    state = state,
                    usingCustomLocation = usingCustomLocation,
                    customLocation = customLocation,
                    resolvedTable = resolvedTable,
                    ru = ru,
                )
            },
            onDismiss = { locationSheetOpen = false },
        )
    }

    if (confirmOpen) {
        val activeCustomLocation = if (usingCustomLocation) customLocation.trim() else ""
        BookingCorrectnessModal(
            state = state,
            person = other,
            date = date,
            slotRange = slot,
            table = if (activeCustomLocation.isNotBlank()) null else resolvedTable.takeIf { it > 0 },
            topic = original.title,
            message = null,
            loading = state.bookingSubmitting,
            error = state.bookingError,
            onDismiss = {
                if (!state.bookingSubmitting) {
                    confirmOpen = false
                    state.clearBookingError()
                }
            },
            onConfirm = {
                if (resolvedTable > 0 || activeCustomLocation.isNotBlank()) {
                    state.submitCounterOffer(
                        meetingId = original.id,
                        date = date,
                        slotRange = slot,
                        table = if (activeCustomLocation.isNotBlank()) 0 else resolvedTable,
                        title = original.title,
                        message = "",
                        customLocation = activeCustomLocation,
                    ) { }
                }
            },
            customLocation = activeCustomLocation.takeIf { it.isNotBlank() },
            excludeMeetingId = original.id,
        )
    }
}

@Composable
private fun MssInlineConflictBanner(
    text: String,
    isError: Boolean,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(MssShapes.Badge)
            .background(if (isError) SiriusColors.ErrorContainer else SiriusColors.SurfaceContainerHighest)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(
            imageVector = WireIcons.Blocked,
            contentDescription = null,
            tint = if (isError) SiriusColors.Danger else SiriusColors.Muted,
            modifier = Modifier
                .padding(top = 1.dp)
                .size(18.dp),
        )
        Spacer(Modifier.width(10.dp))
        WireText(
            text = text,
            size = 13.sp,
            lineHeight = 18.sp,
            color = if (isError) SiriusColors.OnErrorContainer else SiriusColors.Ink,
            letterSpacing = 0.sp,
            modifier = Modifier.weight(1f),
        )
    }
}

private fun formatShortDayLabel(isoDate: String, ru: Boolean): String {
    val parts = isoDate.take(10).split("-")
    if (parts.size != 3) return isoDate
    val day = parts[2].trimStart('0').ifEmpty { "0" }
    val monthIdx = (parts[1].toIntOrNull() ?: 5) - 1
    val monthsRu = listOf("янв", "фев", "мар", "апр", "мая", "июн", "июл", "авг", "сен", "окт", "ноя", "дек")
    val monthsEn = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
    val m = if (ru) monthsRu.getOrElse(monthIdx) { "мая" } else monthsEn.getOrElse(monthIdx) { "May" }
    return if (ru) "$day $m" else "$m $day"
}

private fun parseTableNumber(location: String): Int? =
    Regex("""(?:стол|table)\s*[#-]?\s*(\d+)""", RegexOption.IGNORE_CASE)
        .find(location)
        ?.groupValues
        ?.getOrNull(1)
        ?.toIntOrNull()

private fun personDative(personId: String, fallbackName: String): String = when (personId) {
    "anna-petrova" -> "Анны Петровой"
    "mark-levin" -> "Марка Левина"
    "dmitry-volkov" -> "Дмитрия Волкова"
    "maria-kim" -> "Марии Ким"
    "elena-sokolova" -> "Елены Соколовой"
    "igor-smirnov" -> "Игоря Смирнова"
    "olga-kuznetsova" -> "Ольги Кузнецовой"
    else -> fallbackName.ifBlank { "участника" }
}
