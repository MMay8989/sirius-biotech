package ru.siriusbiotech.app.design

import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.siriusbiotech.app.AppFontFamily

/**
 * Exact MSS button, card, and control corner shape
 * (`ShapeAppearance.Eventicious.Button`, Compose `MaterialTheme.shapes.medium`, `q.G` card).
 */
val SiriusShape: RoundedCornerShape = RoundedCornerShape(12.dp)

/**
 * Exact MSS corner radii extracted directly from `res/drawable/`, `res/values/styles.xml`,
 * and Compose `ob/c.java` / `com/eventicious/compose/`.
 */
object MssRadii {
    val TabIndicatorTop: Dp = 2.dp
    val PagerTabIndicator: Dp = 3.dp
    val ScheduleCard: Dp = 4.dp
    val ContentCard: Dp = 6.dp
    val Checkbox: Dp = 6.dp
    val Badge: Dp = 8.dp
    val Input: Dp = 8.dp
    val SegmentPill: Dp = 10.dp
    val Control: Dp = 12.dp
    val ChatBubble: Dp = 16.dp
    val FilterChip: Dp = 20.dp
    val InfoDialog: Dp = 20.dp
    val BottomSheetTop: Dp = 28.dp
}

/**
 * Exact MSS `RoundedCornerShape` tokens for shared components.
 */
object MssShapes {
    val TabIndicatorTop: RoundedCornerShape = RoundedCornerShape(
        topStart = MssRadii.TabIndicatorTop,
        topEnd = MssRadii.TabIndicatorTop,
    )
    val PagerTabIndicator: RoundedCornerShape = RoundedCornerShape(MssRadii.PagerTabIndicator)
    val ScheduleCard: RoundedCornerShape = RoundedCornerShape(MssRadii.ScheduleCard)
    val ContentCardTop: RoundedCornerShape = RoundedCornerShape(
        topStart = MssRadii.ContentCard,
        topEnd = MssRadii.ContentCard,
    )
    val Checkbox: RoundedCornerShape = RoundedCornerShape(MssRadii.Checkbox)
    val Badge: RoundedCornerShape = RoundedCornerShape(MssRadii.Badge)
    val Input: RoundedCornerShape = RoundedCornerShape(MssRadii.Input)
    val SegmentPill: RoundedCornerShape = RoundedCornerShape(MssRadii.SegmentPill)
    val Control: RoundedCornerShape = SiriusShape
    val ChatBubbleIncoming: RoundedCornerShape = RoundedCornerShape(
        topStart = MssRadii.ChatBubble,
        topEnd = MssRadii.ChatBubble,
        bottomEnd = MssRadii.ChatBubble,
        bottomStart = 0.dp,
    )
    val ChatBubbleOutgoing: RoundedCornerShape = RoundedCornerShape(
        topStart = MssRadii.ChatBubble,
        topEnd = MssRadii.ChatBubble,
        bottomStart = MssRadii.ChatBubble,
        bottomEnd = 0.dp,
    )
    val FilterChip: RoundedCornerShape = RoundedCornerShape(MssRadii.FilterChip)
    val InfoDialog: RoundedCornerShape = RoundedCornerShape(MssRadii.InfoDialog)
    val BottomSheetTop: RoundedCornerShape = RoundedCornerShape(
        topStart = MssRadii.BottomSheetTop,
        topEnd = MssRadii.BottomSheetTop,
    )
}

/**
 * Exact MSS elevation tokens (`res/values/dimens.xml`, `res/values/styles.xml`, `compose/q.java`).
 */
object MssElevation {
    val None: Dp = 0.dp
    val ContentCard: Dp = 1.dp
    val Badge: Dp = 1.dp
    val PartnerCard: Dp = 2.dp
    val View: Dp = 4.dp
    val ToolbarScrolled: Dp = MssMotion.ToolbarScrolledElevation
}

/**
 * Exact MSS light palette aligned 1:1 to decompiled `res/values/colors.xml` (`ev_sys_*`),
 * Compose `ob/a.java` + `ob/c.java`, and runtime MSS navy CTA branding.
 */
