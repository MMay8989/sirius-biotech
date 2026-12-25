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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.siriusbiotech.app.AppFontFamily

val SiriusShape = RoundedCornerShape(10.dp)

val LocalSiriusColors = staticCompositionLocalOf<SiriusColorTokens> {
    GeneratedTokens.LightColorTokens
}

/**
 * Semantic color facade backed by [GeneratedTokens] Light & Dark palettes.
 * Snapshot-state backed so both `@Composable` scopes and non-composable
 * `DrawScope` / `Canvas` callers react cleanly when switching themes.
 */
private val OurLightTokens = GeneratedTokens.LightColorTokens.copy(
    canvas = Color(0xFFFBFCFC),
    surface = Color(0xFFFFFFFF),
    surfaceElevated = Color(0xFFEEF2F2),
    surfaceMuted = Color(0xFFF8FAFA),
    card = Color(0xFFFFFFFF),
    cardHover = Color(0xFFF7FBFB),
    border = Color(0xFFCFD8D9),
    borderStrong = Color(0xFFB8C4C5),
    divider = Color(0xFFCFD8D9),
    ink = Color(0xFF1F2A2C),
    inkSecondary = Color(0xFF2A3A3D),
    muted = Color(0xFF748184),
    placeholder = Color(0xFF9AA6A8),
    primary = Color(0xFF009DA1),
    primaryDark = Color(0xFF007377),
    primaryDeep = Color(0xFF005E62),
    primarySoft = Color(0xFFE7F6F6),
    primarySoftStrong = Color(0xFFCFEDEE),
    onPrimary = Color(0xFFFFFFFF),
    onPrimarySoft = Color(0xFF005E62),
    ctaBg = Color(0xFF2A3A3D),
    ctaText = Color(0xFFFFFFFF),
    success = Color(0xFF4CBF64),
    successSoft = Color(0xFFE5EFEA),
    onSuccess = Color(0xFFFFFFFF),
    onSuccessSoft = Color(0xFF3F6651),
    warning = Color(0xFF8A6A2F),
    warningSoft = Color(0xFFF4EDDE),
    onWarning = Color(0xFFFFFFFF),
    onWarningSoft = Color(0xFF8A6A2F),
    danger = Color(0xFF8B4343),
    dangerSoft = Color(0xFFF1E3E3),
    onDanger = Color(0xFFFFFFFF),
    onDangerSoft = Color(0xFF8B4343),
    info = Color(0xFF007D9D),
    infoSoft = Color(0xFFE7F6F6),
    onInfoSoft = Color(0xFF007377),
    navBarBg = Color(0xFFFFFFFF),
    navBarBorder = Color(0xFFCFD8D9),
    navActiveIndicator = Color(0xFFDFE8E9),
    navActiveIcon = Color(0xFF1F2A2C),
    navInactiveIcon = Color(0xFF748184),
    inputBg = Color(0xFFFFFFFF),
    inputBorder = Color(0xFFCFD8D9),
    inputFocusBorder = Color(0xFF009DA1),
    chipBg = Color(0xFFFFFFFF),
    chipBorder = Color(0xFFCFD8D9),
    chipText = Color(0xFF748184),
    chipSelectedBg = Color(0xFF2A3A3D),
    chipSelectedText = Color(0xFFFFFFFF),
    chatBubbleMineBg = Color(0xFF007377),
    chatBubbleMineText = Color(0xFFFFFFFF),
    chatBubblePeerBg = Color(0xFFFFFFFF),
    chatBubblePeerText = Color(0xFF1F2A2C),
    qrQuietZoneBg = Color(0xFFFFFFFF),
    qrInk = Color(0xFF1F2A2C),
    heroGradientStart = Color(0xFF007D9D),
    heroGradientMid = Color(0xFF00A39E),
    heroGradientEnd = Color(0xFF00AF92),
    scrim = Color(0x2E0F1F21),
)

/**
 * Semantic color facade backed by generated Light/Dark palettes. Light keeps
 * the approved wireframe palette; dark uses the unified 2027 dark tokens.
 */
object SiriusColors {
    private var appliedDarkTheme: Boolean = false
    private var activeTokens by mutableStateOf(OurLightTokens)
    private var darkModeState by mutableStateOf(false)

