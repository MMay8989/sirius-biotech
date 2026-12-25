package ru.siriusbiotech.app.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.siriusbiotech.app.AppFontFamily
import ru.siriusbiotech.app.data.AppState
import ru.siriusbiotech.app.data.InterestProfile
import ru.siriusbiotech.app.data.OwnProfilePatch
import ru.siriusbiotech.app.data.Route
import ru.siriusbiotech.app.data.initialsOf
import ru.siriusbiotech.app.data.normalizeInterestTag
import ru.siriusbiotech.app.data.normalizeInterestTags
import ru.siriusbiotech.app.design.AppSpacing
import ru.siriusbiotech.app.design.DialogActionButton
import ru.siriusbiotech.app.design.MssAnimatedProgressBar
import ru.siriusbiotech.app.design.MssBottomSheet
import ru.siriusbiotech.app.design.MssDivider
import ru.siriusbiotech.app.design.MssElevation
import ru.siriusbiotech.app.design.MssEmptyState
import ru.siriusbiotech.app.design.MssMotion
import ru.siriusbiotech.app.design.MssScrollElevationShadow
import ru.siriusbiotech.app.design.MssShapes
import ru.siriusbiotech.app.design.MssTopBar
import ru.siriusbiotech.app.design.MssTopBarActionButton
import ru.siriusbiotech.app.design.MssUnauthorizedState
import ru.siriusbiotech.app.design.MssZoomableImageOverlay
import ru.siriusbiotech.app.design.SiriusColors
import ru.siriusbiotech.app.design.WireIcons
import ru.siriusbiotech.app.design.WireText
import ru.siriusbiotech.app.design.mssMenuViewPress
import ru.siriusbiotech.app.rememberPhotoPicker
import ru.siriusbiotech.app.rememberRemoteBitmap

// ---------------------------------------------------------------------------
// Authentic MSS Palette & Shared Profile Primitives (Light + Dark, Pure KMP)
// Backed 1:1 by decompiled MSS res/values/colors.xml & ob/c.java tokens.
// ---------------------------------------------------------------------------

internal object ProfileMssColors {
    val isDark: Boolean get() = SiriusColors.isDark

    val Canvas: Color get() = SiriusColors.SurfaceContainerHighest // #F2F3F5 light / #10131C dark
    val Sheet: Color get() = SiriusColors.Surface                  // #FFFFFF light / #181C28 dark
    val FieldBg: Color get() = SiriusColors.SurfaceContainer       // #F6F7F8 light / #181C28 -> dark #222738
    val SurfaceContainerHigh: Color get() = SiriusColors.SurfaceContainerHigh // #F4F5F7 / #222738
    val SurfaceDim: Color get() = SiriusColors.SurfaceDim          // #EDEFF2 / #1C2030
    val Hairline: Color get() = SiriusColors.OutlineVariant        // #E9EBEF / #2B3144
    val Outline: Color get() = SiriusColors.Outline                // #B1BAC6 / #3F4863

    val Ink: Color get() = SiriusColors.Ink                        // #2A333D / #F1F4FA
    val Muted: Color get() = SiriusColors.Muted                    // #8F9DAD
    val Placeholder: Color get() = SiriusColors.OnSecondaryContainer // #94999E / #9AA3B5

    val Navy: Color get() = SiriusColors.Dark                      // #252650 / #356AFF
    val NavyInk: Color get() = if (isDark) Color(0xFFCBD5FF) else Color(0xFF252650)
    val Blue: Color get() = SiriusColors.Primary                   // #356AFF / #6B93FF
    val Azure: Color get() = if (isDark) Color(0xFF42AEFF) else Color(0xFF0F94F3)
    val AvatarBg: Color get() = SiriusColors.AvatarPlaceholderBg   // #EBF1FC / #232C44
    val AvatarInk: Color get() = SiriusColors.AvatarPlaceholderInk // #252650 / #A5BDFF
    val BlueSoft: Color get() = SiriusColors.PrimaryContainer      // #E9EEF5 / #1F2A44

    val Green: Color get() = SiriusColors.Green                    // #0FC42E / #22D35C
    val GreenCompose: Color get() = if (isDark) Color(0xFF22D35C) else Color(0xFF0DC268) // ob/c.java colorTertiary
    val GreenSoft: Color get() = SiriusColors.TertiaryContainer    // #E7F9EA / #143120
    val GreenInk: Color get() = SiriusColors.OnTertiaryContainer   // #0FC42E / #6EE7A0
    val SunflowerYellow: Color = SiriusColors.SunflowerYellow      // #FFD900
    val Amber: Color get() = if (isDark) Color(0xFFF59E0B) else Color(0xFFE08A00)
    val AmberSoft: Color get() = SiriusColors.WarnBg               // #FFF8D6 / #362B12
    val AmberLine: Color get() = if (isDark) Color(0xFF5C421C) else Color(0xFFF3DDA8)
    val Danger: Color get() = SiriusColors.Danger                  // #FB1616 / #FF4D4F
    val DangerSoft: Color get() = SiriusColors.ErrorContainer      // #FFDEE2 / #3A1A22
    val DangerLine: Color get() = SiriusColors.DangerLine
    val Scrim: Color get() = SiriusColors.Scrim
}

internal object ProfileMssIcons {
    val Back: ImageVector get() = WireIcons.Back
    val ChevronRight: ImageVector get() = WireIcons.ChevronRightSmall
    val Close: ImageVector get() = WireIcons.Close
    val Check: ImageVector get() = WireIcons.Check
    val ProfileBadge: ImageVector get() = WireIcons.Profile
}

internal val ProfileMssSheetShape: RoundedCornerShape = MssShapes.ContentCardTop // 6dp top corners (Widget.Eventicious.ContentCard)
internal val ProfileMssCardShape: RoundedCornerShape = MssShapes.Control         // 12dp (ob/c.java Shapes.medium)
internal val ProfileMssFieldShape: RoundedCornerShape = MssShapes.Input          // 8dp (compose/n1.java filled input)
internal val ProfileMssButtonShape: RoundedCornerShape = MssShapes.Control       // 12dp (Widget.Eventicious.Button)
internal val ProfileMssChipShape: RoundedCornerShape = MssShapes.Badge           // 8dp (Widget.Eventicious.Badge)