private val MssLightColorTokens = SiriusColorTokens(
    canvas = Color(0xFFF2F3F5),            // ev_sys_surfaceContainerHighest
    surface = Color(0xFFFFFFFF),           // ev_sys_surface / ev_sys_surfaceContainerLowest
    surfaceElevated = Color(0xFFF4F5F7),   // ev_sys_surfaceContainerHigh
    surfaceMuted = Color(0xFFF6F7F8),      // ev_sys_surfaceContainer
    card = Color(0xFFFFFFFF),              // ev_sys_surfaceContainerLowest
    cardHover = Color(0xFFFBFBFC),         // ev_sys_surfaceContainerLow
    border = Color(0xFFE9EBEF),            // ev_sys_outlineVariant / ev_sys_surfaceVariant
    borderStrong = Color(0xFFB1BAC6),      // ev_sys_outline
    divider = Color(0xFFE9EBEF),           // ev_sys_outlineVariant (MaterialDivider)
    ink = Color(0xFF2A333D),               // ev_sys_onSurface (@color/dark)
    inkSecondary = Color(0xCC2A333D),      // on_surface_80.xml
    muted = Color(0xFF8F9DAD),             // ev_sys_onSurfaceVariant / ev_sys_secondary (@color/blue_grey)
    placeholder = Color(0xFF94999E),       // ev_sys_onSecondaryContainer
    primary = Color(0xFF356AFF),           // ev_sys_primary (@color/lightish_blue)
    primaryDark = Color(0xFF252650),       // MSS runtime event navy CTA
    primaryDeep = Color(0xFF00164F),       // Compose ob/c.java onPrimaryContainer
    primarySoft = Color(0xFFEBF1FC),       // MSS avatar & soft tint placeholder (#EBF1FC)
    primarySoftStrong = Color(0xFFE9EEF5), // ev_sys_primaryContainer
    onPrimary = Color(0xFFFFFFFF),         // ev_sys_onPrimary
    onPrimarySoft = Color(0xFF2A333D),     // ev_sys_onPrimaryContainer
    ctaBg = Color(0xFF252650),             // MSS navy CTA
    ctaText = Color(0xFFFFFFFF),           // ev_sys_onPrimary
    accentPurple = Color(0xFF511BDF),      // @color/purple
    accentPurpleSoft = Color(0xFFEDE7FC),
    onAccentPurple = Color(0xFFFFFFFF),
    onAccentPurpleSoft = Color(0xFF511BDF),
    success = Color(0xFF0FC42E),           // ev_sys_tertiary (@color/green)
    successSoft = Color(0xFFE7F9EA),       // ev_sys_tertiaryContainer
    onSuccess = Color(0xFFFFFFFF),         // ev_sys_onTertiary
    onSuccessSoft = Color(0xFF0FC42E),     // ev_sys_onTertiaryContainer
    warning = Color(0xFFFFD900),           // @color/sunflower_yellow
    warningSoft = Color(0xFFFFF8D6),
    onWarning = Color(0xFF2A333D),
    onWarningSoft = Color(0xFF9A6B00),
    danger = Color(0xFFFB1616),            // ev_sys_error (@color/red)
    dangerSoft = Color(0xFFFFDEE2),        // ev_sys_errorContainer
    onDanger = Color(0xFFFFFFFF),          // ev_sys_onError
    onDangerSoft = Color(0xFFFF223D),      // ev_sys_onErrorContainer
    info = Color(0xFF0F94F3),              // @color/azure
    infoSoft = Color(0xFFE9EEF5),          // ev_sys_primaryContainer
    onInfoSoft = Color(0xFF356AFF),        // ev_sys_primary
    navBarBg = Color(0xFFFFFFFF),          // ev_sys_surface
    navBarBorder = Color(0xFFE9EBEF),      // ev_sys_outlineVariant
    navActiveIndicator = Color(0xFFEBF1FC),
    navActiveIcon = Color(0xFF356AFF),     // ev_sys_primary
    navInactiveIcon = Color(0xFF8F9DAD),   // ev_sys_onSurfaceVariant
    inputBg = Color(0xFFF4F5F7),           // ev_sys_surfaceContainerHigh (Compose n1.b)
    inputBorder = Color(0xFFE9EBEF),       // ev_sys_outlineVariant
    inputFocusBorder = Color(0xFF356AFF),  // ev_sys_primary
    chipBg = Color(0xFFEDEFF2),            // ev_sys_surfaceDim
    chipBorder = Color(0xFFE9EBEF),        // ev_sys_outlineVariant
    chipText = Color(0xFF2A333D),          // ev_sys_onSurface
    chipSelectedBg = Color(0xFF356AFF),    // ev_sys_primary
    chipSelectedText = Color(0xFFFFFFFF),  // ev_sys_onPrimary
    chatBubbleMineBg = Color(0xFF356AFF),  // ThemeOverlay.Eventicious.Chat.Message.Outgoing
    chatBubbleMineText = Color(0xFFFFFFFF),
    chatBubblePeerBg = Color(0xFFE9EEF5),  // ThemeOverlay.Eventicious.Chat.Message.Incoming
    chatBubblePeerText = Color(0xFF2A333D),
    qrQuietZoneBg = Color(0xFFFFFFFF),
    qrInk = Color(0xFF2A333D),
    heroGradientStart = Color(0xFF252650),
    heroGradientMid = Color(0xFF356AFF),
    heroGradientEnd = Color(0xFF65709A),   // @color/splash_background_color
    scrim = Color(0x52000000),             // mtrl_scrim_color (32% black)
)

