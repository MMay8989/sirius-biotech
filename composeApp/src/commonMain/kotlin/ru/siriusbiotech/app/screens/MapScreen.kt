package ru.siriusbiotech.app.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.siriusbiotech.app.NativeNavigatorLaunchRequest
import ru.siriusbiotech.app.data.AppState
import ru.siriusbiotech.app.data.MainTab
import ru.siriusbiotech.app.data.MapVenueData
import ru.siriusbiotech.app.data.UpcomingRouteSuggestion
import ru.siriusbiotech.app.design.SiriusColors
import ru.siriusbiotech.app.design.WireIcons
import ru.siriusbiotech.app.design.WireText
import ru.siriusbiotech.app.rememberNativeNavigatorLauncher

private val MssCanvas = Color(0xFFF2F3F7)
private val MssCardBorder = Color(0xFFE6E9F0)
private val MssNavy = Color(0xFF252650)
private val MssInk = Color(0xFF2A333D)
private val MssMuted = Color(0xFF8F9DAD)
private val MssBlue = Color(0xFF356AFF)
private val MssAvatarBg = Color(0xFFEBF1FC)

/**
 * Seamless MSS-styled bridge screen that immediately launches the authentic native `mv/navigator`
 * Floor-2 map activity (`com.gmcnav.navi.MainActivity`) with `extra_dest_poi` + `extra_suggestions_json`.
 * Returning from `com.gmcnav.navi.MainActivity` («В меню SBS» or Back) cleanly invokes [onBackToMenu].
 */