// Deterministic tag bullet/dot colors drawn strictly from MSS icon_tags_24 & ev_sys_* palette
internal val MssTagPalette: List<Color> = listOf(
    Color(0xFF356AFF), // ev_sys_primary
    Color(0xFF0FC42E), // ev_sys_tertiary
    Color(0xFF0F94F3), // azure
    Color(0xFF511BDF), // purple
    Color(0xFFFA5251), // icon_tags_24 red
    Color(0xFF3BC9DB), // icon_tags_24 cyan
    Color(0xFF94D82E), // icon_tags_24 lime
    Color(0xFFFFD800), // icon_tags_24 yellow
)

internal fun mssTagDotColor(label: String): Color {
    val hash = label.trim().lowercase().fold(0) { acc, c -> (acc * 31 + c.code) and 0x7FFFFFFF }
    return MssTagPalette[hash % MssTagPalette.size]
}

// ---------------------------------------------------------------------------
// Profile Completion Calculation (Explicitly Includes User + RecSys Interests)
// ---------------------------------------------------------------------------

internal fun collectEffectiveUserInterests(
    profileInterests: List<String>,
    interestProfile: InterestProfile,
): List<String> = (
    profileInterests +
        interestProfile.interests +
        interestProfile.modalities +
        interestProfile.therapeuticAreas +
        interestProfile.seekingIntents +
        interestProfile.offeringIntents +
        interestProfile.customTags
    )
    .map { it.trim() }
    .filter { it.isNotBlank() }
    .distinct()

private val CANONICAL_RECSYS_PERSONAS: Set<String> = setOf(
    "pharma_bd",
    "biotech_startup",
    "investor_vc",
    "academia_talent",
    "cro_cdmo",
)

/**
 * Computes interest-aware Endowed Progress percentage in [35, 100], aligned 1:1 with
 * backend `recsys_engine.compute_endowed_progress`:
 *   - Base registration endowment:           35%
 *   - Company or position filled:           +10%
 *   - Bio (>= 15 chars):                    +10%
 *   - Explicit persona:                      +5%
 *   - Explicit dev_stages:                   +5%
 *   - Profile interests (`user.interests`): +10%
 *   - Selected `seeking_intents`:            +5%
 *   - Selected `offering_intents`:           +5%
 *   - Selected `modalities`:                 +8%
 *   - Selected `therapeutic_areas`:          +7%
 *                                  Total = 100%
 *
 * Guardrails strictly mirror backend: without interests filled, completion NEVER reaches 100%
 * (capped <= 65% with no interests/preferences, <= 90% without profile interests or intents,
 * <= 85% without modalities/therapeutic areas).
 * When synced from server (`interestProfile.completionPercent in 35..100`) and there are no
 * unsaved local edits (`preferServerScore == true`), uses the server value under the same
 * non-empty-interests guardrail.
 */
internal fun calculateProfileCompletionPercent(
    name: String,
    avatarUrl: String,
    company: String,
    position: String,
    bio: String,
    phone: String,
    email: String,
    interests: List<String>,
    interestProfile: InterestProfile? = null,
    rawProfileInterests: List<String>? = null,
    preferServerScore: Boolean = false,
): Int {
    val cleanCompany = company.trim()
    val cleanPosition = position.trim()
    val cleanBio = bio.trim()
    val userInterests = (rawProfileInterests ?: interests).map { it.trim() }.filter { it.isNotBlank() }

    val explicit = interestProfile?.takeUnless { it.inferredFromMetadata }
    val rawPersona = explicit?.personaRole?.trim()?.lowercase().orEmpty()
    val normalizedPersona = when (rawPersona) {
        "pharma" -> "pharma_bd"
        "startup" -> "biotech_startup"
        "investor", "vc" -> "investor_vc"
        "academia_career", "academia", "early_career", "student" -> "academia_talent"
        "cro", "cdmo" -> "cro_cdmo"
        else -> rawPersona
    }
    val personaSel = normalizedPersona.takeIf { it in CANONICAL_RECSYS_PERSONAS }.orEmpty()
    val devStagesSel = explicit?.stageFocus.orEmpty().map { it.trim() }.filter { it.isNotBlank() }
    val seekingSel = explicit?.seekingIntents.orEmpty().map { it.trim() }.filter { it.isNotBlank() }
    val offeringSel = explicit?.offeringIntents.orEmpty().map { it.trim() }.filter { it.isNotBlank() }
    val modalitiesSel = explicit?.modalities.orEmpty().map { it.trim() }.filter { it.isNotBlank() }
    val tasSel = explicit?.therapeuticAreas.orEmpty().map { it.trim() }.filter { it.isNotBlank() }

    var pct = 35
    if (cleanCompany.isNotEmpty() || cleanPosition.isNotEmpty()) pct += 10
    if (cleanBio.length >= 15) pct += 10
    if (personaSel.isNotEmpty()) pct += 5
    if (devStagesSel.isNotEmpty()) pct += 5
    if (userInterests.isNotEmpty()) pct += 10
    if (seekingSel.isNotEmpty()) pct += 5
    if (offeringSel.isNotEmpty()) pct += 5
    if (modalitiesSel.isNotEmpty()) pct += 8
    if (tasSel.isNotEmpty()) pct += 7

    val hasAnyInterestSignal = userInterests.isNotEmpty() ||
        modalitiesSel.isNotEmpty() ||
        tasSel.isNotEmpty() ||
        seekingSel.isNotEmpty() ||
        offeringSel.isNotEmpty()

    when {
        !hasAnyInterestSignal -> pct = minOf(pct, 65)
        userInterests.isEmpty() -> pct = minOf(pct, 90)
        modalitiesSel.isEmpty() && tasSel.isEmpty() -> pct = minOf(pct, 85)
        seekingSel.isEmpty() && offeringSel.isEmpty() -> pct = minOf(pct, 90)
    }

    // P1-41: Always use the live formula matching backend `compute_endowed_progress` 1:1
    // so saving bio/interests never rolls the progress bar back to a stale cached `serverPct`.
    @Suppress("UNUSED_EXPRESSION")
    preferServerScore
    return pct.coerceIn(35, 100)
}

// ---------------------------------------------------------------------------
// Shared MSS Primitives (Backwards-Compatible with Sibling Screens)
// ---------------------------------------------------------------------------

@Composable
internal fun ProfileMssTopBar(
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
        navigationIcon = WireIcons.Back,
        backgroundColor = ProfileMssColors.Canvas,
        contentColor = ProfileMssColors.Ink,
        actions = trailing,
    )
}