/**
 * Harmonized MSS dark palette preserving MSS contrast ratios and brand hue roles.
 */
private val MssDarkColorTokens = SiriusColorTokens(
    canvas = Color(0xFF10131C),
    surface = Color(0xFF181C28),
    surfaceElevated = Color(0xFF222738),
    surfaceMuted = Color(0xFF141824),
    card = Color(0xFF181C28),
    cardHover = Color(0xFF1E2333),
    border = Color(0xFF2B3144),
    borderStrong = Color(0xFF3F4863),
    divider = Color(0xFF2B3144),
    ink = Color(0xFFF1F4FA),
    inkSecondary = Color(0xCCF1F4FA),
    muted = Color(0xFF8F9DAD),
    placeholder = Color(0xFF6D7A8E),
    primary = Color(0xFF6B93FF),
    primaryDark = Color(0xFF4F6BFF),
    primaryDeep = Color(0xFFB6C4FF),
    primarySoft = Color(0xFF232C44),
    primarySoftStrong = Color(0xFF2A3554),
    onPrimary = Color(0xFFFFFFFF),
    onPrimarySoft = Color(0xFFD6E2FF),
    ctaBg = Color(0xFF356AFF),
    ctaText = Color(0xFFFFFFFF),
    accentPurple = Color(0xFF8C6BFF),
    accentPurpleSoft = Color(0xFF261E45),
    onAccentPurple = Color(0xFFFFFFFF),
    onAccentPurpleSoft = Color(0xFFD8CCFF),
    success = Color(0xFF22D35C),
    successSoft = Color(0xFF143120),
    onSuccess = Color(0xFF04220E),
    onSuccessSoft = Color(0xFF6EE7A0),
    warning = Color(0xFFFFD900),
    warningSoft = Color(0xFF362B12),
    onWarning = Color(0xFF1C1504),
    onWarningSoft = Color(0xFFFDE68A),
    danger = Color(0xFFFF4D4F),
    dangerSoft = Color(0xFF3A1A22),
    onDanger = Color(0xFFFFFFFF),
    onDangerSoft = Color(0xFFFF8595),
    info = Color(0xFF42AEFF),
    infoSoft = Color(0xFF1A2940),
    onInfoSoft = Color(0xFF93C5FD),
    navBarBg = Color(0xFF181C28),
    navBarBorder = Color(0xFF2B3144),
    navActiveIndicator = Color(0xFF232C44),
    navActiveIcon = Color(0xFF6B93FF),
    navInactiveIcon = Color(0xFF8F9DAD),
    inputBg = Color(0xFF222738),
    inputBorder = Color(0xFF2B3144),
    inputFocusBorder = Color(0xFF6B93FF),
    chipBg = Color(0xFF222738),
    chipBorder = Color(0xFF2B3144),
    chipText = Color(0xFFF1F4FA),
    chipSelectedBg = Color(0xFF356AFF),
    chipSelectedText = Color(0xFFFFFFFF),
    chatBubbleMineBg = Color(0xFF356AFF),
    chatBubbleMineText = Color(0xFFFFFFFF),
    chatBubblePeerBg = Color(0xFF222738),
    chatBubblePeerText = Color(0xFFF1F4FA),
    qrQuietZoneBg = Color(0xFFFFFFFF),
    qrInk = Color(0xFF2A333D),
    heroGradientStart = Color(0xFF191C3B),
    heroGradientMid = Color(0xFF2B46A8),
    heroGradientEnd = Color(0xFF47527A),
    scrim = Color(0x99000000),
)

