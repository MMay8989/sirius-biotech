package ru.siriusbiotech.app.design

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.zIndex
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import ru.siriusbiotech.app.AppFontFamily
import ru.siriusbiotech.app.data.AppNotification
import ru.siriusbiotech.app.data.AppNotificationKind
import ru.siriusbiotech.app.data.AppState
import ru.siriusbiotech.app.data.MainTab
import ru.siriusbiotech.app.data.initialsOf
import ru.siriusbiotech.app.rememberRemoteBitmap

enum class SiriusButtonKind { Primary, Secondary, Danger, Ghost }

@Composable
fun WireText(
    text: String,
    size: TextUnit,
    modifier: Modifier = Modifier,
    lineHeight: TextUnit = TextUnit.Unspecified,
    weight: FontWeight = FontWeight.Normal,
    color: Color = SiriusColors.Ink,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip,
    textAlign: TextAlign = TextAlign.Start,
    softWrap: Boolean = true,
    textDecoration: TextDecoration? = null,
) {
    Text(
        text = text,
        modifier = modifier,
        color = color,
        fontSize = size,
        lineHeight = lineHeight,
        fontWeight = weight,
        fontFamily = AppFontFamily,
        letterSpacing = letterSpacing,
        maxLines = maxLines,
        overflow = overflow,
        textAlign = textAlign,
        softWrap = softWrap,
        textDecoration = textDecoration,
    )
}

@Composable
fun SiriusButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
    kind: SiriusButtonKind = SiriusButtonKind.Primary,
    height: Dp = 52.dp,
    onDark: Boolean = false,
) {
    val container = when {
        onDark && kind == SiriusButtonKind.Primary -> Color.White
        onDark && kind == SiriusButtonKind.Ghost -> Color.Transparent
        onDark -> Color.White.copy(alpha = 0.14f)
        kind == SiriusButtonKind.Primary -> SiriusColors.Dark
        kind == SiriusButtonKind.Secondary -> SiriusColors.Surface
        kind == SiriusButtonKind.Danger -> SiriusColors.Surface
        else -> Color.Transparent
    }
    val content = when {
        onDark && kind == SiriusButtonKind.Primary -> SiriusColors.TealDark
        onDark && kind == SiriusButtonKind.Ghost -> Color.White
        onDark -> Color.White
        kind == SiriusButtonKind.Primary -> Color.White
        kind == SiriusButtonKind.Secondary -> SiriusColors.Ink
        kind == SiriusButtonKind.Danger -> SiriusColors.Danger
        else -> SiriusColors.Accent
    }
    val borderColor = when {
        onDark && kind == SiriusButtonKind.Primary -> Color.White
        onDark && kind == SiriusButtonKind.Ghost -> Color.Transparent
        onDark -> Color.White.copy(alpha = 0.45f)
        kind == SiriusButtonKind.Primary -> SiriusColors.Dark
        kind == SiriusButtonKind.Secondary -> SiriusColors.LineStrong
        kind == SiriusButtonKind.Danger -> SiriusColors.DangerLine
        else -> Color.Transparent
    }
    val shape = SiriusShape
    val active = enabled && !loading
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .alpha(if (active) 1f else 0.45f)
            .clip(shape)
            .background(container)
            .then(if (borderColor != Color.Transparent) Modifier.border(1.5.dp, borderColor, shape) else Modifier)
            .clickable(enabled = active, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            if (loading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    color = content,
                    strokeWidth = 2.dp,
                )
                Spacer(Modifier.width(8.dp))
            }
            WireText(
                text = text,
                size = 14.sp,
                lineHeight = 18.sp,
                weight = FontWeight.Bold,
                color = content,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun WireCheckbox(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    onDark: Boolean = false,
) {
    val shape = SiriusShape
    val boxBackground = when {
        onDark && checked -> Color.White
        onDark -> Color.White.copy(alpha = 0.14f)
        checked -> SiriusColors.TealDark
        else -> SiriusColors.Surface
    }
    val boxBorder = when {
        onDark && checked -> Color.White
        onDark -> Color.White.copy(alpha = 0.72f)
        checked -> SiriusColors.TealDark
        else -> SiriusColors.LineStrong
    }
    val tickColor = if (onDark) SiriusColors.TealDark else Color.White
    Box(
        modifier = modifier
            .size(22.dp)
            .clip(shape)
            .background(boxBackground)
            .border(1.5.dp, boxBorder, shape)
            .clickable { onCheckedChange(!checked) },
        contentAlignment = Alignment.Center,
    ) {
        if (checked) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                drawLine(
                    color = tickColor,
                    start = Offset(w * 0.25f, h * 0.52f),
                    end = Offset(w * 0.43f, h * 0.70f),
                    strokeWidth = 2.dp.toPx(),
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = tickColor,
                    start = Offset(w * 0.43f, h * 0.70f),
                    end = Offset(w * 0.77f, h * 0.30f),
                    strokeWidth = 2.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            }
        }
    }
}

@Composable
fun SiriusTextField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String = "",
    modifier: Modifier = Modifier,
    keyboardType: KeyboardType = KeyboardType.Text,
    isPassword: Boolean = false,
    singleLine: Boolean = true,
    enabled: Boolean = true,
    onDark: Boolean = false,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        if (label.isNotBlank()) {
            WireText(
                text = label,
                size = 11.sp,
                lineHeight = 14.sp,
                weight = if (onDark) FontWeight.SemiBold else FontWeight.Normal,
                color = if (onDark) Color.White.copy(alpha = 0.94f) else SiriusColors.Muted,
                modifier = Modifier.padding(bottom = 6.dp),
            )
        }
        val interactionSource = remember { MutableInteractionSource() }
        val focused by interactionSource.collectIsFocusedAsState()
        var passwordVisible by remember { mutableStateOf(false) }
        val shape = SiriusShape
        val hidden = isPassword && !passwordVisible
        val imeMirrorModifier = rememberImeMirrorModifier(
            value = value,
            isPassword = isPassword,
            focused = focused,
            label = label,
            placeholder = placeholder,
            onDark = onDark,
            singleLine = singleLine,
        )
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.fillMaxWidth().then(imeMirrorModifier),
            enabled = enabled,
            singleLine = singleLine,
            textStyle = TextStyle(
                fontFamily = AppFontFamily,
                fontSize = 14.sp,
                lineHeight = 18.sp,
                color = if (onDark) Color(0xFF1F2A2C) else SiriusColors.Ink,
            ),
            keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
            visualTransformation = if (hidden) PasswordVisualTransformation() else VisualTransformation.None,
            interactionSource = interactionSource,
            cursorBrush = SolidColor(if (onDark) Color(0xFF0E7C82) else SiriusColors.Teal),
            decorationBox = { inner ->
                val fieldBackground = if (onDark) {
                    if (enabled) Color.White.copy(alpha = 0.97f) else Color.White.copy(alpha = 0.6f)
                } else {
                    if (enabled) SiriusColors.Surface else SiriusColors.SoftBg
                }
                val fieldBorder = when {
                    onDark && focused -> Color.White
                    onDark -> Color.White.copy(alpha = 0.55f)
                    focused -> SiriusColors.Teal
                    else -> SiriusColors.Line
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 50.dp)
                        .clip(shape)
                        .background(fieldBackground)
                        .border(if (onDark && focused) 2.dp else 1.5.dp, fieldBorder, shape),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(
                                start = 15.dp,
                                end = if (isPassword) 48.dp else 15.dp,
                                top = 15.dp,
                                bottom = 15.dp,
                            ),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        if (value.isEmpty() && placeholder.isNotBlank()) {
                            WireText(
                                text = placeholder,
                                size = 14.sp,
                                lineHeight = 18.sp,
                                color = if (onDark) Color(0xFF8C9A9C) else SiriusColors.Placeholder,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                        inner()
                    }
                    if (isPassword) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .padding(end = 7.dp)
                                .size(38.dp)
                                .clip(SiriusShape)
                                .clickable(enabled = enabled) { passwordVisible = !passwordVisible },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = if (passwordVisible) WireIcons.EyeOff else WireIcons.Eye,
                                contentDescription = if (passwordVisible) "Скрыть пароль" else "Показать пароль",
                                tint = if (onDark) Color(0xFF5E6E70) else SiriusColors.Muted,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            },
        )
    }
}