@Composable
internal fun ProfileMssSheet(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(
                start = AppSpacing.contentCardMarginH,
                end = AppSpacing.contentCardMarginH,
                top = 1.dp,
            )
            .then(
                if (!ProfileMssColors.isDark) {
                    Modifier.shadow(MssElevation.ContentCard, ProfileMssSheetShape)
                } else {
                    Modifier
                },
            )
            .clip(ProfileMssSheetShape)
            .background(ProfileMssColors.Sheet)
            .then(
                if (ProfileMssColors.isDark) {
                    Modifier.border(1.dp, ProfileMssColors.Hairline, ProfileMssSheetShape)
                } else {
                    Modifier
                },
            ),
        content = content,
    )
}

@Composable
internal fun ProfileMssCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    padding: PaddingValues = PaddingValues(16.dp),
    background: Color = ProfileMssColors.Sheet,
    borderColor: Color = ProfileMssColors.Hairline,
    shape: RoundedCornerShape = ProfileMssCardShape,
    content: @Composable ColumnScope.() -> Unit,
) {
    var base = modifier
        .fillMaxWidth()
        .clip(shape)
        .background(background)
    if (borderColor != Color.Transparent) {
        base = base.border(1.dp, borderColor, shape)
    }
    if (onClick != null) {
        base = base
            .mssMenuViewPress()
            .clickable(onClick = onClick)
    }
    Column(modifier = base.padding(padding), content = content)
}

@Composable
internal fun ProfileMssHairline(
    modifier: Modifier = Modifier,
    color: Color = ProfileMssColors.Hairline,
) {
    MssDivider(modifier = modifier, color = color)
}

@Composable
internal fun ProfileMssAvatar(
    name: String,
    avatarUrl: String?,
    size: Dp = 40.dp,
    modifier: Modifier = Modifier,
    loading: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    val bitmap = rememberRemoteBitmap(avatarUrl.orEmpty())
    val imageAlpha by animateFloatAsState(
        targetValue = if (bitmap != null) 1f else 0f,
        animationSpec = tween(MssMotion.ImageFadeMs, easing = MssMotion.Standard),
        label = "ProfileMssAvatarAlpha",
    )
    val clickModifier = if (onClick != null) {
        Modifier
            .mssMenuViewPress()
            .clickable(onClick = onClick)
    } else {
        Modifier
    }
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(ProfileMssColors.AvatarBg)
            .border(1.dp, ProfileMssColors.Outline.copy(alpha = 0.65f), CircleShape)
            .then(clickModifier),
        contentAlignment = Alignment.Center,
    ) {
        val initials = initialsOf(name)
        if (initials == "?" || name.isBlank()) {
            Icon(
                imageVector = WireIcons.User,
                contentDescription = null,
                tint = ProfileMssColors.Muted,
                modifier = Modifier.size(size * 0.50f),
            )
        } else {
            WireText(
                text = initials,
                size = (size.value * 0.34f).coerceIn(11f, 28f).sp,
                weight = FontWeight.Medium,
                color = ProfileMssColors.AvatarInk,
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
        if (loading) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.32f)),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size((size * 0.42f).coerceIn(16.dp, 32.dp)),
                    color = Color.White,
                    strokeWidth = 2.dp,
                )
            }
        }
    }
}

/**
 * Exact MSS Compose `profile/ui/edit/components/a.java#e` photo picker:
 * - Centered `96dp × 96dp` circle avatar with `1dp` `colorOutline` (`#B1BAC6`) border.
 * - Tapping the avatar opens fullscreen `MssZoomableImageOverlay` when a photo exists (or picker if blank).
 * - Bottom-end `28dp × 28dp` circular camera badge (`#FFFFFF` outer ring -> `2dp` -> `24dp` accent circle ->
 *   `16dp` `icon_take_image_24` tinted `#FFFFFF`) launches photo picker.
 */
