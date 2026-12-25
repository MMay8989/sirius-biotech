package ru.siriusbiotech.app.design

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ru.siriusbiotech.app.PlatformBackHandler
import ru.siriusbiotech.app.rememberRemoteBitmap
import kotlin.math.abs
import kotlin.math.min

/**
 * Exact Moscow Startup Summit (MSS / Eventicious) motion tokens, easings,
 * screen transitions, and micro-interactions ported directly from decompiled
 * MSS resources (`res/anim/`, `res/animator/`, `res/interpolator/`, `res/raw/hourglass.json`)
 * and Flow transition controllers (`com/eventicious/flow/`).
 *
 * 100% pure Kotlin / Compose Multiplatform (`commonMain`).
 */
object MssMotion {
    // -------------------------------------------------------------------------
    // Exact MSS durations (ms) from res/anim, res/animator, values/integers.xml,
    // com/eventicious/flow/, and com/eventicious/compose/g1.java
    // -------------------------------------------------------------------------
    const val ScreenTransitionMs: Int = 300
    const val StandardTransitionMs: Int = 300
    const val MenuTransitionMs: Int = 300
    const val MenuShowDelayMs: Int = 100
    const val CrossfadeMs: Int = 300
    const val ShortAnimMs: Int = 200
    const val PressMs: Int = 80

    // animator/toolbar_shadow_animator.xml
    const val ToolbarShadowInMs: Int = 150
    const val ToolbarShadowOutMs: Int = 50
    const val ToolbarShadowAlphaLight: Float = 0.10f
    const val ToolbarShadowAlphaDark: Float = 0.28f
    val ToolbarShadowHeight: Dp = 17.dp
    val ToolbarScrolledElevation: Dp = 4.dp

    // animator/m3_split_button_chevron_rotation.xml & _reverse_rotation.xml
    const val ChevronDurationMs: Int = 200

    // anim/spring_from_right_animation.xml & spring_from_right_layout_animation.xml
    const val SpringStartOffsetMs: Int = 300
    const val SpringPhase1Ms: Int = 400
    const val SpringPhase2Ms: Int = 300
    const val SpringOvershootFraction: Float = -0.05f
    const val SpringStaggerMs: Int = 50

    // anim/design_bottom_sheet_slide_in.xml & mtrl_bottom_sheet_slide_in/out.xml
    const val BottomSheetSlideMs: Int = 150
    const val BottomSheetEnterMs: Int = 250
    const val BottomSheetExitMs: Int = 200

    // com/eventicious/compose/g1.java (LinearGradient shimmer sweep -1f..2f)
    const val ShimmerDurationMs: Int = 1000

    // raw/hourglass.json (fr=30, ip=0, op=120 => 4000ms cycle)
    const val HourglassFrameRate: Int = 30
    const val HourglassTotalFrames: Int = 120
    const val HourglassCycleMs: Int = 4000

    // CompletableProgressView.java & progress micro-interactions
    const val ProgressAnimateMs: Int = 300
    const val ProgressCompleteHoldMs: Int = 300

    // image_viewer.xml / SubsamplingScaleImageView
    const val ImageFadeMs: Int = 300
    const val ImageChromeFadeMs: Int = 250
    const val ImageDoubleTapZoomMs: Int = 500
    const val ImageDoubleTapScale: Float = 2.0f
    const val ImageMaxScale: Float = 4.0f

    // Expandable card & favorite & error shake
    const val FavoritePopMs: Int = 260
    const val ExpandDurationMs: Int = 250
    const val CollapseDurationMs: Int = 200
    const val ShakeDurationMs: Int = 360

    // animator/menu_view.xml (?android:attr/disabledAlpha)
    const val DisabledAlpha: Float = 0.38f
    const val PressedScale: Float = 0.97f
    const val PressedAlpha: Float = 0.86f

    // Exact MSS color constants used in motion components
    val SunflowerYellow: Color = Color(0xFFFFD900)
    val HourglassDefaultGrey: Color = Color(0xFF8F9DAD)
    val ShimmerBaseLight: Color = Color(0xFFF2F3F5)
    val ShimmerHighlightLight: Color = Color(0xFFE9EBEF)
    val ShimmerSheenLight: Color = Color(0xFFFAFBFD)
    val ShimmerBaseDark: Color = Color(0xFF22263B)
    val ShimmerHighlightDark: Color = Color(0xFF313754)

    // -------------------------------------------------------------------------
    // Exact MSS easings from res/anim/ & res/interpolator/
    // -------------------------------------------------------------------------

    /**
     * Exact 2-segment cubic Bézier from `anim/fragment_fast_out_extra_slow_in.xml`
     * and `interpolator/m3_sys_motion_easing_emphasized.xml`:
     * `M 0,0 C 0.05, 0, 0.133333, 0.06, 0.166666, 0.4 C 0.208333, 0.82, 0.25, 1, 1, 1`
     */
    val FastOutExtraSlowIn: Easing = Easing { x ->
        when {
            x <= 0f -> 0f
            x >= 1f -> 1f
            x <= 0.166666f -> solveCubicBezierY(
                x = x,
                x0 = 0f, y0 = 0f,
                x1 = 0.05f, y1 = 0f,
                x2 = 0.133333f, y2 = 0.06f,
                x3 = 0.166666f, y3 = 0.4f,
            )
            else -> solveCubicBezierY(
                x = x,
                x0 = 0.166666f, y0 = 0.4f,
                x1 = 0.208333f, y1 = 0.82f,
                x2 = 0.25f, y2 = 1f,
                x3 = 1f, y3 = 1f,
            )
        }
    }

    /** Exact `@android:anim/accelerate_interpolator` (factor = 1.0): `t^2`. */
    val Accelerate: Easing = Easing { t ->
        val c = t.coerceIn(0f, 1f)
        c * c
    }

    /** Exact `@android:anim/decelerate_interpolator` (factor = 1.0): `1 - (1 - t)^2`. */
    val Decelerate: Easing = Easing { t ->
        val inv = 1f - t.coerceIn(0f, 1f)
        1f - inv * inv
    }

    /** Exact `interpolator/m3_sys_motion_easing_standard.xml` `(0.2, 0, 0, 1)`. */
    val Standard: Easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)

    /** Exact `interpolator/m3_sys_motion_easing_standard_accelerate.xml` `(0.3, 0, 1, 1)`. */
    val StandardAccelerate: Easing = CubicBezierEasing(0.3f, 0f, 1f, 1f)

    /** Exact `interpolator/m3_sys_motion_easing_standard_decelerate.xml` `(0, 0, 0, 1)`. */
    val StandardDecelerate: Easing = CubicBezierEasing(0f, 0f, 0f, 1f)

    /** Exact `interpolator/fast_out_slow_in.xml` `(0.4, 0, 0.2, 1)`. */
    val FastOutSlowIn: Easing = CubicBezierEasing(0.4f, 0f, 0.2f, 1f)

    /** Exact `interpolator/mtrl_fast_out_linear_in.xml` `(0.4, 0, 1, 1)`. */
    val FastOutLinearIn: Easing = CubicBezierEasing(0.4f, 0f, 1f, 1f)

    /** Exact `interpolator/mtrl_linear_out_slow_in.xml` `(0, 0, 0.2, 1)`. */
    val LinearOutSlowIn: Easing = CubicBezierEasing(0f, 0f, 0.2f, 1f)

    /** Exact `interpolator/m3_sys_motion_easing_emphasized_accelerate.xml` `(0.3, 0, 0.8, 0.2)`. */
    val EmphasizedAccelerate: Easing = CubicBezierEasing(0.3f, 0f, 0.8f, 0.2f)

    /** Exact `interpolator/m3_sys_motion_easing_emphasized_decelerate.xml` `(0.1, 0.7, 0.1, 1)`. */
    val EmphasizedDecelerate: Easing = CubicBezierEasing(0.1f, 0.7f, 0.1f, 1f)

    /**
     * Exact `animator/m3_split_button_chevron_overshoot_interpolator.xml`
     * (`OvershootInterpolator(tension = 1.0f)`): `(t - 1)^2 * (2*(t - 1) + 1) + 1`.
     */
    val ChevronOvershoot: Easing = Easing { t ->
        val u = t.coerceIn(0f, 1f) - 1f
        u * u * (2f * u + 1f) + 1f
    }

    /** Exact PIN/OTP loading wave curve from `com/eventicious/auth/common/x.java`. */
    val AuthLoadingWave: Easing = CubicBezierEasing(0f, 0.2f, 1f, 0.8f)

    /** Anchor of the top-start toolbar navigation icon for Menu implode/explode transitions. */
    val MenuOrigin: TransformOrigin = TransformOrigin(0.08f, 0.045f)
}

// =============================================================================
// 2. Screen Transitions (ContentTransform) matching com/eventicious/flow/
// =============================================================================

/**
 * Exact `com/eventicious/flow/y.java` (`TransitionMenuHide`):
 * - Incoming section content slides up from bottom (`fullHeight -> 0`) + fades `0 -> 1` in 300ms.
 * - Outgoing menu implodes (`scale 1 -> 0`) toward the top-start toolbar anchor + fades `1 -> 0` in 300ms.
 */
fun mssMenuHideTransition(): ContentTransform {
    val enter = slideInVertically(
        animationSpec = tween(
            durationMillis = MssMotion.MenuTransitionMs,
            easing = MssMotion.FastOutExtraSlowIn,
        ),
        initialOffsetY = { fullHeight -> fullHeight },
    ) + fadeIn(
        animationSpec = tween(
            durationMillis = MssMotion.MenuTransitionMs,
            easing = MssMotion.Standard,
        ),
    )
    val exit = scaleOut(
        animationSpec = tween(
            durationMillis = MssMotion.MenuTransitionMs,
            easing = MssMotion.FastOutExtraSlowIn,
        ),
        targetScale = 0f,
        transformOrigin = MssMotion.MenuOrigin,
    ) + fadeOut(
        animationSpec = tween(
            durationMillis = MssMotion.MenuTransitionMs,
            easing = MssMotion.Standard,
        ),
    )
    return ContentTransform(
        targetContentEnter = enter,
        initialContentExit = exit,
        targetContentZIndex = 1f,
    )
}

/**
 * Exact `com/eventicious/flow/z.java` (`TransitionMenuShow`):
 * - Incoming menu expands (`scale 0 -> 1`) out of the top-start toolbar anchor + fades `0 -> 1` in 300ms.
 * - Outgoing content fades out (`alpha 1 -> 0`) simultaneously in 300ms.
 */
fun mssMenuShowTransition(): ContentTransform {
    val enter = scaleIn(
        animationSpec = tween(
            durationMillis = MssMotion.MenuTransitionMs,
            easing = MssMotion.FastOutExtraSlowIn,
        ),
        initialScale = 0f,
        transformOrigin = MssMotion.MenuOrigin,
    ) + fadeIn(
        animationSpec = tween(
            durationMillis = MssMotion.MenuTransitionMs,
            easing = MssMotion.Standard,
        ),
    )
    val exit = fadeOut(
        animationSpec = tween(
            durationMillis = MssMotion.MenuTransitionMs,
            easing = MssMotion.Standard,
        ),
    )
    return ContentTransform(
        targetContentEnter = enter,
        initialContentExit = exit,
        targetContentZIndex = 1f,
    )
}

