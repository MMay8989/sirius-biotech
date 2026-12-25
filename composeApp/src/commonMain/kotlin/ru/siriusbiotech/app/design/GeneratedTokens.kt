// AUTO-GENERATED FILE — DO NOT EDIT DIRECTLY.
// Source: shared/design-tokens.json
// Generator: scripts/generate_design_tokens.py

package ru.siriusbiotech.app.design

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Raw brand palette for Sirius.Biotech 2027 (Design System v2.0.0).
 */
object SiriusPalette {
    val PrimaryTeal: Color = Color(0xFF249BA0)
    val DeepTeal: Color = Color(0xFF0F6D72)
    val MintSoft: Color = Color(0xFFE6F5F4)
    val DarkSurface: Color = Color(0xFF0F161D)
    val DarkCard: Color = Color(0xFF17222D)
    val DarkElevated: Color = Color(0xFF1F2E3D)
    val LightCanvas: Color = Color(0xFFF1F5F8)
    val LightCard: Color = Color(0xFFFFFFFF)
    val LightElevated: Color = Color(0xFFE8EEF2)
    val Ink: Color = Color(0xFF111827)
    val Muted: Color = Color(0xFF64748B)
    val Success: Color = Color(0xFF16A34A)
    val Warning: Color = Color(0xFFD97706)
    val Danger: Color = Color(0xFFDC2626)
    val AccentPurple: Color = Color(0xFF7C3AED)
    val TealBright: Color = Color(0xFF2EC4C9)
    val TealDeepDark: Color = Color(0xFF0A4E52)
    val HeroEndLight: Color = Color(0xFF16B39A)
    val HeroEndDark: Color = Color(0xFF117A6A)
    val White: Color = Color(0xFFFFFFFF)
    val Black: Color = Color(0xFF000000)
}

/**
 * Semantic color palette supporting Light and Dark themes.
 */
data class SiriusColorTokens(
    val canvas: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val surfaceMuted: Color,
    val card: Color,
    val cardHover: Color,
    val border: Color,
    val borderStrong: Color,
    val divider: Color,
    val ink: Color,
    val inkSecondary: Color,
    val muted: Color,
    val placeholder: Color,
    val primary: Color,
    val primaryDark: Color,
    val primaryDeep: Color,
    val primarySoft: Color,
    val primarySoftStrong: Color,
    val onPrimary: Color,
    val onPrimarySoft: Color,
    val ctaBg: Color,
    val ctaText: Color,
    val accentPurple: Color,
    val accentPurpleSoft: Color,
    val onAccentPurple: Color,
    val onAccentPurpleSoft: Color,
    val success: Color,
    val successSoft: Color,
    val onSuccess: Color,
    val onSuccessSoft: Color,
    val warning: Color,
    val warningSoft: Color,
    val onWarning: Color,
    val onWarningSoft: Color,
    val danger: Color,
    val dangerSoft: Color,
    val onDanger: Color,
    val onDangerSoft: Color,
    val info: Color,
    val infoSoft: Color,
    val onInfoSoft: Color,
    val navBarBg: Color,
    val navBarBorder: Color,
    val navActiveIndicator: Color,
    val navActiveIcon: Color,
    val navInactiveIcon: Color,
    val inputBg: Color,
    val inputBorder: Color,
    val inputFocusBorder: Color,
    val chipBg: Color,
    val chipBorder: Color,
    val chipText: Color,
    val chipSelectedBg: Color,
    val chipSelectedText: Color,
    val chatBubbleMineBg: Color,
    val chatBubbleMineText: Color,
    val chatBubblePeerBg: Color,
    val chatBubblePeerText: Color,
    val qrQuietZoneBg: Color,
    val qrInk: Color,
    val heroGradientStart: Color,
    val heroGradientMid: Color,
    val heroGradientEnd: Color,
    val scrim: Color,
) {
    val heroGradientColors: List<Color>
        get() = listOf(heroGradientStart, heroGradientMid, heroGradientEnd)

    val heroGradient: Brush
        get() = Brush.linearGradient(heroGradientColors)
}