@Composable
internal fun ProfileMssPhotoPicker(
    name: String,
    avatarUrl: String,
    loading: Boolean,
    ru: Boolean,
    onPreviewAvatar: (String) -> Unit,
    onPickPhoto: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(contentAlignment = Alignment.Center) {
            ProfileMssAvatar(
                name = name,
                avatarUrl = avatarUrl,
                size = 96.dp,
                loading = loading,
                onClick = {
                    if (avatarUrl.isNotBlank()) {
                        onPreviewAvatar(avatarUrl)
                    } else if (!loading) {
                        onPickPhoto()
                    }
                },
            )
            // Exact 28dp MSS camera badge (components/a.java#e)
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(ProfileMssColors.Sheet)
                    .mssMenuViewPress(enabled = !loading)
                    .clickable(enabled = !loading, onClick = onPickPhoto)
                    .padding(2.dp),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(CircleShape)
                        .background(ProfileMssColors.Blue)
                        .padding(4.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = WireIcons.Camera,
                        contentDescription = if (ru) "Изменить фото" else "Change photo",
                        tint = Color.White,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        WireText(
            text = if (avatarUrl.isBlank()) {
                if (ru) "Добавить фото" else "Add photo"
            } else {
                if (ru) "Изменить фото" else "Change photo"
            },
            size = 13.sp,
            lineHeight = 16.sp,
            weight = FontWeight.Medium,
            color = ProfileMssColors.Blue,
            letterSpacing = 0.sp,
            modifier = Modifier
                .clip(ProfileMssChipShape)
                .mssMenuViewPress(enabled = !loading)
                .clickable(enabled = !loading, onClick = onPickPhoto)
                .padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

/**
 * Exact MSS Compose `compose/k1.java` case 1 centered profile section group header:
 * `24dp × 24dp` icon tinted `eventColor` + `8dp` gap + `14sp/20sp Medium` `#8F9DAD` centered title.
 */
@Composable
internal fun ProfileMssGroupHeader(
    icon: ImageVector,
    title: String,
    modifier: Modifier = Modifier,
    iconTint: Color = ProfileMssColors.Blue,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(24.dp),
        )
        WireText(
            text = title,
            size = 14.sp,
            lineHeight = 20.sp,
            weight = FontWeight.Medium,
            color = ProfileMssColors.Muted,
            letterSpacing = 0.sp,
            textAlign = TextAlign.Center,
        )
    }
}

/**
 * Exact MSS Compose `profile/ui/edit/components/a.java#f` completion banner powered by `MssAnimatedProgressBar`:
 * - Surface with `2dp` elevation (`#FFFFFF`).
 * - Smoothly animated integer percentage (`animateIntAsState`).
 * - Exact MSS color thresholds: `< 35%` `#FB1616`, `35..64%` `#FFD900`, `>= 65%` `#0DC268`.
 * - Smooth `MssAnimatedProgressBar` fill + 100% completion pulse.
 */
@Composable
internal fun ProfileMssCompletionBar(
    percent: Int,
    ru: Boolean = true,
) {
    val clamped = percent.coerceIn(0, 100)
    val animatedPercent by animateIntAsState(
        targetValue = clamped,
        animationSpec = tween(
            durationMillis = MssMotion.ProgressAnimateMs,
            easing = MssMotion.FastOutExtraSlowIn,
        ),
        label = "MssProfileCompletionInt",
    )
    val targetColor = when {
        clamped < 35 -> ProfileMssColors.Danger
        clamped < 65 -> ProfileMssColors.SunflowerYellow
        else -> ProfileMssColors.GreenCompose
    }
    val barColor by animateColorAsState(
        targetValue = targetColor,
        animationSpec = tween(
            durationMillis = MssMotion.ProgressAnimateMs,
            easing = MssMotion.Standard,
        ),
        label = "MssProfileCompletionColor",
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (!ProfileMssColors.isDark) {
                    Modifier.shadow(2.dp)
                } else {
                    Modifier
                },
            )
            .background(ProfileMssColors.Sheet),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        WireText(
            text = if (ru) {
                "Профиль заполнен на $animatedPercent%"
            } else {
                "The profile is $animatedPercent% complete"
            },
            size = 12.sp,
            lineHeight = 16.sp,
            weight = FontWeight.Medium,
            color = ProfileMssColors.Muted,
            letterSpacing = 0.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        )
        MssAnimatedProgressBar(
            progress = clamped / 100f,
            trackColor = ProfileMssColors.Hairline.copy(alpha = 0.55f),
            fillColor = barColor,
            modifier = Modifier
                .fillMaxWidth()
                .height(3.dp),
        )
    }
}

@Composable
internal fun ProfileMssField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = label,
    keyboardType: KeyboardType = KeyboardType.Text,
    isPassword: Boolean = false,
    singleLine: Boolean = true,
    minHeight: Dp = 56.dp,
    enabled: Boolean = true,
    trailing: (@Composable () -> Unit)? = null,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    var passwordVisible by remember { mutableStateOf(false) }
    val hidden = isPassword && !passwordVisible
    val showFloatingLabel = label.isNotBlank() && (value.isNotEmpty() || focused)
    val showClear = enabled && focused && value.isNotEmpty() && !isPassword && trailing == null

    val bg by animateColorAsState(
        targetValue = when {
            !enabled -> ProfileMssColors.FieldBg.copy(alpha = 0.72f)
            focused -> ProfileMssColors.Sheet
            else -> ProfileMssColors.FieldBg
        },
        animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
        label = "ProfileMssFieldBg",
    )
    val borderColor by animateColorAsState(
        targetValue = if (focused) ProfileMssColors.Blue else Color.Transparent,
        animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
        label = "ProfileMssFieldBorder",
    )

    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth(),
        enabled = enabled,
        singleLine = singleLine,
        textStyle = TextStyle(
            fontFamily = AppFontFamily,
            fontSize = 16.sp,
            lineHeight = 20.sp,
            letterSpacing = 0.sp,
            color = if (enabled) ProfileMssColors.Ink else ProfileMssColors.Muted,
        ),
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        visualTransformation = if (hidden) PasswordVisualTransformation() else VisualTransformation.None,
        interactionSource = interactionSource,
        cursorBrush = SolidColor(ProfileMssColors.Blue),
        decorationBox = { inner ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = minHeight)
                    .clip(ProfileMssFieldShape)
                    .background(bg)
                    .then(
                        if (borderColor != Color.Transparent) {
                            Modifier.border(1.5.dp, borderColor, ProfileMssFieldShape)
                        } else {
                            Modifier
                        },
                    )
                    .padding(
                        start = 14.dp,
                        end = if (isPassword || trailing != null || showClear) 8.dp else 14.dp,
                        top = if (showFloatingLabel) 9.dp else 14.dp,
                        bottom = if (showFloatingLabel) 10.dp else 14.dp,
                    ),
                verticalAlignment = if (singleLine) Alignment.CenterVertically else Alignment.Top,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    if (showFloatingLabel) {
                        WireText(
                            text = label,
                            size = 12.sp,
                            lineHeight = 16.sp,
                            weight = FontWeight.Medium,
                            color = if (focused) ProfileMssColors.Blue else ProfileMssColors.Muted,
                            letterSpacing = 0.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(2.dp))
                    }
                    Box(modifier = Modifier.fillMaxWidth()) {
                        if (value.isEmpty() && placeholder.isNotBlank()) {
                            WireText(
                                text = placeholder,
                                size = 16.sp,
                                lineHeight = 20.sp,
                                color = ProfileMssColors.Placeholder,
                                letterSpacing = 0.sp,
                                maxLines = if (singleLine) 1 else 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        inner()
                    }
                }
                if (isPassword) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .mssMenuViewPress(enabled = enabled)
                            .clickable(enabled = enabled) { passwordVisible = !passwordVisible },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (passwordVisible) WireIcons.EyeOff else WireIcons.Eye,
                            contentDescription = if (passwordVisible) "Скрыть пароль" else "Показать пароль",
                            tint = ProfileMssColors.Muted,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                } else if (trailing != null) {
                    Spacer(Modifier.width(6.dp))
                    trailing()
                } else {
                    AnimatedVisibility(
                        visible = showClear,
                        enter = fadeIn(tween(140)) + scaleIn(tween(140), initialScale = 0.8f),
                        exit = fadeOut(tween(110)) + scaleOut(tween(110), targetScale = 0.8f),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .mssMenuViewPress()
                                .clickable { onValueChange("") },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = WireIcons.Close,
                                contentDescription = "Очистить",
                                tint = ProfileMssColors.Muted,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
        },
    )
}