/**
 * Forward sub-screen push transition using MSS `300ms` duration and `FastOutExtraSlowIn` curve.
 */
fun mssPushTransition(): ContentTransform {
    val enter = slideInHorizontally(
        animationSpec = tween(
            durationMillis = MssMotion.ScreenTransitionMs,
            easing = MssMotion.FastOutExtraSlowIn,
        ),
        initialOffsetX = { fullWidth -> fullWidth },
    ) + fadeIn(
        animationSpec = tween(
            durationMillis = 220,
            easing = MssMotion.Standard,
        ),
    )
    val exit = slideOutHorizontally(
        animationSpec = tween(
            durationMillis = MssMotion.ScreenTransitionMs,
            easing = MssMotion.FastOutExtraSlowIn,
        ),
        targetOffsetX = { fullWidth -> -(fullWidth * 0.28f).toInt() },
    ) + fadeOut(
        animationSpec = tween(
            durationMillis = 260,
            easing = MssMotion.Standard,
        ),
    )
    return ContentTransform(
        targetContentEnter = enter,
        initialContentExit = exit,
        targetContentZIndex = 1f,
    )
}

/**
 * Reverse sub-screen pop transition for Back (`←`) navigation.
 */
fun mssPopTransition(): ContentTransform {
    val enter = slideInHorizontally(
        animationSpec = tween(
            durationMillis = MssMotion.ScreenTransitionMs,
            easing = MssMotion.FastOutExtraSlowIn,
        ),
        initialOffsetX = { fullWidth -> -(fullWidth * 0.28f).toInt() },
    ) + fadeIn(
        animationSpec = tween(
            durationMillis = 260,
            easing = MssMotion.Standard,
        ),
    )
    val exit = slideOutHorizontally(
        animationSpec = tween(
            durationMillis = MssMotion.ScreenTransitionMs,
            easing = MssMotion.FastOutExtraSlowIn,
        ),
        targetOffsetX = { fullWidth -> fullWidth },
    ) + fadeOut(
        animationSpec = tween(
            durationMillis = 220,
            easing = MssMotion.Standard,
        ),
    )
    return ContentTransform(
        targetContentEnter = enter,
        initialContentExit = exit,
        targetContentZIndex = -1f,
    )
}

/**
 * Exact `com/eventicious/flow/a0.java` (`TransitionReplace`):
 * simultaneous `300ms` alpha crossfade (`outgoing 1 -> 0`, `incoming 0 -> 1`).
 */
fun mssFadeTransition(): ContentTransform {
    val enter = fadeIn(
        animationSpec = tween(
            durationMillis = MssMotion.CrossfadeMs,
            easing = MssMotion.Standard,
        ),
    )
    val exit = fadeOut(
        animationSpec = tween(
            durationMillis = MssMotion.CrossfadeMs,
            easing = MssMotion.Standard,
        ),
    )
    return enter togetherWith exit
}

// =============================================================================
// 3. Spring-from-Right Staggered Entrance
//    res/anim/spring_from_right_animation.xml + spring_from_right_layout_animation.xml
// =============================================================================

/**
 * Exact 2-phase overshoot entrance from `res/anim/spring_from_right_animation.xml`
 * combined with staggered item delay from `res/anim/spring_from_right_layout_animation.xml`:
 * - Initial offset: `startOffset = 300ms` + staggered `index * 50ms` (capped at 10 items).
 * - Phase 1 (`400ms`, `Accelerate`): translates `+100%` width -> `-5%` width overshoot.
 * - Phase 2 (`300ms`, `Decelerate`): settles `-5%` width -> `0%` resting position.
 */
fun Modifier.mssSpringFromRight(
    index: Int = 0,
    enabled: Boolean = true,
): Modifier = composed {
    val offsetFraction = remember { Animatable(if (enabled) 1f else 0f) }

    LaunchedEffect(enabled, index) {
        if (!enabled) {
            offsetFraction.snapTo(0f)
            return@LaunchedEffect
        }
        offsetFraction.snapTo(1f)
        val staggerDelayMs = MssMotion.SpringStartOffsetMs.toLong() +
            (index.coerceIn(0, 10) * MssMotion.SpringStaggerMs).toLong()
        delay(staggerDelayMs)
        // Phase 1: 100%p -> -5%p in 400ms with AccelerateInterpolator
        offsetFraction.animateTo(
            targetValue = MssMotion.SpringOvershootFraction,
            animationSpec = tween(
                durationMillis = MssMotion.SpringPhase1Ms,
                easing = MssMotion.Accelerate,
            ),
        )
        // Phase 2: -5%p -> 0%p (+5%p delta) in 300ms with DecelerateInterpolator
        offsetFraction.animateTo(
            targetValue = 0f,
            animationSpec = tween(
                durationMillis = MssMotion.SpringPhase2Ms,
                easing = MssMotion.Decelerate,
            ),
        )
    }

    this.graphicsLayer {
        val fraction = offsetFraction.value
        translationX = size.width * fraction
        alpha = if (fraction > 0.85f) {
            ((1f - fraction) / 0.15f).coerceIn(0f, 1f)
        } else {
            1f
        }
    }
}

// =============================================================================
// 4. Menu View Disabled/Enabled Alpha + Subtle Press Feedback
//    res/animator/menu_view.xml
// =============================================================================

/**
 * Exact `res/animator/menu_view.xml` state-list animator:
 * - Animates alpha between `1.0f` (enabled) and `disabledAlpha` (`0.38f`) over `200ms` (`config_shortAnimTime`).
 * - Adds subtle MSS tactile press feedback (`scale 0.97f`, `alpha 0.86f` over `80ms`) without consuming
 *   pointer events so downstream `.clickable` / scroll gestures work seamlessly.
 */
fun Modifier.mssMenuViewPress(enabled: Boolean = true): Modifier = composed {
    var pressed by remember { mutableStateOf(false) }

    val enabledAlpha by animateFloatAsState(
        targetValue = if (enabled) 1f else MssMotion.DisabledAlpha,
        animationSpec = tween(
            durationMillis = MssMotion.ShortAnimMs,
            easing = MssMotion.Standard,
        ),
        label = "MssMenuViewEnabledAlpha",
    )
    val pressScale by animateFloatAsState(
        targetValue = if (pressed && enabled) MssMotion.PressedScale else 1f,
        animationSpec = tween(
            durationMillis = MssMotion.PressMs,
            easing = MssMotion.Standard,
        ),
        label = "MssMenuViewPressScale",
    )
    val pressAlpha by animateFloatAsState(
        targetValue = if (pressed && enabled) MssMotion.PressedAlpha else 1f,
        animationSpec = tween(
            durationMillis = MssMotion.PressMs,
            easing = MssMotion.Standard,
        ),
        label = "MssMenuViewPressAlpha",
    )

    this
        .pointerInput(enabled) {
            if (!enabled) {
                pressed = false
                return@pointerInput
            }
            awaitPointerEventScope {
                while (true) {
                    awaitFirstDown(requireUnconsumed = false)
                    pressed = true
                    try {
                        do {
                            val event = awaitPointerEvent(PointerEventPass.Final)
                        } while (event.changes.any { it.pressed })
                    } finally {
                        pressed = false
                    }
                }
            }
        }
        .graphicsLayer {
            alpha = enabledAlpha * pressAlpha
            scaleX = pressScale
            scaleY = pressScale
        }
}

// =============================================================================
// 5. Toolbar Scroll Shadow & Elevation Animator
//    res/animator/toolbar_shadow_animator.xml + res/drawable/shadow_dark.xml
// =============================================================================

/**
 * Exact `res/animator/toolbar_shadow_animator.xml` + `Widget.Eventicious.Schedule.Shadow`:
 * - `17.dp` tall soft vertical drop shadow (`shadow_dark.xml`: black top -> transparent bottom).
 * - Fades IN (`0f -> 0.10f` light / `0.28f` dark) in `150ms` when scrolled,
 *   and fades OUT (`-> 0f`) in `50ms` when back at top.
 */
@Composable
fun MssScrollElevationShadow(
    scrolled: Boolean,
    modifier: Modifier = Modifier,
) {
    val peakAlpha = if (SiriusColors.isDark) {
        MssMotion.ToolbarShadowAlphaDark
    } else {
        MssMotion.ToolbarShadowAlphaLight
    }
    val shadowAlpha by animateFloatAsState(
        targetValue = if (scrolled) peakAlpha else 0f,
        animationSpec = tween(
            durationMillis = if (scrolled) MssMotion.ToolbarShadowInMs else MssMotion.ToolbarShadowOutMs,
            easing = MssMotion.Standard,
        ),
        label = "MssToolbarShadowAlpha",
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(MssMotion.ToolbarShadowHeight)
            .drawBehind {
                if (shadowAlpha > 0.001f) {
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                Color.Black.copy(alpha = shadowAlpha),
                                Color.Transparent,
                            ),
                        ),
                    )
                }
            },
    )
}

/**
 * Asymmetric scroll-driven toolbar elevation state matching `toolbar_shadow_animator.xml`
 * (`150ms` rise to `4.dp` when scrolled, `50ms` drop back to `0.dp` at top).
 */
@Composable
fun rememberMssToolbarElevation(scrolled: Boolean): State<Dp> = animateDpAsState(
    targetValue = if (scrolled) MssMotion.ToolbarScrolledElevation else 0.dp,
    animationSpec = tween(
        durationMillis = if (scrolled) MssMotion.ToolbarShadowInMs else MssMotion.ToolbarShadowOutMs,
        easing = MssMotion.Standard,
    ),
    label = "MssToolbarElevation",
)

// =============================================================================
// 6. Animated Expand/Collapse Chevron
//    res/animator/chevron_checked_unchecked.xml & chevron_unchecked_checked.xml
// =============================================================================

private val MssExpandMoreChevronVector: ImageVector by lazy {
    // Exact path from res/drawable/ic_expand_more_22px.xml (960x960 viewport, 22dp size)
    ImageVector.Builder(
        name = "mss_expand_more_22px",
        defaultWidth = 22.dp,
        defaultHeight = 22.dp,
        viewportWidth = 960f,
        viewportHeight = 960f,
    ).apply {
        addPath(
            pathData = PathParser()
                .parsePathString("M480,615L240,375L296,319L480,503L664,319L720,375L480,615Z")
                .toNodes(),
            pathFillType = PathFillType.NonZero,
            fill = SolidColor(Color.White),
        )
    }.build()
}

/**
 * Exact `chevron_unchecked_checked.xml` / `chevron_checked_unchecked.xml`:
 * rotates `0° <-> 180°` over `200ms` using `OvershootInterpolator(tension = 1.0f)`.
 */
@Composable
fun MssAnimatedChevron(
    expanded: Boolean,
    tint: Color = SiriusColors.Muted,
    modifier: Modifier = Modifier,
) {
    val rotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = tween(
            durationMillis = MssMotion.ChevronDurationMs,
            easing = MssMotion.ChevronOvershoot,
        ),
        label = "MssChevronRotation",
    )

    Icon(
        imageVector = MssExpandMoreChevronVector,
        contentDescription = null,
        tint = tint,
        modifier = modifier
            .size(22.dp)
            .graphicsLayer { rotationZ = rotation },
    )
}