/**
 * Generated design tokens for Sirius.Biotech 2027 (v2.0.0).
 */
object GeneratedTokens {
    const val Version: String = "2.0.0"

    object Light {
        val Canvas: Color = Color(0xFFF1F5F8)
        val Surface: Color = Color(0xFFFFFFFF)
        val SurfaceElevated: Color = Color(0xFFE8EEF2)
        val SurfaceMuted: Color = Color(0xFFF8FAFC)
        val Card: Color = Color(0xFFFFFFFF)
        val CardHover: Color = Color(0xFFF8FAFC)
        val Border: Color = Color(0xFFD8E2E8)
        val BorderStrong: Color = Color(0xFFB8C7D1)
        val Divider: Color = Color(0xFFE2E8F0)
        val Ink: Color = Color(0xFF111827)
        val InkSecondary: Color = Color(0xFF334155)
        val Muted: Color = Color(0xFF64748B)
        val Placeholder: Color = Color(0xFF94A3B8)
        val Primary: Color = Color(0xFF249BA0)
        val PrimaryDark: Color = Color(0xFF0F6D72)
        val PrimaryDeep: Color = Color(0xFF0A4E52)
        val PrimarySoft: Color = Color(0xFFE6F5F4)
        val PrimarySoftStrong: Color = Color(0xFFCBEAE8)
        val OnPrimary: Color = Color(0xFFFFFFFF)
        val OnPrimarySoft: Color = Color(0xFF0F6D72)
        val CtaBg: Color = Color(0xFF0F6D72)
        val CtaText: Color = Color(0xFFFFFFFF)
        val AccentPurple: Color = Color(0xFF7C3AED)
        val AccentPurpleSoft: Color = Color(0xFFF3E8FF)
        val OnAccentPurple: Color = Color(0xFFFFFFFF)
        val OnAccentPurpleSoft: Color = Color(0xFF6D28D9)
        val Success: Color = Color(0xFF16A34A)
        val SuccessSoft: Color = Color(0xFFDCFCE7)
        val OnSuccess: Color = Color(0xFFFFFFFF)
        val OnSuccessSoft: Color = Color(0xFF15803D)
        val Warning: Color = Color(0xFFD97706)
        val WarningSoft: Color = Color(0xFFFEF3C7)
        val OnWarning: Color = Color(0xFFFFFFFF)
        val OnWarningSoft: Color = Color(0xFFB45309)
        val Danger: Color = Color(0xFFDC2626)
        val DangerSoft: Color = Color(0xFFFEE2E2)
        val OnDanger: Color = Color(0xFFFFFFFF)
        val OnDangerSoft: Color = Color(0xFFB91C1C)
        val Info: Color = Color(0xFF0284C7)
        val InfoSoft: Color = Color(0xFFE0F2FE)
        val OnInfoSoft: Color = Color(0xFF0369A1)
        val NavBarBg: Color = Color(0xFFFFFFFF)
        val NavBarBorder: Color = Color(0xFFD8E2E8)
        val NavActiveIndicator: Color = Color(0xFFE6F5F4)
        val NavActiveIcon: Color = Color(0xFF0F6D72)
        val NavInactiveIcon: Color = Color(0xFF64748B)
        val InputBg: Color = Color(0xFFFFFFFF)
        val InputBorder: Color = Color(0xFFCBD5E1)
        val InputFocusBorder: Color = Color(0xFF249BA0)
        val ChipBg: Color = Color(0xFFFFFFFF)
        val ChipBorder: Color = Color(0xFFCBD5E1)
        val ChipText: Color = Color(0xFF334155)
        val ChipSelectedBg: Color = Color(0xFF0F6D72)
        val ChipSelectedText: Color = Color(0xFFFFFFFF)
        val ChatBubbleMineBg: Color = Color(0xFF0F6D72)
        val ChatBubbleMineText: Color = Color(0xFFFFFFFF)
        val ChatBubblePeerBg: Color = Color(0xFFFFFFFF)
        val ChatBubblePeerText: Color = Color(0xFF111827)
        val QrQuietZoneBg: Color = Color(0xFFFFFFFF)
        val QrInk: Color = Color(0xFF111827)
        val HeroGradientStart: Color = Color(0xFF0F6D72)
        val HeroGradientMid: Color = Color(0xFF249BA0)
        val HeroGradientEnd: Color = Color(0xFF16B39A)
        val Scrim: Color = Color(0x990F161D)

