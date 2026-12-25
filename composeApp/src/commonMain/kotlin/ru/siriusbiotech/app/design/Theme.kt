package ru.siriusbiotech.app.design

import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.ui.Modifier
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.siriusbiotech.app.AppFontFamily

val SiriusShape = RoundedCornerShape(10.dp)

/**
 * Tokens copied from design/wireframes/index.html (the approved visual source
 * for the working APK until hi-fi is complete).
 */
object SiriusColors {
    val isDark = false
    val Ink = Color(0xFF1F2A2C)
    val Muted = Color(0xFF748184)
    val SoftBg = Color(0xFFEEF2F2)
    val Soft = Color(0xFF9AA6A8)
    val Line = Color(0xFFCFD8D9)
    val LineStrong = Color(0xFFB8C4C5)
    val Surface = Color(0xFFFFFFFF)
    val SurfaceAlt = Color(0xFFEEF2F2)
    val Background = Color(0xFFFBFCFC)
    val Dark = Color(0xFF2A3A3D)
    val Accent = Color(0xFF3E5C61)
    val AccentSoft = Color(0xFFDFE8E9)
    val Teal = Color(0xFF009DA1)
    val TealDark = Color(0xFF007377)
    val TealDeep = Color(0xFF005E62)
    val TealTint = Color(0xFFE7F6F6)
    val TealTintStrong = Color(0xFFCFEDEE)
    val Blue = Color(0xFF007D9D)
    val Green = Color(0xFF00AF92)
    val Warn = Color(0xFF8A6A2F)
    val WarnBg = Color(0xFFF4EDDE)
    val Danger = Color(0xFF8B4343)
    val DangerBg = Color(0xFFFDF4F4)
    val DangerTint = Color(0xFFF1E3E3)
    val DangerLine = Color(0xFFD9BCBC)
    val OkBg = Color(0xFFE5EFEA)
    val OkInk = Color(0xFF3F6651)
    val TickGreen = Color(0xFF4CBF64)
    val GrayBlock = Color(0xFFE5EAEB)
    val Placeholder = Color(0xFF9AA6A8)

    // Compatibility aliases for screens that are migrated in the next packages.
    val HeaderTeal = Color(0xFF009DA1)
    val GreenDark = OkInk
    val GreenTint = OkBg
    val Amber = Warn
    val AmberTint = WarnBg
    val Red = Danger
    val RedTint = DangerTint
    val White = Color.White

    // Theme-aware glass tint for the floating bottom tab bar. The dark theme
    // will switch this token to black/neutral once it is implemented.
    val TabBarGlass = Color.White

    val HeroGradient = Brush.linearGradient(listOf(Blue, Color(0xFF00A39E), Green))
    val HeroGradientColors = listOf(Blue, Color(0xFF00A39E), Green)
    val SoftGradient = Brush.verticalGradient(listOf(TealTint, Background))
    val AvatarPalettes = listOf(
        listOf(Color(0xFF007D9D), Color(0xFF00AF92)),
        listOf(Color(0xFF00696D), Color(0xFF00A39E)),
        listOf(Color(0xFF3D5A80), Color(0xFF6A8CAF)),
        listOf(Color(0xFF7A5C9E), Color(0xFFB09BD1)),
        listOf(Color(0xFF9A5B3D), Color(0xFFD08A62)),
        listOf(Color(0xFF2F6B4F), Color(0xFF66A884)),
    )
}

private val AppColorScheme = lightColorScheme(
    primary = SiriusColors.Dark,
    onPrimary = Color.White,
    primaryContainer = SiriusColors.TealTint,
    onPrimaryContainer = SiriusColors.TealDeep,
    secondary = SiriusColors.TealDark,
    onSecondary = Color.White,
    secondaryContainer = SiriusColors.TealTint,
    onSecondaryContainer = SiriusColors.TealDeep,
    tertiary = SiriusColors.Accent,
    onTertiary = Color.White,
    background = SiriusColors.Background,
    onBackground = SiriusColors.Ink,
    surface = SiriusColors.Surface,
    onSurface = SiriusColors.Ink,
    surfaceVariant = SiriusColors.SoftBg,
    onSurfaceVariant = SiriusColors.Muted,
    outline = SiriusColors.Line,
    outlineVariant = SiriusColors.Line,
    error = SiriusColors.Danger,
    onError = Color.White,
    errorContainer = SiriusColors.DangerTint,
    onErrorContainer = SiriusColors.Danger,
    scrim = Color(0x99000000),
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

/**
 * The prototype intentionally has no Material ripple/press fill. A custom
 * press feedback can be added later in one place on top of this.
 */
private object NoIndication : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = NoIndicationNode()
    override fun hashCode(): Int = 0
    override fun equals(other: Any?): Boolean = other === this
}

@Composable
fun SiriusTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = AppColorScheme,
        typography = appTypography(),
        shapes = AppShapes,
    ) {
        CompositionLocalProvider(LocalIndication provides NoIndication, content = content)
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