// =============================================================================
// 7. Frame-Accurate Compose Canvas Port of res/raw/hourglass.json
//    56x56 viewport, 30fps, 120 frames (4000ms loop)
// =============================================================================

private data class LottieCubicPath(
    val vertices: List<Offset>,
    val inTangents: List<Offset>,
    val outTangents: List<Offset>,
)

private data class LottiePolygonKeyframe(
    val frame: Float,
    val vertices: List<Offset>,
    val easing: Easing,
)

private object MssHourglassGeometry {
    // Watch-back outer hourglass contour (56 cubic Bézier vertices from raw/hourglass.json)
    val frameOuter: LottieCubicPath = LottieCubicPath(
        vertices = listOf(
            Offset(30f, 0f), Offset(32f, 2f), Offset(29.572f, 10.477f), Offset(27.255f, 13.495f),
            Offset(27.255f, 13.495f), Offset(26.763f, 14.032f), Offset(25.198f, 15.765f), Offset(24.427f, 16.643f),
            Offset(24.146f, 16.978f), Offset(24.016f, 17.142f), Offset(23f, 20f), Offset(23f, 20f),
            Offset(23.005f, 20.149f), Offset(24.155f, 22.98f), Offset(24.273f, 23.127f), Offset(24.273f, 23.127f),
            Offset(24.53f, 23.432f), Offset(24.671f, 23.594f), Offset(24.671f, 23.594f), Offset(25.159f, 24.137f),
            Offset(26.674f, 25.769f), Offset(27.138f, 26.283f), Offset(29.499f, 29.407f), Offset(29.499f, 29.407f),
            Offset(29.726f, 29.774f), Offset(32f, 38f), Offset(30f, 40f), Offset(30f, 40f),
            Offset(2f, 40f), Offset(0f, 38f), Offset(2.429f, 29.523f), Offset(4.745f, 26.505f),
            Offset(4.745f, 26.505f), Offset(5.237f, 25.968f), Offset(6.802f, 24.235f), Offset(7.573f, 23.357f),
            Offset(7.854f, 23.022f), Offset(7.984f, 22.858f), Offset(9f, 20f), Offset(9f, 20f),
            Offset(8.995f, 19.851f), Offset(7.845f, 17.02f), Offset(7.727f, 16.873f), Offset(7.727f, 16.873f),
            Offset(7.47f, 16.568f), Offset(7.329f, 16.406f), Offset(7.329f, 16.406f), Offset(6.841f, 15.863f),
            Offset(5.326f, 14.231f), Offset(4.862f, 13.717f), Offset(2.501f, 10.593f), Offset(2.501f, 10.593f),
            Offset(2.274f, 10.226f), Offset(0f, 2f), Offset(2f, 0f), Offset(2f, 0f),
        ),
        inTangents = listOf(
            Offset(0f, 0f), Offset(0f, -1.105f), Offset(1.585f, -2.544f), Offset(0.913f, -1.04f),
            Offset(0f, 0f), Offset(0f, 0f), Offset(0f, 0f), Offset(0f, 0f),
            Offset(0f, 0f), Offset(0f, 0f), Offset(0f, -0.701f), Offset(0f, 0f),
            Offset(0f, 0f), Offset(-0.76f, -0.953f), Offset(-0.04f, -0.049f), Offset(0f, 0f),
            Offset(0f, 0f), Offset(-0.049f, -0.055f), Offset(0f, 0f), Offset(0f, 0f),
            Offset(0f, 0f), Offset(0f, 0f), Offset(-0.631f, -1.041f), Offset(0f, 0f),
            Offset(0f, 0f), Offset(0f, -2.938f), Offset(1.105f, 0f), Offset(0f, 0f),
            Offset(0f, 0f), Offset(0f, 1.105f), Offset(-1.585f, 2.544f), Offset(-0.913f, 1.04f),
            Offset(0f, 0f), Offset(0f, 0f), Offset(0f, 0f), Offset(0f, 0f),
            Offset(0f, 0f), Offset(0f, 0f), Offset(0f, 0.701f), Offset(0f, 0f),
            Offset(0f, 0f), Offset(0.76f, 0.953f), Offset(0.04f, 0.049f), Offset(0f, 0f),
            Offset(0f, 0f), Offset(0.049f, 0.055f), Offset(0f, 0f), Offset(0f, 0f),
            Offset(0f, 0f), Offset(0f, 0f), Offset(0.631f, 1.041f), Offset(0f, 0f),
            Offset(0f, 0f), Offset(0f, 2.938f), Offset(-1.105f, 0f), Offset(0f, 0f),
        ),
        outTangents = listOf(
            Offset(1.105f, 0f), Offset(0f, 3.027f), Offset(-0.661f, 1.023f), Offset(0f, 0f),
            Offset(0f, 0f), Offset(0f, 0f), Offset(0f, 0f), Offset(0f, 0f),
            Offset(0f, 0f), Offset(-0.714f, 0.944f), Offset(0f, 0f), Offset(0f, 0f),
            Offset(0.043f, 0.728f), Offset(0.039f, 0.049f), Offset(0f, 0f), Offset(0f, 0f),
            Offset(0.045f, 0.053f), Offset(0f, 0f), Offset(0f, 0f), Offset(0f, 0f),
            Offset(0f, 0f), Offset(0.982f, 1.11f), Offset(0f, 0f), Offset(0f, 0f),
            Offset(1.479f, 2.463f), Offset(0f, 1.105f), Offset(0f, 0f), Offset(0f, 0f),
            Offset(-1.105f, 0f), Offset(0f, -3.027f), Offset(0.66f, -1.023f), Offset(0f, 0f),
            Offset(0f, 0f), Offset(0f, 0f), Offset(0f, 0f), Offset(0f, 0f),
            Offset(0f, 0f), Offset(0.714f, -0.945f), Offset(0f, 0f), Offset(0f, 0f),
            Offset(-0.043f, -0.728f), Offset(-0.039f, -0.049f), Offset(0f, 0f), Offset(0f, 0f),
            Offset(-0.045f, -0.053f), Offset(0f, 0f), Offset(0f, 0f), Offset(0f, 0f),
            Offset(0f, 0f), Offset(-0.982f, -1.11f), Offset(0f, 0f), Offset(0f, 0f),
            Offset(-1.479f, -2.463f), Offset(0f, -1.105f), Offset(0f, 0f), Offset(0f, 0f),
        ),
    )

    // Watch-back inner cutout contour (51 cubic Bézier vertices from raw/hourglass.json)
    val frameInner: LottieCubicPath = LottieCubicPath(
        vertices = listOf(
            Offset(27.833f, 4f), Offset(4.166f, 4f), Offset(4.25f, 4.447f), Offset(5.684f, 8.133f),
            Offset(5.684f, 8.133f), Offset(6.072f, 8.761f), Offset(8.161f, 11.404f), Offset(8.161f, 11.404f),
            Offset(9.996f, 13.387f), Offset(10.356f, 13.79f), Offset(10.677f, 14.165f), Offset(10.973f, 14.526f),
            Offset(13f, 20f), Offset(13f, 20f), Offset(11.174f, 25.271f), Offset(11.174f, 25.271f),
            Offset(11.014f, 25.474f), Offset(10.685f, 25.869f), Offset(10.128f, 26.511f), Offset(9.248f, 27.501f),
            Offset(7.75f, 29.147f), Offset(7.462f, 29.478f), Offset(5.806f, 31.665f), Offset(4.232f, 35.638f),
            Offset(4.232f, 35.638f), Offset(4.167f, 36f), Offset(27.834f, 36f), Offset(27.75f, 35.553f),
            Offset(26.316f, 31.867f), Offset(26.316f, 31.867f), Offset(25.928f, 31.239f), Offset(23.839f, 28.596f),
            Offset(23.839f, 28.596f), Offset(22.004f, 26.613f), Offset(21.644f, 26.21f), Offset(21.323f, 25.835f),
            Offset(21.027f, 25.474f), Offset(19f, 20f), Offset(19f, 20f), Offset(20.826f, 14.729f),
            Offset(20.826f, 14.729f), Offset(20.986f, 14.526f), Offset(21.315f, 14.131f), Offset(21.872f, 13.489f),
            Offset(22.752f, 12.499f), Offset(24.251f, 10.853f), Offset(24.538f, 10.522f), Offset(26.194f, 8.335f),
            Offset(27.768f, 4.362f), Offset(27.768f, 4.362f), Offset(27.833f, 4f),
        ),
        inTangents = listOf(
            Offset(0f, 0f), Offset(0f, 0f), Offset(0f, 0f), Offset(-0.683f, -1.152f),
            Offset(0f, 0f), Offset(0f, 0f), Offset(-0.895f, -0.987f), Offset(0f, 0f),
            Offset(0f, 0f), Offset(0f, 0f), Offset(0f, 0f), Offset(0f, 0f),
            Offset(0f, -1.774f), Offset(0f, 0f), Offset(1.194f, -1.578f), Offset(0f, 0f),
            Offset(0f, 0f), Offset(0f, 0f), Offset(0f, 0f), Offset(0f, 0f),
            Offset(0f, 0f), Offset(0f, 0f), Offset(0.459f, -0.71f), Offset(0.281f, -1.411f),
            Offset(0f, 0f), Offset(0f, 0f), Offset(0f, 0f), Offset(0f, 0f),
            Offset(0.682f, 1.152f), Offset(0f, 0f), Offset(0f, 0f), Offset(0.895f, 0.987f),
            Offset(0f, 0f), Offset(0f, 0f), Offset(0f, 0f), Offset(0f, 0f),
            Offset(0f, 0f), Offset(0f, 1.774f), Offset(0f, 0f), Offset(-1.194f, 1.578f),
            Offset(0f, 0f), Offset(0f, 0f), Offset(0f, 0f), Offset(0f, 0f),
            Offset(0f, 0f), Offset(0f, 0f), Offset(0f, 0f), Offset(-0.459f, 0.71f),
            Offset(-0.281f, 1.411f), Offset(0f, 0f), Offset(0f, 0f),
        ),
        outTangents = listOf(
            Offset(0f, 0f), Offset(0f, 0f), Offset(0.269f, 1.295f), Offset(0f, 0f),
            Offset(0f, 0f), Offset(0.539f, 0.839f), Offset(0f, 0f), Offset(0f, 0f),
            Offset(0f, 0f), Offset(0f, 0f), Offset(0f, 0f), Offset(1.326f, 1.664f),
            Offset(0f, 0f), Offset(0f, 1.7f), Offset(0f, 0f), Offset(0f, 0f),
            Offset(0f, 0f), Offset(0f, 0f), Offset(0f, 0f), Offset(0f, 0f),
            Offset(0f, 0f), Offset(-0.659f, 0.771f), Offset(-0.76f, 1.221f), Offset(0f, 0f),
            Offset(0f, 0f), Offset(0f, 0f), Offset(0f, 0f), Offset(-0.269f, -1.295f),
            Offset(0f, 0f), Offset(0f, 0f), Offset(-0.539f, -0.839f), Offset(0f, 0f),
            Offset(0f, 0f), Offset(0f, 0f), Offset(0f, 0f), Offset(0f, 0f),
            Offset(-1.327f, -1.664f), Offset(0f, 0f), Offset(0f, -1.7f), Offset(0f, 0f),
            Offset(0f, 0f), Offset(0f, 0f), Offset(0f, 0f), Offset(0f, 0f),
            Offset(0f, 0f), Offset(0f, 0f), Offset(0.659f, -0.771f), Offset(0.76f, -1.22f),
            Offset(0f, 0f), Offset(0f, 0f), Offset(0f, 0f),
        ),
    )

