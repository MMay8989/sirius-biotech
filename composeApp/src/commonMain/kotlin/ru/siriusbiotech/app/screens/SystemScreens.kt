package ru.siriusbiotech.app.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.siriusbiotech.app.design.AppSpacing
import ru.siriusbiotech.app.design.BrandWordmark
import ru.siriusbiotech.app.design.MssElevation
import ru.siriusbiotech.app.design.MssHourglassAnimation
import ru.siriusbiotech.app.design.MssShapes
import ru.siriusbiotech.app.design.SiriusButton
import ru.siriusbiotech.app.design.SiriusButtonKind
import ru.siriusbiotech.app.design.SiriusColors
import ru.siriusbiotech.app.design.WireIcons
import ru.siriusbiotech.app.design.WireText
import ru.siriusbiotech.app.design.mssMenuViewPress

// =============================================================================
// Authentic MSS System Maintenance Screen (`ContentCard` + `unavailable_data_view.xml`
// + `error_view.xml`)
// =============================================================================

@Composable
fun MaintenanceScreen(
    onRetry: () -> Unit,
    ru: Boolean = true,
) {
    val uriHandler = LocalUriHandler.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SiriusColors.Background)
            .statusBarsPadding(),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(AppSpacing.actionBarSize)
                .padding(horizontal = AppSpacing.viewMargin),
            contentAlignment = Alignment.CenterStart,
        ) {
            BrandWordmark()
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(start = AppSpacing.contentCardMarginH, end = AppSpacing.contentCardMarginH, top = 1.dp)
                .then(
                    if (!SiriusColors.isDark) {
                        Modifier.shadow(MssElevation.ContentCard, MssShapes.ContentCardTop)
                    } else {
                        Modifier
                    },
                )
                .clip(MssShapes.ContentCardTop)
                .background(SiriusColors.Surface)
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.weight(1f))

            // Authentic MSS Lottie hourglass (`res/raw/hourglass.json`, 56dp, 4000ms loop)
            MssHourglassAnimation(
                tint = SiriusColors.Muted,
                modifier = Modifier.size(56.dp),
            )
            Spacer(Modifier.height(16.dp))

            WireText(
                text = if (ru) "Сервис временно недоступен" else "Service temporarily unavailable",
                size = 20.sp,
                lineHeight = 26.sp,
                weight = FontWeight.Medium,
                color = SiriusColors.Ink,
                letterSpacing = 0.sp,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(8.dp))
            WireText(
                text = if (ru) {
                    "Мы уже восстанавливаем работу приложения."
                } else {
                    "We are already restoring the app."
                },
                size = 14.sp,
                lineHeight = 20.sp,
                weight = FontWeight.Normal,
                color = SiriusColors.Muted,
                letterSpacing = 0.sp,
                textAlign = TextAlign.Center,
            )

            Spacer(Modifier.height(24.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MssShapes.Control)
                    .background(SiriusColors.SurfaceContainer)
                    .mssMenuViewPress()
                    .clickable {
                        runCatching { uriHandler.openUri("mailto:support@siriusbiotech.ru") }
                    }
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = WireIcons.Email,
                    contentDescription = null,
                    tint = SiriusColors.Accent,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    WireText(
                        text = if (ru) "Поддержка" else "Support",
                        size = 12.sp,
                        lineHeight = 16.sp,
                        weight = FontWeight.Medium,
                        color = SiriusColors.Muted,
                        letterSpacing = 0.sp,
                    )
                    WireText(
                        text = "support@siriusbiotech.ru",
                        size = 15.sp,
                        lineHeight = 20.sp,
                        weight = FontWeight.Medium,
                        color = SiriusColors.Accent,
                        letterSpacing = 0.sp,
                    )
                }
                Icon(
                    imageVector = WireIcons.ChevronRightSmall,
                    contentDescription = null,
                    tint = SiriusColors.Muted,
                    modifier = Modifier.size(16.dp),
                )
            }

            Spacer(Modifier.weight(1f))

            SiriusButton(
                text = if (ru) "Обновить" else "Refresh",
                onClick = onRetry,
                kind = SiriusButtonKind.Primary,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

// =============================================================================
// Exact MSS `res/layout/error_layout.xml` + `res/layout/error_view.xml`
// (`com.eventicious.ui.view.ErrorView`: 50% horizontal center guideline,
//  200dp icon slot above guideline, 12dp gap, Widget.Eventicious.Text.Placeholder
//  14sp/20sp #8F9DAD, borderless `common_refresh` button)
// =============================================================================

@Composable
fun MssErrorLayout(
    message: String? = null,
    onRefresh: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    refreshLabel: String? = null,
    isNetworkError: Boolean = false,
    icon: ImageVector? = null,
    ru: Boolean = true,
) {
    val resolvedMessage = message ?: if (ru) "Не удалось загрузить данные" else "Failed to load data"
    val resolvedRefreshLabel = refreshLabel ?: if (ru) "Обновить" else "Refresh"
    val resolvedIcon = icon ?: if (isNetworkError) WireIcons.NoConnection else WireIcons.Attention

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val centerY = maxHeight * 0.5f

        // 200dp × 200dp centered icon slot anchored directly above the 50% center guideline
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = (centerY - 200.dp).coerceAtLeast(0.dp))
                .size(200.dp),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(88.dp)
                    .clip(CircleShape)
                    .background(SiriusColors.SurfaceContainerHighest),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = resolvedIcon,
                    contentDescription = null,
                    tint = SiriusColors.Muted,
                    modifier = Modifier.size(40.dp),
                )
            }
        }

        // Title + borderless refresh CTA anchored 12dp below the 50% center guideline
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = centerY + 12.dp, start = 32.dp, end = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (resolvedMessage.isNotBlank()) {
                WireText(
                    text = resolvedMessage,
                    size = 14.sp,
                    lineHeight = 20.sp,
                    weight = FontWeight.Normal,
                    color = SiriusColors.Muted,
                    letterSpacing = 0.sp,
                    textAlign = TextAlign.Center,
                )
            }
            if (onRefresh != null) {
                Spacer(Modifier.height(4.dp))
                MssSystemBorderlessButton(
                    text = resolvedRefreshLabel,
                    onClick = onRefresh,
                )
            }
        }
    }
}