        val heroGradientColors: List<Color> = listOf(
            HeroGradientStart,
            HeroGradientMid,
            HeroGradientEnd,
        )

        val heroGradient: Brush = Brush.linearGradient(heroGradientColors)

        fun toColorTokens(): SiriusColorTokens = SiriusColorTokens(
            canvas = Canvas,
            surface = Surface,
            surfaceElevated = SurfaceElevated,
            surfaceMuted = SurfaceMuted,
            card = Card,
            cardHover = CardHover,
            border = Border,
            borderStrong = BorderStrong,
            divider = Divider,
            ink = Ink,
            inkSecondary = InkSecondary,
            muted = Muted,
            placeholder = Placeholder,
            primary = Primary,
            primaryDark = PrimaryDark,
            primaryDeep = PrimaryDeep,
            primarySoft = PrimarySoft,
            primarySoftStrong = PrimarySoftStrong,
            onPrimary = OnPrimary,
            onPrimarySoft = OnPrimarySoft,
            ctaBg = CtaBg,
            ctaText = CtaText,
            accentPurple = AccentPurple,
            accentPurpleSoft = AccentPurpleSoft,
            onAccentPurple = OnAccentPurple,
            onAccentPurpleSoft = OnAccentPurpleSoft,
            success = Success,
            successSoft = SuccessSoft,
            onSuccess = OnSuccess,
            onSuccessSoft = OnSuccessSoft,
            warning = Warning,
            warningSoft = WarningSoft,
            onWarning = OnWarning,
            onWarningSoft = OnWarningSoft,
            danger = Danger,
            dangerSoft = DangerSoft,
            onDanger = OnDanger,
            onDangerSoft = OnDangerSoft,
            info = Info,
            infoSoft = InfoSoft,
            onInfoSoft = OnInfoSoft,
            navBarBg = NavBarBg,
            navBarBorder = NavBarBorder,
            navActiveIndicator = NavActiveIndicator,
            navActiveIcon = NavActiveIcon,
            navInactiveIcon = NavInactiveIcon,
            inputBg = InputBg,
            inputBorder = InputBorder,
            inputFocusBorder = InputFocusBorder,
            chipBg = ChipBg,
            chipBorder = ChipBorder,
            chipText = ChipText,
            chipSelectedBg = ChipSelectedBg,
            chipSelectedText = ChipSelectedText,
            chatBubbleMineBg = ChatBubbleMineBg,
            chatBubbleMineText = ChatBubbleMineText,
            chatBubblePeerBg = ChatBubblePeerBg,
            chatBubblePeerText = ChatBubblePeerText,
            qrQuietZoneBg = QrQuietZoneBg,
            qrInk = QrInk,
            heroGradientStart = HeroGradientStart,
            heroGradientMid = HeroGradientMid,
            heroGradientEnd = HeroGradientEnd,
            scrim = Scrim,
        )
    }