    // bottom-sand static bulb (identity transform)
    val bottomSand: LottieCubicPath = LottieCubicPath(
        vertices = listOf(
            Offset(16f, 19f), Offset(18f, 15f), Offset(21.501f, 10.822f), Offset(25f, 6f),
            Offset(7f, 6f), Offset(10.494f, 10.822f), Offset(14f, 15f), Offset(16f, 19f),
        ),
        inTangents = listOf(
            Offset(0f, 0f), Offset(-0.846f, 1.934f), Offset(-1.154f, 1.103f), Offset(-0.378f, 1.447f),
            Offset(1.054f, -0.005f), Offset(-1.12f, -1.117f), Offset(-0.618f, -1.402f), Offset(-1f, -0.001f),
        ),
        outTangents = listOf(
            Offset(1f, 0.001f), Offset(0.612f, -1.398f), Offset(1.222f, -1.169f), Offset(-1.055f, 0.003f),
            Offset(0.378f, 1.444f), Offset(1.091f, 1.089f), Offset(0.865f, 1.962f), Offset(0f, 0f),
        ),
    )

    // top-sand static bulb (group transform: p=[16, 27.5], a=[16, 27.5], s=[100, -100])
    val topSand: LottieCubicPath = LottieCubicPath(
        vertices = listOf(
            Offset(16f, 33.999f), Offset(18f, 30.002f), Offset(21.501f, 25.823f), Offset(25f, 21.002f),
            Offset(7f, 21.002f), Offset(10.494f, 25.823f), Offset(14f, 30.002f), Offset(16f, 33.999f),
        ),
        inTangents = listOf(
            Offset(0f, 0f), Offset(-0.846f, 1.934f), Offset(-1.154f, 1.103f), Offset(-0.378f, 1.447f),
            Offset(1.054f, -0.005f), Offset(-1.12f, -1.117f), Offset(-0.618f, -1.402f), Offset(-1f, 0f),
        ),
        outTangents = listOf(
            Offset(1f, 0.001f), Offset(0.612f, -1.398f), Offset(1.222f, -1.168f), Offset(-1.055f, 0.003f),
            Offset(0.378f, 1.443f), Offset(1.091f, 1.089f), Offset(0.865f, 1.961f), Offset(0f, 0f),
        ),
    )

    // Rotation ease-in-out from Watch-all.ks.r: o=[0.42, 0], i=[0.58, 1]
    val rotationEasing: Easing = lottieBezierEasing(0.42f, 0f, 0.58f, 1f)

    // Exact polygon keyframes for top-white mask (group: p=[16.036, 27.501], a=[9.964, 7.5], r=180)
    val topMaskKeyframes: List<LottiePolygonKeyframe> = listOf(
        LottiePolygonKeyframe(
            frame = 0f,
            vertices = listOf(
                Offset(-0.072f, 0f), Offset(9.879f, 0f), Offset(19.928f, 0f),
                Offset(12.298f, 0f), Offset(9.879f, 0f), Offset(7.526f, 0f), Offset(-0.072f, 0f),
            ),
            easing = LinearEasing,
        ),
        LottiePolygonKeyframe(
            frame = 12f,
            vertices = listOf(
                Offset(-0.072f, 0f), Offset(9.879f, 0f), Offset(19.928f, 0f),
                Offset(19.928f, 0f), Offset(9.879f, 0f), Offset(-0.072f, 0f), Offset(-0.072f, 0f),
            ),
            easing = lottieBezierEasing(0.58f, -0.23f, 1f, 1f),
        ),
        LottiePolygonKeyframe(
            frame = 51f,
            vertices = listOf(
                Offset(-0.072f, 0f), Offset(9.879f, 0f), Offset(19.928f, 0f),
                Offset(9.928f, 15f), Offset(9.928f, 15f), Offset(9.928f, 15f), Offset(-0.072f, 0f),
            ),
            easing = LinearEasing,
        ),
        LottiePolygonKeyframe(
            frame = 72f,
            vertices = listOf(
                Offset(-0.072f, 0f), Offset(9.879f, 0f), Offset(19.928f, 0f),
                Offset(9.928f, 15f), Offset(9.928f, 15f), Offset(9.928f, 15f), Offset(-0.072f, 0f),
            ),
            easing = lottieBezierEasing(0.68f, -0.1f, 1f, 1f),
        ),
        LottiePolygonKeyframe(
            frame = 111f,
            vertices = List(7) { Offset(9.928f, 15f) },
            easing = LinearEasing,
        ),
    )

    // Exact polygon keyframes for bottom-white mask (group: p=[16.036, 12.5], a=[9.964, 7.5], r=0)
    val bottomMask1Keyframes: List<LottiePolygonKeyframe> = listOf(
        LottiePolygonKeyframe(
            frame = 0f,
            vertices = listOf(
                Offset(0f, 0f), Offset(9.915f, 0f), Offset(19.928f, 0f), Offset(16.008f, 5.879f),
                Offset(13.3f, 9.941f), Offset(9.928f, 15f), Offset(6.606f, 9.982f), Offset(0f, 0f),
            ),
            easing = LinearEasing,
        ),
        LottiePolygonKeyframe(
            frame = 12f,
            vertices = listOf(
                Offset(-0.072f, 0f), Offset(9.879f, 0f), Offset(19.928f, 0f), Offset(16.008f, 5.879f),
                Offset(13.3f, 9.941f), Offset(9.928f, 15f), Offset(6.582f, 9.982f), Offset(-0.072f, 0f),
            ),
            easing = lottieBezierEasing(0.5f, -0.315f, 1f, 1f),
        ),
        LottiePolygonKeyframe(
            frame = 51f,
            vertices = List(8) { Offset(9.928f, 15f) },
            easing = LinearEasing,
        ),
    )

    // Exact polygon keyframes for bottom-white-2 mask (group: p=[16.036, 12.5], a=[9.964, 7.5], r=0)
    val bottomMask2Keyframes: List<LottiePolygonKeyframe> = listOf(
        LottiePolygonKeyframe(
            frame = 0f,
            vertices = listOf(
                Offset(0f, 0f), Offset(9.915f, 0f), Offset(19.928f, 0f), Offset(16.008f, 5.879f),
                Offset(13.3f, 9.941f), Offset(9.928f, 15f), Offset(6.606f, 9.982f), Offset(0f, 0f),
            ),
            easing = LinearEasing,
        ),
        LottiePolygonKeyframe(
            frame = 12f,
            vertices = listOf(
                Offset(-0.072f, 0f), Offset(9.879f, 0f), Offset(19.928f, 0f), Offset(16.008f, 5.879f),
                Offset(13.3f, 9.941f), Offset(9.928f, 15f), Offset(6.582f, 9.982f), Offset(-0.072f, 0f),
            ),
            easing = lottieBezierEasing(0.53f, -0.27f, 1f, 1f),
        ),
        LottiePolygonKeyframe(
            frame = 51f,
            vertices = List(8) { Offset(9.928f, 15f) },
            easing = LinearEasing,
        ),
        LottiePolygonKeyframe(
            frame = 72f,
            vertices = listOf(
                Offset(-0.072f, 0f), Offset(-0.072f, 0f), Offset(9.964f, 0f), Offset(19.928f, 0f),
                Offset(19.928f, 0f), Offset(19.928f, 0f), Offset(-0.072f, 0f), Offset(-0.072f, 0f),
            ),
            easing = lottieBezierEasing(0.645f, -0.205f, 1f, 1f),
        ),
        LottiePolygonKeyframe(
            frame = 111f,
            vertices = listOf(
                Offset(9.964f, 15f), Offset(9.964f, 15f), Offset(9.964f, 15f), Offset(9.964f, 15f),
                Offset(9.964f, 15f), Offset(19.928f, 0f), Offset(-0.072f, 0f), Offset(9.964f, 15f),
            ),
            easing = LinearEasing,
        ),
    )

    // Pre-built static paths in Watch-all local space (0..32 x 0..40)
    val framePath: Path by lazy {
        Path().apply {
            fillType = PathFillType.EvenOdd
            // Watch-back transform: r = 180 around (16, 20) => (32 - x, 40 - y), tangents (-dx, -dy)
            addLottieCubicPath(frameOuter, { Offset(32f - it.x, 40f - it.y) }, { Offset(-it.x, -it.y) })
            addLottieCubicPath(frameInner, { Offset(32f - it.x, 40f - it.y) }, { Offset(-it.x, -it.y) })
        }
    }

    val topSandPath: Path by lazy {
        Path().apply {
            fillType = PathFillType.NonZero
            // top-sand transform: p=[16, 27.5], a=[16, 27.5], s=[100, -100] => (x, 55 - y), tangents (dx, -dy)
            addLottieCubicPath(topSand, { Offset(it.x, 55f - it.y) }, { Offset(it.x, -it.y) })
        }
    }

    val bottomSandPath: Path by lazy {
        Path().apply {
            fillType = PathFillType.NonZero
            // bottom-sand transform: identity
            addLottieCubicPath(bottomSand, { it }, { it })
        }
    }

    fun rotationForFrame(frame: Float): Float = when {
        frame < 18f -> 180f * rotationEasing.transform((frame / 18f).coerceIn(0f, 1f))
        frame < 60f -> 180f
        frame < 78f -> 180f + 180f * rotationEasing.transform(((frame - 60f) / 18f).coerceIn(0f, 1f))
        else -> 360f
    }

    /**
     * Populates [target] with the interpolated polygon in `Watch-all` local space.
     * Returns `true` if the resulting mask has non-zero area and should be subtracted.
     */
    fun buildMaskPath(
        keyframes: List<LottiePolygonKeyframe>,
        frame: Float,
        target: Path,
        transformPoint: (Offset) -> Offset,
    ): Boolean {
        target.reset()
        val lastIdx = keyframes.lastIndex
        val startKf: LottiePolygonKeyframe
        val endKf: LottiePolygonKeyframe
        val u: Float

        if (frame <= keyframes.first().frame) {
            startKf = keyframes.first()
            endKf = startKf
            u = 0f
        } else if (frame >= keyframes[lastIdx].frame) {
            startKf = keyframes[lastIdx]
            endKf = startKf
            u = 0f
        } else {
            var seg = 0
            for (k in 0 until lastIdx) {
                if (frame >= keyframes[k].frame && frame <= keyframes[k + 1].frame) {
                    seg = k
                    break
                }
            }
            startKf = keyframes[seg]
            endKf = keyframes[seg + 1]
            val span = (endKf.frame - startKf.frame).coerceAtLeast(0.001f)
            val rawT = ((frame - startKf.frame) / span).coerceIn(0f, 1f)
            u = startKf.easing.transform(rawT).coerceIn(0f, 1f)
        }

        val count = startKf.vertices.size
        var minX = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY

        for (i in 0 until count) {
            val a = startKf.vertices[i]
            val b = endKf.vertices[i]
            val local = Offset(
                x = a.x + (b.x - a.x) * u,
                y = a.y + (b.y - a.y) * u,
            )
            val mapped = transformPoint(local)
            if (mapped.x < minX) minX = mapped.x
            if (mapped.x > maxX) maxX = mapped.x
            if (mapped.y < minY) minY = mapped.y
            if (mapped.y > maxY) maxY = mapped.y
            if (i == 0) {
                target.moveTo(mapped.x, mapped.y)
            } else {
                target.lineTo(mapped.x, mapped.y)
            }
        }
        target.close()
        return (maxX - minX) > 0.05f && (maxY - minY) > 0.05f
    }