// =============================================================================
// Exact MSS `res/layout/empty_layout.xml`
// (centered LinearLayout, 24dp H padding, placeholder_no_content top drawable,
//  12dp gap, single crisp 14sp/20sp #8F9DAD sentence, 4dp gap, borderless refresh)
// =============================================================================

@Composable
fun MssEmptyLayout(
    message: String? = null,
    modifier: Modifier = Modifier,
    icon: ImageVector? = WireIcons.EmptyContent,
    refreshLabel: String? = null,
    onRefresh: (() -> Unit)? = null,
    ru: Boolean = true,
) {
    val resolvedMessage = message ?: if (ru) "Данные отсутствуют" else "No data available"
    val resolvedRefreshLabel = refreshLabel ?: if (ru) "Обновить" else "Refresh"
    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            if (icon != null) {
                Image(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(100.dp),
                )
                Spacer(Modifier.height(12.dp))
            }
            WireText(
                text = resolvedMessage,
                size = 14.sp,
                lineHeight = 20.sp,
                weight = FontWeight.Normal,
                color = SiriusColors.Muted,
                letterSpacing = 0.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 32.dp),
            )
            if (onRefresh != null) {
                Spacer(Modifier.height(4.dp))
                MssSystemBorderlessButton(
                    text = resolvedRefreshLabel,
                    onClick = onRefresh,
                )
            }
        }
    }
}

// =============================================================================
// Exact MSS `res/layout/unauthorized_layout.xml`
// (centered LinearLayout, placeholder_unauthorized top emblem, 12dp gap,
//  single crisp 14sp/20sp #8F9DAD sentence, 4dp gap, borderless `common_login`)
// =============================================================================

@Composable
fun MssUnauthorizedLayout(
    onLogin: () -> Unit,
    modifier: Modifier = Modifier,
    message: String? = null,
    loginLabel: String? = null,
    ru: Boolean = true,
) {
    val resolvedMessage = message ?: if (ru) "Войдите, чтобы открыть раздел" else "Sign in to open this section"
    val resolvedLoginLabel = loginLabel ?: if (ru) "Войти" else "Sign in"
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(CircleShape)
                    .background(SiriusColors.AvatarPlaceholderBg),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = WireIcons.Lock,
                    contentDescription = null,
                    tint = SiriusColors.Accent,
                    modifier = Modifier.size(30.dp),
                )
            }
            Spacer(Modifier.height(12.dp))
            WireText(
                text = resolvedMessage,
                size = 14.sp,
                lineHeight = 20.sp,
                weight = FontWeight.Normal,
                color = SiriusColors.Muted,
                letterSpacing = 0.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 32.dp),
            )
            Spacer(Modifier.height(4.dp))
            MssSystemBorderlessButton(
                text = resolvedLoginLabel,
                onClick = onLogin,
            )
        }
    }
}

// =============================================================================
// Exact MSS `res/layout/unavailable_data_view.xml` (`UnavailableDataView.java`)
// (56dp `raw/hourglass.json` animation, 16dp bottom margin, 14sp/20sp #8F9DAD)
// =============================================================================

@Composable
fun MssUnavailableDataLayout(
    message: String? = null,
    modifier: Modifier = Modifier,
    ru: Boolean = true,
) {
    val resolvedMessage = message ?: if (ru) "Этот раздел пока недоступен" else "This section is currently unavailable"
    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 32.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            MssHourglassAnimation(
                tint = SiriusColors.Muted,
                modifier = Modifier.size(56.dp),
            )
            Spacer(Modifier.height(16.dp))
            WireText(
                text = resolvedMessage,
                size = 14.sp,
                lineHeight = 20.sp,
                weight = FontWeight.Normal,
                color = SiriusColors.Muted,
                letterSpacing = 0.sp,
                textAlign = TextAlign.Center,
            )
        }
    }
}

// =============================================================================
// Exact MSS `res/layout/progress_layout.xml`
// (touch-blocking surface_60 scrim `#99FFFFFF` + centered 40dp 4dp-stroke spinner)
// =============================================================================

@Composable
fun MssProgressOverlay(
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(SiriusColors.ProgressOverlayScrim)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            ),
        contentAlignment = Alignment.Center,
    ) {
        CircularProgressIndicator(
            color = SiriusColors.Accent,
            strokeWidth = 4.dp,
            modifier = Modifier.size(40.dp),
        )
    }
}

@Composable
private fun MssSystemBorderlessButton(
    text: String,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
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
            color = SiriusColors.Accent,
            letterSpacing = 0.sp,
            maxLines = 1,
            softWrap = false,
        )
    }
}