    object Dark {
        val Canvas: Color = Color(0xFF0F161D)
        val Surface: Color = Color(0xFF17222D)
        val SurfaceElevated: Color = Color(0xFF1F2E3D)
        val SurfaceMuted: Color = Color(0xFF131C25)
        val Card: Color = Color(0xFF17222D)
        val CardHover: Color = Color(0xFF1E2C3A)
        val Border: Color = Color(0xFF263545)
        val BorderStrong: Color = Color(0xFF384E64)
        val Divider: Color = Color(0xFF22303F)
        val Ink: Color = Color(0xFFF1F5F9)
        val InkSecondary: Color = Color(0xFFCBD5E1)
        val Muted: Color = Color(0xFF94A3B8)
        val Placeholder: Color = Color(0xFF64748B)
        val Primary: Color = Color(0xFF2EC4C9)
        val PrimaryDark: Color = Color(0xFF249BA0)
        val PrimaryDeep: Color = Color(0xFF0F6D72)
        val PrimarySoft: Color = Color(0xFF13363B)
        val PrimarySoftStrong: Color = Color(0xFF1B4B52)
        val OnPrimary: Color = Color(0xFF08161A)
        val OnPrimarySoft: Color = Color(0xFF7DE2E5)
        val CtaBg: Color = Color(0xFF249BA0)
        val CtaText: Color = Color(0xFFFFFFFF)
        val AccentPurple: Color = Color(0xFFA78BFA)
        val AccentPurpleSoft: Color = Color(0xFF2E1F4D)
        val OnAccentPurple: Color = Color(0xFF0F161D)
        val OnAccentPurpleSoft: Color = Color(0xFFDDD6FE)
        val Success: Color = Color(0xFF22C55E)
        val SuccessSoft: Color = Color(0xFF143322)
        val OnSuccess: Color = Color(0xFF052E16)
        val OnSuccessSoft: Color = Color(0xFF86EFAC)
        val Warning: Color = Color(0xFFF59E0B)
        val WarningSoft: Color = Color(0xFF382810)
        val OnWarning: Color = Color(0xFF1C1304)
        val OnWarningSoft: Color = Color(0xFFFCD34D)
        val Danger: Color = Color(0xFFEF4444)
        val DangerSoft: Color = Color(0xFF3B181B)
        val OnDanger: Color = Color(0xFFFFFFFF)
        val OnDangerSoft: Color = Color(0xFFFCA5A5)
        val Info: Color = Color(0xFF38BDF8)
        val InfoSoft: Color = Color(0xFF122D3D)
        val OnInfoSoft: Color = Color(0xFF7DD3FC)
        val NavBarBg: Color = Color(0xFF17222D)
        val NavBarBorder: Color = Color(0xFF263545)
        val NavActiveIndicator: Color = Color(0xFF13363B)
        val NavActiveIcon: Color = Color(0xFF2EC4C9)
        val NavInactiveIcon: Color = Color(0xFF94A3B8)
        val InputBg: Color = Color(0xFF131C25)
        val InputBorder: Color = Color(0xFF334659)
        val InputFocusBorder: Color = Color(0xFF2EC4C9)
        val ChipBg: Color = Color(0xFF17222D)
        val ChipBorder: Color = Color(0xFF334659)
        val ChipText: Color = Color(0xFFCBD5E1)
        val ChipSelectedBg: Color = Color(0xFF249BA0)
        val ChipSelectedText: Color = Color(0xFFFFFFFF)
        val ChatBubbleMineBg: Color = Color(0xFF0F6D72)
        val ChatBubbleMineText: Color = Color(0xFFFFFFFF)
        val ChatBubblePeerBg: Color = Color(0xFF1F2E3D)
        val ChatBubblePeerText: Color = Color(0xFFF1F5F9)
        val QrQuietZoneBg: Color = Color(0xFFFFFFFF)
        val QrInk: Color = Color(0xFF111827)
        val HeroGradientStart: Color = Color(0xFF0A4A4E)
        val HeroGradientMid: Color = Color(0xFF17767B)
        val HeroGradientEnd: Color = Color(0xFF117A6A)
        val Scrim: Color = Color(0xCC050A0F)

        val heroGradientColors: List<Color> = listOf(
            HeroGradientStart,
            HeroGradientMid,
            HeroGradientEnd,
        )

        val heroGradient: Brush = Brush.linearGradient(heroGradientColors)