    private fun Path.addLottieCubicPath(
        data: LottieCubicPath,
        mapPoint: (Offset) -> Offset,
        mapTangent: (Offset) -> Offset,
    ) {
        val n = data.vertices.size
        if (n == 0) return
        val first = mapPoint(data.vertices[0])
        moveTo(first.x, first.y)
        for (k in 0 until n) {
            val next = (k + 1) % n
            val p0 = mapPoint(data.vertices[k])
            val p3 = mapPoint(data.vertices[next])
            val o0 = mapTangent(data.outTangents[k])
            val i1 = mapTangent(data.inTangents[next])
            val c1 = Offset(p0.x + o0.x, p0.y + o0.y)
            val c2 = Offset(p3.x + i1.x, p3.y + i1.y)
            cubicTo(c1.x, c1.y, c2.x, c2.y, p3.x, p3.y)
        }
        close()
    }
}

/**
 * Frame-accurate pure Compose Canvas port of MSS `res/raw/hourglass.json`
 * (`56×56`, `30fps`, `120` frames = `4000ms` loop).
 *
 * Uses boolean `PathOperation.Difference` masking so the draining/filling sand
 * composites cleanly on any light, dark, or tinted surface on both Android and iOS.
 */
@Composable
fun MssHourglassAnimation(
    modifier: Modifier = Modifier,
    tint: Color = SiriusColors.Accent,
) {
    val infiniteTransition = rememberInfiniteTransition(label = "MssHourglass")
    val frame by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = MssMotion.HourglassTotalFrames.toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = MssMotion.HourglassCycleMs,
                easing = LinearEasing,
            ),
            repeatMode = RepeatMode.Restart,
        ),
        label = "MssHourglassFrame",
    )

    val topMask = remember { Path() }
    val bottomMask1 = remember { Path() }
    val bottomMask2 = remember { Path() }
    val visibleTopSand = remember { Path() }
    val visibleBottomSand = remember { Path() }
    val tempBottomSand = remember { Path() }

    Canvas(modifier = modifier.size(56.dp)) {
        val currentFrame = frame % MssMotion.HourglassTotalFrames.toFloat()
        val scale = min(size.width, size.height) / 56f
        val rotation = MssHourglassGeometry.rotationForFrame(currentFrame)

        // Build masks in Watch-all local space
        // top-white transform: p=[16.036, 27.501], a=[9.964, 7.5], r=180 => (26 - x, 35.001 - y)
        val hasTopMask = MssHourglassGeometry.buildMaskPath(
            keyframes = MssHourglassGeometry.topMaskKeyframes,
            frame = currentFrame,
            target = topMask,
            transformPoint = { Offset(26f - it.x, 35.001f - it.y) },
        )

        // bottom-white & bottom-white-2 transform: p=[16.036, 12.5], a=[9.964, 7.5], r=0 => (x + 6.072, y + 5.0)
        val hasBottomMask1 = MssHourglassGeometry.buildMaskPath(
            keyframes = MssHourglassGeometry.bottomMask1Keyframes,
            frame = currentFrame,
            target = bottomMask1,
            transformPoint = { Offset(it.x + 6.072f, it.y + 5f) },
        )
        val hasBottomMask2 = MssHourglassGeometry.buildMaskPath(
            keyframes = MssHourglassGeometry.bottomMask2Keyframes,
            frame = currentFrame,
            target = bottomMask2,
            transformPoint = { Offset(it.x + 6.072f, it.y + 5f) },
        )

        // Subtract active masks from top-sand and bottom-sand
        visibleTopSand.reset()
        if (hasTopMask) {
            visibleTopSand.op(MssHourglassGeometry.topSandPath, topMask, PathOperation.Difference)
        } else {
            visibleTopSand.addPath(MssHourglassGeometry.topSandPath)
        }

        visibleBottomSand.reset()
        if (hasBottomMask1 && hasBottomMask2) {
            tempBottomSand.reset()
            tempBottomSand.op(MssHourglassGeometry.bottomSandPath, bottomMask1, PathOperation.Difference)
            visibleBottomSand.op(tempBottomSand, bottomMask2, PathOperation.Difference)
        } else if (hasBottomMask1) {
            visibleBottomSand.op(MssHourglassGeometry.bottomSandPath, bottomMask1, PathOperation.Difference)
        } else if (hasBottomMask2) {
            visibleBottomSand.op(MssHourglassGeometry.bottomSandPath, bottomMask2, PathOperation.Difference)
        } else {
            visibleBottomSand.addPath(MssHourglassGeometry.bottomSandPath)
        }

        withTransform({
            translate(left = size.width / 2f, top = size.height / 2f)
            scale(scaleX = scale, scaleY = scale, pivot = Offset.Zero)
            rotate(degrees = rotation, pivot = Offset.Zero)
            translate(left = -16f, top = -20f)
        }) {
            drawPath(path = MssHourglassGeometry.framePath, color = tint)
            drawPath(path = visibleTopSand, color = tint)
            drawPath(path = visibleBottomSand, color = tint)
        }
    }
}

// =============================================================================
// 8. MSS Shimmer & Loading Skeletons
//    com/eventicious/compose/g1.java + attendee_item / schedule / events_item_view
// =============================================================================

/**
 * Exact MSS Compose shimmer sweep from `com/eventicious/compose/g1.java`:
 * diagonal linear gradient sweeping `-1.0f -> +2.0f` over `1000ms` (`LinearEasing`, `RepeatMode.Restart`).
 */
@Composable
fun MssShimmerBox(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(8.dp),
) {
    val dark = SiriusColors.isDark
    val baseColor = if (dark) MssMotion.ShimmerBaseDark else MssMotion.ShimmerBaseLight
    val highlightColor = if (dark) MssMotion.ShimmerHighlightDark else MssMotion.ShimmerSheenLight
    val midTint = if (dark) MssMotion.ShimmerBaseDark else MssMotion.ShimmerHighlightLight

    val transition = rememberInfiniteTransition(label = "MssShimmer")
    val progress by transition.animateFloat(
        initialValue = -1.0f,
        targetValue = 2.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = MssMotion.ShimmerDurationMs,
                easing = LinearEasing,
            ),
            repeatMode = RepeatMode.Restart,
        ),
        label = "MssShimmerProgress",
    )

    Box(
        modifier = modifier
            .clip(shape)
            .drawBehind {
                drawRect(color = baseColor)
                val w = size.width
                val h = size.height
                if (w > 0f && h > 0f) {
                    val startOffset = Offset((progress - 0.5f) * w, (progress - 0.5f) * h)
                    val endOffset = Offset((progress + 0.5f) * w, (progress + 0.5f) * h)
                    drawRect(
                        brush = Brush.linearGradient(
                            colors = listOf(midTint.copy(alpha = 0f), highlightColor, midTint.copy(alpha = 0f)),
                            start = startOffset,
                            end = endOffset,
                            tileMode = TileMode.Clamp,
                        ),
                    )
                }
            },
    )
}

/**
 * Loading skeleton matching `res/layout/attendee_item.xml`:
 * `56.dp` circular avatar (`cornerRadius = 28dp`), 3-line info block, top-aligned `24.dp` star placeholder,
 * and MSS row dividers.
 */
@Composable
fun MssAttendeesLoadingSkeleton(
    count: Int = 6,
    modifier: Modifier = Modifier,
) {
    val nameWidths = remember { listOf(0.62f, 0.74f, 0.56f, 0.68f, 0.52f, 0.70f) }
    val subWidths = remember { listOf(0.46f, 0.58f, 0.40f, 0.50f, 0.44f, 0.54f) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(SiriusColors.Surface),
    ) {
        for (i in 0 until count.coerceAtLeast(1)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 12.dp),
                verticalAlignment = Alignment.Top,
            ) {
                MssShimmerBox(
                    modifier = Modifier.size(56.dp),
                    shape = CircleShape,
                )
                Spacer(Modifier.width(12.dp))
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(top = 2.dp),
                ) {
                    MssShimmerBox(
                        modifier = Modifier
                            .fillMaxWidth(nameWidths[i % nameWidths.size])
                            .height(15.dp),
                        shape = RoundedCornerShape(6.dp),
                    )
                    Spacer(Modifier.height(7.dp))
                    MssShimmerBox(
                        modifier = Modifier
                            .fillMaxWidth(subWidths[i % subWidths.size])
                            .height(12.dp),
                        shape = RoundedCornerShape(6.dp),
                    )
                    Spacer(Modifier.height(6.dp))
                    MssShimmerBox(
                        modifier = Modifier
                            .fillMaxWidth(0.32f)
                            .height(11.dp),
                        shape = RoundedCornerShape(6.dp),
                    )
                }
                Spacer(Modifier.width(10.dp))
                MssShimmerBox(
                    modifier = Modifier.size(24.dp),
                    shape = CircleShape,
                )
            }
            if (i < count - 1) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 80.dp)
                        .height(0.8.dp)
                        .background(SiriusColors.Line),
                )
            }
        }
    }
}

/**
 * Loading skeleton matching `regular_schedule_report_view.xml` / `regular_schedule_event_view.xml`:
 * left time gutter (`52.dp`) + solid MSS session card with location badge, 2-line title, tags, and star icon.
 */
@Composable
fun MssSessionsLoadingSkeleton(
    count: Int = 5,
    modifier: Modifier = Modifier,
) {
    val title1Widths = remember { listOf(0.88f, 0.78f, 0.92f, 0.82f, 0.86f) }
    val title2Widths = remember { listOf(0.56f, 0.64f, 0.48f, 0.60f, 0.52f) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        for (i in 0 until count.coerceAtLeast(1)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
            ) {
                Column(
                    modifier = Modifier
                        .width(52.dp)
                        .padding(top = 6.dp),
                    horizontalAlignment = Alignment.End,
                ) {
                    MssShimmerBox(
                        modifier = Modifier
                            .width(40.dp)
                            .height(14.dp),
                        shape = RoundedCornerShape(5.dp),
                    )
                    Spacer(Modifier.height(5.dp))
                    MssShimmerBox(
                        modifier = Modifier
                            .width(34.dp)
                            .height(11.dp),
                        shape = RoundedCornerShape(5.dp),
                    )
                }
                Spacer(Modifier.width(10.dp))
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(SiriusColors.Surface)
                        .border(0.8.dp, SiriusColors.Line, RoundedCornerShape(8.dp))
                        .padding(12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        MssShimmerBox(
                            modifier = Modifier
                                .width(92.dp)
                                .height(20.dp),
                            shape = RoundedCornerShape(6.dp),
                        )
                        Spacer(Modifier.weight(1f))
                        MssShimmerBox(
                            modifier = Modifier.size(22.dp),
                            shape = CircleShape,
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    MssShimmerBox(
                        modifier = Modifier
                            .fillMaxWidth(title1Widths[i % title1Widths.size])
                            .height(15.dp),
                        shape = RoundedCornerShape(6.dp),
                    )
                    Spacer(Modifier.height(6.dp))
                    MssShimmerBox(
                        modifier = Modifier
                            .fillMaxWidth(title2Widths[i % title2Widths.size])
                            .height(15.dp),
                        shape = RoundedCornerShape(6.dp),
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        MssShimmerBox(
                            modifier = Modifier
                                .width(68.dp)
                                .height(20.dp),
                            shape = RoundedCornerShape(10.dp),
                        )
                        MssShimmerBox(
                            modifier = Modifier
                                .width(84.dp)
                                .height(20.dp),
                            shape = RoundedCornerShape(10.dp),
                        )
                    }
                }
            }
        }
    }
}