val LocalSiriusColors = staticCompositionLocalOf<SiriusColorTokens> {
    MssLightColorTokens
}

/**
 * Semantic color facade backed by exact Moscow Startup Summit (MSS / Eventicious)
 * Light & Dark palettes. Snapshot-state backed so both `@Composable` scopes and
 * non-composable `DrawScope` / `Canvas` callers update cleanly when switching themes.
 */
object SiriusColors {
    private var appliedDarkTheme: Boolean = false
    private var activeTokens by mutableStateOf(MssLightColorTokens)
    private var darkModeState by mutableStateOf(false)

    fun applyTheme(darkTheme: Boolean) {
        if (appliedDarkTheme != darkTheme) {
            appliedDarkTheme = darkTheme
            darkModeState = darkTheme
            activeTokens = if (darkTheme) MssDarkColorTokens else MssLightColorTokens
        }
    }

    val isDark: Boolean get() = darkModeState
    val tokens: SiriusColorTokens get() = activeTokens

    val Ink: Color get() = activeTokens.ink
    val Muted: Color get() = activeTokens.muted
    val SoftBg: Color get() = activeTokens.surfaceElevated
    val Soft: Color get() = activeTokens.placeholder
    val Line: Color get() = activeTokens.border
    val LineStrong: Color get() = activeTokens.borderStrong
    val Surface: Color get() = activeTokens.surface
    val SurfaceAlt: Color get() = activeTokens.surfaceElevated
    val Background: Color get() = activeTokens.canvas
    val Dark: Color get() = activeTokens.ctaBg
    val Accent: Color get() = activeTokens.primary
    val AccentSoft: Color get() = activeTokens.primarySoft
    val Teal: Color get() = activeTokens.primary
    val TealDark: Color get() = activeTokens.primaryDark
    val TealDeep: Color get() = activeTokens.onPrimarySoft
    val TealTint: Color get() = activeTokens.primarySoft
    val TealTintStrong: Color get() = activeTokens.primarySoftStrong
    val Blue: Color get() = activeTokens.info
    val Green: Color get() = activeTokens.success
    val Warn: Color get() = activeTokens.onWarningSoft
    val WarnBg: Color get() = activeTokens.warningSoft
    val Danger: Color get() = activeTokens.danger
    val DangerBg: Color get() = activeTokens.dangerSoft
    val DangerTint: Color get() = activeTokens.dangerSoft
    val DangerLine: Color get() = if (darkModeState) Color(0xFF6E2B35) else Color(0xFFFFB8C0)
    val OkBg: Color get() = activeTokens.successSoft
    val OkInk: Color get() = activeTokens.onSuccessSoft
    val TickGreen: Color get() = activeTokens.success
    val GrayBlock: Color get() = activeTokens.surfaceElevated
    val Placeholder: Color get() = activeTokens.placeholder