@Composable
fun SearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    minHeight: Dp = 50.dp,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val shape = SiriusShape
    val compactField = minHeight < 48.dp
    val imeMirrorModifier = rememberImeMirrorModifier(
        value = value,
        isPassword = false,
        focused = focused,
        placeholder = placeholder,
        singleLine = true,
    )
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth().then(imeMirrorModifier),
        singleLine = true,
        textStyle = TextStyle(
            fontFamily = AppFontFamily,
            fontSize = if (compactField) 13.5.sp else 14.sp,
            lineHeight = if (compactField) 17.sp else 18.sp,
            color = SiriusColors.Ink,
        ),
        interactionSource = interactionSource,
        cursorBrush = SolidColor(SiriusColors.Teal),
        decorationBox = { inner ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = minHeight)
                    .clip(shape)
                    .background(SiriusColors.Surface)
                    .border(1.5.dp, if (focused) SiriusColors.Teal else SiriusColors.Line, shape)
                    .padding(horizontal = if (compactField) 12.dp else 15.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                WireText("⌕", size = if (compactField) 18.sp else 19.sp, color = SiriusColors.Placeholder)
                Spacer(Modifier.width(if (compactField) 6.dp else 7.dp))
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty() && placeholder.isNotBlank()) {
                        WireText(
                            text = placeholder,
                            size = if (compactField) 13.5.sp else 14.sp,
                            color = SiriusColors.Placeholder,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    inner()
                }
            }
        },
    )
}

@Composable
fun AppCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    padding: PaddingValues = PaddingValues(17.dp),
    shape: RoundedCornerShape = SiriusShape,
    background: Color = SiriusColors.Surface,
    borderColor: Color = SiriusColors.Line,
    content: @Composable ColumnScope.() -> Unit,
) {
    var base = modifier
        .fillMaxWidth()
        .clip(shape)
        .background(background)
    if (borderColor != Color.Transparent) base = base.border(1.5.dp, borderColor, shape)
    if (onClick != null) base = base.clickable(onClick = onClick)
    Column(modifier = base.padding(padding), content = content)
}

@Composable
fun Avatar(
    name: String,
    modifier: Modifier = Modifier,
    size: Dp = 38.dp,
    fontSize: Int = (size.value * 0.32f).toInt().coerceAtLeast(10),
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(SiriusColors.AccentSoft),
        contentAlignment = Alignment.Center,
    ) {
        WireText(
            text = initialsOf(name),
            size = fontSize.sp,
            weight = FontWeight.ExtraBold,
            color = SiriusColors.Accent,
            letterSpacing = (-0.2).sp,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
fun PhotoPlaceholder(
    modifier: Modifier = Modifier,
    size: Dp = 34.dp,
) {
    Canvas(
        modifier = modifier
            .size(size)
            .clip(CircleShape),
    ) {
        val w = this.size.width
        val h = this.size.height
        drawRect(
            brush = Brush.linearGradient(
                colors = listOf(Color(0xFF007D9D), Color(0xFF00A39E), Color(0xFF00AF92)),
                start = Offset.Zero,
                end = Offset(w, h),
            ),
        )
        drawCircle(
            color = Color.White.copy(alpha = 0.22f),
            radius = w * 0.17f,
            center = Offset(w * 0.5f, h * 0.37f),
        )
        drawOval(
            color = Color.White.copy(alpha = 0.18f),
            topLeft = Offset(w * 0.18f, h * 0.60f),
            size = Size(w * 0.64f, h * 0.50f),
        )
        drawCircle(
            color = Color.White.copy(alpha = 0.30f),
            radius = w * 0.49f,
            center = Offset(w * 0.5f, h * 0.5f),
            style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.dp.toPx()),
        )
    }
}

@Composable
fun RemotePhoto(
    url: String?,
    size: Dp,
    modifier: Modifier = Modifier,
) {
    val bitmap = rememberRemoteBitmap(url.orEmpty())
    if (bitmap != null) {
        Image(
            bitmap = bitmap,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = modifier
                .size(size)
                .clip(CircleShape)
                .background(SiriusColors.SoftBg),
        )
    } else {
        PhotoPlaceholder(modifier = modifier, size = size)
    }
}

@Composable
fun PresenceAvatar(
    url: String?,
    size: Dp,
    online: Boolean? = null,
    modifier: Modifier = Modifier,
) {
    val dotSize = (size.value * 0.24f).coerceIn(9f, 13f).dp
    Box(modifier = modifier.size(size)) {
        RemotePhoto(url = url, size = size)
        if (online != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(dotSize)
                    .clip(CircleShape)
                    .background(if (online) Color(0xFF27AE60) else Color(0xFFBFCACA))
                    .border(1.5.dp, Color.White, CircleShape),
            )
        }
    }
}

