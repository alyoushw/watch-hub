package com.alyoushw.watchhub.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.coerceAtMost
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.alyoushw.watchhub.data.MediaType
import com.alyoushw.watchhub.data.SearchResult
import com.alyoushw.watchhub.data.TmdbApi
import com.alyoushw.watchhub.data.WatchItem
import com.alyoushw.watchhub.data.countryFlag
import com.alyoushw.watchhub.data.countryLabel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The chosen tab of the home bar (مباشر · مسلسلات · أفلام · أنمي). One shared requester so the side rail's
 * first item, the banner and the rows can all send the remote to exactly that tab.
 */
internal val HomeTabsFocus = androidx.compose.ui.focus.FocusRequester()

/** Tabs drawn over the hero: text with a gold underline on the selected one. */
@Composable
fun HeroTabs(
    selected: MediaType,
    onSelect: (MediaType) -> Unit,
    onRefresh: () -> Unit,
    live: Boolean = false,
    onLive: (() -> Unit)? = null,
    /** The «مباريات» tab (matches, tables, clubs). */
    matches: Boolean = false,
    onMatches: (() -> Unit)? = null,
    /** Attached to the chosen tab, so the remote's «up» from the banner or the rows lands exactly on it. */
    selectedFocus: androidx.compose.ui.focus.FocusRequester? = null,
    /**
     * TV: set when OK is pressed on a tab. Choosing a tab rebuilds the page under it, which dropped the
     * remote's focus to the side rail; the chosen tab asks for the focus back once it exists again.
     */
    restoreFocus: androidx.compose.runtime.MutableState<Boolean>? = null,
) {
    val narrow = LocalConfiguration.current.screenWidthDp < 600
    Row(
        Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = if (narrow) 12.dp else 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (!narrow) Text("Watch Hub", color = Gold, fontWeight = FontWeight.Black, fontSize = 22.sp, maxLines = 1, softWrap = false)
        // "مباشر" (the Xtream Codes live channels) comes first, before series and films.
        val entries = buildList<Pair<Any?, String>> {
            if (onLive != null) add(null to "مباشر")
            add(MediaType.TV to "مسلسلات")
            add(MediaType.MOVIE to "أفلام")
            add(MediaType.ANIME to "أنمي")
            if (onMatches != null) add("matches" to "مباريات")
        }
        // A dark glass capsule, readable over any poster; the chosen tab is filled gold.
        Box(Modifier.weight(1f)) {
            Row(
                Modifier.clip(CircleShape).background(Color(0xFF0A0908).copy(alpha = 0.6f))
                    .horizontalScroll(rememberScrollState()).padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                entries.forEach { (type, label) ->
                    val on = when (type) { null -> live; "matches" -> matches; else -> !live && !matches && type == selected }
                    if (on && restoreFocus != null && selectedFocus != null) {
                        androidx.compose.runtime.LaunchedEffect(restoreFocus.value) {
                            if (restoreFocus.value) {
                                delay(80) // the new page is built; the chosen tab exists again
                                runCatching { selectedFocus.requestFocus() }
                                restoreFocus.value = false
                            }
                        }
                    }
                    Text(
                        label,
                        color = if (on) Color(0xFF1C1206) else Color.White.copy(alpha = 0.85f),
                        fontWeight = if (on) FontWeight.Bold else FontWeight.Medium,
                        fontSize = if (narrow) 15.sp else 17.sp,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier
                            // Before the focusable (clickable) below, so it points at that element.
                            .then(if (on && selectedFocus != null) Modifier.focusRequester(selectedFocus) else Modifier)
                            .focusFrame(CircleShape)
                            .clip(CircleShape)
                            .background(if (on) Gold else Color.Transparent)
                            .clickable {
                                restoreFocus?.value = true
                                when (type) { null -> onLive?.invoke(); "matches" -> onMatches?.invoke(); else -> onSelect(type as MediaType) }
                            }
                            .padding(horizontal = if (narrow) 13.dp else 16.dp, vertical = 6.dp),
                    )
                }
            }
        }
        // Only while there are downloads (with their progress).
        DownloadsButton()
        IconButton(
            modifier = Modifier.focusFrame(CircleShape).clip(CircleShape).background(Color(0xFF0A0908).copy(alpha = 0.6f)),
            onClick = onRefresh,
        ) {
            Icon(Icons.Filled.Refresh, contentDescription = "تحديث", tint = Color.White)
        }
    }
}