        fun toColorTokens(): SiriusColorTokens = SiriusColorTokens(
            canvas = Canvas,
            surface = Surface,
            surfaceElevated = SurfaceElevated,
            surfaceMuted = SurfaceMuted,
            card = Card,
            cardHover = CardHover,
            border = Border,
            borderStrong = BorderStrong,
            divider = Divider,
            ink = Ink,
            inkSecondary = InkSecondary,
            muted = Muted,
            placeholder = Placeholder,
            primary = Primary,
            primaryDark = PrimaryDark,
            primaryDeep = PrimaryDeep,
            primarySoft = PrimarySoft,
            primarySoftStrong = PrimarySoftStrong,
            onPrimary = OnPrimary,
            onPrimarySoft = OnPrimarySoft,
            ctaBg = CtaBg,
            ctaText = CtaText,
            accentPurple = AccentPurple,
            accentPurpleSoft = AccentPurpleSoft,
            onAccentPurple = OnAccentPurple,
            onAccentPurpleSoft = OnAccentPurpleSoft,
            success = Success,
            successSoft = SuccessSoft,
            onSuccess = OnSuccess,
            onSuccessSoft = OnSuccessSoft,
            warning = Warning,
            warningSoft = WarningSoft,
            onWarning = OnWarning,
            onWarningSoft = OnWarningSoft,
            danger = Danger,
            dangerSoft = DangerSoft,
            onDanger = OnDanger,
            onDangerSoft = OnDangerSoft,
            info = Info,
            infoSoft = InfoSoft,
            onInfoSoft = OnInfoSoft,
            navBarBg = NavBarBg,
            navBarBorder = NavBarBorder,
            navActiveIndicator = NavActiveIndicator,
            navActiveIcon = NavActiveIcon,
            navInactiveIcon = NavInactiveIcon,
            inputBg = InputBg,
            inputBorder = InputBorder,
            inputFocusBorder = InputFocusBorder,
            chipBg = ChipBg,
            chipBorder = ChipBorder,
            chipText = ChipText,
            chipSelectedBg = ChipSelectedBg,
            chipSelectedText = ChipSelectedText,
            chatBubbleMineBg = ChatBubbleMineBg,
            chatBubbleMineText = ChatBubbleMineText,
            chatBubblePeerBg = ChatBubblePeerBg,
            chatBubblePeerText = ChatBubblePeerText,
            qrQuietZoneBg = QrQuietZoneBg,
            qrInk = QrInk,
            heroGradientStart = HeroGradientStart,
            heroGradientMid = HeroGradientMid,
            heroGradientEnd = HeroGradientEnd,
            scrim = Scrim,
        )
    }

    val LightColorTokens: SiriusColorTokens = Light.toColorTokens()
    val DarkColorTokens: SiriusColorTokens = Dark.toColorTokens()

    object Typography {
        const val FontFamily: String = "Montserrat"
        const val TabularNums: Boolean = true

        object Weights {
            const val Regular: Int = 400
            const val Medium: Int = 500
            const val SemiBold: Int = 600
            const val Bold: Int = 700
            const val ExtraBold: Int = 800
        }