/**
 * Loading skeleton matching `res/layout/events_item_view.xml`:
 * `8.dp` card with top `6.dp` header container (`60.dp × 60.dp` `14.dp`-radius icon + 2-line title + status pill)
 * and bottom time & location metadata rows (`16.dp` icon + label).
 */
@Composable
fun MssEventsLoadingSkeleton(
    count: Int = 4,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        for (i in 0 until count.coerceAtLeast(1)) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(SiriusColors.Surface)
                    .border(0.8.dp, SiriusColors.Line, RoundedCornerShape(8.dp)),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(2.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(SiriusColors.SurfaceAlt.copy(alpha = 0.55f))
                        .padding(horizontal = 10.dp, vertical = 10.dp),
                ) {
                    Box(modifier = Modifier.fillMaxWidth()) {
                        MssShimmerBox(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .width(64.dp)
                                .height(12.dp),
                            shape = RoundedCornerShape(4.dp),
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        MssShimmerBox(
                            modifier = Modifier.size(60.dp),
                            shape = RoundedCornerShape(14.dp),
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            MssShimmerBox(
                                modifier = Modifier
                                    .fillMaxWidth(0.86f)
                                    .height(16.dp),
                                shape = RoundedCornerShape(6.dp),
                            )
                            Spacer(Modifier.height(8.dp))
                            MssShimmerBox(
                                modifier = Modifier
                                    .fillMaxWidth(0.58f)
                                    .height(16.dp),
                                shape = RoundedCornerShape(6.dp),
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        MssShimmerBox(
                            modifier = Modifier.size(16.dp),
                            shape = CircleShape,
                        )
                        Spacer(Modifier.width(8.dp))
                        MssShimmerBox(
                            modifier = Modifier
                                .fillMaxWidth(0.48f)
                                .height(13.dp),
                            shape = RoundedCornerShape(5.dp),
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        MssShimmerBox(
                            modifier = Modifier.size(16.dp),
                            shape = CircleShape,
                        )
                        Spacer(Modifier.width(8.dp))
                        MssShimmerBox(
                            modifier = Modifier
                                .fillMaxWidth(0.66f)
                                .height(13.dp),
                            shape = RoundedCornerShape(5.dp),
                        )
                    }
                }
            }
        }
    }
}

// =============================================================================
// 9. Animated MSS Favorite Star Toggle
//    res/drawable/icon_favorite_24.xml + res/color/favorite_button_tint.xml
// =============================================================================

private val MssFavoriteStarVector: ImageVector by lazy {
    // Exact path from res/drawable/icon_favorite_24.xml (48x48 viewport, 24dp size)
    ImageVector.Builder(
        name = "mss_icon_favorite_24",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 48f,
        viewportHeight = 48f,
    ).apply {
        addPath(
            pathData = PathParser()
                .parsePathString(
                    "M24.132,38.38l9.17,4.82c2.445,1.286 4.803,-0.425 4.336,-3.149" +
                        "L35.886,29.84c0.017,0.1 0.047,0.009 -0.025,0.08l7.419,-7.233" +
                        "c1.977,-1.927 1.079,-4.699 -1.656,-5.096L31.371,16.1" +
                        "c0.1,0.015 0.022,-0.042 0.067,0.049l-4.586,-9.291" +
                        "c-1.222,-2.476 -4.135,-2.478 -5.358,0l-4.585,9.29" +
                        "c0.044,-0.09 -0.033,-0.033 0.067,-0.048L6.722,17.59" +
                        "c-2.732,0.397 -3.634,3.167 -1.656,5.096l7.42,7.232" +
                        "c-0.072,-0.07 -0.043,0.02 -0.026,-0.079L10.71,40.051" +
                        "c-0.467,2.722 1.889,4.436 4.335,3.15l9.17,-4.822" +
                        "c-0.089,0.047 0.007,0.047 -0.082,0z",
                )
                .toNodes(),
            pathFillType = PathFillType.NonZero,
            fill = SolidColor(Color.White),
        )
    }.build()
}

/**
 * Exact MSS favorite star button (`icon_favorite_24.xml`, `#FFD900` active / `colorOnSurfaceVariant @ 40%`
 * inactive) with a crisp spring pop + subtle halo pulse on activation.
 */
@Composable
fun MssFavoriteToggle(
    isFavorite: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val inactiveTint = if (SiriusColors.isDark) {
        SiriusColors.Muted.copy(alpha = 0.45f)
    } else {
        Color(0xFF8F9DAD).copy(alpha = 0.40f)
    }
    val tint by animateColorAsState(
        targetValue = if (isFavorite) MssMotion.SunflowerYellow else inactiveTint,
        animationSpec = tween(
            durationMillis = MssMotion.ShortAnimMs,
            easing = MssMotion.Standard,
        ),
        label = "MssFavoriteTint",
    )

    val scaleAnim = remember { Animatable(1f) }
    val ringProgress = remember { Animatable(0f) }
    var initialized by remember { mutableStateOf(false) }

    LaunchedEffect(isFavorite) {
        if (!initialized) {
            initialized = true
            return@LaunchedEffect
        }
        if (isFavorite) {
            launch {
                ringProgress.snapTo(0f)
                ringProgress.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(
                        durationMillis = MssMotion.FavoritePopMs,
                        easing = MssMotion.Decelerate,
                    ),
                )
                ringProgress.snapTo(0f)
            }
            scaleAnim.animateTo(
                targetValue = 1f,
                animationSpec = keyframes {
                    durationMillis = MssMotion.FavoritePopMs
                    0.76f at 45 using MssMotion.Accelerate
                    1.28f at 135 using MssMotion.Decelerate
                    0.95f at 205 using MssMotion.Standard
                    1.0f at MssMotion.FavoritePopMs
                },
            )
        } else {
            scaleAnim.animateTo(
                targetValue = 1f,
                animationSpec = keyframes {
                    durationMillis = 160
                    0.85f at 60 using MssMotion.Standard
                    1.0f at 160 using MssMotion.Standard
                },
            )
        }
    }

    Box(
        modifier = modifier
            .size(40.dp)
            .clip(CircleShape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onToggle,
            ),
        contentAlignment = Alignment.Center,
    ) {
        val ring = ringProgress.value
        if (ring > 0.001f && ring < 0.999f) {
            Canvas(modifier = Modifier.size(36.dp)) {
                drawCircle(
                    color = MssMotion.SunflowerYellow.copy(alpha = (1f - ring) * 0.42f),
                    radius = (size.minDimension / 2f) * (0.38f + 0.62f * ring),
                )
            }
        }
        Icon(
            imageVector = MssFavoriteStarVector,
            contentDescription = if (isFavorite) "Убрать из избранного" else "В избранное",
            tint = tint,
            modifier = Modifier
                .size(24.dp)
                .graphicsLayer {
                    scaleX = scaleAnim.value
                    scaleY = scaleAnim.value
                },
        )
    }
}

// =============================================================================
// 10. Expandable Card Content
//     animateContentSize + smooth vertical expand/collapse + alpha fade
// =============================================================================

/**
 * Smooth MSS expandable card section combining `animateContentSize` with vertical
 * height reveal and opacity crossfade.
 */
@Composable
fun MssExpandableCardContent(
    expanded: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .animateContentSize(
                animationSpec = tween(
                    durationMillis = MssMotion.ExpandDurationMs,
                    easing = MssMotion.FastOutExtraSlowIn,
                ),
            ),
    ) {
        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(
                animationSpec = tween(
                    durationMillis = MssMotion.ExpandDurationMs,
                    easing = MssMotion.FastOutExtraSlowIn,
                ),
                expandFrom = Alignment.Top,
            ) + fadeIn(
                animationSpec = tween(
                    durationMillis = MssMotion.ExpandDurationMs,
                    easing = MssMotion.Standard,
                ),
            ),
            exit = shrinkVertically(
                animationSpec = tween(
                    durationMillis = MssMotion.CollapseDurationMs,
                    easing = MssMotion.Standard,
                ),
                shrinkTowards = Alignment.Top,
            ) + fadeOut(
                animationSpec = tween(
                    durationMillis = 150,
                    easing = MssMotion.Standard,
                ),
            ),
        ) {
            content()
        }
    }
}

// =============================================================================
// 11. Animated Progress Bar & Completable Progress Overlay
//     res/layout/completable_progress_view.xml + CompletableProgressView.java
// =============================================================================

/**
 * Smoothly animated MSS progress bar (`8.dp` corner radius aligned with `completable_progress_view.xml`,
 * `300ms` `FastOutExtraSlowIn` fill transition, and completion pulse when reaching `1.0f`).
 */
@Composable
fun MssAnimatedProgressBar(
    progress: Float,
    trackColor: Color = SiriusColors.SoftBg,
    fillColor: Color = SiriusColors.Accent,
    modifier: Modifier = Modifier,
) {
    val clamped = progress.coerceIn(0f, 1f)
    val animatedProgress by animateFloatAsState(
        targetValue = clamped,
        animationSpec = tween(
            durationMillis = MssMotion.ProgressAnimateMs,
            easing = MssMotion.FastOutExtraSlowIn,
        ),
        label = "MssProgressFill",
    )
    val completionPulse = remember { Animatable(0f) }
    var wasCompleted by remember { mutableStateOf(clamped >= 0.999f) }

    LaunchedEffect(clamped >= 0.999f) {
        val isNowCompleted = clamped >= 0.999f
        if (isNowCompleted && !wasCompleted) {
            completionPulse.snapTo(0f)
            completionPulse.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = MssMotion.ProgressCompleteHoldMs,
                    easing = MssMotion.Decelerate,
                ),
            )
            completionPulse.snapTo(0f)
        }
        wasCompleted = isNowCompleted
    }

    val shape = RoundedCornerShape(8.dp)
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(6.dp)
            .clip(shape),
    ) {
        val radius = CornerRadius(size.height / 2f, size.height / 2f)
        drawRoundRect(
            color = trackColor,
            cornerRadius = radius,
        )
        val fillWidth = size.width * animatedProgress
        if (fillWidth > 0.5f) {
            drawRoundRect(
                color = fillColor,
                size = Size(width = fillWidth, height = size.height),
                cornerRadius = radius,
            )
            val pulse = completionPulse.value
            if (pulse > 0.001f && pulse < 0.999f) {
                drawRoundRect(
                    color = Color.White.copy(alpha = (1f - pulse) * 0.35f),
                    size = Size(width = fillWidth, height = size.height),
                    cornerRadius = radius,
                )
            }
        }
    }
}