    // Extended MSS & Sirius 2027 semantic tokens
    val AccentPurple: Color get() = activeTokens.accentPurple
    val AccentPurpleSoft: Color get() = activeTokens.accentPurpleSoft
    val OnAccentPurpleSoft: Color get() = activeTokens.onAccentPurpleSoft
    val Info: Color get() = activeTokens.info
    val InfoSoft: Color get() = activeTokens.infoSoft
    val OnInfoSoft: Color get() = activeTokens.onInfoSoft
    val Scrim: Color get() = activeTokens.scrim
    val NavBarBg: Color get() = activeTokens.navBarBg
    val NavBarBorder: Color get() = activeTokens.navBarBorder

    // Exact MSS system token aliases (res/values/colors.xml & ob/c.java)
    val Primary: Color get() = activeTokens.primary
    val PrimaryContainer: Color get() = if (darkModeState) Color(0xFF1F2A44) else Color(0xFFE9EEF5)
    val SecondaryContainer: Color get() = if (darkModeState) Color(0xFF23283B) else Color(0xFFEEF0F3)
    val OnSecondaryContainer: Color get() = if (darkModeState) Color(0xFF9AA3B5) else Color(0xFF94999E)
    val SurfaceDim: Color get() = if (darkModeState) Color(0xFF1C2030) else Color(0xFFEDEFF2)
    val SurfaceContainerLowest: Color get() = activeTokens.surface
    val SurfaceContainerLow: Color get() = activeTokens.cardHover
    val SurfaceContainer: Color get() = activeTokens.surfaceMuted
    val SurfaceContainerHigh: Color get() = activeTokens.surfaceElevated
    val SurfaceContainerHighest: Color get() = activeTokens.canvas
    val Outline: Color get() = activeTokens.borderStrong
    val OutlineVariant: Color get() = activeTokens.border
    val AvatarPlaceholderBg: Color get() = if (darkModeState) Color(0xFF232C44) else Color(0xFFEBF1FC)
    val AvatarPlaceholderInk: Color get() = if (darkModeState) Color(0xFFA5BDFF) else Color(0xFF252650)
    val SunflowerYellow: Color = Color(0xFFFFD900)
    val Azure: Color = Color(0xFF0F94F3)
    val Purple: Color = Color(0xFF511BDF)
    val SplashBackground: Color = Color(0xFF65709A)
    val ErrorContainer: Color get() = activeTokens.dangerSoft
    val OnErrorContainer: Color get() = activeTokens.onDangerSoft
    val TertiaryContainer: Color get() = activeTokens.successSoft
    val OnTertiaryContainer: Color get() = activeTokens.onSuccessSoft
    val ProgressOverlayScrim: Color get() = if (darkModeState) Color(0x9910131C) else Color(0x99FFFFFF)
    val SurfaceTint: Color get() = activeTokens.primary

    // Compatibility aliases preserved for all existing screens.
    val HeaderTeal: Color get() = activeTokens.primary
    val GreenDark: Color get() = OkInk
    val GreenTint: Color get() = OkBg
    val Amber: Color get() = Warn
    val AmberTint: Color get() = WarnBg
    val Red: Color get() = Danger
    val RedTint: Color get() = DangerTint
    val White: Color = Color.White

    val HeroGradient: Brush get() = activeTokens.heroGradient
    val HeroGradientColors: List<Color> get() = activeTokens.heroGradientColors
    val SoftGradient: Brush get() = Brush.verticalGradient(listOf(activeTokens.primarySoft, activeTokens.canvas))
    val AvatarPalettes = listOf(
        listOf(Color(0xFF252650), Color(0xFF356AFF)),
        listOf(Color(0xFF0F94F3), Color(0xFF356AFF)),
        listOf(Color(0xFF511BDF), Color(0xFF65709A)),
        listOf(Color(0xFF2A333D), Color(0xFF8F9DAD)),
        listOf(Color(0xFF0FC42E), Color(0xFF0DC268)),
        listOf(Color(0xFF65709A), Color(0xFF8F9DAD)),
    )
}