@Composable
fun MapScreen(
    state: AppState,
    initialPoiId: String? = null,
    autoRoutePoiId: String? = state.pendingAutoRoutePoiId,
    routeSuggestions: List<UpcomingRouteSuggestion> = emptyList(),
    onAutoRouteConsumed: () -> Unit = { state.consumePendingAutoRoute() },
    onBackToMenu: () -> Unit = {
        state.clearMapFocus()
        state.selectTab(MainTab.Home)
    },
    suggestions: List<UpcomingRouteSuggestion> = emptyList(),
) {
    val computedSuggestions = remember(
        state.sessions,
        state.favorites,
        state.meetings,
        state.bookedPartnerSlots,
        state.people,
        state.partners,
        state.profile,
    ) { state.upcomingRouteSuggestions() }

    val effectiveSuggestions = when {
        routeSuggestions.isNotEmpty() -> routeSuggestions
        suggestions.isNotEmpty() -> suggestions
        else -> computedSuggestions
    }

    val resolvedDestPoi = remember(autoRoutePoiId) {
        autoRoutePoiId?.trim()?.takeIf { it.isNotEmpty() }?.let { raw ->
            MapVenueData.zoneById(raw)?.id ?: MapVenueData.resolvePoiForVenue(raw)
        }
    }
    val resolvedFocusPoi = remember(initialPoiId, state.mapFocus?.zoneId, resolvedDestPoi) {
        if (resolvedDestPoi != null) null
        else (initialPoiId ?: state.mapFocus?.zoneId)?.trim()?.takeIf { it.isNotEmpty() }?.let { raw ->
            MapVenueData.zoneById(raw)?.id ?: MapVenueData.resolvePoiForVenue(raw)
        }
    }

    var returnedFromMap by remember { mutableStateOf(false) }
    var lastLaunchedKey by remember { mutableStateOf<String?>(null) }

    val launchNavigator = rememberNativeNavigatorLauncher(
        onReturned = {
            returnedFromMap = true
            onBackToMenu()
        },
    )

    fun openNativeMap(destOverride: String? = resolvedDestPoi, focusOverride: String? = resolvedFocusPoi) {
        returnedFromMap = false
        val launched = launchNavigator(
            NativeNavigatorLaunchRequest(
                destPoiId = destOverride,
                focusPoiId = focusOverride,
                suggestions = effectiveSuggestions,
            ),
        )
        if (destOverride != null || autoRoutePoiId != null) {
            onAutoRouteConsumed()
        }
        if (!launched) {
            returnedFromMap = true
        }
    }

    val launchKey = "${resolvedDestPoi.orEmpty()}|${resolvedFocusPoi.orEmpty()}|${state.mapFocus?.nonce ?: 0}"
    LaunchedEffect(launchKey) {
        if (lastLaunchedKey != launchKey) {
            lastLaunchedKey = launchKey
            openNativeMap(resolvedDestPoi, resolvedFocusPoi)
        }
    }

    val isDark = SiriusColors.isDark
    val canvasColor = if (isDark) SiriusColors.Background else MssCanvas
    val cardColor = if (isDark) SiriusColors.Surface else Color.White
    val borderColor = if (isDark) SiriusColors.Line else MssCardBorder
    val primaryInk = if (isDark) SiriusColors.Ink else MssInk
    val mutedInk = if (isDark) SiriusColors.Muted else MssMuted
    val ctaColor = if (isDark) SiriusColors.TealDark else MssNavy
    val iconTint = if (isDark) SiriusColors.Teal else MssBlue
    val iconBg = if (isDark) SiriusColors.TealTint else MssAvatarBg
    val isEn = state.lang == "en"

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(canvasColor)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(cardColor)
                .border(1.dp, borderColor, RoundedCornerShape(16.dp))
                .padding(horizontal = 22.dp, vertical = 26.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(iconBg),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = WireIcons.Map,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(26.dp),
                )
            }

            Spacer(Modifier.height(14.dp))

            WireText(
                text = if (isEn) "Venue Map · Floor 2" else "Карта площадки · 2 этаж",
                size = 18.sp,
                lineHeight = 23.sp,
                weight = FontWeight.SemiBold,
                color = primaryInk,
                textAlign = TextAlign.Center,
            )

            Spacer(Modifier.height(6.dp))

            WireText(
                text = if (isEn) {
                    "Halls 1–8, booths 9–31, partnering & indoor routes"
                } else {
                    "НТУ «Сириус» · Залы 1–8, стенды 9–31 и маршруты"
                },
                size = 13.5.sp,
                lineHeight = 19.sp,
                color = mutedInk,
                textAlign = TextAlign.Center,
            )

            val topSuggestion = effectiveSuggestions.firstOrNull()
            if (topSuggestion != null && returnedFromMap) {
                Spacer(Modifier.height(16.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(canvasColor)
                        .border(1.dp, borderColor, RoundedCornerShape(12.dp))
                        .clickable { openNativeMap(destOverride = topSuggestion.poiId, focusOverride = null) }
                        .padding(horizontal = 14.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        WireText(
                            text = if (isEn) "Next up · ${topSuggestion.timeLabel}" else "Вы записаны · ${topSuggestion.timeLabel}",
                            size = 11.5.sp,
                            lineHeight = 15.sp,
                            color = mutedInk,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(2.dp))
                        WireText(
                            text = topSuggestion.title,
                            size = 13.5.sp,
                            lineHeight = 18.sp,
                            weight = FontWeight.Medium,
                            color = primaryInk,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    WireText(
                        text = if (isEn) "Route ›" else "Маршрут ›",
                        size = 13.sp,
                        lineHeight = 16.sp,
                        weight = FontWeight.SemiBold,
                        color = iconTint,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }

            Spacer(Modifier.height(20.dp))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(ctaColor)
                    .clickable { openNativeMap(destOverride = resolvedDestPoi, focusOverride = resolvedFocusPoi) },
                contentAlignment = Alignment.Center,
            ) {
                WireText(
                    text = if (isEn) "Open interactive map" else "Открыть карту",
                    size = 14.5.sp,
                    lineHeight = 18.sp,
                    weight = FontWeight.SemiBold,
                    color = Color.White,
                    maxLines = 1,
                )
            }

            Spacer(Modifier.height(10.dp))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onBackToMenu() },
                contentAlignment = Alignment.Center,
            ) {
                WireText(
                    text = if (isEn) "Back to menu" else "В меню",
                    size = 14.sp,
                    lineHeight = 18.sp,
                    weight = FontWeight.Medium,
                    color = mutedInk,
                    maxLines = 1,
                )
            }
        }
    }
}