/**
 * Big rotating banner of trending titles: full-width backdrop, dark gradient, large title,
 * a short story line, "شاهد الحين" and "+" (add to my list).
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun HeroCarousel(
    items: List<SearchResult>,
    header: @Composable () -> Unit,
    onOpen: (SearchResult) -> Unit,
    /** The chosen tab of the bar above: where «up» from the banner / the first row should land. */
    tabFocus: androidx.compose.ui.focus.FocusRequester? = null,
) {
    val container = appContainer()
    // «شاهد الحين» of the page on screen: where «down» from the tabs should land.
    val watchFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    val data by container.store.data.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val slides = items.filter { it.backdropPath != null || it.posterPath != null }.take(8)
    val pager = rememberPagerState { slides.size }
    val screenHeight = LocalConfiguration.current.screenHeightDp.dp
    val tv = isTv()
    val wideShort = isWideShort()
    val height = when {
        tv -> screenHeight * 0.52f
        wideShort -> screenHeight * 0.85f
        // A compact banner (about a third of the screen): the rows below stay visible, as in the approved design.
        else -> (screenHeight * 0.36f).coerceIn(220.dp, 320.dp)
    }

    // The banner never moves by itself on any version: it changes only when the user swipes or
    // taps the arrows. (Auto-advance kept reappearing on TV and the owner wants it gone for good.)
    var focused by remember { mutableStateOf(false) }

    Box(Modifier.fillMaxWidth().height(height).onFocusChanged { focused = it.hasFocus }) {
        if (slides.isNotEmpty()) {
          // The banner's buttons form one focus group, so the remote behaves predictably (the tabs
          // stay outside it): coming from the tabs (down) it lands on «شاهد الحين»; coming from the
          // rows below (up) it goes straight to the chosen tab; leaving upwards also ends on that tab.
          // Without this the TV picked whichever button was geometrically nearest (the arrows, …).
          Box(
            Modifier.fillMaxSize()
                .focusProperties {
                    enter = { dir ->
                        when {
                            dir == androidx.compose.ui.focus.FocusDirection.Down -> watchFocus
                            dir == androidx.compose.ui.focus.FocusDirection.Up && tabFocus != null -> tabFocus
                            else -> androidx.compose.ui.focus.FocusRequester.Default
                        }
                    }
                    exit = { dir ->
                        if (dir == androidx.compose.ui.focus.FocusDirection.Up && tabFocus != null) tabFocus
                        else androidx.compose.ui.focus.FocusRequester.Default
                    }
                }
                .focusGroup(),
          ) {
            // The next and previous pictures load ahead, so a slide never waits on a download.
            HorizontalPager(state = pager, beyondViewportPageCount = 1, modifier = Modifier.fillMaxSize()) { page ->
                val item = slides[page]
                Box(Modifier.fillMaxSize()) {
                    AsyncImage(
                        model = TmdbApi.image(item.backdropPath ?: item.posterPath, if (tv || wideShort) "w1280" else "w780"),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                    // Darken towards the bottom and the text side so the title stays readable.
                    Box(
                        Modifier.fillMaxSize().background(
                            Brush.verticalGradient(
                                0f to Color.Black.copy(alpha = 0.55f),
                                0.35f to Color.Transparent,
                                0.6f to Color(0xCC0E0D0B),
                                1f to MaterialTheme.colorScheme.background,
                            ),
                        ),
                    )
                    Box(
                        Modifier.fillMaxSize().background(
                            Brush.horizontalGradient(
                                0f to Color.Transparent,
                                0.55f to Color.Transparent,
                                1f to Color.Black.copy(alpha = 0.55f),
                            ),
                        ),
                    )
                    HeroText(
                        item = item,
                        compact = wideShort,
                        saved = data.watchlist.any { w -> item.type?.let { WatchItem.keyOf(it, item.id) } == w.key },
                        onWatch = { onOpen(item) },
                        onAdd = {
                            val type = item.type ?: return@HeroText
                            scope.launch {
                                container.store.upsertWatch(
                                    WatchItem(id = item.id, type = type, title = item.displayTitle, posterPath = item.posterPath),
                                )
                            }
                        },
                        modifier = Modifier.align(Alignment.BottomStart).padding(start = 20.dp, end = 20.dp, bottom = 28.dp),
                        watchFocus = if (page == pager.currentPage) watchFocus else null,
                    )
                }
            }

            // Arrows and dots.
            Row(
                Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = 30.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedIconButton(
                    modifier = Modifier.size(38.dp).focusFrame(CircleShape),
                    onClick = { scope.launch { pager.animateScrollToPage((pager.currentPage - 1 + slides.size) % slides.size) } },
                ) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "السابق", tint = Gold) }
                OutlinedIconButton(
                    modifier = Modifier.size(38.dp).focusFrame(CircleShape),
                    onClick = { scope.launch { pager.animateScrollToPage((pager.currentPage + 1) % slides.size) } },
                ) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "التالي", tint = Gold) }
            }
            Row(
                Modifier.align(Alignment.BottomCenter).padding(bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                repeat(slides.size) { i ->
                    val on = i == pager.currentPage
                    Box(
                        Modifier.height(5.dp).width(if (on) 18.dp else 5.dp).clip(CircleShape)
                            .background(if (on) Gold else Color.White.copy(alpha = 0.4f)),
                    )
                }
            }
          }
        }
        header()
    }
}