@Composable
fun GuestPromptCard(
    state: AppState,
    title: String,
    text: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth().padding(vertical = 26.dp, horizontal = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        WireText(":(", size = 34.sp, lineHeight = 36.sp, weight = FontWeight.ExtraBold, color = SiriusColors.TealDark)
        Spacer(Modifier.height(12.dp))
        WireText(title, size = 18.sp, lineHeight = 22.sp, weight = FontWeight.Bold, color = SiriusColors.Ink, textAlign = TextAlign.Center)
        Spacer(Modifier.height(16.dp))
        SiriusButton(
            text = "Войти в аккаунт",
            onClick = { state.openGuestLogin() },
            modifier = Modifier.widthIn(max = 240.dp),
            height = 48.dp,
        )
    }
}

@Composable
fun ArchiveBanner(modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(SiriusColors.Dark)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        WireText(
            text = "Саммит завершён, Доступен только архив",
            size = 12.5.sp,
            lineHeight = 16.sp,
            weight = FontWeight.SemiBold,
            color = Color.White,
        )
    }
}

@Composable
fun OfflineBanner(
    lastSyncAt: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bannerColor = Color(0xFF6B4300)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(Color(0xFFFFF4DF)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 32.dp)
                .padding(start = 17.dp, end = 10.dp, top = 7.dp, bottom = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                WireText(
                    text = "Нет соединения.",
                    size = 11.5.sp,
                    lineHeight = 14.5.sp,
                    weight = FontWeight.Bold,
                    color = bannerColor,
                    maxLines = 1,
                    softWrap = false,
                )
                Spacer(Modifier.width(4.dp))
                WireText(
                    text = if (lastSyncAt.isBlank()) "Показаны сохранённые данные" else "Показаны данные от $lastSyncAt",
                    size = 11.5.sp,
                    lineHeight = 14.5.sp,
                    color = bannerColor,
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(Modifier.width(6.dp))
            WireText(
                text = "Повторить",
                size = 11.5.sp,
                lineHeight = 14.5.sp,
                weight = FontWeight.Bold,
                color = bannerColor,
                textDecoration = TextDecoration.Underline,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier
                    .clip(SiriusShape)
                    .clickable(onClick = onRetry)
                    .padding(horizontal = 4.dp, vertical = 4.dp),
            )
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0xFFF0D7A8)))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SwipeRefreshBox(
    refreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    PullToRefreshBox(
        isRefreshing = refreshing,
        onRefresh = onRefresh,
        modifier = modifier,
        content = content,
    )
}