private val LightAppColorScheme = lightColorScheme(
    primary = Color(0xFF356AFF),                  // ev_sys_primary
    onPrimary = Color(0xFFFFFFFF),                // ev_sys_onPrimary
    primaryContainer = Color(0xFFE9EEF5),         // ev_sys_primaryContainer
    onPrimaryContainer = Color(0xFF2A333D),       // ev_sys_onPrimaryContainer
    inversePrimary = Color(0xFFB6C4FF),           // ev_sys_primaryInverse
    secondary = Color(0xFF8F9DAD),                // ev_sys_secondary
    onSecondary = Color(0xFFFFFFFF),              // ev_sys_onSecondary
    secondaryContainer = Color(0xFFEEF0F3),       // ev_sys_secondaryContainer
    onSecondaryContainer = Color(0xFF94999E),     // ev_sys_onSecondaryContainer
    tertiary = Color(0xFF0FC42E),                 // ev_sys_tertiary
    onTertiary = Color(0xFFFFFFFF),               // ev_sys_onTertiary
    tertiaryContainer = Color(0xFFE7F9EA),        // ev_sys_tertiaryContainer
    onTertiaryContainer = Color(0xFF0FC42E),      // ev_sys_onTertiaryContainer
    background = Color(0xFFF2F3F5),               // ev_sys_surfaceContainerHighest
    onBackground = Color(0xFF2A333D),             // ev_sys_onSurface
    surface = Color(0xFFFFFFFF),                  // ev_sys_surface
    onSurface = Color(0xFF2A333D),                // ev_sys_onSurface
    surfaceVariant = Color(0xFFE9EBEF),           // ev_sys_surfaceVariant
    onSurfaceVariant = Color(0xFF8F9DAD),         // ev_sys_onSurfaceVariant
    surfaceTint = Color(0xFF356AFF),              // ev_sys_primary
    inverseSurface = Color(0xFF000000),           // ev_sys_surfaceInverse
    inverseOnSurface = Color(0xFFFFFFFF),         // ev_sys_onSurfaceInverse
    error = Color(0xFFFB1616),                    // ev_sys_error
    onError = Color(0xFFFFFFFF),                  // ev_sys_onError
    errorContainer = Color(0xFFFFDEE2),           // ev_sys_errorContainer
    onErrorContainer = Color(0xFFFF223D),         // ev_sys_onErrorContainer
    outline = Color(0xFFB1BAC6),                  // ev_sys_outline
    outlineVariant = Color(0xFFE9EBEF),           // ev_sys_outlineVariant
    scrim = Color(0x52000000),                    // mtrl_scrim_color
    surfaceDim = Color(0xFFEDEFF2),               // ev_sys_surfaceDim
    surfaceBright = Color(0xFFFFFFFF),            // ev_sys_surface
    surfaceContainerLowest = Color(0xFFFFFFFF),   // ev_sys_surfaceContainerLowest
    surfaceContainerLow = Color(0xFFFBFBFC),      // ev_sys_surfaceContainerLow
    surfaceContainer = Color(0xFFF6F7F8),         // ev_sys_surfaceContainer
    surfaceContainerHigh = Color(0xFFF4F5F7),     // ev_sys_surfaceContainerHigh
    surfaceContainerHighest = Color(0xFFF2F3F5),  // ev_sys_surfaceContainerHighest
)

