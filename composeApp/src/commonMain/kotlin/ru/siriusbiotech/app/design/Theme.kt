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
object SiriusColors {
    private var appliedDarkTheme: Boolean = false
    private var activeTokens by mutableStateOf(GeneratedTokens.LightColorTokens)
    private var darkModeState by mutableStateOf(false)

    fun applyTheme(darkTheme: Boolean) {
        if (appliedDarkTheme != darkTheme) {
            appliedDarkTheme = darkTheme
            darkModeState = darkTheme
            activeTokens = if (darkTheme) {
                GeneratedTokens.DarkColorTokens
            } else {
                GeneratedTokens.LightColorTokens
            }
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
    val Accent: Color get() = if (darkModeState) activeTokens.primary else activeTokens.primaryDark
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
    val DangerLine: Color get() = if (darkModeState) Color(0xFF7F1D1D) else Color(0xFFFCA5A5)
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

    val HeroGradient: Brush get() = activeTokens.heroGradient
    val HeroGradientColors: List<Color> get() = activeTokens.heroGradientColors
    val SoftGradient: Brush get() = Brush.verticalGradient(listOf(activeTokens.primarySoft, activeTokens.canvas))
    val AvatarPalettes = listOf(
        listOf(Color(0xFF0F6D72), Color(0xFF16B39A)),
        listOf(Color(0xFF249BA0), Color(0xFF2EC4C9)),
        listOf(Color(0xFF3D5A80), Color(0xFF6A8CAF)),
        listOf(Color(0xFF7C3AED), Color(0xFFA78BFA)),
        listOf(Color(0xFF9A5B3D), Color(0xFFD08A62)),
        listOf(Color(0xFF15803D), Color(0xFF22C55E)),
    )
}

private val LightAppColorScheme = lightColorScheme(
    primary = GeneratedTokens.Light.CtaBg,
    onPrimary = GeneratedTokens.Light.CtaText,
    primaryContainer = GeneratedTokens.Light.PrimarySoft,
    onPrimaryContainer = GeneratedTokens.Light.OnPrimarySoft,
    secondary = GeneratedTokens.Light.Primary,
    onSecondary = GeneratedTokens.Light.OnPrimary,
    secondaryContainer = GeneratedTokens.Light.PrimarySoftStrong,
    onSecondaryContainer = GeneratedTokens.Light.PrimaryDeep,
    tertiary = GeneratedTokens.Light.AccentPurple,
    onTertiary = GeneratedTokens.Light.OnAccentPurple,
    tertiaryContainer = GeneratedTokens.Light.AccentPurpleSoft,
    onTertiaryContainer = GeneratedTokens.Light.OnAccentPurpleSoft,
    background = GeneratedTokens.Light.Canvas,
    onBackground = GeneratedTokens.Light.Ink,
    surface = GeneratedTokens.Light.Surface,
    onSurface = GeneratedTokens.Light.Ink,
    surfaceVariant = GeneratedTokens.Light.SurfaceElevated,
    onSurfaceVariant = GeneratedTokens.Light.Muted,
    outline = GeneratedTokens.Light.Border,
    outlineVariant = GeneratedTokens.Light.Divider,
    error = GeneratedTokens.Light.Danger,
    onError = GeneratedTokens.Light.OnDanger,
    errorContainer = GeneratedTokens.Light.DangerSoft,
    onErrorContainer = GeneratedTokens.Light.OnDangerSoft,
    scrim = GeneratedTokens.Light.Scrim,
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
    val tokens = if (darkTheme) GeneratedTokens.DarkColorTokens else GeneratedTokens.LightColorTokens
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
