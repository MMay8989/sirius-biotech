package ru.siriusbiotech.app.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import ru.siriusbiotech.app.AppFontFamily
import ru.siriusbiotech.app.data.AppNotification
import ru.siriusbiotech.app.data.AppNotificationKind
import ru.siriusbiotech.app.data.AppState
import ru.siriusbiotech.app.data.PostItem
import ru.siriusbiotech.app.design.AppSpacing
import ru.siriusbiotech.app.design.MssAnimatedChevron
import ru.siriusbiotech.app.design.MssDivider
import ru.siriusbiotech.app.design.MssElevation
import ru.siriusbiotech.app.design.MssEmptyState
import ru.siriusbiotech.app.design.MssEventsLoadingSkeleton
import ru.siriusbiotech.app.design.MssExpandableCardContent
import ru.siriusbiotech.app.design.MssMotion
import ru.siriusbiotech.app.design.MssRadii
import ru.siriusbiotech.app.design.MssScrollElevationShadow
import ru.siriusbiotech.app.design.MssShapes
import ru.siriusbiotech.app.design.MssTabRow
import ru.siriusbiotech.app.design.MssTopBar
import ru.siriusbiotech.app.design.MssTopBarActionButton
import ru.siriusbiotech.app.design.MssZoomableImageOverlay
import ru.siriusbiotech.app.design.OfflineBanner
import ru.siriusbiotech.app.design.SiriusButton
import ru.siriusbiotech.app.design.SiriusColors
import ru.siriusbiotech.app.design.SwipeRefreshBox
import ru.siriusbiotech.app.design.WireIcons
import ru.siriusbiotech.app.design.WireText
import ru.siriusbiotech.app.design.mssMenuViewPress
import ru.siriusbiotech.app.rememberRemoteBitmap
import ru.siriusbiotech.app.rememberShareAction

// ---------------------------------------------------------------------------
// Authentic MSS News Feed (`feed.xml`, `feed_posts.xml`, `feed_posts_tab.xml`,
// `feed_post.xml`, `feed_theme.xml`, `feed_theme_item.xml`)
// 100% Pure Kotlin Multiplatform (`commonMain`)
// ---------------------------------------------------------------------------

/** Exact `res/drawable/icon_up_16.xml` vector for `feed_posts_tab.xml` `#scrollUpButton`. */
private val MssFeedScrollUpVector: ImageVector by lazy {
    ImageVector.Builder(
        name = "mss_icon_up_16",
        defaultWidth = 16.dp,
        defaultHeight = 16.dp,
        viewportWidth = 32f,
        viewportHeight = 32f,
    ).apply {
        addPath(
            pathData = PathParser()
                .parsePathString(
                    "M14.71,7.082L14.71,28.044C14.71,28.78 15.307,29.377 16.044,29.377" +
                        "C16.78,29.377 17.377,28.78 17.377,28.044L17.377,7.17L22.762,12.554" +
                        "C23.282,13.075 24.127,13.075 24.647,12.554C25.168,12.034 25.168,11.19 24.647,10.669" +
                        "L17.105,3.126C16.902,2.923 16.65,2.799 16.386,2.755C16.277,2.726 16.162,2.71 16.044,2.71" +
                        "C15.951,2.71 15.862,2.72 15.775,2.737C15.455,2.752 15.139,2.882 14.895,3.126" +
                        "L7.353,10.669C6.832,11.19 6.832,12.034 7.353,12.554" +
                        "C7.873,13.075 8.718,13.075 9.238,12.554L14.71,7.082Z",
                )
                .toNodes(),
            pathFillType = PathFillType.EvenOdd,
            fill = SolidColor(Color.White),
        )
    }.build()
}

private val MarkdownImageRegex = Regex("""!\[[^\]]*]\((https?://[^)\s]+)\)""")
private val BareUrlRegex = Regex("""https?://[^\s<>)\]]+""")

private data class ParsedPostContent(
    val leadText: String,
    val extraParagraphs: List<String>,
    val allBodyParagraphs: List<String>,
    val imageUrls: List<String>,
    val linkUrl: String?,
    val linkHost: String?,
    val tags: List<String>,
)

private fun isImageUrl(url: String): Boolean {
    val clean = url.substringBefore('?').substringBefore('#').lowercase()
    return clean.endsWith(".jpg") ||
        clean.endsWith(".jpeg") ||
        clean.endsWith(".png") ||
        clean.endsWith(".webp") ||
        clean.endsWith(".gif")
}

private fun extractHost(url: String): String {
    val afterScheme = url.substringAfter("://", url)
    val hostPort = afterScheme.substringBefore('/').substringBefore('?').substringBefore('#')
    return hostPort.removePrefix("www.")
}

private fun parsePostContent(post: PostItem): ParsedPostContent {
    val rawJoined = listOf(post.summary, post.body).filter { it.isNotBlank() }.joinToString("\n")
    val imageUrls = LinkedHashSet<String>()
    MarkdownImageRegex.findAll(rawJoined).forEach { match ->
        val candidate = match.groupValues.getOrNull(1)?.trim().orEmpty()
        if (candidate.isNotBlank()) imageUrls.add(candidate)
    }

    var firstLinkUrl: String? = null
    BareUrlRegex.findAll(rawJoined).forEach { match ->
        val candidate = match.value.trimEnd('.', ',', ';', ')', ']')
        if (isImageUrl(candidate)) {
            imageUrls.add(candidate)
        } else if (firstLinkUrl == null) {
            firstLinkUrl = candidate
        }
    }

    fun cleanText(raw: String): String {
        var out = MarkdownImageRegex.replace(raw, "")
        imageUrls.forEach { img -> out = out.replace(img, "") }
        return out.trim()
    }

    val cleanedSummary = cleanText(post.summary)
    val cleanedBodyParagraphs = post.body
        .split("\n")
        .map { cleanText(it) }
        .filter { it.isNotEmpty() }

    val leadText = cleanedSummary.ifBlank { cleanedBodyParagraphs.firstOrNull().orEmpty() }
    val extraParagraphs = if (cleanedSummary.isNotBlank()) {
        cleanedBodyParagraphs.filterNot { it == cleanedSummary }
    } else {
        cleanedBodyParagraphs.drop(1)
    }

    val tags = listOf("Сириус.Биотех", "2027", post.tag)
        .map { it.trim() }
        .filter { it.isNotBlank() }
        .distinct()

    return ParsedPostContent(
        leadText = leadText,
        extraParagraphs = extraParagraphs,
        allBodyParagraphs = cleanedBodyParagraphs.ifEmpty { listOfNotNull(cleanedSummary.takeIf { it.isNotBlank() }) },
        imageUrls = imageUrls.toList(),
        linkUrl = firstLinkUrl,
        linkHost = firstLinkUrl?.let { extractHost(it) },
        tags = tags,
    )
}