/**
 * Exact `res/layout/completable_progress_view.xml` (`CompletableProgressView.java`) modal card:
 * `80dp × 80dp` `colorSurfaceContainer` (`8dp` radius), indeterminate spinner transitioning
 * (`fade + 0.92f scale`, `300ms`) into a `38dp` checkmark upon completion.
 */
@Composable
fun MssCompletableProgressOverlay(
    visible: Boolean,
    completed: Boolean,
    modifier: Modifier = Modifier,
) {
    val transitionState = remember { MutableTransitionState(false) }
    transitionState.targetState = visible
    if (!transitionState.currentState && !transitionState.targetState && transitionState.isIdle) {
        return
    }

    val containerBg = if (SiriusColors.isDark) SiriusColors.SurfaceAlt else Color(0xFFF6F7F8)

    AnimatedVisibility(
        visibleState = transitionState,
        enter = fadeIn(tween(MssMotion.CrossfadeMs, easing = MssMotion.Standard)),
        exit = fadeOut(tween(MssMotion.CrossfadeMs, easing = MssMotion.Standard)),
        modifier = modifier.fillMaxSize(),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                ),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(80.dp)
                    .shadow(6.dp, RoundedCornerShape(8.dp))
                    .clip(RoundedCornerShape(8.dp))
                    .background(containerBg),
                contentAlignment = Alignment.Center,
            ) {
                AnimatedVisibility(
                    visible = !completed,
                    enter = fadeIn(tween(MssMotion.ProgressCompleteHoldMs)) +
                        scaleIn(tween(MssMotion.ProgressCompleteHoldMs), initialScale = 0.92f),
                    exit = fadeOut(tween(MssMotion.ProgressCompleteHoldMs)) +
                        scaleOut(tween(MssMotion.ProgressCompleteHoldMs), targetScale = 0.92f),
                ) {
                    CircularProgressIndicator(
                        color = SiriusColors.Ink,
                        strokeWidth = 3.dp,
                        modifier = Modifier.size(34.dp),
                    )
                }
                AnimatedVisibility(
                    visible = completed,
                    enter = fadeIn(tween(MssMotion.ProgressCompleteHoldMs)) +
                        scaleIn(tween(MssMotion.ProgressCompleteHoldMs), initialScale = 0.92f),
                    exit = fadeOut(tween(MssMotion.ProgressCompleteHoldMs)) +
                        scaleOut(tween(MssMotion.ProgressCompleteHoldMs), targetScale = 0.92f),
                ) {
                    Icon(
                        imageVector = WireIcons.Check,
                        contentDescription = null,
                        tint = SiriusColors.Ink,
                        modifier = Modifier.size(38.dp),
                    )
                }
            }
        }
    }
}

// =============================================================================
// 12. Bottom Sheet Scrim & Sliding Panel
//     res/anim/design_bottom_sheet_slide_in.xml & _out.xml + res/layout/bottom_sheet_view.xml
// =============================================================================

/**
 * Exact MSS bottom sheet overlay (`design_bottom_sheet_slide_in/out.xml`,
 * `mtrl_bottom_sheet_slide_in/out.xml`, and `bottom_sheet_view.xml`):
 * - Scrim fades in/out (`150ms`) and dismisses on tap.
 * - Panel slides vertically + fades (`250ms` `FastOutExtraSlowIn` in, `200ms` `FastOutLinearIn` out).
 * - Authentic `32dp × 4dp` centered drag handle (`12dp` vertical padding) with vertical swipe-to-dismiss.
 */
@Composable
fun MssBottomSheetScrimAndPanel(
    visible: Boolean,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val transitionState = remember { MutableTransitionState(false) }
    transitionState.targetState = visible
    if (!transitionState.currentState && !transitionState.targetState && transitionState.isIdle) {
        return
    }

    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val dismissThresholdPx = with(density) { 76.dp.toPx() }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    var settleJob by remember { mutableStateOf<Job?>(null) }

    LaunchedEffect(visible) {
        if (visible) {
            settleJob?.cancel()
            dragOffsetY = 0f
        }
    }

    val sheetShape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.BottomCenter,
    ) {
        // Scrim fade
        AnimatedVisibility(
            visibleState = transitionState,
            enter = fadeIn(
                animationSpec = tween(
                    durationMillis = MssMotion.BottomSheetSlideMs,
                    easing = MssMotion.StandardDecelerate,
                ),
            ),
            exit = fadeOut(
                animationSpec = tween(
                    durationMillis = MssMotion.BottomSheetSlideMs,
                    easing = MssMotion.FastOutSlowIn,
                ),
            ),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(SiriusColors.Scrim)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss,
                    ),
            )
        }

        // Sliding sheet panel
        AnimatedVisibility(
            visibleState = transitionState,
            enter = slideInVertically(
                animationSpec = tween(
                    durationMillis = MssMotion.BottomSheetEnterMs,
                    easing = MssMotion.FastOutExtraSlowIn,
                ),
                initialOffsetY = { fullHeight -> (fullHeight * 0.45f).toInt().coerceAtLeast(1) },
            ) + fadeIn(
                animationSpec = tween(
                    durationMillis = MssMotion.BottomSheetSlideMs,
                    easing = MssMotion.LinearOutSlowIn,
                ),
            ),
            exit = slideOutVertically(
                animationSpec = tween(
                    durationMillis = MssMotion.BottomSheetExitMs,
                    easing = MssMotion.FastOutLinearIn,
                ),
                targetOffsetY = { fullHeight -> (fullHeight * 0.45f).toInt().coerceAtLeast(1) },
            ) + fadeOut(
                animationSpec = tween(
                    durationMillis = MssMotion.BottomSheetSlideMs,
                    easing = MssMotion.FastOutSlowIn,
                ),
            ),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 640.dp)
                    .graphicsLayer { translationY = dragOffsetY.coerceAtLeast(0f) }
                    .shadow(8.dp, sheetShape)
                    .clip(sheetShape)
                    .background(SiriusColors.Surface)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    )
                    .navigationBarsPadding()
                    .padding(bottom = 16.dp),
            ) {
                // BottomSheetDragHandleView (32dp x 4dp, 12dp vertical padding) with swipe-to-dismiss
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .pointerInput(onDismiss) {
                            detectVerticalDragGestures(
                                onDragStart = { settleJob?.cancel() },
                                onDragEnd = {
                                    if (dragOffsetY >= dismissThresholdPx) {
                                        onDismiss()
                                    } else {
                                        val startY = dragOffsetY
                                        settleJob = scope.launch {
                                            animate(
                                                initialValue = startY,
                                                targetValue = 0f,
                                                animationSpec = spring(
                                                    dampingRatio = Spring.DampingRatioMediumBouncy,
                                                    stiffness = Spring.StiffnessMedium,
                                                ),
                                            ) { value, _ ->
                                                dragOffsetY = value
                                            }
                                        }
                                    }
                                },
                                onDragCancel = {
                                    val startY = dragOffsetY
                                    settleJob = scope.launch {
                                        animate(
                                            initialValue = startY,
                                            targetValue = 0f,
                                            animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
                                        ) { value, _ ->
                                            dragOffsetY = value
                                        }
                                    }
                                },
                                onVerticalDrag = { _, dragAmount ->
                                    dragOffsetY = (dragOffsetY + dragAmount).coerceAtLeast(0f)
                                },
                            )
                        }
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .width(32.dp)
                            .height(4.dp)
                            .clip(CircleShape)
                            .background(SiriusColors.LineStrong),
                    )
                }
                content()
            }
        }
    }
}

// =============================================================================
// 13. Fullscreen Pinch-to-Zoom & Double-Tap Image Viewer Overlay
//     res/layout/image_viewer.xml + res/layout/zoom_view.xml
// =============================================================================

/**
 * Exact MSS fullscreen image viewer (`image_viewer.xml` / `com.eventicious.imageviewer.p`)
 * + `zoom_view.xml` zoom controls:
 * - Pure `#000000` backdrop (`Theme.Eventicious.Viewer`) with `300ms` fade in/out.
 * - Pinch-to-zoom (`1x..4x`), pan while zoomed, double-tap `2x` zoom (`500ms` `FastOutExtraSlowIn`),
 *   single-tap chrome toggle (`250ms`), and vertical swipe-to-dismiss when at `1x`.
 * - Top gradient bar (`#CC000000 -> transparent`, `toolbar_gradient_background.xml`) with Back button (`←`),
 *   plus bottom-end MSS `48dp` `+`/`-` zoom pill (`#D9FFFFFF`, `12dp` outer radii).
 */