@Composable
fun GroupAvatar(
    url: String?,
    title: String,
    size: Dp,
    modifier: Modifier = Modifier,
) {
    val bitmap = rememberRemoteBitmap(url.orEmpty())
    if (bitmap != null) {
        Image(
            bitmap = bitmap,
            contentDescription = title,
            contentScale = ContentScale.Crop,
            modifier = modifier
                .size(size)
                .clip(CircleShape)
                .background(SiriusColors.SoftBg),
        )
    } else {
        Box(
            modifier = modifier
                .size(size)
                .clip(CircleShape)
                .background(SiriusColors.AccentSoft),
            contentAlignment = Alignment.Center,
        ) {
            WireText(
                text = initialsOf(title.ifBlank { "Группа" }),
                size = (size.value * 0.32f).coerceAtLeast(11f).sp,
                weight = FontWeight.ExtraBold,
                color = SiriusColors.Accent,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

/**
 * Small semantic label: a thin vertical colour bar + emphasised text.
 * Replaces the old oval pill tags/statuses across the app.
 */
@Composable
fun BarLabel(
    text: String,
    barColor: Color,
    modifier: Modifier = Modifier,
    textColor: Color = SiriusColors.Ink,
    fontSize: TextUnit = 11.5.sp,
) {
    Row(
        modifier = modifier.height(IntrinsicSize.Min),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .fillMaxHeight()
                .heightIn(min = 13.dp)
                .clip(RoundedCornerShape(1.5.dp))
                .background(barColor),
        )
        Spacer(Modifier.width(6.dp))
        WireText(
            text = text,
            size = fontSize,
            lineHeight = (fontSize.value * 1.18f).sp,
            weight = FontWeight.SemiBold,
            color = textColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun Tag(
    text: String,
    background: Color = SiriusColors.SoftBg,
    color: Color = SiriusColors.Muted,
    modifier: Modifier = Modifier,
    fontSize: TextUnit = 11.5.sp,
) {
    val accent = when (color) {
        SiriusColors.TealDark, SiriusColors.Teal, SiriusColors.TealDeep -> SiriusColors.Teal
        SiriusColors.Warn -> SiriusColors.Warn
        SiriusColors.Danger -> SiriusColors.Danger
        SiriusColors.OkInk -> SiriusColors.TickGreen
        SiriusColors.Muted -> SiriusColors.Soft
        else -> if (background == SiriusColors.SoftBg) SiriusColors.Soft else color
    }
    val labelColor = if (color == SiriusColors.Muted) SiriusColors.Ink else color
    BarLabel(
        text = text,
        barColor = accent,
        modifier = modifier,
        textColor = labelColor,
        fontSize = fontSize,
    )
}

@Composable
fun StatusPill(text: String, active: Boolean) {
    BarLabel(
        text = text,
        barColor = if (active) SiriusColors.TickGreen else SiriusColors.Warn,
        textColor = if (active) SiriusColors.OkInk else SiriusColors.Warn,
    )
}

enum class WireStatusTone { Warn, Ok, Bad, Neutral }

@Composable
fun WireStatus(text: String, tone: WireStatusTone) {
    val accent = when (tone) {
        WireStatusTone.Warn -> SiriusColors.Warn
        WireStatusTone.Ok -> SiriusColors.TickGreen
        WireStatusTone.Bad -> SiriusColors.Danger
        WireStatusTone.Neutral -> SiriusColors.Soft
    }
    val color = when (tone) {
        WireStatusTone.Warn -> SiriusColors.Warn
        WireStatusTone.Ok -> SiriusColors.OkInk
        WireStatusTone.Bad -> SiriusColors.Danger
        WireStatusTone.Neutral -> SiriusColors.Muted
    }
    BarLabel(text = text, barColor = accent, textColor = color)
}

@Composable
fun PillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = true,
    enabled: Boolean = true,
    loading: Boolean = false,
    height: Dp = 40.dp,
    horizontalPadding: Dp = 16.dp,
    fontSize: TextUnit = 12.5.sp,
) {
    val shape = SiriusShape
    val active = enabled && !loading
    val bg = if (primary) SiriusColors.Dark else SiriusColors.Surface
    val border = if (primary) SiriusColors.Dark else SiriusColors.LineStrong
    val fg = if (primary) Color.White else SiriusColors.Ink
    Box(
        modifier = modifier
            .height(height)
            .alpha(if (active) 1f else 0.45f)
            .clip(shape)
            .background(bg)
            .border(1.5.dp, border, shape)
            .clickable(enabled = active, onClick = onClick)
            .padding(horizontal = horizontalPadding),
        contentAlignment = Alignment.Center,
    ) {
        if (loading) {
            CircularProgressIndicator(modifier = Modifier.size(16.dp), color = fg, strokeWidth = 2.dp)
            Spacer(Modifier.width(6.dp))
        }
        WireText(
            text = text,
            size = fontSize,
            lineHeight = fontSize * 1.24f,
            weight = FontWeight.Bold,
            color = fg,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
fun DividerLine(modifier: Modifier = Modifier, color: Color = SiriusColors.Line) {
    Box(modifier = modifier.fillMaxWidth().height(1.dp).background(color))
}

@Composable
fun ScheduleTimeBlock(
    start: String,
    end: String,
    compact: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val timeWidth = if (compact) 46.dp else 52.dp
    val blockHeight = if (compact) 60.dp else 68.dp
    val textSize = if (compact) 14.sp else 16.sp
    val textLine = if (compact) 17.sp else 19.sp
    Column(
        modifier = modifier
            .width(timeWidth)
            .height(blockHeight)
            .padding(vertical = 3.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        WireText(
            text = start,
            size = textSize,
            lineHeight = textLine,
            weight = FontWeight.Bold,
            color = SiriusColors.Ink,
            softWrap = false,
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .padding(vertical = 2.dp)
                .width(1.5.dp)
                .clip(RoundedCornerShape(percent = 50))
                .background(SiriusColors.LineStrong),
        )
        WireText(
            text = end,
            size = textSize,
            lineHeight = textLine,
            weight = FontWeight.Bold,
            color = SiriusColors.Ink,
            softWrap = false,
        )
    }
}

@Composable
fun BrandWordmark(
    light: Boolean = false,
    compact: Boolean = false,
    modifier: Modifier = Modifier,
    underlined: Boolean = light,
) {
    val size = if (compact) 16.sp else 19.5.sp
    val spacing = if (compact) (-0.40).sp else (-0.44).sp
    val yearColor = if (light) Color.White.copy(alpha = 0.9f) else SiriusColors.Muted
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        WireText("Сириус", size = size, lineHeight = (size.value * 1.1f).sp, weight = FontWeight.Bold, color = if (light) Color.White else SiriusColors.Ink, letterSpacing = spacing, softWrap = false)
        WireText(".", size = size, lineHeight = (size.value * 1.1f).sp, weight = FontWeight.Bold, color = if (light) Color.White.copy(alpha = 0.85f) else SiriusColors.Teal, letterSpacing = spacing, softWrap = false)
        WireText("БИОТЕХ", size = size, lineHeight = (size.value * 1.1f).sp, weight = FontWeight.Bold, color = if (light) Color.White else SiriusColors.Ink, letterSpacing = spacing, softWrap = false)
        Spacer(Modifier.width(3.dp))
        WireText(
            "2027",
            size = size,
            lineHeight = (size.value * 1.1f).sp,
            weight = FontWeight.Light,
            color = yearColor,
            letterSpacing = 0.sp,
            softWrap = false,
            modifier = if (underlined) {
                Modifier.yearUnderline(
                    color = if (light) Color.White.copy(alpha = 0.94f) else SiriusColors.Teal,
                    lineTopFraction = 0.758f,
                    endFraction = 0.845f,
                    strokeWidth = (size.value * 0.052f).dp,
                )
            } else {
                Modifier
            },
        )
    }
}

@Composable
fun SharedHeader(state: AppState) {
    val foreground = Color.White
    Column(modifier = Modifier.fillMaxWidth().zIndex(1f)) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .shadow(
                    elevation = 3.dp,
                    shape = RectangleShape,
                    clip = false,
                    ambientColor = Color.Black.copy(alpha = 0.20f),
                    spotColor = Color.Black.copy(alpha = 0.20f),
                )
                .background(SiriusColors.HeaderGradient)
                .statusBarsPadding(),
        ) {
            val compact = maxWidth < 300.dp
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 15.dp, end = 15.dp, top = 9.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BrandWordmark(compact = compact, light = true, underlined = true)
                Spacer(Modifier.weight(1f))
                Box(contentAlignment = Alignment.TopEnd) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(SiriusShape)
                            .background(Color.White.copy(alpha = 0.14f))
                            .border(1.5.dp, Color.White.copy(alpha = 0.4f), SiriusShape)
                            .clickable { state.openNotifications() },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = WireIcons.Bell,
                            contentDescription = "Уведомления",
                            tint = foreground,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    val badgeCount = state.unreadNotificationsCount
                    if (badgeCount > 0) {
                        Box(
                            modifier = Modifier
                                .offset(x = 5.dp, y = (-4).dp)
                                .heightIn(min = 17.dp)
                                .widthIn(min = 17.dp)
                                .clip(SiriusShape)
                                .background(Color.White)
                                .border(
                                    1.5.dp,
                                    if (SiriusColors.isDark) Color(0xFF0B1A1C) else Color(0xFF007D9D),
                                    SiriusShape,
                                )
                                .padding(horizontal = 4.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            WireText(
                                text = if (badgeCount > 99) "99+" else badgeCount.toString(),
                                size = 9.5.sp,
                                lineHeight = 11.sp,
                                weight = FontWeight.SemiBold,
                                color = if (SiriusColors.isDark) Color(0xFF0F6D72) else Color(0xFF005E62),
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
                Spacer(Modifier.width(8.dp))
                val avatarUrl = state.profile?.avatarUrl.orEmpty()
                if (avatarUrl.isNotBlank()) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .border(1.5.dp, Color.White.copy(alpha = 0.6f), CircleShape)
                            .padding(2.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        RemotePhoto(
                            url = avatarUrl,
                            size = 34.dp,
                            modifier = Modifier.clickable { state.openProfile() },
                        )
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(SiriusShape)
                            .background(Color.White.copy(alpha = 0.18f))
                            .border(1.5.dp, Color.White.copy(alpha = 0.4f), SiriusShape)
                            .clickable { state.openProfile() },
                        contentAlignment = Alignment.Center,
                    ) {
                        WireText(
                            text = state.initialsForCurrentUser(),
                            size = 11.5.sp,
                            lineHeight = 14.sp,
                            weight = FontWeight.ExtraBold,
                            color = Color.White,
                            letterSpacing = (-0.2).sp,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }
        }
        if (state.isOffline) {
            OfflineBanner(lastSyncAt = state.lastSyncAt, onRetry = { state.refreshAll() })
        }
    }
}

@Composable
fun DetailTopBar(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    applyStatusBarsPadding: Boolean = true,
    onDark: Boolean = false,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    val foreground = if (onDark) Color.White else SiriusColors.Ink
    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(if (applyStatusBarsPadding) Modifier.statusBarsPadding() else Modifier)
            .padding(start = 17.dp, end = 17.dp, top = 14.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(SiriusShape)
                .background(if (onDark) Color.White.copy(alpha = 0.14f) else SiriusColors.Surface)
                .border(1.5.dp, if (onDark) Color.White.copy(alpha = 0.38f) else SiriusColors.Line, SiriusShape)
                .clickable(onClick = onBack),
            contentAlignment = Alignment.Center,
        ) {
            WireText("←", size = 20.sp, lineHeight = 22.sp, color = foreground, softWrap = false)
        }
        Spacer(Modifier.width(10.dp))
        WireText(
            text = title,
            size = 19.sp,
            lineHeight = 23.sp,
            weight = FontWeight.Bold,
            color = foreground,
            letterSpacing = 0.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        trailing()
    }
}

fun tabIcon(tab: MainTab): ImageVector = when (tab) {
    MainTab.Home -> WireIcons.Home
    MainTab.Schedule -> WireIcons.Calendar
    MainTab.People -> WireIcons.People
    MainTab.Chats -> WireIcons.Chat
    MainTab.Map -> WireIcons.Map
}

val TabBarCapsuleHeight = 64.dp
val TabBarCompactHeight = 60.dp
val TabBarSideMargin = 18.dp
val MainTabBarClearance = 92.dp

/**
 * Space that keeps the last scrollable content above the floating tab bar
 * (capsule + its glass fade + system navigation inset).
 */
@Composable
fun mainTabBottomClearance(extra: Dp = 0.dp): Dp {
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    return navBottom + MainTabBarClearance + extra
}

@Composable
fun MainTabBottomSpacer(
    extra: Dp = 12.dp,
    modifier: Modifier = Modifier,
) {
    Spacer(modifier.fillMaxWidth().height(mainTabBottomClearance(extra)))
}

@Composable
fun BottomTabBar(
    selected: MainTab,
    onSelect: (MainTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val compact = maxWidth < 340.dp
        val barShape = RoundedCornerShape(percent = 50)
        val glass = SiriusColors.TabBarGlass
        val barHeight = if (compact) TabBarCompactHeight else TabBarCapsuleHeight
        val capsuleWidth = if (compact) 38.dp else 42.dp
        val capsuleHeight = if (compact) 23.dp else 25.dp
        val density = LocalDensity.current
        val tabCount = MainTab.entries.size.coerceAtLeast(1)
        val rowInnerWidth = (maxWidth - TabBarSideMargin * 2 - 12.dp).coerceAtLeast(0.dp)
        val cellWidth = rowInnerWidth / tabCount
        val animatedIndex = animateFloatAsState(
            targetValue = selected.ordinal.toFloat(),
            animationSpec = appTween(durationMillis = 170),
            label = "tabBarIndicator",
        )
        var iconTop by remember { mutableStateOf<Dp?>(null) }
        val indicatorTop = iconTop ?: if (compact) 11.5.dp else 12.5.dp
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        colorStops = arrayOf(
                            0f to Color.Transparent,
                            0.30f to glass.copy(alpha = 0.42f),
                            0.62f to glass.copy(alpha = 0.80f),
                            1f to glass.copy(alpha = 0.96f),
                        ),
                    ),
                )
                .navigationBarsPadding()
                .padding(
                    start = TabBarSideMargin,
                    end = TabBarSideMargin,
                    top = 14.dp,
                    bottom = 14.dp,
                ),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(barHeight)
                    .shadow(
                        elevation = 8.dp,
                        shape = barShape,
                        clip = false,
                        ambientColor = Color(0x180F1F21),
                        spotColor = Color(0x180F1F21),
                    )
                    .clip(barShape)
                    .background(SiriusColors.Surface.copy(alpha = 0.90f))
                    .border(1.5.dp, SiriusColors.Line.copy(alpha = 0.85f), barShape),
            ) {
                val cellWidthPx = with(density) { cellWidth.toPx() }
                Box(
                    modifier = Modifier
                        .offset(
                            x = 6.dp + (cellWidth - capsuleWidth) / 2,
                            y = indicatorTop,
                        )
                        .width(capsuleWidth)
                        .height(capsuleHeight)
                        .graphicsLayer { translationX = animatedIndex.value * cellWidthPx }
                        .clip(barShape)
                        .background(SiriusColors.AccentSoft),
                )
                Row(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MainTab.entries.forEach { tab ->
                        val active = tab == selected
                        val color by animateColorAsState(
                            targetValue = if (active) SiriusColors.Ink else SiriusColors.Muted,
                            animationSpec = appTween(durationMillis = 150),
                            label = "tabItemColor",
                        )
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clickable { onSelect(tab) }
                                .padding(vertical = 3.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(capsuleWidth)
                                    .height(capsuleHeight)
                                    .onGloballyPositioned { coordinates ->
                                        val topDp = with(density) { coordinates.boundsInParent().top.toDp() }
                                        if (iconTop == null || kotlin.math.abs((iconTop ?: topDp).value - topDp.value) > 0.25f) {
                                            iconTop = topDp
                                        }
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = tabIcon(tab),
                                    contentDescription = tab.label,
                                    tint = color,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            Spacer(Modifier.height(2.dp))
                            WireText(
                                text = if (compact) tab.compactLabel else tab.label,
                                size = if (compact) 9.sp else 9.4.sp,
                                lineHeight = 12.sp,
                                weight = if (active) FontWeight.Bold else FontWeight.Medium,
                                color = color,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SegmentedTabs(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    onDark: Boolean = false,
) {
    val outer = SiriusShape
    val inner = SiriusShape
    val count = options.size.coerceAtLeast(1)
    val pad = 4.dp
    val gap = 4.dp
    val animatedIndex = animateFloatAsState(
        targetValue = selectedIndex.coerceIn(0, count - 1).toFloat(),
        animationSpec = appTween(durationMillis = 170),
        label = "segmentedTabIndicator",
    )
    BoxWithConstraints(modifier = modifier.fillMaxWidth().clip(outer)) {
        val segmentWidth = ((maxWidth - pad * 2 - gap * (count - 1)).coerceAtLeast(0.dp)) / count
        if (onDark) {
            // Single blurred frosted-glass layer for the whole line of tabs.
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .blur(18.dp)
                    .drawBehind {
                        val w = size.width
                        val h = size.height
                        drawRect(
                            brush = Brush.verticalGradient(
                                listOf(
                                    Color.White.copy(alpha = 0.16f),
                                    Color.White.copy(alpha = 0.03f),
                                ),
                            ),
                        )
                        drawCircle(
                            color = Color.White.copy(alpha = 0.14f),
                            radius = h * 1.05f,
                            center = Offset(w * 0.14f, h * 0.15f),
                        )
                        drawCircle(
                            color = Color.White.copy(alpha = 0.10f),
                            radius = h * 1.25f,
                            center = Offset(w * 0.82f, h * 0.95f),
                        )
                        drawLine(
                            color = Color.White.copy(alpha = 0.16f),
                            start = Offset(w * 0.30f, -h * 0.2f),
                            end = Offset(w * 0.42f, h * 1.2f),
                            strokeWidth = 7.dp.toPx(),
                        )
                    },
            )
        }
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(if (onDark) Color.White.copy(alpha = 0.035f) else SiriusColors.SoftBg)
                .border(
                    1.5.dp,
                    if (onDark) Color.White.copy(alpha = 0.20f) else SiriusColors.Line,
                    outer,
                ),
        )
        Box(modifier = Modifier.matchParentSize().padding(pad)) {
            val segmentStepPx = with(LocalDensity.current) { (segmentWidth + gap).toPx() }
            Box(
                modifier = Modifier
                    .width(segmentWidth)
                    .fillMaxHeight()
                    .graphicsLayer { translationX = animatedIndex.value * segmentStepPx }
                    .clip(inner)
                    .background(if (onDark) Color.White else SiriusColors.Surface)
                    .border(
                        1.5.dp,
                        if (onDark) Color.White else SiriusColors.Line,
                        inner,
                    ),
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(pad),
            horizontalArrangement = Arrangement.spacedBy(gap),
        ) {
            options.forEachIndexed { index, label ->
                val selected = index == selectedIndex
                val foreground by animateColorAsState(
                    targetValue = when {
                        onDark && selected -> SiriusColors.TealDark
                        onDark -> Color.White.copy(alpha = 0.9f)
                        selected -> SiriusColors.Ink
                        else -> SiriusColors.Muted
                    },
                    animationSpec = appTween(durationMillis = 150),
                    label = "segmentLabelColor",
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(inner)
                        .clickable { onSelect(index) }
                        .padding(horizontal = 4.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    WireText(
                        text = label,
                        size = 12.5.sp,
                        lineHeight = 15.5.sp,
                        weight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = foreground,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        softWrap = false,
                    )
                }
            }
        }
    }
}

@Composable
fun SectionTitle(
    title: String,
    modifier: Modifier = Modifier,
    action: String? = null,
    onAction: (() -> Unit)? = null,
    subtitle: String? = null,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            WireText(
                text = title,
                size = 18.sp,
                lineHeight = 23.sp,
                weight = FontWeight.Bold,
                color = SiriusColors.Ink,
                letterSpacing = 0.sp,
            )
            if (!subtitle.isNullOrBlank()) {
                WireText(
                    text = subtitle,
                    size = 12.sp,
                    lineHeight = 16.sp,
                    color = SiriusColors.Muted,
                    modifier = Modifier.padding(top = 3.dp),
                )
            }
        }
        if (action != null && onAction != null) {
            WireText(
                text = action,
                size = 12.5.sp,
                lineHeight = 16.sp,
                weight = FontWeight.SemiBold,
                color = SiriusColors.Accent,
                modifier = Modifier
                    .clip(SiriusShape)
                    .clickable(onClick = onAction)
                    .padding(horizontal = 5.dp, vertical = 6.dp),
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
fun EmptyState(
    title: String,
    text: String = "",
    modifier: Modifier = Modifier,
    actionText: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Column(
        modifier = modifier.fillMaxWidth().padding(vertical = 30.dp, horizontal = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        WireText(":(", size = 34.sp, lineHeight = 36.sp, weight = FontWeight.ExtraBold, color = SiriusColors.TealDark)
        Spacer(Modifier.height(14.dp))
        WireText(title, size = 18.sp, lineHeight = 22.sp, weight = FontWeight.Bold, color = SiriusColors.Ink, textAlign = TextAlign.Center)
        if (actionText != null && onAction != null) {
            Spacer(Modifier.height(16.dp))
            SiriusButton(
                text = actionText,
                onClick = onAction,
                modifier = Modifier.widthIn(max = 220.dp),
                kind = SiriusButtonKind.Secondary,
            )
        }
    }
}

@Composable
fun LoadingBlock(text: String = "Загрузка…", modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxWidth().padding(vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CircularProgressIndicator(color = SiriusColors.TealDark, strokeWidth = 2.5.dp, modifier = Modifier.size(28.dp))
        Spacer(Modifier.height(11.dp))
        WireText(text, size = 12.5.sp, lineHeight = 16.sp, color = SiriusColors.Muted)
    }
}

@Composable
fun InAppNotificationBanner(
    item: AppNotification,
    onClick: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val icon = when (item.kind) {
        AppNotificationKind.Meeting -> WireIcons.Calendar
        AppNotificationKind.Chat -> WireIcons.Chat
        AppNotificationKind.Program -> WireIcons.Calendar
        AppNotificationKind.News -> WireIcons.News
    }
    val shape = SiriusShape
    Row(
        modifier = modifier
            .fillMaxWidth()
            .shadow(12.dp, shape)
            .clip(shape)
            .background(SiriusColors.Surface)
            .border(1.5.dp, SiriusColors.Teal, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(SiriusShape)
                .background(SiriusColors.TealTint),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = SiriusColors.TealDark, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            WireText(item.title, size = 13.5.sp, lineHeight = 17.sp, weight = FontWeight.Bold, color = SiriusColors.Ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (item.body.isNotBlank()) {
                WireText(item.body, size = 12.sp, lineHeight = 15.sp, color = SiriusColors.Muted, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
            }
        }
        Spacer(Modifier.width(6.dp))
        Box(
            modifier = Modifier
                .size(30.dp)
                .clip(SiriusShape)
                .clickable(onClick = onDismiss),
            contentAlignment = Alignment.Center,
        ) {
            WireText("×", size = 19.sp, lineHeight = 20.sp, color = SiriusColors.Muted, softWrap = false)
        }
    }
}

@Composable
fun Toast(message: String, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .clip(SiriusShape)
            .background(SiriusColors.Dark)
            .padding(horizontal = 16.dp, vertical = 11.dp),
    ) {
        WireText(
            text = message,
            size = 13.sp,
            lineHeight = 17.sp,
            weight = FontWeight.Medium,
            color = Color.White,
            textAlign = TextAlign.Center,
            maxLines = 2,
        )
    }
}

@Composable
fun ThemedPillNotice(
    message: String,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(percent = 50))
            .background(SiriusColors.TealDark)
            .padding(horizontal = 18.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        WireText(
            text = message,
            size = 13.sp,
            lineHeight = 17.sp,
            weight = FontWeight.SemiBold,
            color = Color.White,
            textAlign = TextAlign.Center,
            maxLines = 2,
        )
    }
}

@Composable
fun ThemeSlider(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 29.dp else 3.dp,
        animationSpec = appTween(durationMillis = 160),
        label = "themeThumb",
    )
    val shape = RoundedCornerShape(percent = 50)
    Box(
        modifier = modifier
            .size(width = 58.dp, height = 32.dp)
            .clip(shape)
            .background(if (checked) SiriusColors.Dark else SiriusColors.SoftBg)
            .border(1.5.dp, if (checked) SiriusColors.Dark else SiriusColors.Line, shape)
            .clickable { onCheckedChange(!checked) },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            modifier = Modifier
                .offset(x = thumbOffset)
                .size(26.dp)
                .clip(CircleShape)
                .background(Color.White)
                .border(1.dp, if (checked) SiriusColors.Dark else SiriusColors.Line, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.size(15.dp)) {
                val w = size.width
                val h = size.height
                if (checked) {
                    val center = Offset(w * 0.42f, h * 0.50f)
                    val radius = size.minDimension * 0.34f
                    drawCircle(color = Color(0xFF1F2A2C), radius = radius, center = center)
                    drawCircle(
                        color = Color.White,
                        radius = radius * 0.86f,
                        center = Offset(center.x + radius * 0.55f, center.y - radius * 0.32f),
                    )
                } else {
                    val center = Offset(w * 0.5f, h * 0.5f)
                    val radius = size.minDimension * 0.20f
                    val rayStart = radius * 1.45f
                    val rayEnd = radius * 2.05f
                    val rayColor = Color(0xFFD08A2E)
                    drawCircle(color = rayColor, radius = radius, center = center)
                    for (i in 0 until 8) {
                        val angle = i * (PI / 4.0)
                        val dx = cos(angle).toFloat()
                        val dy = sin(angle).toFloat()
                        drawLine(
                            color = rayColor,
                            start = Offset(center.x + dx * rayStart, center.y + dy * rayStart),
                            end = Offset(center.x + dx * rayEnd, center.y + dy * rayEnd),
                            strokeWidth = size.minDimension * 0.09f,
                            cap = StrokeCap.Round,
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun IconCircleButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    background: Color = SiriusColors.Surface,
    tint: Color = SiriusColors.Ink,
) {
    Box(
        modifier = modifier
            .size(36.dp)
            .clip(SiriusShape)
            .background(background)
            .border(1.5.dp, SiriusColors.Line, SiriusShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = contentDescription, tint = tint, modifier = Modifier.size(20.dp))
    }
}

@Composable
fun CloseButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(36.dp)
            .clip(SiriusShape)
            .background(SiriusColors.Surface)
            .border(1.5.dp, SiriusColors.Line, SiriusShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        WireText("×", size = 20.sp, lineHeight = 22.sp, color = SiriusColors.Ink, softWrap = false)
    }
}

@Composable
fun DialogActionButton(
    text: String,
    color: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(SiriusShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        WireText(text = text, size = 13.sp, lineHeight = 16.sp, weight = FontWeight.Bold, color = color)
    }
}

@Composable
fun BodyText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = SiriusColors.Ink,
    style: TextStyle = MaterialTheme.typography.bodyMedium,
    textAlign: TextAlign = TextAlign.Start,
) {
    Text(text = text, modifier = modifier, color = color, style = style, textAlign = textAlign)
}

@Composable
fun PhotoHero(
    modifier: Modifier = Modifier,
    darkenBottom: Boolean = true,
    darkenFraction: Float = if (darkenBottom) 1f else 0f,
    imageUrl: String? = null,
    content: @Composable BoxScope.() -> Unit = {},
) {
    val bitmap = rememberRemoteBitmap(imageUrl.orEmpty())
    Box(modifier = modifier.background(SiriusColors.HeroGradient)) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize(),
            )
        } else {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val shortSide = if (w < h) w else h
                drawCircle(
                    color = Color.White.copy(alpha = 0.14f),
                    radius = shortSide * 0.25f,
                    center = Offset(w * 0.5f, h * 0.34f),
                )
                drawOval(
                    color = Color.White.copy(alpha = 0.11f),
                    topLeft = Offset(w * 0.22f, h * 0.55f),
                    size = Size(w * 0.56f, h * 0.48f),
                )
                drawCircle(
                    color = Color.White.copy(alpha = 0.24f),
                    radius = shortSide * 0.18f,
                    center = Offset(w * 0.5f, h * 0.30f),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.dp.toPx()),
                )
            }
        }
        val darken = if (darkenBottom) darkenFraction.coerceIn(0f, 1f) else 0f
        if (darken > 0.001f) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                Color.Black.copy(alpha = 0.04f * darken),
                                Color.Black.copy(alpha = 0.20f * darken),
                                Color.Black.copy(alpha = 0.64f * darken),
                            ),
                        ),
                    ),
            )
        }
        content()
    }
}

@Composable
fun GradientHero(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(SiriusShape)
            .background(SiriusColors.HeroGradient),
        content = content,
    )
}

@Composable
fun WireChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = SiriusShape
    val background by animateColorAsState(
        targetValue = if (selected) SiriusColors.Dark else SiriusColors.Surface,
        animationSpec = appTween(durationMillis = 150),
        label = "chipBackground",
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) SiriusColors.Dark else SiriusColors.Line,
        animationSpec = appTween(durationMillis = 150),
        label = "chipBorder",
    )
    val foreground by animateColorAsState(
        targetValue = if (selected) Color.White else SiriusColors.Muted,
        animationSpec = appTween(durationMillis = 150),
        label = "chipForeground",
    )
    Box(
        modifier = modifier
            .clip(shape)
            .background(background)
            .border(1.5.dp, borderColor, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 9.dp),
    ) {
        WireText(
            text = text,
            size = 12.5.sp,
            lineHeight = 15.5.sp,
            weight = FontWeight.Medium,
            color = foreground,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
fun DashedAddButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onDark: Boolean = false,
) {
    val shape = SiriusShape
    Box(
        modifier = modifier
            .clip(shape)
            .drawBehind {
                val stroke = 1.5.dp.toPx()
                drawRoundRect(
                    color = if (onDark) Color.White.copy(alpha = 0.6f) else SiriusColors.LineStrong,
                    topLeft = Offset(stroke / 2f, stroke / 2f),
                    size = Size(size.width - stroke, size.height - stroke),
                    cornerRadius = CornerRadius(size.height / 2f, size.height / 2f),
                    style = Stroke(
                        width = stroke,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx())),
                    ),
                )
            }
            .clickable(onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        WireText(
            text = text,
            size = 12.5.sp,
            lineHeight = 16.sp,
            weight = FontWeight.SemiBold,
            color = if (onDark) Color.White else SiriusColors.TealDark,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FilterChipFlow(
    options: List<String?>,
    selected: String?,
    allLabel: String = "Все",
    onSelect: (String?) -> Unit,
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        options.forEach { option ->
            WireChip(
                text = option ?: allLabel,
                selected = selected == option,
                onClick = { onSelect(option) },
            )
        }
    }
}

@Composable
fun WireBottomSheet(
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        PlatformDialogDim(0.22f)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss,
                ),
            contentAlignment = Alignment.BottomCenter,
        ) {
            ScaleInFromOrigin(
                origin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 1f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(SiriusShape)
                        .background(SiriusColors.Surface)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {},
                        )
                        .navigationBarsPadding()
                        .verticalScroll(rememberScrollState())
                        .padding(start = 22.dp, end = 22.dp, top = 22.dp, bottom = 30.dp),
                    content = content,
                )
            }
        }
    }
}