private val DarkAppColorScheme = darkColorScheme(
    primary = MssDarkColorTokens.primary,
    onPrimary = MssDarkColorTokens.onPrimary,
    primaryContainer = MssDarkColorTokens.primarySoft,
    onPrimaryContainer = MssDarkColorTokens.onPrimarySoft,
    inversePrimary = Color(0xFF356AFF),
    secondary = MssDarkColorTokens.muted,
    onSecondary = Color(0xFF10131C),
    secondaryContainer = Color(0xFF23283B),
    onSecondaryContainer = Color(0xFF9AA3B5),
    tertiary = MssDarkColorTokens.success,
    onTertiary = MssDarkColorTokens.onSuccess,
    tertiaryContainer = MssDarkColorTokens.successSoft,
    onTertiaryContainer = MssDarkColorTokens.onSuccessSoft,
    background = MssDarkColorTokens.canvas,
    onBackground = MssDarkColorTokens.ink,
    surface = MssDarkColorTokens.surface,
    onSurface = MssDarkColorTokens.ink,
    surfaceVariant = MssDarkColorTokens.surfaceElevated,
    onSurfaceVariant = MssDarkColorTokens.muted,
    surfaceTint = MssDarkColorTokens.primary,
    inverseSurface = Color(0xFFF1F4FA),
    inverseOnSurface = Color(0xFF181C28),
    error = MssDarkColorTokens.danger,
    onError = MssDarkColorTokens.onDanger,
    errorContainer = MssDarkColorTokens.dangerSoft,
    onErrorContainer = MssDarkColorTokens.onDangerSoft,
    outline = MssDarkColorTokens.borderStrong,
    outlineVariant = MssDarkColorTokens.border,
    scrim = MssDarkColorTokens.scrim,
    surfaceDim = Color(0xFF1C2030),
    surfaceBright = Color(0xFF262C3F),
    surfaceContainerLowest = Color(0xFF10131C),
    surfaceContainerLow = Color(0xFF141824),
    surfaceContainer = Color(0xFF181C28),
    surfaceContainerHigh = Color(0xFF222738),
    surfaceContainerHighest = Color(0xFF292F45),
)

/**
 * Exact MSS widget & emphasized text styles (`ob/c.java`, `values/styles.xml`).
 * Zero `letterSpacing` across the entire scale matching MSS Compose `o7`.
 */
object MssTypography {
    val TitleLargeEmphasized: TextStyle
        get() = TextStyle(
            fontFamily = AppFontFamily,
            fontWeight = FontWeight.Medium,
            fontSize = 20.sp,
            lineHeight = 26.sp,
            letterSpacing = 0.sp,
        )

    val SheetHeader: TextStyle
        get() = TextStyle(
            fontFamily = AppFontFamily,
            fontWeight = FontWeight.Medium,
            fontSize = 18.sp,
            lineHeight = 24.sp,
            letterSpacing = 0.sp,
        )

    val BodyLargeXml: TextStyle
        get() = TextStyle(
            fontFamily = AppFontFamily,
            fontWeight = FontWeight.Normal,
            fontSize = 16.sp,
            lineHeight = 24.sp,
            letterSpacing = 0.sp,
        )

    val BodySmallEmphasized: TextStyle
        get() = TextStyle(
            fontFamily = AppFontFamily,
            fontWeight = FontWeight.Medium,
            fontSize = 12.sp,
            lineHeight = 16.sp,
            letterSpacing = 0.sp,
        )

    val Placeholder: TextStyle
        get() = TextStyle(
            fontFamily = AppFontFamily,
            fontWeight = FontWeight.Normal,
            fontSize = 14.sp,
            lineHeight = 20.sp,
            letterSpacing = 0.sp,
        )

    val TabLabel: TextStyle
        get() = TextStyle(
            fontFamily = AppFontFamily,
            fontWeight = FontWeight.Medium,
            fontSize = 14.sp,
            lineHeight = 20.sp,
            letterSpacing = 0.sp,
        )

    val SessionTitle: TextStyle
        get() = TextStyle(
            fontFamily = AppFontFamily,
            fontWeight = FontWeight.Medium,
            fontSize = 15.sp,
            lineHeight = 18.sp,
            letterSpacing = 0.sp,
        )

    val ChatItemTitle: TextStyle
        get() = TextStyle(
            fontFamily = AppFontFamily,
            fontWeight = FontWeight.Medium,
            fontSize = 15.sp,
            lineHeight = 22.sp,
            letterSpacing = 0.sp,
        )

    val ChatItemSubtitle: TextStyle
        get() = TextStyle(
            fontFamily = AppFontFamily,
            fontWeight = FontWeight.Normal,
            fontSize = 13.sp,
            lineHeight = 17.sp,
            letterSpacing = 0.sp,
        )
}