// ---------------------------------------------------------------------------
// Dedicated News Feed Screen (MSS `feed.xml` + `feed_posts.xml` + `feed_posts_tab.xml`)
// ---------------------------------------------------------------------------

@Composable
fun NewsFeedScreen(state: AppState) {
    val ru = state.lang != "en"
    val share = rememberShareAction()
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current

    var selectedCategory by rememberSaveable { mutableStateOf<String?>(null) }
    var expandedPostIds by remember { mutableStateOf(setOf<String>()) }
    var likedPostIds by remember { mutableStateOf(setOf<String>()) }
    var zoomedImageUrl by remember { mutableStateOf<String?>(null) }

    val categories = remember(state.posts) {
        state.posts.map { it.category.trim() }.filter { it.isNotBlank() }.distinct()
    }
    val hasTabs = categories.size > 1
    val tabTitles = remember(categories, ru) {
        if (categories.size > 1) {
            listOf(if (ru) "Все" else "All") + categories
        } else {
            emptyList()
        }
    }
    val selectedTabIndex = remember(selectedCategory, categories) {
        val cat = selectedCategory
        if (cat == null) 0 else categories.indexOf(cat).let { if (it >= 0) it + 1 else 0 }
    }
    val visiblePosts = remember(state.posts, selectedCategory, categories) {
        val activeCategory = selectedCategory?.takeIf { it in categories }
        activeCategory?.let { cat -> state.posts.filter { it.category.trim() == cat } } ?: state.posts
    }

    val scrollState = rememberScrollState()
    val scrollUpThresholdPx = with(density) { 220.dp.toPx() }
    val isScrolled by remember { derivedStateOf { scrollState.value > 0 } }
    val showScrollUpButton by remember(scrollUpThresholdPx) {
        derivedStateOf { scrollState.value > scrollUpThresholdPx }
    }

    LaunchedEffect(Unit) {
        state.refreshNews()
    }

    LaunchedEffect(selectedTabIndex) {
        if (scrollState.value > 0) {
            scrollState.scrollTo(0)
        }
    }

    val sharePost = { item: PostItem ->
        val text = buildString {
            append(item.title)
            if (item.summary.isNotBlank()) append("\n\n").append(item.summary)
        }
        if (!share(item.title, text)) state.showShareUnavailable()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(SiriusColors.Background),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Exact MSS `feed.xml` toolbar (`icon_back_24` ← + `20sp/26sp Medium` title)
            MssTopBar(
                title = if (ru) "Новости" else "News",
                onBack = { state.handleBack() },
                scrolled = false,
                backgroundColor = SiriusColors.Background,
            )

            if (state.isOffline) {
                OfflineBanner(
                    lastSyncAt = state.lastSyncAt,
                    onRetry = { state.refreshAll() },
                )
            }

            // Signature MSS `Widget.Eventicious.ContentCard` (`10dp` side inset, `6dp` top corners, `1dp` elevation)
            MssFeedContentCard(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                // Exact `feed_posts.xml` `#tabs` + `#tabsDivider` (animated `MssTabRow`)
                if (hasTabs) {
                    MssTabRow(
                        titles = tabTitles,
                        selectedIndex = selectedTabIndex,
                        onSelect = { idx ->
                            selectedCategory = if (idx == 0) null else categories.getOrNull(idx - 1)
                        },
                        scrollable = tabTitles.size > 2,
                        indicatorColor = SiriusColors.Accent,
                        selectedColor = SiriusColors.Accent,
                        unselectedColor = SiriusColors.Muted,
                        containerColor = SiriusColors.Surface,
                        showDivider = true,
                    )
                }

                // Exact `feed_posts_tab.xml` viewport: SwipeRefresh + posts list + shadow + `#scrollUpButton`
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                ) {
                    SwipeRefreshBox(
                        refreshing = state.refreshing || state.newsRefreshing,
                        onRefresh = {
                            if (state.isGuest) state.refreshNews()
                            else {
                                state.refreshNews()
                                state.refreshAll()
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        when {
                            (state.refreshing || state.newsRefreshing) && state.posts.isEmpty() -> {
                                // Authentic MSS loading skeleton (`MssEventsLoadingSkeleton`)
                                Column(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .verticalScroll(rememberScrollState())
                                        .navigationBarsPadding(),
                                ) {
                                    MssEventsLoadingSkeleton(count = 4)
                                }
                            }

                            visiblePosts.isEmpty() -> {
                                // Exact `feed_posts_tab.xml` `empty_layout` — single crisp MSS sentence
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .verticalScroll(rememberScrollState())
                                        .navigationBarsPadding(),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    MssEmptyState(
                                        message = if (ru) {
                                            "На данный момент нет ни одной записи"
                                        } else {
                                            "At the moment there are no posts in this feed"
                                        },
                                    )
                                }
                            }

                            else -> {
                                Column(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .verticalScroll(scrollState)
                                        .navigationBarsPadding(),
                                ) {
                                    visiblePosts.forEachIndexed { index, post ->
                                        key(post.id) {
                                            MssFeedPostItem(
                                                post = post,
                                                ru = ru,
                                                showCategoryInMeta = selectedTabIndex == 0,
                                                expanded = post.id in expandedPostIds,
                                                liked = post.id in likedPostIds,
                                                onToggleExpand = {
                                                    expandedPostIds = if (post.id in expandedPostIds) {
                                                        expandedPostIds - post.id
                                                    } else {
                                                        expandedPostIds + post.id
                                                    }
                                                },
                                                onToggleLike = {
                                                    likedPostIds = if (post.id in likedPostIds) {
                                                        likedPostIds - post.id
                                                    } else {
                                                        likedPostIds + post.id
                                                    }
                                                },
                                                onShare = { sharePost(post) },
                                                onImageClick = { url -> zoomedImageUrl = url },
                                                onOpenDetail = { state.openPost(post.id) },
                                            )
                                            if (index < visiblePosts.lastIndex) {
                                                // Exact `ac/d.java` full-bleed `1dp` `colorOutlineVariant` hairline
                                                MssDivider()
                                            }
                                        }
                                    }
                                    Spacer(Modifier.height(24.dp))
                                }
                            }
                        }
                    }

                    // Exact `toolbar_shadow_animator.xml` 17dp elevation shadow over scrolled posts
                    MssScrollElevationShadow(
                        scrolled = isScrolled,
                        modifier = Modifier.align(Alignment.TopCenter),
                    )

                    // Exact `feed_posts_tab.xml` `#scrollUpButton` (`scale 0.8 -> 1.0` + `alpha 0 -> 1`, `300ms`)
                    androidx.compose.animation.AnimatedVisibility(
                        visible = showScrollUpButton && visiblePosts.isNotEmpty(),
                        enter = fadeIn(tween(MssMotion.CrossfadeMs, easing = MssMotion.Standard)) +
                            scaleIn(
                                animationSpec = tween(MssMotion.CrossfadeMs, easing = MssMotion.Standard),
                                initialScale = 0.8f,
                            ),
                        exit = fadeOut(tween(MssMotion.CrossfadeMs, easing = MssMotion.Standard)) +
                            scaleOut(
                                animationSpec = tween(MssMotion.CrossfadeMs, easing = MssMotion.Standard),
                                targetScale = 0.8f,
                            ),
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 12.dp),
                    ) {
                        MssFeedScrollUpButton(
                            label = if (ru) "Наверх" else "To the top",
                            onClick = {
                                scope.launch {
                                    scrollState.animateScrollTo(
                                        value = 0,
                                        animationSpec = tween(
                                            durationMillis = MssMotion.ScreenTransitionMs,
                                            easing = MssMotion.FastOutExtraSlowIn,
                                        ),
                                    )
                                }
                            },
                        )
                    }
                }
            }
        }

        // Exact MSS fullscreen pinch-to-zoom & double-tap image viewer (`image_viewer.xml` + `zoom_view.xml`)
        MssZoomableImageOverlay(
            imageUrl = zoomedImageUrl,
            onDismiss = { zoomedImageUrl = null },
        )
    }
}