        object DisplayLarge {
            val Size: TextUnit = 44.sp
            val LineHeight: TextUnit = 46.sp
            const val Weight: Int = 800
            val LetterSpacing: TextUnit = (-1.2f).sp
        }
        object DisplayHero {
            val Size: TextUnit = 30.sp
            val LineHeight: TextUnit = 34.sp
            const val Weight: Int = 800
            val LetterSpacing: TextUnit = (-0.8f).sp
        }
        object HeadlineLarge {
            val Size: TextUnit = 26.sp
            val LineHeight: TextUnit = 31.sp
            const val Weight: Int = 700
            val LetterSpacing: TextUnit = (-0.6f).sp
        }
        object ScreenTitle {
            val Size: TextUnit = 22.sp
            val LineHeight: TextUnit = 28.sp
            const val Weight: Int = 700
            val LetterSpacing: TextUnit = (-0.4f).sp
        }
        object SectionTitle {
            val Size: TextUnit = 17.sp
            val LineHeight: TextUnit = 22.sp
            const val Weight: Int = 700
            val LetterSpacing: TextUnit = (-0.2f).sp
        }
        object CardTitle {
            val Size: TextUnit = 15.sp
            val LineHeight: TextUnit = 20.sp
            const val Weight: Int = 600
            val LetterSpacing: TextUnit = (-0.1f).sp
        }
        object BodyLarge {
            val Size: TextUnit = 15.sp
            val LineHeight: TextUnit = 22.sp
            const val Weight: Int = 400
            val LetterSpacing: TextUnit = 0.sp
        }
        object Body {
            val Size: TextUnit = 14.sp
            val LineHeight: TextUnit = 20.sp
            const val Weight: Int = 400
            val LetterSpacing: TextUnit = 0.sp
        }
        object BodySmall {
            val Size: TextUnit = 12.sp
            val LineHeight: TextUnit = 17.sp
            const val Weight: Int = 400
            val LetterSpacing: TextUnit = 0.sp
        }
        object LabelAction {
            val Size: TextUnit = 14.sp
            val LineHeight: TextUnit = 18.sp
            const val Weight: Int = 600
            val LetterSpacing: TextUnit = 0.sp
        }
        object Meta {
            val Size: TextUnit = 12.sp
            val LineHeight: TextUnit = 16.sp
            const val Weight: Int = 500
            val LetterSpacing: TextUnit = 0.sp
        }
        object Micro {
            val Size: TextUnit = 10.5f.sp
            val LineHeight: TextUnit = 14.sp
            const val Weight: Int = 600
            val LetterSpacing: TextUnit = 0.2f.sp
        }
    }

    object Spacing {
        val Xxs: Dp = 2.dp
        val Xs: Dp = 4.dp
        val Tiny: Dp = 5.dp
        val Sm: Dp = 8.dp
        val Md: Dp = 12.dp
        val CardPadding: Dp = 14.dp
        val CompactScreen: Dp = 14.dp
        val Lg: Dp = 16.dp
        val Screen: Dp = 16.dp
        val Section: Dp = 20.dp
        val Xl: Dp = 24.dp
        val Xxl: Dp = 32.dp
        val Xxxl: Dp = 48.dp
        val TouchTargetMin: Dp = 44.dp
        val CtaHeight: Dp = 48.dp
        val HeaderHeight: Dp = 56.dp
        val TabBarHeight: Dp = 64.dp
        val HubMinCellWidth: Dp = 110.dp
        val HubGap: Dp = 8.dp
        val QrQuietZone: Dp = 16.dp
    }

    object Radii {
        val None: Dp = 0.dp
        val Xs: Dp = 4.dp
        val Sm: Dp = 8.dp
        val Md: Dp = 12.dp
        val Lg: Dp = 16.dp
        val Sheet: Dp = 20.dp
        val Pill: Dp = 999.dp
    }

    object Elevation {
        val None: Dp = 0.dp
        val Card: Dp = 1.dp
        val HeaderScroll: Dp = 3.dp
        val Floating: Dp = 4.dp
        val Modal: Dp = 8.dp
    }

    object Motion {
        const val PressScale: Float = 0.985f
        const val PressMs: Int = 80
        const val HeaderShadowMs: Int = 150
        const val TabCrossfadeMs: Int = 180
        const val ScreenTransitionMs: Int = 280
        const val SplashMinMs: Int = 450
        const val SplashFadeMs: Int = 300
        const val UndoSnackbarMs: Int = 5000
    }