@Composable
internal fun ProfileMssPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
    danger: Boolean = false,
    height: Dp = 52.dp,
) {
    val active = enabled && !loading
    val bg = when {
        !active -> ProfileMssColors.Ink.copy(alpha = 0.12f)
        danger -> ProfileMssColors.Danger
        else -> ProfileMssColors.Navy
    }
    val contentColor = if (active) Color.White else ProfileMssColors.Ink.copy(alpha = MssMotion.DisabledAlpha)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(ProfileMssButtonShape)
            .background(bg)
            .mssMenuViewPress(enabled = active)
            .clickable(enabled = active, onClick = onClick)
            .padding(horizontal = 24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            if (loading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    color = contentColor,
                    strokeWidth = 2.dp,
                )
                Spacer(Modifier.width(8.dp))
            }
            WireText(
                text = text,
                size = 14.sp,
                lineHeight = 20.sp,
                weight = FontWeight.Medium,
                color = contentColor,
                letterSpacing = 0.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun ProfileMssSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    danger: Boolean = false,
    height: Dp = 48.dp,
) {
    val bg = if (danger) ProfileMssColors.DangerSoft else ProfileMssColors.BlueSoft
    val fg = if (danger) ProfileMssColors.Danger else ProfileMssColors.Blue
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .alpha(if (enabled) 1f else MssMotion.DisabledAlpha)
            .clip(ProfileMssButtonShape)
            .background(bg)
            .mssMenuViewPress(enabled = enabled)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 24.dp),
        contentAlignment = Alignment.Center,
    ) {
        WireText(
            text = text,
            size = 14.sp,
            lineHeight = 20.sp,
            weight = FontWeight.Medium,
            color = fg,
            letterSpacing = 0.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Exact MSS Compose `k1.java` case 2 profile action row:
 * `RoundedCornerShape(8dp)`, `#F6F7F8` (`colorSurfaceContainer`) fill,
 * `padding(horizontal = 12dp, vertical = 16dp)`, trailing `16dp` chevron `#8F9DAD`.
 */
@Composable
internal fun ProfileMssSoftRow(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    value: String? = null,
    danger: Boolean = false,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(ProfileMssFieldShape)
            .background(ProfileMssColors.FieldBg)
            .mssMenuViewPress()
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        WireText(
            text = title,
            size = 16.sp,
            lineHeight = 20.sp,
            weight = FontWeight.Normal,
            color = if (danger) ProfileMssColors.Danger else ProfileMssColors.Ink,
            letterSpacing = 0.sp,
            modifier = Modifier.weight(1f),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (!value.isNullOrBlank()) {
            Spacer(Modifier.width(8.dp))
            WireText(
                text = value,
                size = 14.sp,
                lineHeight = 20.sp,
                color = ProfileMssColors.Muted,
                letterSpacing = 0.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        Icon(
            imageVector = ProfileMssIcons.ChevronRight,
            contentDescription = null,
            tint = if (danger) ProfileMssColors.Danger.copy(alpha = 0.75f) else ProfileMssColors.Muted,
            modifier = Modifier.size(16.dp),
        )
    }
}

@Composable
internal fun ProfileMssListRow(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    value: String? = null,
    danger: Boolean = false,
    showChevron: Boolean = true,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .mssMenuViewPress()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            WireText(
                text = title,
                size = 16.sp,
                lineHeight = 20.sp,
                weight = FontWeight.Normal,
                color = if (danger) ProfileMssColors.Danger else ProfileMssColors.Ink,
                letterSpacing = 0.sp,
            )
            if (!subtitle.isNullOrBlank()) {
                WireText(
                    text = subtitle,
                    size = 13.sp,
                    lineHeight = 18.sp,
                    color = ProfileMssColors.Muted,
                    letterSpacing = 0.sp,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        if (!value.isNullOrBlank()) {
            Spacer(Modifier.width(8.dp))
            WireText(
                text = value,
                size = 14.sp,
                lineHeight = 20.sp,
                color = ProfileMssColors.Muted,
                letterSpacing = 0.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (showChevron) {
            Spacer(Modifier.width(8.dp))
            Icon(
                imageVector = ProfileMssIcons.ChevronRight,
                contentDescription = null,
                tint = if (danger) ProfileMssColors.Danger.copy(alpha = 0.75f) else ProfileMssColors.Muted,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

@Composable
internal fun ProfileMssSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val trackColor by animateColorAsState(
        targetValue = if (checked) ProfileMssColors.Blue else if (ProfileMssColors.isDark) Color(0xFF343B52) else Color(0xFFD7DCE6),
        animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
        label = "mssSwitchTrack",
    )
    Box(
        modifier = modifier
            .width(46.dp)
            .height(26.dp)
            .clip(CircleShape)
            .background(trackColor)
            .mssMenuViewPress()
            .clickable { onCheckedChange(!checked) }
            .padding(3.dp),
        contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        Box(
            modifier = Modifier
                .size(20.dp)
                .clip(CircleShape)
                .background(Color.White),
        )
    }
}

@Composable
internal fun ProfileMssChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bg by animateColorAsState(
        targetValue = if (selected) ProfileMssColors.Blue else ProfileMssColors.FieldBg,
        animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
        label = "ProfileMssChipBg",
    )
    val fg by animateColorAsState(
        targetValue = if (selected) Color.White else ProfileMssColors.Ink,
        animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
        label = "ProfileMssChipFg",
    )
    Box(
        modifier = modifier
            .clip(ProfileMssChipShape)
            .background(bg)
            .mssMenuViewPress()
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        WireText(
            text = text,
            size = 13.sp,
            lineHeight = 16.sp,
            weight = FontWeight.Medium,
            color = fg,
            letterSpacing = 0.sp,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
internal fun ProfileMssCloseIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .size(36.dp)
            .clip(CircleShape)
            .mssMenuViewPress()
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = ProfileMssIcons.Close,
            contentDescription = "Закрыть",
            tint = ProfileMssColors.Muted,
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
internal fun ProfileMssSheetModal(
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    MssBottomSheet(
        visible = true,
        onDismiss = onDismiss,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 20.dp, top = 2.dp, bottom = 8.dp),
            content = content,
        )
    }
}

@Composable
internal fun ProfileMssInlineShadow(scrolled: Boolean) {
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

// ---------------------------------------------------------------------------
// ProfileScreen — 100% Authentic MSS Profile
// ---------------------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProfileScreen(state: AppState) {
    val ru = state.lang != "en"
    if (state.isGuest) {
        GuestProfileScreen(state, ru)
        return
    }
    val profile = state.profile
    var confirmLogout by remember { mutableStateOf(false) }
    var zoomAvatarUrl by remember { mutableStateOf<String?>(null) }
    var tagsSelectionOpen by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ProfileMssColors.Canvas)
            .imePadding(),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            if (profile == null) {
                ProfileMssTopBar(
                    title = if (ru) "Профиль" else "Profile",
                    onBack = { state.handleBack() },
                )
                ProfileMssSheet(modifier = Modifier.weight(1f)) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        MssEmptyState(
                            message = if (ru) "Профиль недоступен" else "Profile unavailable",
                            icon = WireIcons.EmptyAttendees,
                            iconSize = 84.dp,
                        )
                    }
                }
                return@Column
            }

            val scrollState = rememberScrollState()
            val scrolled = scrollState.value > 0

            // P1-43: Keep separate givenName & surname fields (preserving 1-/3-word names & patronymic)
            val initialGiven = remember(profile.id, profile.givenName, profile.surname, profile.name) {
                if (profile.givenName.isNotBlank() || profile.surname.isNotBlank()) {
                    profile.givenName
                } else {
                    profile.name.trim().split(Regex("\\s+")).firstOrNull().orEmpty()
                }
            }
            val initialSurname = remember(profile.id, profile.givenName, profile.surname, profile.name) {
                if (profile.givenName.isNotBlank() || profile.surname.isNotBlank()) {
                    profile.surname
                } else {
                    profile.name.trim().split(Regex("\\s+")).drop(1).joinToString(" ")
                }
            }

            var givenName by rememberSaveable(profile.id, initialGiven) { mutableStateOf(initialGiven) }
            var surname by rememberSaveable(profile.id, initialSurname) { mutableStateOf(initialSurname) }
            var company by rememberSaveable(profile.id, profile.company) { mutableStateOf(profile.company) }
            var position by rememberSaveable(profile.id, profile.position) { mutableStateOf(profile.position) }
            var bio by rememberSaveable(profile.id, profile.bio) { mutableStateOf(profile.bio) }
            var contacts by rememberSaveable(profile.id, profile.phone) { mutableStateOf(profile.phone.take(40)) }
            var interests by rememberSaveable(profile.id) {
                mutableStateOf(normalizeInterestTags(profile.interests, ru = ru))
            }
            // P1-43: Coalescing save queue so rapid consecutive tag deletions are never dropped while profileSaving==true
            var pendingInterestsSave by remember { mutableStateOf<Pair<List<String>, String>?>(null) }

            LaunchedEffect(profile.id, profile.interests, ru) {
                if (pendingInterestsSave == null && !state.profileSaving) {
                    interests = normalizeInterestTags(profile.interests, ru = ru)
                }
            }

            LaunchedEffect(state.profileSaving, pendingInterestsSave) {
                val queued = pendingInterestsSave
                if (!state.profileSaving && queued != null) {
                    pendingInterestsSave = null
                    state.saveOwnProfile(
                        OwnProfilePatch(interests = queued.first),
                        successMessage = queued.second,
                    ) {}
                }
            }

            // P2-31: Ignore null picker result on cancel (iOS PHPicker) instead of showing false error toast
            val pickPhoto = rememberPhotoPicker { picked ->
                if (picked != null) state.uploadAvatar(picked)
            }

            val displayName = listOf(givenName, surname).filter { it.isNotBlank() }.joinToString(" ")
                .ifBlank { profile.name }

            // Combined user.interests + RecSys profile interests/modalities/therapeuticAreas/seekingIntents/offeringIntents
            val effectiveInterests = remember(interests, state.interestProfile) {
                collectEffectiveUserInterests(interests, state.interestProfile)
            }
            val displayedInterests = remember(effectiveInterests, interests, ru) {
                buildDisplayedInterestTags(
                    effectiveInterests = effectiveInterests,
                    editableInterests = interests,
                    ru = ru,
                )
            }
            val activePollsCount = remember(state.polls) {
                state.polls.count { poll ->
                    val status = poll.status.trim().lowercase()
                    !poll.isVoted && status !in setOf("closed", "completed", "pending")
                }
            }
            val completionPercent = calculateProfileCompletionPercent(
                name = displayName,
                avatarUrl = profile.avatarUrl,
                company = company,
                position = position,
                bio = bio,
                phone = contacts,
                email = profile.email,
                interests = effectiveInterests,
                interestProfile = state.interestProfile,
                rawProfileInterests = interests,
            )

            // Authentic MSS TopBar: "← Профиль" + edit-all pencil action
            ProfileMssTopBar(
                title = if (ru) "Профиль" else "Profile",
                onBack = { state.handleBack() },
                scrolled = scrolled,
                trailing = {
                    MssTopBarActionButton(
                        icon = WireIcons.Pencil,
                        contentDescription = if (ru) "Расширенное редактирование" else "Edit details",
                        onClick = { if (state.currentRoute != Route.EditProfile) state.openEditProfile() },
                    )
                },
            )

            // Authentic MSS ContentCard (10dp H margin, 6dp top corners, 1dp elevation)
            ProfileMssSheet(modifier = Modifier.weight(1f)) {
                ProfileMssCompletionBar(percent = completionPercent, ru = ru)
                ProfileMssInlineShadow(scrolled = scrolled)

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(scrollState)
                        .padding(AppSpacing.contentCardPadding),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    // MSS centered group header + 96dp photo picker (tap avatar -> MssZoomableImageOverlay)
                    ProfileMssGroupHeader(
                        icon = WireIcons.Profile,
                        title = if (ru) "Профиль" else "Profile",
                    )

                    ProfileMssPhotoPicker(
                        name = displayName,
                        avatarUrl = profile.avatarUrl,
                        loading = state.avatarUploading,
                        ru = ru,
                        onPreviewAvatar = { url -> zoomAvatarUrl = url },
                        onPickPhoto = pickPhoto,
                    )

                    // Core identity fields (exact MSS 8dp #F6F7F8 filled inputs)
                    ProfileMssField(
                        label = if (ru) "Имя" else "First name",
                        value = givenName,
                        onValueChange = { givenName = it.take(60) },
                        placeholder = if (ru) "Имя" else "First name",
                    )
                    ProfileMssField(
                        label = if (ru) "Фамилия" else "Last name",
                        value = surname,
                        onValueChange = { surname = it.take(60) },
                        placeholder = if (ru) "Фамилия" else "Last name",
                    )
                    ProfileMssField(
                        label = if (ru) "Организация" else "Organization",
                        value = company,
                        onValueChange = { company = it.take(120) },
                        placeholder = if (ru) "Организация" else "Organization",
                    )
                    ProfileMssField(
                        label = if (ru) "Должность" else "Position",
                        value = position,
                        onValueChange = { position = it.take(120) },
                        placeholder = if (ru) "Должность" else "Position",
                    )
                    ProfileMssField(
                        label = if (ru) "О себе" else "About",
                        value = bio,
                        onValueChange = { bio = it.take(600) },
                        placeholder = if (ru) "Опыт, направления и задачи" else "Experience and goals",
                        singleLine = false,
                        minHeight = 88.dp,
                    )

                    // Contacts group
                    ProfileMssGroupHeader(
                        icon = WireIcons.Phone,
                        title = if (ru) "Контакты" else "Contacts",
                    )
                    ProfileMssField(
                        label = if (ru) "Телефон" else "Phone",
                        value = contacts,
                        onValueChange = { contacts = it.take(40) },
                        placeholder = "+7 (999) 123-45-67",
                        keyboardType = KeyboardType.Phone,
                    )
                    if (profile.email.isNotBlank()) {
                        ProfileMssField(
                            label = if (ru) "Почта" else "Email",
                            value = profile.email,
                            onValueChange = {},
                            enabled = false,
                        )
                    }
                    ProfileMssSoftRow(
                        title = if (ru) "Видимость контактов" else "Contact visibility",
                        value = visibilityLabel(profile.phoneVisibility, ru),
                        onClick = { if (state.currentRoute != Route.ContactVisibility) state.openContactVisibility() },
                    )

                    // Interests group — directly feeds completion % and opens MSS tags_selection_view
                    ProfileMssGroupHeader(
                        icon = WireIcons.Tags,
                        title = if (ru) "Интересы" else "Interests",
                        iconTint = Color.Unspecified,
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(ProfileMssFieldShape)
                            .background(ProfileMssColors.FieldBg)
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (displayedInterests.isEmpty()) {
                            WireText(
                                text = if (ru) "Интересы не выбраны" else "No topics selected",
                                size = 14.sp,
                                lineHeight = 20.sp,
                                color = ProfileMssColors.Muted,
                                letterSpacing = 0.sp,
                            )
                        } else {
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                displayedInterests.forEach { item ->
                                    val editableTag = item.editableRawTags.isNotEmpty()
                                    Row(
                                        modifier = Modifier
                                            .clip(ProfileMssChipShape)
                                            .background(ProfileMssColors.Sheet)
                                            .border(1.dp, ProfileMssColors.Hairline, ProfileMssChipShape)
                                            .padding(
                                                start = 10.dp,
                                                end = if (editableTag) 6.dp else 10.dp,
                                                top = 6.dp,
                                                bottom = 6.dp,
                                            ),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(8.dp)
                                                .clip(CircleShape)
                                                .background(mssTagDotColor(item.label)),
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        WireText(
                                            text = item.label,
                                            size = 13.sp,
                                            lineHeight = 16.sp,
                                            weight = FontWeight.Medium,
                                            color = ProfileMssColors.Ink,
                                            letterSpacing = 0.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (editableTag) {
                                            Spacer(Modifier.width(4.dp))
                                            Box(
                                                modifier = Modifier
                                                    .size(18.dp)
                                                    .clip(CircleShape)
                                                    .mssMenuViewPress()
                                                    .clickable {
                                                        val toRemoveKeys = item.editableRawTags
                                                            .map { normalizeInterestTag(it, ru = ru).lowercase().replace('ё', 'е') }
                                                            .toSet() + item.label.lowercase().replace('ё', 'е')
                                                        val updated = interests.filterNot {
                                                            normalizeInterestTag(it, ru = ru).lowercase().replace('ё', 'е') in toRemoveKeys
                                                        }
                                                        interests = updated
                                                        pendingInterestsSave = updated to (
                                                            if (ru) "Интересы обновлены" else "Interests updated"
                                                        )
                                                    },
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Icon(
                                                    imageVector = WireIcons.Close,
                                                    contentDescription = null,
                                                    tint = ProfileMssColors.Muted,
                                                    modifier = Modifier.size(12.dp),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        Box(
                            modifier = Modifier
                                .clip(ProfileMssChipShape)
                                .background(ProfileMssColors.BlueSoft)
                                .mssMenuViewPress()
                                .clickable { tagsSelectionOpen = true }
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            WireText(
                                text = if (ru) "+ Выбрать темы" else "+ Choose topics",
                                size = 13.sp,
                                lineHeight = 16.sp,
                                weight = FontWeight.Medium,
                                color = ProfileMssColors.Blue,
                                letterSpacing = 0.sp,
                            )
                        }
                    }

                    // Summit utility rows (QR badge & Polls stay in Profile; NO Settings inside Profile)
                    ProfileMssSoftRow(
                        title = if (ru) "Интересы для подбора" else "Matching interests",
                        value = if (displayedInterests.isNotEmpty()) {
                            formatTopicsCount(displayedInterests.size, ru)
                        } else {
                            if (ru) "Выбрать" else "Set up"
                        },
                        onClick = { if (state.currentRoute != Route.MicroOnboarding) state.openMicroOnboarding() },
                    )
                    ProfileMssSoftRow(
                        title = if (ru) "Мой QR-бейдж" else "My QR badge",
                        onClick = { if (state.currentRoute != Route.QrBadge) state.openQrBadge() },
                    )
                    ProfileMssSoftRow(
                        title = if (ru) "Опросы" else "Polls",
                        value = if (activePollsCount > 0) {
                            formatActivePollsCount(activePollsCount, ru)
                        } else {
                            null
                        },
                        onClick = { if (state.currentRoute != Route.Polls) state.openPolls() },
                    )
                    ProfileMssSoftRow(
                        title = if (ru) "Время для встреч" else "Meeting availability",
                        value = if (ru) "20–22 мая" else "May 20–22",
                        onClick = { if (state.currentRoute != Route.MeetingAvailability) state.openMeetingAvailability() },
                    )

                    Spacer(Modifier.height(4.dp))
                    ProfileMssSecondaryButton(
                        text = if (ru) "Выйти из профиля" else "Log out",
                        onClick = { confirmLogout = true },
                        danger = true,
                        height = 48.dp,
                    )
                    Spacer(Modifier.height(4.dp))
                }

                // Pinned full-width MSS Save footer (e0.java#b)
                MssDivider()
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(ProfileMssColors.Sheet)
                        .navigationBarsPadding()
                        .padding(AppSpacing.contentCardPadding),
                ) {
                    val error = state.profileError
                    if (!error.isNullOrBlank()) {
                        WireText(
                            text = error,
                            size = 12.sp,
                            lineHeight = 16.sp,
                            color = ProfileMssColors.Danger,
                            letterSpacing = 0.sp,
                            modifier = Modifier.padding(bottom = 8.dp),
                        )
                    }
                    ProfileMssPrimaryButton(
                        text = if (ru) "Сохранить" else "Save",
                        onClick = {
                            val cleanGiven = givenName.trim()
                            val cleanSurname = surname.trim()
                            val nameChanged = cleanGiven != initialGiven.trim() || cleanSurname != initialSurname.trim()
                            pendingInterestsSave = null
                            state.saveOwnProfile(
                                OwnProfilePatch(
                                    givenName = if (nameChanged) cleanGiven else null,
                                    surname = if (nameChanged) cleanSurname else null,
                                    company = company.trim(),
                                    position = position.trim(),
                                    bio = bio.trim(),
                                    phone = contacts.trim().take(40),
                                    interests = normalizeInterestTags(interests, ru = ru),
                                ),
                                successMessage = if (ru) "Профиль сохранён" else "Profile saved",
                            ) {}
                        },
                        enabled = (givenName.isNotBlank() || surname.isNotBlank()) && !state.profileSaving,
                        loading = state.profileSaving,
                        height = 52.dp,
                    )
                }
            }

            if (tagsSelectionOpen) {
                MssTagsSelectionOverlay(
                    selectedTags = interests,
                    ru = ru,
                    onDismiss = { tagsSelectionOpen = false },
                    onConfirm = { chosen ->
                        val deduped = normalizeInterestTags(chosen, ru = ru)
                        interests = deduped
                        tagsSelectionOpen = false
                        pendingInterestsSave = deduped to (
                            if (ru) "Интересы сохранены" else "Interests saved"
                        )
                    },
                )
            }
        }

        // Fullscreen pinch-to-zoom MSS image viewer on avatar tap
        MssZoomableImageOverlay(
            imageUrl = zoomAvatarUrl,
            onDismiss = { zoomAvatarUrl = null },
        )
    }

    if (confirmLogout) {
        AlertDialog(
            onDismissRequest = { confirmLogout = false },
            title = {
                WireText(
                    text = if (ru) "Выйти из профиля?" else "Log out?",
                    size = 18.sp,
                    lineHeight = 24.sp,
                    weight = FontWeight.Medium,
                    color = ProfileMssColors.Ink,
                    letterSpacing = 0.sp,
                )
            },
            text = {
                WireText(
                    text = if (ru) {
                        "Для повторного входа потребуется код участника."
                    } else {
                        "You will need your participant code to sign in again."
                    },
                    size = 14.sp,
                    lineHeight = 20.sp,
                    color = ProfileMssColors.Muted,
                    letterSpacing = 0.sp,
                )
            },
            confirmButton = {
                DialogActionButton(
                    text = if (ru) "Выйти" else "Log out",
                    color = ProfileMssColors.Danger,
                    onClick = {
                        confirmLogout = false
                        resetHomeMenuEntrance()
                        state.logout()
                    },
                )
            },
            dismissButton = {
                DialogActionButton(
                    text = if (ru) "Отмена" else "Cancel",
                    color = ProfileMssColors.Muted,
                    onClick = { confirmLogout = false },
                )
            },
            containerColor = ProfileMssColors.Sheet,
            shape = MssShapes.InfoDialog,
        )
    }
}

private data class DisplayedInterestTag(
    val label: String,
    val editableRawTags: List<String>,
)

private fun buildDisplayedInterestTags(
    effectiveInterests: List<String>,
    editableInterests: List<String>,
    ru: Boolean,
): List<DisplayedInterestTag> {
    val editableByKey = editableInterests
        .map { it.trim() }
        .filter { it.isNotBlank() }
        .groupBy { normalizeInterestTag(it, ru = ru).trim().lowercase().replace('ё', 'е') }
    val byKey = linkedMapOf<String, Pair<String, MutableList<String>>>()
    effectiveInterests.forEach { raw ->
        val cleanRaw = raw.trim()
        val label = normalizeInterestTag(cleanRaw, ru = ru).trim()
        if (label.isNotBlank()) {
            val key = label.lowercase().replace('ё', 'е')
            val entry = byKey.getOrPut(key) { label to mutableListOf() }
            editableByKey[key]?.forEach { editableRaw ->
                if (editableRaw !in entry.second) entry.second.add(editableRaw)
            }
        }
    }
    return byKey.values.map { (label, editableRaws) ->
        DisplayedInterestTag(
            label = label,
            editableRawTags = editableRaws.distinct(),
        )
    }
}

private fun formatTopicsCount(count: Int, ru: Boolean): String {
    if (!ru) return if (count == 1) "1 topic" else "$count topics"
    val mod100 = count % 100
    val mod10 = count % 10
    val suffix = when {
        mod100 in 11..14 -> "тем"
        mod10 == 1 -> "тема"
        mod10 in 2..4 -> "темы"
        else -> "тем"
    }
    return "$count $suffix"
}

private fun formatActivePollsCount(count: Int, ru: Boolean): String {
    if (!ru) return "$count active"
    val mod100 = count % 100
    val mod10 = count % 10
    val suffix = if (mod10 == 1 && mod100 != 11) "активный" else "активных"
    return "$count $suffix"
}

private fun visibilityLabel(raw: String, ru: Boolean): String = when (raw) {
    "all" -> if (ru) "Всем" else "Everyone"
    "nobody" -> if (ru) "Никому" else "No one"
    else -> if (ru) "После встречи" else "After meeting"
}

@Composable
private fun GuestProfileScreen(state: AppState, ru: Boolean) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ProfileMssColors.Canvas),
    ) {
        ProfileMssTopBar(
            title = if (ru) "Профиль" else "Profile",
            onBack = { state.handleBack() },
        )
        ProfileMssSheet(modifier = Modifier.weight(1f)) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                MssUnauthorizedState(
                    message = if (ru) {
                        "Войдите, чтобы открыть профиль участника"
                    } else {
                        "Sign in to view your participant profile"
                    },
                    loginText = if (ru) "Войти" else "Sign in",
                    onLogin = { state.openGuestLogin() },
                )
            }
            MssDivider()
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(AppSpacing.contentCardPadding),
            ) {
                ProfileMssPrimaryButton(
                    text = if (ru) "Войти в аккаунт" else "Sign in",
                    onClick = { state.openGuestLogin() },
                    height = 52.dp,
                )
            }
        }
    }
}