@Composable
private fun HeroText(
    item: SearchResult,
    compact: Boolean,
    saved: Boolean,
    onWatch: () -> Unit,
    onAdd: () -> Unit,
    modifier: Modifier = Modifier,
    watchFocus: androidx.compose.ui.focus.FocusRequester? = null,
) {
    Column(modifier.fillMaxWidth(if (compact) 0.55f else 0.82f), verticalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 10.dp)) {
        Text(
            "🔥 رائج",
            color = Color.White,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            modifier = Modifier
                .border(1.dp, MaterialTheme.colorScheme.tertiary, RoundedCornerShape(50))
                .padding(horizontal = 10.dp, vertical = 2.dp),
        )
        Text(
            item.displayTitle,
            color = Color.White,
            fontSize = if (compact) 24.sp else if (isTv()) 30.sp else 22.sp,
            lineHeight = if (compact) 28.sp else if (isTv()) 36.sp else 26.sp,
            fontWeight = FontWeight.ExtraBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        val meta = listOfNotNull(
            item.type?.label,
            item.country?.let { c -> countryLabel(c)?.let { "${countryFlag(c).orEmpty()} $it".trim() } },
            item.year,
            ratingLabel(item.shownRating),
        ).joinToString("  ·  ")
        Text(meta, color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.bodyMedium)
        if (!item.overview.isNullOrBlank() && (isTv() || compact)) {
            Text(
                item.overview,
                color = Color.White.copy(alpha = 0.78f),
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(
                onClick = onWatch,
                colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Color(0xFF1C1206)),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.height(48.dp)
                    .then(if (watchFocus != null) Modifier.focusRequester(watchFocus) else Modifier)
                    .focusFrame(RoundedCornerShape(12.dp)),
            ) {
                Icon(Icons.Filled.PlayArrow, contentDescription = null)
                Text("  شاهد الحين", fontWeight = FontWeight.Bold)
            }
            OutlinedIconButton(
                onClick = onAdd,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.size(48.dp).focusFrame(RoundedCornerShape(12.dp)),
            ) {
                Icon(
                    if (saved) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                    contentDescription = if (saved) "في المفضلة" else "أضفه للمفضلة",
                    tint = Color.White,
                )
            }
        }
    }
}