    object Badges {
        object UnreadDot {
            val Size: Dp = 10.dp
            val BorderWidth: Dp = 1.5f.dp
            val Radius: Dp = 999.dp
            val LightBg: Color = Color(0xFFDC2626)
            val LightText: Color = Color(0xFFFFFFFF)
            val DarkBg: Color = Color(0xFFEF4444)
            val DarkText: Color = Color(0xFFFFFFFF)
        }
        object UnreadCounter {
            val MinWidth: Dp = 18.dp
            val Height: Dp = 18.dp
            val Radius: Dp = 999.dp
            val LightBg: Color = Color(0xFFDC2626)
            val LightText: Color = Color(0xFFFFFFFF)
            val DarkBg: Color = Color(0xFFEF4444)
            val DarkText: Color = Color(0xFFFFFFFF)
        }
        object LiveSession {
            val Height: Dp = 20.dp
            val Radius: Dp = 999.dp
            val LightBg: Color = Color(0xFFDC2626)
            val LightText: Color = Color(0xFFFFFFFF)
            val DarkBg: Color = Color(0xFFEF4444)
            val DarkText: Color = Color(0xFFFFFFFF)
        }
        object PresenceOnline {
            val Size: Dp = 12.dp
            val BorderWidth: Dp = 2.dp
            val Radius: Dp = 999.dp
            val LightBg: Color = Color(0xFF16A34A)
            val LightText: Color = Color(0xFFFFFFFF)
            val DarkBg: Color = Color(0xFF22C55E)
            val DarkText: Color = Color(0xFF052E16)
        }
        object MatchMutual {
            val Height: Dp = 24.dp
            val Radius: Dp = 999.dp
            val LightBg: Color = Color(0xFFE6F5F4)
            val LightText: Color = Color(0xFF0F6D72)
            val DarkBg: Color = Color(0xFF13363B)
            val DarkText: Color = Color(0xFF7DE2E5)
        }
        object ExploreSerendipity {
            val Height: Dp = 24.dp
            val Radius: Dp = 999.dp
            val LightBg: Color = Color(0xFFF3E8FF)
            val LightText: Color = Color(0xFF7C3AED)
            val DarkBg: Color = Color(0xFF2E1F4D)
            val DarkText: Color = Color(0xFFC4B5FD)
        }
        object NonConfidentialTriage {
            val Height: Dp = 24.dp
            val Radius: Dp = 999.dp
            val LightBg: Color = Color(0xFFE0F2FE)
            val LightText: Color = Color(0xFF0369A1)
            val DarkBg: Color = Color(0xFF122D3D)
            val DarkText: Color = Color(0xFF7DD3FC)
        }
        object StatusConfirmed {
            val Height: Dp = 24.dp
            val Radius: Dp = 999.dp
            val LightBg: Color = Color(0xFFDCFCE7)
            val LightText: Color = Color(0xFF15803D)
            val DarkBg: Color = Color(0xFF143322)
            val DarkText: Color = Color(0xFF86EFAC)
        }
        object StatusPending {
            val Height: Dp = 24.dp
            val Radius: Dp = 999.dp
            val LightBg: Color = Color(0xFFFEF3C7)
            val LightText: Color = Color(0xFFB45309)
            val DarkBg: Color = Color(0xFF382810)
            val DarkText: Color = Color(0xFFFCD34D)
        }
        object StatusDeclined {
            val Height: Dp = 24.dp
            val Radius: Dp = 999.dp
            val LightBg: Color = Color(0xFFFEE2E2)
            val LightText: Color = Color(0xFFB91C1C)
            val DarkBg: Color = Color(0xFF3B181B)
            val DarkText: Color = Color(0xFFFCA5A5)
        }
        object MenuHubTile {
            val MinCellWidth: Dp = 110.dp
            const val MinColumns: Int = 2
            const val MaxColumns: Int = 5
            val Gap: Dp = 8.dp
            val IconContainer: Dp = 44.dp
            val Radius: Dp = 12.dp
            val BadgeOffset: Dp = 6.dp
            val LightBg: Color = Color(0xFFFFFFFF)
            val LightText: Color = Color(0xFF111827)
            val DarkBg: Color = Color(0xFF17222D)
            val DarkText: Color = Color(0xFFF1F5F9)
        }
        object VenueCapacity {
            val FreeLight: Color = Color(0xFF16A34A)
            val FreeDark: Color = Color(0xFF22C55E)
            val FillingLight: Color = Color(0xFFD97706)
            val FillingDark: Color = Color(0xFFF59E0B)
            val FullLight: Color = Color(0xFFDC2626)
            val FullDark: Color = Color(0xFFEF4444)
        }
    }
}