/**
 * Exact replica of `res/layout/feed_post.xml`:
 * - Author header: `48dp` circle avatar (`cornerRadius = 24dp`), `attendeeName` (`14sp/22sp Medium`),
 *   `organizerLabel` (`12sp/17sp Medium` event accent), `date` (`12sp/17sp` `colorOnSurfaceVariant`).
 * - Expandable body (`ExpandableTextLayout` `maxCollapsedLines = 5` + `MssExpandableCardContent`
 *   + `MssAnimatedChevron` + `common_show_more` / `common_show_less`).
 * - Optional `16:9` attached image (`8dp` corners) opening `MssZoomableImageOverlay`.
 * - Optional OpenGraph link preview block (`2dp` vertical accent bar).
 * - Footer action bar: `likeButton` (`icon_like_16` + count), share button, and detail chevron.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MssFeedPostItem(
    post: PostItem,
    ru: Boolean,
    showCategoryInMeta: Boolean,
    expanded: Boolean,
    liked: Boolean,
    onToggleExpand: () -> Unit,
    onToggleLike: () -> Unit,
    onShare: () -> Unit,
    onImageClick: (String) -> Unit,
    onOpenDetail: () -> Unit,
) {
    val parsed = remember(post.id, post.summary, post.body, post.tag) { parsePostContent(post) }
    var leadHasOverflow by remember(post.id) { mutableStateOf(false) }
    val hasExtraBlock = parsed.extraParagraphs.isNotEmpty()
    val canExpand = hasExtraBlock || leadHasOverflow

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(SiriusColors.Surface)
            .clickable(onClick = onOpenDetail),
    ) {
        // 1. Author header (`feed_post.xml`: `marginStart/End = 16dp`, `marginTop = 16dp`)
        MssFeedAuthorHeader(
            ru = ru,
            dateLabel = buildString {
                if (post.date.isNotBlank()) append(post.date)
                if (showCategoryInMeta && post.category.isNotBlank()) {
                    if (isNotEmpty()) append(" · ")
                    append(post.category)
                }
            },
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp),
        )

        // 2. Headline + Expandable body (`feed_post.xml`: `goneMarginTop = 10dp`, `marginHorizontal = 16dp`)
        Spacer(Modifier.height(10.dp))
        WireText(
            text = post.title,
            size = 16.sp,
            lineHeight = 22.sp,
            weight = FontWeight.Medium,
            color = SiriusColors.Ink,
            letterSpacing = 0.sp,
            modifier = Modifier.padding(horizontal = 16.dp),
        )

        if (parsed.leadText.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = parsed.leadText,
                fontFamily = AppFontFamily,
                fontSize = 14.sp,
                lineHeight = 22.sp,
                fontWeight = FontWeight.Normal,
                color = SiriusColors.Ink,
                letterSpacing = 0.sp,
                maxLines = if (expanded) Int.MAX_VALUE else 5,
                overflow = TextOverflow.Ellipsis,
                onTextLayout = { result ->
                    if (!expanded) {
                        leadHasOverflow = result.hasVisualOverflow
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .animateContentSize(
                        animationSpec = tween(
                            durationMillis = MssMotion.ExpandDurationMs,
                            easing = MssMotion.FastOutExtraSlowIn,
                        ),
                    ),
            )
        }

        // Smooth expandable continuation (`MssExpandableCardContent`)
        if (hasExtraBlock) {
            MssExpandableCardContent(expanded = expanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                ) {
                    parsed.extraParagraphs.forEach { paragraph ->
                        WireText(
                            text = paragraph,
                            size = 14.sp,
                            lineHeight = 22.sp,
                            weight = FontWeight.Normal,
                            color = SiriusColors.Ink,
                            letterSpacing = 0.sp,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                    if (parsed.tags.isNotEmpty()) {
                        FlowRow(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            parsed.tags.forEach { tag ->
                                WireText(
                                    text = "#${tag.replace(" ", "")}",
                                    size = 13.sp,
                                    lineHeight = 18.sp,
                                    weight = FontWeight.Medium,
                                    color = SiriusColors.Accent,
                                    letterSpacing = 0.sp,
                                )
                            }
                        }
                    }
                }
            }
        }

        // Exact `feed_post.xml` `ExpandableTextLayout` borderless toggle + `MssAnimatedChevron`
        if (canExpand) {
            Row(
                modifier = Modifier
                    .padding(start = 8.dp, top = 4.dp)
                    .clip(MssShapes.Badge)
                    .mssMenuViewPress()
                    .clickable(onClick = onToggleExpand)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                WireText(
                    text = when {
                        expanded && ru -> "Свернуть"
                        expanded -> "Show less"
                        ru -> "Читать далее"
                        else -> "Show more"
                    },
                    size = 14.sp,
                    lineHeight = 20.sp,
                    weight = FontWeight.Medium,
                    color = SiriusColors.Accent,
                    letterSpacing = 0.sp,
                    maxLines = 1,
                    softWrap = false,
                )
                Spacer(Modifier.width(4.dp))
                MssAnimatedChevron(
                    expanded = expanded,
                    tint = SiriusColors.Accent,
                    modifier = Modifier.size(18.dp),
                )
            }
        }

        // 3. Optional `16:9` attached image (`feed_post.xml` `#attachedImage`, `8dp` corners)
        parsed.imageUrls.firstOrNull()?.let { imageUrl ->
            MssFeedAttachedImage(
                imageUrl = imageUrl,
                fullBleed = false,
                onClick = { onImageClick(imageUrl) },
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp),
            )
        }

        // 4. Optional OpenGraph link preview (`feed_post.xml` `#linkPreviewIndicator` 2dp accent bar)
        if (!parsed.linkUrl.isNullOrBlank() && !parsed.linkHost.isNullOrBlank()) {
            MssFeedLinkPreview(
                host = parsed.linkHost,
                url = parsed.linkUrl,
                onClick = onOpenDetail,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp),
            )
        }

        // 5. Exact `feed_post.xml` footer action bar (`likeButton`, share action, reading time + chevron)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 8.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MssFeedLikeButton(
                liked = liked,
                count = if (liked) 1 else 0,
                onClick = onToggleLike,
            )
            Spacer(Modifier.width(4.dp))
            Box(
                modifier = Modifier
                    .defaultMinSize(minWidth = 36.dp, minHeight = 36.dp)
                    .clip(CircleShape)
                    .mssMenuViewPress()
                    .clickable(onClick = onShare)
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = WireIcons.Share,
                    contentDescription = if (ru) "Поделиться" else "Share",
                    tint = SiriusColors.Muted,
                    modifier = Modifier.size(16.dp),
                )
            }
            Spacer(Modifier.weight(1f))
            Row(
                modifier = Modifier
                    .clip(MssShapes.Badge)
                    .mssMenuViewPress()
                    .clickable(onClick = onOpenDetail)
                    .padding(horizontal = 6.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                WireText(
                    text = if (ru) "${post.readingMinutes} мин" else "${post.readingMinutes} min",
                    size = 12.sp,
                    lineHeight = 16.sp,
                    weight = FontWeight.Normal,
                    color = SiriusColors.Muted,
                    letterSpacing = 0.sp,
                    maxLines = 1,
                    softWrap = false,
                )
                Spacer(Modifier.width(4.dp))
                Icon(
                    imageVector = WireIcons.ChevronRightSmall,
                    contentDescription = null,
                    tint = SiriusColors.Muted,
                    modifier = Modifier.size(14.dp),
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Post Detail Screen (`feed_theme.xml` + `feed_post.xml` / `catalog_view.xml`)
// ---------------------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PostDetailScreen(state: AppState, postId: String) {
    val ru = state.lang != "en"
    val post = state.posts.firstOrNull { it.id == postId }
    val share = rememberShareAction()
    val scrollState = rememberScrollState()
    val isScrolled by remember { derivedStateOf { scrollState.value > 0 } }
    var liked by rememberSaveable(postId) { mutableStateOf(false) }
    var zoomedImageUrl by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(postId) {
        if (state.posts.none { it.id == postId }) {
            state.refreshNews()
        }
    }

    val sharePost = { item: PostItem ->
        val text = buildString {
            append(item.title)
            if (item.summary.isNotBlank()) append("\n\n").append(item.summary)
        }
        if (!share(item.title, text)) state.showShareUnavailable()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(SiriusColors.Background),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Exact MSS `feed_theme.xml` toolbar (`icon_back_24` ← + `48dp` share action)
            MssTopBar(
                title = if (ru) "Новости" else "News",
                onBack = { state.handleBack() },
                scrolled = false,
                backgroundColor = SiriusColors.Background,
                actions = {
                    if (post != null) {
                        MssTopBarActionButton(
                            icon = WireIcons.Share,
                            contentDescription = if (ru) "Поделиться" else "Share",
                            onClick = { sharePost(post) },
                        )
                    }
                },
            )

            // Signature MSS `Widget.Eventicious.ContentCard`
            MssFeedContentCard(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    if (post == null) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .navigationBarsPadding(),
                            contentAlignment = Alignment.Center,
                        ) {
                            // Single crisp MSS sentence
                            MssEmptyState(
                                message = if (ru) "Публикация не найдена" else "Article not found",
                            )
                        }
                    } else {
                        val parsed = remember(post.id, post.summary, post.body, post.tag) {
                            parsePostContent(post)
                        }
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(scrollState)
                                .navigationBarsPadding(),
                        ) {
                            // Optional `16:9` hero cover image (`catalog_image_item.xml`)
                            parsed.imageUrls.firstOrNull()?.let { heroUrl ->
                                MssFeedAttachedImage(
                                    imageUrl = heroUrl,
                                    fullBleed = true,
                                    onClick = { zoomedImageUrl = heroUrl },
                                )
                            }

                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 16.dp),
                            ) {
                                // Author header (`feed_post.xml`: 48dp circle + Organizer label + date & read time)
                                MssFeedAuthorHeader(
                                    ru = ru,
                                    authorName = if (ru) "Пресс-служба Сириус.Биотех" else "Sirius.Biotech Press Office",
                                    dateLabel = listOf(
                                        post.date,
                                        if (ru) "${post.readingMinutes} мин чтения" else "${post.readingMinutes} min read",
                                    ).filter { it.isNotBlank() }.joinToString(" · "),
                                )

                                // Category badge (`Widget.Eventicious.Badge`: `8dp` radius, `PrimaryContainer`)
                                if (post.category.isNotBlank()) {
                                    Spacer(Modifier.height(14.dp))
                                    Box(
                                        modifier = Modifier
                                            .clip(MssShapes.Badge)
                                            .background(SiriusColors.PrimaryContainer)
                                            .padding(horizontal = 8.dp, vertical = 5.dp),
                                    ) {
                                        WireText(
                                            text = post.category,
                                            size = 12.sp,
                                            lineHeight = 14.sp,
                                            weight = FontWeight.Medium,
                                            color = SiriusColors.Accent,
                                            letterSpacing = 0.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }

                                // Headline (`MssTypography.TitleLargeEmphasized`: `20sp/26sp Medium`, `0sp`)
                                Spacer(Modifier.height(12.dp))
                                WireText(
                                    text = post.title,
                                    size = 20.sp,
                                    lineHeight = 26.sp,
                                    weight = FontWeight.Medium,
                                    color = SiriusColors.Ink,
                                    letterSpacing = 0.sp,
                                )

                                Spacer(Modifier.height(16.dp))
                                MssDivider()

                                // Lead summary (`16sp/24sp Medium`)
                                if (post.summary.isNotBlank()) {
                                    WireText(
                                        text = parsed.leadText,
                                        size = 16.sp,
                                        lineHeight = 24.sp,
                                        weight = FontWeight.Medium,
                                        color = SiriusColors.Ink,
                                        letterSpacing = 0.sp,
                                        modifier = Modifier.padding(top = 16.dp),
                                    )
                                }

                                // Body paragraphs (`15sp/23sp Normal`)
                                val detailParagraphs = if (post.summary.isNotBlank()) {
                                    parsed.extraParagraphs
                                } else {
                                    parsed.allBodyParagraphs
                                }
                                detailParagraphs.forEach { paragraph ->
                                    WireText(
                                        text = paragraph,
                                        size = 15.sp,
                                        lineHeight = 23.sp,
                                        weight = FontWeight.Normal,
                                        color = SiriusColors.Ink,
                                        letterSpacing = 0.sp,
                                        modifier = Modifier.padding(top = 12.dp),
                                    )
                                }

                                // Additional inline images (`16:9`, `8dp` corners) -> `MssZoomableImageOverlay`
                                parsed.imageUrls.drop(1).forEach { imageUrl ->
                                    MssFeedAttachedImage(
                                        imageUrl = imageUrl,
                                        fullBleed = false,
                                        onClick = { zoomedImageUrl = imageUrl },
                                        modifier = Modifier.padding(top = 12.dp),
                                    )
                                }

                                // Optional OpenGraph link preview (`feed_post.xml` 2dp vertical accent bar)
                                if (!parsed.linkUrl.isNullOrBlank() && !parsed.linkHost.isNullOrBlank()) {
                                    MssFeedLinkPreview(
                                        host = parsed.linkHost,
                                        url = parsed.linkUrl,
                                        onClick = { sharePost(post) },
                                        modifier = Modifier.padding(top = 14.dp),
                                    )
                                }

                                // Hashtags
                                if (parsed.tags.isNotEmpty()) {
                                    FlowRow(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(top = 16.dp),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        parsed.tags.forEach { tag ->
                                            WireText(
                                                text = "#${tag.replace(" ", "")}",
                                                size = 13.sp,
                                                lineHeight = 18.sp,
                                                weight = FontWeight.Medium,
                                                color = SiriusColors.Accent,
                                                letterSpacing = 0.sp,
                                            )
                                        }
                                    }
                                }

                                Spacer(Modifier.height(16.dp))
                                MssDivider()

                                // Footer bar: Like toggle + MSS `52dp` primary Share CTA (`Widget.Eventicious.Button`)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 10.dp, bottom = 14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    MssFeedLikeButton(
                                        liked = liked,
                                        count = if (liked) 1 else 0,
                                        onClick = { liked = !liked },
                                        modifier = Modifier.offset(x = (-8).dp),
                                    )
                                    Spacer(Modifier.weight(1f))
                                    WireText(
                                        text = if (ru) "Поделиться" else "Share",
                                        size = 14.sp,
                                        lineHeight = 20.sp,
                                        weight = FontWeight.Medium,
                                        color = SiriusColors.Accent,
                                        letterSpacing = 0.sp,
                                        modifier = Modifier
                                            .clip(MssShapes.Badge)
                                            .mssMenuViewPress()
                                            .clickable { sharePost(post) }
                                            .padding(horizontal = 8.dp, vertical = 6.dp),
                                    )
                                }

                                SiriusButton(
                                    text = if (ru) "Поделиться публикацией" else "Share article",
                                    onClick = { sharePost(post) },
                                )
                                Spacer(Modifier.height(8.dp))
                            }
                        }
                    }

                    // Exact `toolbar_shadow_animator.xml` 17dp elevation shadow on scroll
                    MssScrollElevationShadow(
                        scrolled = isScrolled,
                        modifier = Modifier.align(Alignment.TopCenter),
                    )
                }
            }
        }

        // Exact MSS fullscreen pinch-to-zoom & double-tap image viewer (`image_viewer.xml`)
        MssZoomableImageOverlay(
            imageUrl = zoomedImageUrl,
            onDismiss = { zoomedImageUrl = null },
        )
    }
}

// ---------------------------------------------------------------------------
// Notifications Screen (`feed.xml` `ContentCard` + `feed_theme_item.xml` rows)
// ---------------------------------------------------------------------------

@Composable
fun NotificationsScreen(state: AppState) {
    val ru = state.lang != "en"
    val items = state.notifications
    val today = items.filter { it.isToday }
    val earlier = items.filterNot { it.isToday }
    val scrollState = rememberScrollState()
    val isScrolled by remember { derivedStateOf { scrollState.value > 0 } }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SiriusColors.Background),
    ) {
        // Exact MSS TopBar with authentic ← Back button + borderless "Прочитать все" action
        MssTopBar(
            title = if (ru) "Уведомления" else "Notifications",
            onBack = { state.handleBack() },
            scrolled = false,
            backgroundColor = SiriusColors.Background,
            actions = {
                if (items.any { it.unread }) {
                    WireText(
                        text = if (ru) "Прочитать все" else "Read all",
                        size = 14.sp,
                        lineHeight = 20.sp,
                        weight = FontWeight.Medium,
                        color = SiriusColors.Accent,
                        letterSpacing = 0.sp,
                        modifier = Modifier
                            .clip(MssShapes.Badge)
                            .mssMenuViewPress()
                            .clickable { state.markAllNotificationsRead() }
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            },
        )

        if (state.isOffline) {
            OfflineBanner(
                lastSyncAt = state.lastSyncAt,
                onRetry = { state.refreshAll() },
            )
        }

        // Signature MSS `Widget.Eventicious.ContentCard`
        MssFeedContentCard(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                SwipeRefreshBox(
                    refreshing = state.refreshing,
                    onRefresh = { state.refreshAll() },
                    modifier = Modifier.fillMaxSize(),
                ) {
                    when {
                        state.refreshing && items.isEmpty() -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .verticalScroll(rememberScrollState())
                                    .navigationBarsPadding(),
                            ) {
                                MssEventsLoadingSkeleton(count = 4)
                            }
                        }

                        items.isEmpty() -> {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .verticalScroll(rememberScrollState())
                                    .navigationBarsPadding(),
                                contentAlignment = Alignment.Center,
                            ) {
                                // Single crisp MSS sentence (`empty_layout.xml`)
                                MssEmptyState(
                                    message = if (ru) "Уведомлений пока нет" else "No notifications yet",
                                )
                            }
                        }

                        else -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .verticalScroll(scrollState)
                                    .navigationBarsPadding(),
                            ) {
                                if (today.isNotEmpty()) {
                                    MssNotificationSectionHeader(if (ru) "Сегодня" else "Today")
                                    today.forEachIndexed { idx, notification ->
                                        key(notification.id) {
                                            SwipeDeleteNotificationRow(
                                                item = notification,
                                                onDismiss = { state.dismissNotification(notification) },
                                                onClick = { state.openNotification(notification) },
                                            )
                                            if (idx < today.lastIndex) {
                                                MssDivider(startIndent = 72.dp)
                                            }
                                        }
                                    }
                                }

                                if (earlier.isNotEmpty()) {
                                    MssNotificationSectionHeader(if (ru) "Ранее" else "Earlier")
                                    earlier.forEachIndexed { idx, notification ->
                                        key(notification.id) {
                                            SwipeDeleteNotificationRow(
                                                item = notification,
                                                onDismiss = { state.dismissNotification(notification) },
                                                onClick = { state.openNotification(notification) },
                                            )
                                            if (idx < earlier.lastIndex) {
                                                MssDivider(startIndent = 72.dp)
                                            }
                                        }
                                    }
                                }
                                Spacer(Modifier.height(24.dp))
                            }
                        }
                    }
                }

                // Exact `toolbar_shadow_animator.xml` 17dp drop shadow on scroll
                MssScrollElevationShadow(
                    scrolled = isScrolled,
                    modifier = Modifier.align(Alignment.TopCenter),
                )
            }
        }
    }
}

@Composable
private fun MssNotificationSectionHeader(title: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = AppSpacing.stickyHeaderHeight)
            .background(SiriusColors.SurfaceContainerHigh)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        WireText(
            text = title,
            size = 13.sp,
            lineHeight = 17.sp,
            weight = FontWeight.Medium,
            color = SiriusColors.Muted,
            letterSpacing = 0.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SwipeDeleteNotificationRow(
    item: AppNotification,
    onDismiss: () -> Unit,
    onClick: () -> Unit,
) {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    var offsetX by remember(item.id) { mutableFloatStateOf(0f) }
    var deleting by remember(item.id) { mutableStateOf(false) }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .clipToBounds(),
    ) {
        val revealWidth = with(density) { 76.dp.toPx() }
        val rowWidth = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        val progress = (-offsetX / revealWidth).coerceIn(0f, 1f)

        Box(
            modifier = Modifier
                .matchParentSize()
                .background(SiriusColors.DangerBg),
            contentAlignment = Alignment.CenterEnd,
        ) {
            if (!deleting) {
                Box(
                    modifier = Modifier.width(76.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = WireIcons.Trash,
                        contentDescription = "Удалить уведомление",
                        tint = SiriusColors.Danger,
                        modifier = Modifier
                            .size(22.dp)
                            .alpha((progress * 1.4f).coerceIn(0f, 1f)),
                    )
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .offset { IntOffset(offsetX.roundToInt(), 0) }
                .pointerInput(item.id, rowWidth, revealWidth) {
                    detectHorizontalDragGestures(
                        onHorizontalDrag = { change, dragAmount ->
                            if (deleting) return@detectHorizontalDragGestures
                            change.consume()
                            offsetX = (offsetX + dragAmount).coerceIn(-revealWidth, 0f)
                        },
                        onDragEnd = {
                            if (deleting) return@detectHorizontalDragGestures
                            scope.launch {
                                if (offsetX <= -revealWidth * 0.35f) {
                                    deleting = true
                                    val start = offsetX
                                    val duration = (180f * (rowWidth - start) / rowWidth)
                                        .toInt()
                                        .coerceIn(140, 220)
                                    animate(
                                        initialValue = start,
                                        targetValue = -rowWidth,
                                        animationSpec = tween(duration, easing = MssMotion.FastOutExtraSlowIn),
                                    ) { value, _ -> offsetX = value }
                                    onDismiss()
                                } else {
                                    animate(
                                        initialValue = offsetX,
                                        targetValue = 0f,
                                        animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
                                    ) { value, _ -> offsetX = value }
                                }
                            }
                        },
                        onDragCancel = {
                            if (!deleting) {
                                scope.launch {
                                    animate(
                                        initialValue = offsetX,
                                        targetValue = 0f,
                                        animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
                                    ) { value, _ -> offsetX = value }
                                }
                            }
                        },
                    )
                },
        ) {
            MssNotificationRow(item = item, onClick = onClick)
        }
    }
}

/**
 * Exact `feed_theme_item.xml` row proportions for notifications:
 * `48dp` circular leading icon, `15sp/20sp Medium` title, `13sp/17sp` subtitle,
 * trailing timestamp + `8dp` `@color/azure` (`#0F94F3`) unread indicator dot.
 */