@Composable
fun MssZoomableImageOverlay(
    imageUrl: String?,
    onDismiss: () -> Unit,
) {
    val activeImageUrl = imageUrl?.takeIf { it.isNotBlank() }
    val visible = activeImageUrl != null
    PlatformBackHandler(enabled = visible) {
        onDismiss()
    }
    var lastUrl by remember { mutableStateOf("") }
    if (activeImageUrl != null) {
        lastUrl = activeImageUrl
    }

    val transitionState = remember { MutableTransitionState(false) }
    transitionState.targetState = visible
    if (!transitionState.currentState && !transitionState.targetState && transitionState.isIdle) {
        return
    }

    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val touchSlop = LocalViewConfiguration.current.touchSlop
    val dismissThresholdPx = with(density) { 128.dp.toPx() }

    var scale by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }
    var dismissDragY by remember { mutableFloatStateOf(0f) }
    var transformAnimJob by remember { mutableStateOf<Job?>(null) }
    var viewportSize by remember { mutableStateOf(IntSize.Zero) }
    var showChrome by remember { mutableStateOf(true) }

    LaunchedEffect(lastUrl, visible) {
        if (visible) {
            transformAnimJob?.cancel()
            scale = 1f
            offsetX = 0f
            offsetY = 0f
            dismissDragY = 0f
            showChrome = true
        }
    }

    fun clampOffset(x: Float, y: Float, targetScale: Float): Offset {
        if (targetScale <= 1.01f || viewportSize.width == 0 || viewportSize.height == 0) {
            return Offset.Zero
        }
        val maxX = (viewportSize.width * (targetScale - 1f)) / 2f
        val maxY = (viewportSize.height * (targetScale - 1f)) / 2f
        return Offset(x.coerceIn(-maxX, maxX), y.coerceIn(-maxY, maxY))
    }

    fun animateZoomTo(targetScale: Float, focusOffset: Offset? = null) {
        transformAnimJob?.cancel()
        val startScale = scale
        val startX = offsetX
        val startY = offsetY
        val clampedScale = targetScale.coerceIn(1f, MssMotion.ImageMaxScale)
        val targetOffset = if (clampedScale <= 1.01f) {
            Offset.Zero
        } else if (focusOffset != null && viewportSize.width > 0 && viewportSize.height > 0) {
            val centerX = viewportSize.width / 2f
            val centerY = viewportSize.height / 2f
            val rawX = (centerX - focusOffset.x) * (clampedScale - 1f)
            val rawY = (centerY - focusOffset.y) * (clampedScale - 1f)
            clampOffset(rawX, rawY, clampedScale)
        } else {
            clampOffset(startX, startY, clampedScale)
        }
        transformAnimJob = scope.launch {
            animate(
                initialValue = 0f,
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = MssMotion.ImageDoubleTapZoomMs,
                    easing = MssMotion.FastOutExtraSlowIn,
                ),
            ) { fraction, _ ->
                scale = startScale + (clampedScale - startScale) * fraction
                offsetX = startX + (targetOffset.x - startX) * fraction
                offsetY = startY + (targetOffset.y - startY) * fraction
            }
        }
    }

    val bitmap = rememberRemoteBitmap(lastUrl)
    val imageAlpha by animateFloatAsState(
        targetValue = if (bitmap != null) 1f else 0f,
        animationSpec = tween(
            durationMillis = MssMotion.ImageFadeMs,
            easing = MssMotion.Standard,
        ),
        label = "MssImageViewerBitmapAlpha",
    )

    AnimatedVisibility(
        visibleState = transitionState,
        enter = fadeIn(
            animationSpec = tween(
                durationMillis = MssMotion.ImageFadeMs,
                easing = MssMotion.Standard,
            ),
        ),
        exit = fadeOut(
            animationSpec = tween(
                durationMillis = MssMotion.ImageFadeMs,
                easing = MssMotion.Standard,
            ),
        ),
    ) {
        val backdropAlpha = (1f - (abs(dismissDragY) / (dismissThresholdPx * 2.4f))).coerceIn(0.35f, 1f)

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = backdropAlpha))
                .onSizeChanged { viewportSize = it }
                .pointerInput(lastUrl) {
                    detectTapGestures(
                        onTap = { showChrome = !showChrome },
                        onDoubleTap = { tapOffset ->
                            if (scale > 1.05f) {
                                animateZoomTo(1f)
                            } else {
                                animateZoomTo(MssMotion.ImageDoubleTapScale, tapOffset)
                            }
                        },
                    )
                }
                .pointerInput(lastUrl, viewportSize) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        var totalPanX = 0f
                        var totalPanY = 0f
                        var gestureMode = 0 // 0 = undecided, 1 = zoom/pan, 2 = vertical dismiss

                        do {
                            val event = awaitPointerEvent()
                            val activePointers = event.changes.count { it.pressed }
                            if (activePointers == 0) break

                            val zoomChange = event.calculateZoom()
                            val panChange = event.calculatePan()
                            totalPanX += panChange.x
                            totalPanY += panChange.y

                            if (activePointers >= 2) {
                                if (gestureMode != 1) transformAnimJob?.cancel()
                                gestureMode = 1
                                val prevScale = scale
                                val nextScale = (prevScale * zoomChange).coerceIn(1f, MssMotion.ImageMaxScale)
                                val centroid = event.calculateCentroid(useCurrent = false)
                                val centerX = viewportSize.width / 2f
                                val centerY = viewportSize.height / 2f
                                val scaleRatio = if (prevScale > 0f) nextScale / prevScale else 1f
                                val focalShiftX = (centroid.x - centerX) * (1f - scaleRatio)
                                val focalShiftY = (centroid.y - centerY) * (1f - scaleRatio)
                                val clamped = clampOffset(
                                    x = offsetX * scaleRatio + panChange.x + focalShiftX,
                                    y = offsetY * scaleRatio + panChange.y + focalShiftY,
                                    targetScale = nextScale,
                                )
                                scale = nextScale
                                offsetX = clamped.x
                                offsetY = clamped.y
                                dismissDragY = 0f
                                event.changes.forEach { it.consume() }
                            } else if (scale > 1.02f) {
                                if (gestureMode == 0 && (abs(totalPanX) > touchSlop || abs(totalPanY) > touchSlop)) {
                                    transformAnimJob?.cancel()
                                    gestureMode = 1
                                }
                                if (gestureMode == 1) {
                                    val clamped = clampOffset(
                                        x = offsetX + panChange.x,
                                        y = offsetY + panChange.y,
                                        targetScale = scale,
                                    )
                                    offsetX = clamped.x
                                    offsetY = clamped.y
                                    event.changes.forEach { it.consume() }
                                }
                            } else {
                                if (gestureMode == 0 && abs(totalPanY) > touchSlop && abs(totalPanY) > abs(totalPanX)) {
                                    transformAnimJob?.cancel()
                                    gestureMode = 2
                                }
                                if (gestureMode == 2) {
                                    dismissDragY += panChange.y
                                    event.changes.forEach { it.consume() }
                                }
                            }
                        } while (event.changes.any { it.pressed })

                        if (gestureMode == 2 && scale <= 1.02f) {
                            if (abs(dismissDragY) >= dismissThresholdPx) {
                                onDismiss()
                            } else {
                                val startDrag = dismissDragY
                                transformAnimJob?.cancel()
                                transformAnimJob = scope.launch {
                                    animate(
                                        initialValue = startDrag,
                                        targetValue = 0f,
                                        animationSpec = spring(
                                            dampingRatio = Spring.DampingRatioNoBouncy,
                                            stiffness = Spring.StiffnessMedium,
                                        ),
                                    ) { value, _ ->
                                        dismissDragY = value
                                    }
                                }
                            }
                        } else if (gestureMode == 1 && scale < 1.02f) {
                            animateZoomTo(1f)
                        }
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            // Zoomable image or centered white loading spinner
            if (bitmap != null) {
                Image(
                    bitmap = bitmap,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            alpha = imageAlpha
                            scaleX = scale
                            scaleY = scale
                            translationX = offsetX
                            translationY = offsetY + dismissDragY
                        },
                )
            } else {
                CircularProgressIndicator(
                    color = Color.White,
                    strokeWidth = 2.5.dp,
                    modifier = Modifier.size(34.dp),
                )
            }

            // Top overlay gradient toolbar (toolbar_gradient_background.xml: #CC000000 -> #00000000)
            AnimatedVisibility(
                visible = showChrome,
                enter = fadeIn(tween(MssMotion.ImageChromeFadeMs, easing = MssMotion.Standard)),
                exit = fadeOut(tween(MssMotion.ImageChromeFadeMs, easing = MssMotion.Standard)),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth(),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(Color(0xCC000000), Color.Transparent),
                            ),
                        )
                        .statusBarsPadding()
                        .height(56.dp)
                        .padding(horizontal = 4.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .mssMenuViewPress()
                            .clickable(onClick = onDismiss),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = WireIcons.Back,
                            contentDescription = "Назад",
                            tint = Color.White,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }
            }

            // Bottom-end MSS zoom_view.xml +/- pill (48dp x 48dp each, #D9FFFFFF, 12dp outer corners)
            AnimatedVisibility(
                visible = showChrome && bitmap != null,
                enter = fadeIn(tween(MssMotion.ImageChromeFadeMs, easing = MssMotion.Standard)),
                exit = fadeOut(tween(MssMotion.ImageChromeFadeMs, easing = MssMotion.Standard)),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .navigationBarsPadding()
                    .padding(end = 12.dp, bottom = 18.dp),
            ) {
                val canZoomIn = scale < MssMotion.ImageMaxScale - 0.05f
                val canZoomOut = scale > 1.05f
                val zoomSurface = Color(0xD9FFFFFF)
                val zoomInk = Color(0xFF2A333D)

                Column(
                    modifier = Modifier
                        .shadow(4.dp, RoundedCornerShape(12.dp))
                        .clip(RoundedCornerShape(12.dp))
                        .background(zoomSurface),
                ) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .mssMenuViewPress(enabled = canZoomIn)
                            .clickable(enabled = canZoomIn) {
                                animateZoomTo((scale + 0.75f).coerceAtMost(MssMotion.ImageMaxScale))
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = WireIcons.Plus,
                            contentDescription = "Увеличить",
                            tint = zoomInk,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Box(
                        modifier = Modifier
                            .width(48.dp)
                            .height(0.8.dp)
                            .background(Color(0x1F000000)),
                    )
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .mssMenuViewPress(enabled = canZoomOut)
                            .clickable(enabled = canZoomOut) {
                                val next = (scale - 0.75f).coerceAtLeast(1f)
                                animateZoomTo(if (next < 1.1f) 1f else next)
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Canvas(modifier = Modifier.size(16.dp)) {
                            val y = size.height / 2f
                            drawLine(
                                color = zoomInk,
                                start = Offset(1.dp.toPx(), y),
                                end = Offset(size.width - 1.dp.toPx(), y),
                                strokeWidth = 1.85.dp.toPx(),
                                cap = StrokeCap.Round,
                            )
                        }
                    }
                }
            }
        }
    }
}

// =============================================================================
// 14. Horizontal Error Shake Container
// =============================================================================

/**
 * Crisp damped horizontal error shake triggered whenever [triggerKey] increments (> 0).
 */
@Composable
fun MssShakeContainer(
    triggerKey: Int,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val offsetDp = remember { Animatable(0f) }
    var lastTrigger by remember { mutableIntStateOf(triggerKey) }

    LaunchedEffect(triggerKey) {
        if (triggerKey != lastTrigger && triggerKey > 0) {
            lastTrigger = triggerKey
            offsetDp.snapTo(0f)
            offsetDp.animateTo(
                targetValue = 0f,
                animationSpec = keyframes {
                    durationMillis = MssMotion.ShakeDurationMs
                    (-12f) at 45 using MssMotion.Standard
                    11f at 105 using MssMotion.Standard
                    (-8f) at 165 using MssMotion.Standard
                    6f at 225 using MssMotion.Standard
                    (-3f) at 285 using MssMotion.Standard
                    0f at MssMotion.ShakeDurationMs using MssMotion.Decelerate
                },
            )
        } else {
            lastTrigger = triggerKey
        }
    }

    Box(
        modifier = modifier.graphicsLayer {
            translationX = offsetDp.value * density
        },
    ) {
        content()
    }
}

// =============================================================================
// Internal pure-Kotlin cubic Bézier solver (matching Android PathInterpolator)
// =============================================================================

private fun lottieBezierEasing(x1: Float, y1: Float, x2: Float, y2: Float): Easing = Easing { x ->
    when {
        x <= 0f -> 0f
        x >= 1f -> 1f
        else -> solveCubicBezierY(
            x = x,
            x0 = 0f, y0 = 0f,
            x1 = x1, y1 = y1,
            x2 = x2, y2 = y2,
            x3 = 1f, y3 = 1f,
        )
    }
}

private fun solveCubicBezierY(
    x: Float,
    x0: Float, y0: Float,
    x1: Float, y1: Float,
    x2: Float, y2: Float,
    x3: Float, y3: Float,
): Float {
    var lo = 0f
    var hi = 1f
    var t = 0.5f
    repeat(18) {
        t = (lo + hi) * 0.5f
        val bx = evalCubic(t, x0, x1, x2, x3)
        if (bx < x) {
            lo = t
        } else {
            hi = t
        }
    }
    return evalCubic(t, y0, y1, y2, y3)
}

private fun evalCubic(t: Float, p0: Float, p1: Float, p2: Float, p3: Float): Float {
    val u = 1f - t
    return (u * u * u * p0) +
        (3f * u * u * t * p1) +
        (3f * u * t * t * p2) +
        (t * t * t * p3)
}