    fun applyTheme(darkTheme: Boolean) {
        if (appliedDarkTheme != darkTheme) {
            appliedDarkTheme = darkTheme
            darkModeState = darkTheme
            activeTokens = if (darkTheme) GeneratedTokens.DarkColorTokens else OurLightTokens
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
    val Accent: Color get() = if (darkModeState) activeTokens.primary else Color(0xFF3E5C61)
    val AccentSoft: Color get() = if (darkModeState) activeTokens.primarySoft else Color(0xFFDFE8E9)
    val Teal: Color get() = activeTokens.primary
    val TealDark: Color get() = activeTokens.primaryDark
    val TealDeep: Color get() = activeTokens.primaryDeep
    val TealTint: Color get() = activeTokens.primarySoft
    val TealTintStrong: Color get() = activeTokens.primarySoftStrong
    val Blue: Color get() = activeTokens.heroGradientStart
    val Green: Color get() = activeTokens.heroGradientEnd
    val Warn: Color get() = activeTokens.onWarningSoft
    val WarnBg: Color get() = activeTokens.warningSoft
    val Danger: Color get() = activeTokens.danger
    val DangerBg: Color get() = activeTokens.dangerSoft
    val DangerTint: Color get() = activeTokens.dangerSoft
    val DangerLine: Color get() = if (darkModeState) Color(0xFF7F1D1D) else Color(0xFFD9BCBC)
    val OkBg: Color get() = activeTokens.successSoft
    val OkInk: Color get() = activeTokens.onSuccessSoft
    val TickGreen: Color get() = activeTokens.success
    val GrayBlock: Color get() = activeTokens.surfaceElevated
    val Placeholder: Color get() = activeTokens.placeholder

    // Extended 2027 semantic tokens
    val AccentPurple: Color get() = activeTokens.accentPurple
    val AccentPurpleSoft: Color get() = activeTokens.accentPurpleSoft
    val OnAccentPurpleSoft: Color get() = activeTokens.onAccentPurpleSoft
    val Info: Color get() = activeTokens.info
    val InfoSoft: Color get() = activeTokens.infoSoft
    val OnInfoSoft: Color get() = activeTokens.onInfoSoft
    val Scrim: Color get() = activeTokens.scrim
    val NavBarBg: Color get() = activeTokens.navBarBg
    val NavBarBorder: Color get() = activeTokens.navBarBorder

    // Compatibility aliases preserved for all existing screens.
    val HeaderTeal: Color get() = activeTokens.primary
    val GreenDark: Color get() = OkInk
    val GreenTint: Color get() = OkBg
    val Amber: Color get() = Warn
    val AmberTint: Color get() = WarnBg
    val Red: Color get() = Danger
    val RedTint: Color get() = DangerTint
    val White: Color = Color.White

    // Theme-aware glass tint for the floating bottom tab bar.
    val TabBarGlass: Color get() = if (darkModeState) Color(0xFF070C10) else Color.White

    val HeroGradient: Brush get() = Brush.linearGradient(HeroGradientColors)
    val HeroGradientColors: List<Color>
        get() = listOf(
            activeTokens.heroGradientStart,
            activeTokens.heroGradientMid,
            activeTokens.heroGradientEnd,
        )
    val HeaderGradientColors: List<Color>
        get() = if (darkModeState) {
            listOf(Color(0xFF00535A), Color(0xFF006C85))
        } else {
            listOf(Color(0xFF007377), Color(0xFF007D9D))
        }
    val HeaderGradient: Brush get() = Brush.linearGradient(HeaderGradientColors)
    val SoftGradient: Brush get() = Brush.verticalGradient(listOf(activeTokens.primarySoft, activeTokens.canvas))

    val AvatarPalettes = listOf(
        listOf(Color(0xFF007D9D), Color(0xFF00AF92)),
        listOf(Color(0xFF00696D), Color(0xFF00A39E)),
        listOf(Color(0xFF3D5A80), Color(0xFF6A8CAF)),
        listOf(Color(0xFF7A5C9E), Color(0xFFB09BD1)),
        listOf(Color(0xFF9A5B3D), Color(0xFFD08A62)),
        listOf(Color(0xFF2F6B4F), Color(0xFF66A884)),
    )
}

private val LightAppColorScheme = lightColorScheme(
    primary = OurLightTokens.ctaBg,
    onPrimary = OurLightTokens.ctaText,
    primaryContainer = OurLightTokens.primarySoft,
    onPrimaryContainer = OurLightTokens.onPrimarySoft,
    secondary = OurLightTokens.primary,
    onSecondary = OurLightTokens.onPrimary,
    secondaryContainer = OurLightTokens.primarySoftStrong,
    onSecondaryContainer = OurLightTokens.primaryDeep,
    tertiary = OurLightTokens.accentPurple,
    onTertiary = OurLightTokens.onAccentPurple,
    tertiaryContainer = OurLightTokens.accentPurpleSoft,
    onTertiaryContainer = OurLightTokens.onAccentPurpleSoft,
    background = OurLightTokens.canvas,
    onBackground = OurLightTokens.ink,
    surface = OurLightTokens.surface,
    onSurface = OurLightTokens.ink,
    surfaceVariant = OurLightTokens.surfaceElevated,
    onSurfaceVariant = OurLightTokens.muted,
    outline = OurLightTokens.border,
    outlineVariant = OurLightTokens.divider,
    error = OurLightTokens.danger,
    onError = OurLightTokens.onDanger,
    errorContainer = OurLightTokens.dangerSoft,
    onErrorContainer = OurLightTokens.onDangerSoft,
    scrim = OurLightTokens.scrim,
)

private val DarkAppColorScheme = darkColorScheme(
    primary = GeneratedTokens.Dark.CtaBg,
    onPrimary = GeneratedTokens.Dark.CtaText,
    primaryContainer = GeneratedTokens.Dark.PrimarySoft,
    onPrimaryContainer = GeneratedTokens.Dark.OnPrimarySoft,
    secondary = GeneratedTokens.Dark.Primary,
    onSecondary = GeneratedTokens.Dark.OnPrimary,
    secondaryContainer = GeneratedTokens.Dark.PrimarySoftStrong,
    onSecondaryContainer = GeneratedTokens.Dark.OnPrimarySoft,
    tertiary = GeneratedTokens.Dark.AccentPurple,
    onTertiary = GeneratedTokens.Dark.OnAccentPurple,
    tertiaryContainer = GeneratedTokens.Dark.AccentPurpleSoft,
    onTertiaryContainer = GeneratedTokens.Dark.OnAccentPurpleSoft,
    background = GeneratedTokens.Dark.Canvas,
    onBackground = GeneratedTokens.Dark.Ink,
    surface = GeneratedTokens.Dark.Surface,
    onSurface = GeneratedTokens.Dark.Ink,
    surfaceVariant = GeneratedTokens.Dark.SurfaceElevated,
    onSurfaceVariant = GeneratedTokens.Dark.Muted,
    outline = GeneratedTokens.Dark.Border,
    outlineVariant = GeneratedTokens.Dark.Divider,
    error = GeneratedTokens.Dark.Danger,
    onError = GeneratedTokens.Dark.OnDanger,
    errorContainer = GeneratedTokens.Dark.DangerSoft,
    onErrorContainer = GeneratedTokens.Dark.OnDangerSoft,
    scrim = GeneratedTokens.Dark.Scrim,
)

private fun appTypography(): Typography = Typography(
    displayLarge = TextStyle(
        fontFamily = AppFontFamily, fontWeight = FontWeight.ExtraBold,
        fontSize = 46.sp, lineHeight = 44.sp, letterSpacing = (-1.2).sp,
    ),
    displayMedium = TextStyle(
        fontFamily = AppFontFamily, fontWeight = FontWeight.ExtraBold,
        fontSize = 36.sp, lineHeight = 38.sp, letterSpacing = (-1.0).sp,
    ),
    displaySmall = TextStyle(
        fontFamily = AppFontFamily, fontWeight = FontWeight.ExtraBold,
        fontSize = 30.sp, lineHeight = 32.sp, letterSpacing = (-1.1).sp,
    ),
    headlineLarge = TextStyle(
        fontFamily = AppFontFamily, fontWeight = FontWeight.Bold,
        fontSize = 28.sp, lineHeight = 33.6.sp, letterSpacing = (-1.12).sp,
    ),
    headlineMedium = TextStyle(
        fontFamily = AppFontFamily, fontWeight = FontWeight.Bold,
        fontSize = 26.sp, lineHeight = 29.sp, letterSpacing = (-0.5).sp,
    ),
    headlineSmall = TextStyle(
        fontFamily = AppFontFamily, fontWeight = FontWeight.Bold,
        fontSize = 20.sp, lineHeight = 24.sp, letterSpacing = (-0.4).sp,
    ),
    titleLarge = TextStyle(
        fontFamily = AppFontFamily, fontWeight = FontWeight.Bold,
        fontSize = 18.sp, lineHeight = 23.sp, letterSpacing = (-0.36).sp,
    ),
    titleMedium = TextStyle(
        fontFamily = AppFontFamily, fontWeight = FontWeight.Bold,
        fontSize = 16.sp, lineHeight = 20.sp, letterSpacing = (-0.24).sp,
    ),
    titleSmall = TextStyle(
        fontFamily = AppFontFamily, fontWeight = FontWeight.Bold,
        fontSize = 14.sp, lineHeight = 18.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = AppFontFamily, fontWeight = FontWeight.Normal,
        fontSize = 15.sp, lineHeight = 22.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = AppFontFamily, fontWeight = FontWeight.Normal,
        fontSize = 14.sp, lineHeight = 20.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = AppFontFamily, fontWeight = FontWeight.Normal,
        fontSize = 12.sp, lineHeight = 17.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = AppFontFamily, fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp, lineHeight = 18.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = AppFontFamily, fontWeight = FontWeight.SemiBold,
        fontSize = 12.sp, lineHeight = 16.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = AppFontFamily, fontWeight = FontWeight.Medium,
        fontSize = 10.5.sp, lineHeight = 14.sp,
    ),
)

private val AppShapes = Shapes(
    extraSmall = SiriusShape,
    small = SiriusShape,
    medium = SiriusShape,
    large = SiriusShape,
    extraLarge = SiriusShape,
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
    val tokens = if (darkTheme) GeneratedTokens.DarkColorTokens else OurLightTokens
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
    val screen = 17.dp
    val compactScreen = 14.dp
    val gap = 9.dp
    val small = 7.dp
    val tiny = 5.dp
    val section = 17.dp
}