@Composable
private fun MssNotificationRow(
    item: AppNotification,
    onClick: () -> Unit,
) {
    val icon = when (item.kind) {
        AppNotificationKind.Meeting -> WireIcons.Meeting
        AppNotificationKind.Chat -> WireIcons.Message
        AppNotificationKind.Program -> WireIcons.Calendar
        AppNotificationKind.News -> WireIcons.News
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(SiriusColors.Surface)
            .mssMenuViewPress()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(SiriusColors.AvatarPlaceholderBg),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = SiriusColors.Accent,
                modifier = Modifier.size(20.dp),
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            WireText(
                text = item.title,
                size = 15.sp,
                lineHeight = 20.sp,
                weight = FontWeight.Medium,
                color = SiriusColors.Ink,
                letterSpacing = 0.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (item.body.isNotBlank()) {
                WireText(
                    text = item.body,
                    size = 13.sp,
                    lineHeight = 17.sp,
                    weight = FontWeight.Normal,
                    color = SiriusColors.Muted,
                    letterSpacing = 0.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(horizontalAlignment = Alignment.End) {
            WireText(
                text = item.timeLabel,
                size = 12.sp,
                lineHeight = 16.sp,
                weight = FontWeight.Normal,
                color = SiriusColors.Muted,
                letterSpacing = 0.sp,
                maxLines = 1,
                softWrap = false,
            )
            if (item.unread) {
                Spacer(Modifier.height(6.dp))
                // Exact `feed_theme_item.xml` `#unreadIndicator`: `8×8dp` circle tinted `@color/azure` (`#0F94F3`)
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(SiriusColors.Azure),
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Authentic MSS Feed Building Blocks (`feed.xml`, `feed_post.xml`, `feed_posts_tab.xml`)
// ---------------------------------------------------------------------------

/**
 * Exact `Widget.Eventicious.ContentCard` floating top-rounded white sheet (`feed.xml`, `feed_theme.xml`):
 * `marginStart/End = 10dp`, `marginTop = 1dp`, top corners `6dp`, `1dp` elevation, flush bottom edge.
 */
@Composable
private fun MssFeedContentCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = MssShapes.ContentCardTop
    Column(
        modifier = modifier
            .padding(start = AppSpacing.contentCardMarginH, end = AppSpacing.contentCardMarginH, top = 1.dp)
            .then(if (!SiriusColors.isDark) Modifier.shadow(MssElevation.ContentCard, shape) else Modifier)
            .clip(shape)
            .background(SiriusColors.Surface)
            .then(
                if (SiriusColors.isDark) {
                    Modifier.border(1.dp, SiriusColors.OutlineVariant, shape)
                } else {
                    Modifier
                },
            ),
        content = content,
    )
}

/**
 * Exact `feed_post.xml` author header:
 * `48dp` circle avatar (`Widget.Eventicious.Message.Author.Image`),
 * `16dp` start margin, `attendeeName` (`14sp/22sp Medium`), `organizerLabel` (`12sp/17sp Medium` event accent),
 * and `date` (`12sp/17sp` `colorOnSurfaceVariant`, `2dp` top margin).
 */
@Composable
private fun MssFeedAuthorHeader(
    ru: Boolean,
    dateLabel: String,
    modifier: Modifier = Modifier,
    authorName: String = if (ru) "Сириус.Биотех" else "Sirius.Biotech",
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(SiriusColors.AvatarPlaceholderBg)
                .border(1.dp, SiriusColors.OutlineVariant, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            WireText(
                text = "СБ",
                size = 15.sp,
                lineHeight = 18.sp,
                weight = FontWeight.Medium,
                color = SiriusColors.AvatarPlaceholderInk,
                letterSpacing = 0.sp,
                maxLines = 1,
                softWrap = false,
            )
        }
        Spacer(Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                WireText(
                    text = authorName,
                    size = 14.sp,
                    lineHeight = 22.sp,
                    weight = FontWeight.Medium,
                    color = SiriusColors.Ink,
                    letterSpacing = 0.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Spacer(Modifier.width(6.dp))
                // Exact `Widget.Eventicious.Message.Author.Organizer` (`@string/chat_organizer`)
                WireText(
                    text = if (ru) "Организатор" else "Organizer",
                    size = 12.sp,
                    lineHeight = 17.sp,
                    weight = FontWeight.Medium,
                    color = SiriusColors.Accent,
                    letterSpacing = 0.sp,
                    maxLines = 1,
                    softWrap = false,
                )
            }
            if (dateLabel.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                WireText(
                    text = dateLabel,
                    size = 12.sp,
                    lineHeight = 17.sp,
                    weight = FontWeight.Normal,
                    color = SiriusColors.Muted,
                    letterSpacing = 0.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * Exact `feed_post.xml` `#attachedImage` (`16:9`, `8dp` corners, `colorSurfaceVariant` placeholder,
 * `300ms` bitmap fade-in, `icon_fullscreen_background_48` `#40000000` fullscreen button cue).
 * Tapping launches `MssZoomableImageOverlay`.
 */
@Composable
private fun MssFeedAttachedImage(
    imageUrl: String,
    fullBleed: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bitmap = rememberRemoteBitmap(imageUrl)
    val imageAlpha by animateFloatAsState(
        targetValue = if (bitmap != null) 1f else 0f,
        animationSpec = tween(MssMotion.ImageFadeMs, easing = MssMotion.Standard),
        label = "MssFeedAttachedImageAlpha",
    )
    val shape = if (fullBleed) RoundedCornerShape(0.dp) else RoundedCornerShape(MssRadii.Badge)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
            .clip(shape)
            .background(SiriusColors.OutlineVariant)
            .mssMenuViewPress()
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = imageAlpha },
            )
            // Exact `icon_fullscreen_background_48` (`32×32dp` `#40000000` `6dp`-radius badge + `16dp` icon)
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(8.dp)
                    .size(32.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color(0x40000000)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = WireIcons.FullscreenSmall,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

/**
 * Exact `feed_post.xml` OpenGraph link preview block:
 * `2dp` vertical event-colored indicator bar + `8dp` gap + provider host (`14sp/18sp Medium` muted)
 * + title/URL (`14sp/18sp Medium` `colorOnSurface`).
 */
@Composable
private fun MssFeedLinkPreview(
    host: String,
    url: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .clip(RoundedCornerShape(4.dp))
            .mssMenuViewPress()
            .clickable(onClick = onClick),
    ) {
        Box(
            modifier = Modifier
                .width(2.dp)
                .fillMaxHeight()
                .background(SiriusColors.Accent),
        )
        Spacer(Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            WireText(
                text = host,
                size = 14.sp,
                lineHeight = 18.sp,
                weight = FontWeight.Medium,
                color = SiriusColors.Muted,
                letterSpacing = 0.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            WireText(
                text = url,
                size = 13.sp,
                lineHeight = 17.sp,
                weight = FontWeight.Normal,
                color = SiriusColors.Ink,
                letterSpacing = 0.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * Exact `feed_post.xml` `#likeButton` (`Widget.Eventicious.Message.Like.Button`):
 * `icon_like_16` (`16dp`), `4dp` drawablePadding when count > 0, `13sp/13sp Medium`,
 * active tint `colorPrimary` (`#356AFF`), inactive tint `colorOnSurfaceVariant` (`#8F9DAD`),
 * expanded `+8dp` touch target (`minHeight = 36dp`), and crisp pop feedback on activation.
 */
@Composable
private fun MssFeedLikeButton(
    liked: Boolean,
    count: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tint by animateColorAsState(
        targetValue = if (liked) SiriusColors.Accent else SiriusColors.Muted,
        animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
        label = "MssFeedLikeTint",
    )
    val scaleAnim = remember { Animatable(1f) }
    var initialized by remember { mutableStateOf(false) }

    LaunchedEffect(liked) {
        if (!initialized) {
            initialized = true
            return@LaunchedEffect
        }
        if (liked) {
            scaleAnim.animateTo(
                targetValue = 1f,
                animationSpec = keyframes {
                    durationMillis = MssMotion.FavoritePopMs
                    0.82f at 45 using MssMotion.Accelerate
                    1.22f at 135 using MssMotion.Decelerate
                    0.96f at 205 using MssMotion.Standard
                    1.0f at MssMotion.FavoritePopMs
                },
            )
        } else {
            scaleAnim.animateTo(
                targetValue = 1f,
                animationSpec = keyframes {
                    durationMillis = 150
                    0.88f at 60 using MssMotion.Standard
                    1.0f at 150 using MssMotion.Standard
                },
            )
        }
    }

    Row(
        modifier = modifier
            .defaultMinSize(minWidth = 36.dp, minHeight = 36.dp)
            .clip(MssShapes.Badge)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = WireIcons.Like,
            contentDescription = null,
            tint = tint,
            modifier = Modifier
                .size(16.dp)
                .graphicsLayer {
                    scaleX = scaleAnim.value
                    scaleY = scaleAnim.value
                },
        )
        if (count > 0) {
            Spacer(Modifier.width(4.dp))
            WireText(
                text = count.toString(),
                size = 13.sp,
                lineHeight = 13.sp,
                weight = FontWeight.Medium,
                color = tint,
                letterSpacing = 0.sp,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

/**
 * Exact `feed_posts_tab.xml` `#scrollUpButton`:
 * Pill (`CircleShape`), `colorSurface` fill, `1dp` `colorOutlineVariant` stroke, `12dp` `icon_up_16`,
 * `13sp` `colorOnSurfaceVariant` label (`feeds_to_the_top`: "Наверх" / "To the top").
 */
@Composable
private fun MssFeedScrollUpButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .shadow(2.dp, CircleShape)
            .clip(CircleShape)
            .background(SiriusColors.Surface)
            .border(1.dp, SiriusColors.OutlineVariant, CircleShape)
            .mssMenuViewPress()
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            imageVector = MssFeedScrollUpVector,
            contentDescription = null,
            tint = SiriusColors.Muted,
            modifier = Modifier.size(12.dp),
        )
        WireText(
            text = label,
            size = 13.sp,
            lineHeight = 16.sp,
            weight = FontWeight.Medium,
            color = SiriusColors.Muted,
            letterSpacing = 0.sp,
            maxLines = 1,
            softWrap = false,
        )
    }
}