/**
 * Exact MSS Compose Material 3 typography scale (`ob/c.java`):
 * - `letterSpacing = 0.sp` across ALL 15 slots.
 * - `titleLarge` overridden to `20.sp / 26.sp` Medium (matching `TextAppearance.Eventicious.TitleLarge`
 *   and Compose TopAppBar `titleLargeEmphasized`).
 * - `bodyLarge` `lineHeight` overridden to `20.sp`.
 */
private fun appTypography(): Typography = Typography(
    displayLarge = TextStyle(
        fontFamily = AppFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 57.sp,
        lineHeight = 64.sp,
        letterSpacing = 0.sp,
    ),
    displayMedium = TextStyle(
        fontFamily = AppFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 45.sp,
        lineHeight = 52.sp,
        letterSpacing = 0.sp,
    ),
    displaySmall = TextStyle(
        fontFamily = AppFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 36.sp,
        lineHeight = 44.sp,
        letterSpacing = 0.sp,
    ),
    headlineLarge = TextStyle(
        fontFamily = AppFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 32.sp,
        lineHeight = 40.sp,
        letterSpacing = 0.sp,
    ),
    headlineMedium = TextStyle(
        fontFamily = AppFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 28.sp,
        lineHeight = 36.sp,
        letterSpacing = 0.sp,
    ),
    headlineSmall = TextStyle(
        fontFamily = AppFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 24.sp,
        lineHeight = 32.sp,
        letterSpacing = 0.sp,
    ),
    titleLarge = TextStyle(
        fontFamily = AppFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 20.sp,
        lineHeight = 26.sp,
        letterSpacing = 0.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = AppFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 16.sp,
        lineHeight = 24.sp,
        letterSpacing = 0.sp,
    ),
    titleSmall = TextStyle(
        fontFamily = AppFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = AppFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = AppFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = AppFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = AppFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = AppFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = AppFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.sp,
    ),
)

/**
 * Exact MSS Compose `MaterialTheme.shapes` (`ob/c.java`):
 * `extraSmall` is overridden to `12.dp`, `medium` is `12.dp`, `extraLarge` is `28.dp`.
 */
private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(12.dp),
    small = RoundedCornerShape(8.dp),
    medium = SiriusShape,
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

private class NoIndicationNode : Modifier.Node()

private object NoIndication : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = NoIndicationNode()
    override fun hashCode(): Int = 0
    override fun equals(other: Any?): Boolean = other === this
}

@Composable
fun SiriusTheme(
    darkTheme: Boolean = false,
    content: @Composable () -> Unit,
) {
    SiriusColors.applyTheme(darkTheme)
    val tokens = if (darkTheme) MssDarkColorTokens else MssLightColorTokens
    val colorScheme = if (darkTheme) DarkAppColorScheme else LightAppColorScheme
    MaterialTheme(
        colorScheme = colorScheme,
        typography = appTypography(),
        shapes = AppShapes,
    ) {
        CompositionLocalProvider(
            LocalSiriusColors provides tokens,
            LocalIndication provides NoIndication,
            content = content,
        )
    }
}

object AppSpacing {
    val screen: Dp = 16.dp
    val compactScreen: Dp = 14.dp
    val gap: Dp = 10.dp
    val small: Dp = 8.dp
    val tiny: Dp = 5.dp
    val section: Dp = 18.dp

    // Exact MSS dimens (`res/values/dimens.xml` & `compose/l.java`, `a0.java`)
    val viewMargin: Dp = 16.dp
    val actionBarSize: Dp = 56.dp
    val touchTarget: Dp = 48.dp
    val minInteractive: Dp = 44.dp
    val contentCardMarginH: Dp = 10.dp
    val contentCardPadding: Dp = 12.dp
    val badgePadding: Dp = 4.dp
    val tabCompactHeight: Dp = 42.dp
    val stickyHeaderHeight: Dp = 32.dp
    val dividerThickness: Dp = 1.dp
}
