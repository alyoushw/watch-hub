package com.alyoushw.watchhub.ui

import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.alyoushw.watchhub.data.*
import com.alyoushw.watchhub.player.PlayerActivity
import com.alyoushw.watchhub.player.QueueItem
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable data class SourceSeason(val number: Int, val episodes: Int, val year: Int? = null)
@Serializable data class SourceLookup(
    val query: SourceQuery, val title: String, val overview: String = "", val overviewIsEnglish: Boolean = false,
    val poster: String? = null, val backdrop: String? = null, val seasons: List<SourceSeason> = emptyList(),
    val providerId: String? = null,
)
private val sourceNavigationJson = Json { ignoreUnknownKeys = true }
fun SourceLookup.route(): String = "watch-sources/" + Uri.encode(sourceNavigationJson.encodeToString(SourceLookup.serializer(), this))
fun decodeSourceLookup(value: String): SourceLookup = sourceNavigationJson.decodeFromString(SourceLookup.serializer(), value)
fun DetailInfo.sourceLookup(): SourceLookup {
    val season = seasonDetails.firstOrNull { it.number > 0 }?.number ?: seasonDetails.firstOrNull()?.number ?: 1
    return SourceLookup(SourceQuery(type, id, originalTitle.ifBlank { searchTitle }, year?.toIntOrNull() ?: 0,
        season.takeIf { type == MediaType.TV }, 1.takeIf { type == MediaType.TV }, imdbId, searchTitle,
        country = countries.firstOrNull(), language = originalLanguage, arabicTitle = title.takeIf { t -> t.any { it in '\u0600'..'\u06FF' } }), title, overview, overviewIsEnglish,
        posterPath?.let { "https://image.tmdb.org/t/p/w500$it" }, backdropPath?.let { "https://image.tmdb.org/t/p/w1280$it" },
        seasonDetails.map { SourceSeason(it.number, it.episodes, it.year?.toIntOrNull()) })
}

@Composable
fun SourceWatchButton(lookup: SourceLookup, onOpen: (SourceLookup) -> Unit, modifier: Modifier = Modifier, label: String) {
    Button(onClick = { onOpen(lookup) },
        colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Color(0xFF1C1206)),
        modifier = modifier.height(44.dp).focusFrame()) {
        Icon(Icons.Filled.PlayArrow, contentDescription = null)
        Spacer(Modifier.width(6.dp))
        Text(label, fontWeight = FontWeight.Bold)
    }
}

/** Same episode-card/seasons/dialog flow as Animeify; uses the existing player. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SourceWatchScreen(
    lookup: SourceLookup, onBack: () -> Unit,
    sources: WatchSources? = null,
    onPlay: ((WatchSourceRef) -> Unit)? = null,
) {
    if (lookup.providerId == "4u") { FourUScreen(lookup, onBack); return }
    if (lookup.providerId == "fasel" && lookup.query.type != MediaType.TV) {
        // FaselHD: the player finds the film on the site itself and plays it.
        val ctx = LocalContext.current
        LaunchedEffect(Unit) {
            val ref = WatchSourceRef("fasel", lookup.query.tmdbId.toString(), lookup.query, "fasel", "فاصل HD")
            PlayerActivity.start(ctx, listOf(QueueItem(emptyList(), sourceEntry(lookup, ref))), 0)
            onBack()
        }
        return
    }
    val tuktuk = lookup.providerId == "tuktuk"
    if (tuktuk && lookup.query.type != MediaType.TV) {
        // TukTuk sits behind Cloudflare: a hidden in-app browser finds the film's servers.
        androidx.activity.compose.BackHandler(onBack = onBack)
        TukTukFinderScreen(lookup, TUKTUK_HOME, onBack = onBack)
        return
    }
    // A TukTuk series shows its seasons and episodes first; the chosen episode is then looked up.
    var tukEpisode by remember { mutableStateOf<com.alyoushw.watchhub.data.SourceQuery?>(null) }
    val container = appContainer()
    val context = LocalContext.current
    val website = when (lookup.providerId) { "moviz-time" -> "Moviz Time"; "topcinema" -> "TopCinema"; "egybest" -> "EgyBest"; "lodynet" -> "لودي نت"; "tuktuk" -> "TukTuk"; "fasel" -> "فاصل HD"; else -> null }
    val repository = sources ?: when (lookup.providerId) {
        "moviz-time" -> container.movizTimeSources
        "topcinema" -> container.topCinemaSources
        "egybest" -> container.egyBestSources
        "lodynet" -> container.lodyNetSources
        else -> container.watchSources
    }
    val catalogue by container.settings.sourceCatalogue.collectAsStateWithLifecycle()
    val indexed by container.settings.torrentIndexEnabled.collectAsStateWithLifecycle()
    val history by container.history.entries.collectAsStateWithLifecycle()
    var season by rememberSaveable(lookup.query.tmdbId) { mutableIntStateOf(lookup.query.season ?: 1) }
    var number by rememberSaveable(lookup.query.tmdbId, season) { mutableIntStateOf(1) }
    var chooseSource by rememberSaveable { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    val series = lookup.query.type == MediaType.TV
    val canChooseParts = series && website != null && sources == null
    var parts by remember(lookup.query.tmdbId) { mutableStateOf<EpisodeParts?>(null) }
    var useParts by rememberSaveable(lookup.query.tmdbId, lookup.providerId) { mutableStateOf(true) }
    var orderLoading by remember(lookup.query.tmdbId) { mutableStateOf(canChooseParts) }
    var orderError by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(lookup.query.tmdbId, canChooseParts, retry) {
        if (!canChooseParts) return@LaunchedEffect
        orderLoading = true
        orderError = null
        try {
            parts = container.api.episodeParts(lookup.query.tmdbId, lookup.seasons.map { SeasonInfo(it.number, it.episodes) })
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (_: Exception) { orderError = "تعذّر التحقق من ترقيم الأجزاء؛ يُعرض ترقيم المواسم المعتاد. أعد البحث للمحاولة." }
        finally { orderLoading = false }
    }
    val partOrder = useParts && parts != null && !orderLoading && orderError == null
    val availableSeasons = if (partOrder) parts!!.parts.map { SourceSeason(it.number, it.episodes, it.year) } else lookup.seasons
    val seasonLabel = if (partOrder) "الجزء" else "الموسم"
    val query = lookup.query.copy(season = season.takeIf { series }, episode = number.takeIf { series },
        seasonYear = availableSeasons.firstOrNull { it.number == season }?.year.takeIf { series })
    var loading by remember(query, catalogue, indexed, retry) { mutableStateOf(query.valid && !tuktuk) }
    var result by remember(query, catalogue, indexed, retry) { mutableStateOf<SourceSearch?>(null) }
    var openedLink by remember(query) { mutableStateOf<SourceWebLink?>(null) }
    LaunchedEffect(query, catalogue, indexed, retry, orderLoading, partOrder) {
        result = null
        if (!query.valid || tuktuk || orderLoading) { loading = false; return@LaunchedEffect }
        loading = true
        try { result = repository.search(query) }
        finally { loading = false }
    }
    openedLink?.let { link ->
        androidx.activity.compose.BackHandler { openedLink = null }
        KoraScreen(onBack = { openedLink = null }, homeUrl = link.url, pageTitle = link.label)
        return
    }
    tukEpisode?.let { q ->
        androidx.activity.compose.BackHandler { tukEpisode = null }
        TukTukFinderScreen(lookup.copy(query = q), TUKTUK_HOME) { tukEpisode = null }
        return
    }
    Scaffold(contentWindowInsets = WindowInsets(0), topBar = {
        TopAppBar(title = { Text(lookup.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            navigationIcon = { IconButton(onClick = onBack, modifier = Modifier.focusFrame()) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع")
            } }, actions = { TextButton(onClick = { retry++ }, modifier = Modifier.focusFrame()) { Text("إعادة البحث") } })
    }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding).readableWidth(1200.dp).testTag("source-episodes"),
            contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item(key = "story") {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    lookup.poster?.let { AsyncImage(model = it, contentDescription = lookup.title, contentScale = ContentScale.Crop,
                        modifier = Modifier.width(110.dp).height(165.dp).clip(RoundedCornerShape(8.dp))) }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (lookup.overview.isNotBlank()) TranslatedText(lookup.overview, isEnglish = lookup.overviewIsEnglish,
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text((if (series) "$seasonLabel $season" else "فيلم") + (website?.let { " · $it" } ?: " · تورنت"), color = Gold, style = MaterialTheme.typography.labelMedium)
                        Text(if (lookup.providerId == "egybest") "تظهر روابط المشاهدة والتحميل كما يعلنها الموقع. الروابط المتوافقة تُشغّل بالمشغّل الرئيسي، والبقية تفتح بمشغّل الموقع داخل التطبيق."
                            else if (website != null) "اختر الفيلم أو الحلقة لعرض سيرفرات $website المتوافقة. تُجلب روابط التشغيل من الموقع عند كل مشاهدة."
                            else "يبدأ التشغيل بعد تجهيز الأجزاء الأولى ويستمر التنزيل أثناء المشاهدة. سرعة البداية تعتمد على الأقران والاتصال.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if (orderLoading) item(key = "episode-order-loading") {
                Text("جاري التحقق من ترقيم المواسم والأجزاء…", color = Gold)
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            orderError?.let { message -> item(key = "episode-order-error") { Text(message, style = MaterialTheme.typography.bodySmall) } }
            if (parts != null && !orderLoading && orderError == null) item(key = "episode-order") {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("ترقيم الحلقات", style = MaterialTheme.typography.titleSmall)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item { FilterChip(selected = partOrder, onClick = { useParts = true; season = 1; number = 1; chooseSource = false },
                            label = { Text("الأجزاء · ${parts!!.parts.size}") }, modifier = Modifier.focusFrame()) }
                        item { FilterChip(selected = !partOrder, onClick = { useParts = false; season = 1; number = 1; chooseSource = false },
                            label = { Text("المواسم · ${lookup.seasons.size}") }, modifier = Modifier.focusFrame()) }
                    }
                    Text("قد يجمع الموسم أكثر من جزء. اختر الترقيم الموافق لمصدر المشاهدة. بيانات الترتيبين من TMDB.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (series && !orderLoading && availableSeasons.isNotEmpty()) item(key = "seasons") {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(availableSeasons, key = { it.number }) { item ->
                        FilterChip(selected = season == item.number, onClick = { season = item.number; number = 1; chooseSource = false },
                            label = { Text("$seasonLabel ${item.number}") }, modifier = Modifier.focusFrame())
                    }
                }
            }
            if (loading) item(key = "loading") { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            if (!query.valid) item { Text("بيانات مطابقة العمل غير مكتملة.") }
            val count = if (orderLoading) 0 else if (series) availableSeasons.firstOrNull { it.number == season }?.episodes ?: 1 else 1
            if (count == 0 && !orderLoading) item { Text("لم تتوفر حلقات هذا $seasonLabel بعد.") }
            items(count.coerceIn(0, 2000), key = { "episode-$season-$it" }) { index ->
                val episode = index + 1
                val episodeQuery = query.copy(episode = episode.takeIf { series })
                val key = sourceKey(episodeQuery)
                val watched = history.firstOrNull { it.key == key }
                EpisodePlaybackRow(label = if (series) "الحلقة $episode" else "الفيلم",
                    title = if (series) "${lookup.title} S${season.toString().padStart(2, '0')} E${episode.toString().padStart(2, '0')}" else lookup.title,
                    image = null, watched = watched, current = watched != null && !watched.finished,
                    onLongClick = { number = episode; if (tuktuk) tukEpisode = episodeQuery else chooseSource = true },
                    onClick = { number = episode; if (tuktuk) tukEpisode = episodeQuery else chooseSource = true })
            }
        }
    }
    if (chooseSource) AlertDialog(onDismissRequest = { chooseSource = false },
        title = { Text((if (series) "الحلقة $number" else "الفيلم") + " · اختر المصدر والجودة") },
        text = {
            Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (loading) CircularProgressIndicator()
                result?.sources?.forEach { source ->
                    source.variants.forEach { variant ->
                        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Button(onClick = {
                            val ref = WatchSourceRef(source.providerId, source.id, query, variant.id, source.providerName)
                            if (onPlay != null) onPlay(ref)
                            else PlayerActivity.start(context, listOf(QueueItem(emptyList(), sourceEntry(lookup, ref))), 0)
                            chooseSource = false
                        }, modifier = Modifier.weight(1f).focusFrame()) {
                            Text(source.providerName + " · " + sourceQualityLabel(variant.label))
                        }
                        // ⬇: saves this source's file (a direct video file only; a stream in pieces or a torrent cannot be saved).
                        OutlinedButton(onClick = {
                            val ref = WatchSourceRef(source.providerId, source.id, query, variant.id, source.providerName)
                            val e = sourceEntry(lookup, ref)
                            val ok = variant.transport in setOf(com.alyoushw.watchhub.data.SourceTransport.MP4, com.alyoushw.watchhub.data.SourceTransport.MKV) &&
                                variant.httpHeaders.isEmpty() && variant.url.startsWith("http")
                            val msg = when {
                                container.downloads.has(e.key) -> "موجود في التحميلات"
                                ok -> { container.downloads.start(e, variant.url); "بدأ التحميل، تلقاه في التحميلات" }
                                else -> "هذا المصدر ما يدعم التحميل، جرّب مصدر ثاني"
                            }
                            android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_SHORT).show()
                        }, modifier = Modifier.focusFrame()) { Text("⬇") }
                        }
                        Text(variant.label, style = MaterialTheme.typography.bodySmall)
                        Text(source.attribution, style = MaterialTheme.typography.labelSmall)
                    }
                    if (source.webLinks.isNotEmpty()) {
                        if (source.variants.isEmpty()) Text("العمل موجود في الموقع، ولم يتوفر رابط فيديو متوافق مع المشغّل الرئيسي. يمكنك تجربة روابط الموقع أدناه.")
                        else Text("روابط الموقع الأصلية · قد تتطلب تفاعلاً أو تكون غير متاحة")
                        source.webLinks.forEach { link ->
                            OutlinedButton(onClick = { openedLink = link; chooseSource = false },
                                modifier = Modifier.fillMaxWidth().focusFrame()) {
                                Text((if (link.download) "صفحة تحميل · " else "مشغّل الموقع · ") + link.label)
                            }
                        }
                    }
                }
                result?.errors?.firstOrNull()?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (!loading && result?.sources?.isEmpty() == true) Text("لا يوجد مصدر مطابق متاح حالياً لهذا العمل أو الحلقة.")
                if (!loading && (result?.sources?.isEmpty() == true || result?.errors?.isNotEmpty() == true))
                    TextButton(onClick = { retry++ }, modifier = Modifier.focusFrame()) { Text("إعادة البحث") }
            }
        }, confirmButton = { TextButton(onClick = { chooseSource = false }, modifier = Modifier.focusFrame()) { Text("إغلاق") } })
}

// The owner's link; from Saudi it may serve the site itself, elsewhere it forwards to tuktukcinemas.com.
internal const val TUKTUK_HOME = "https://zx33.tuktuk-sa.online/"

internal fun sourceQualityLabel(label: String): String = when {
    Regex("(?i)(2160|\\b4k\\b|\\buhd\\b)").containsMatchIn(label) -> "4K"
    "1080" in label -> "FHD · 1080p"
    "720" in label -> "HD · 720p"
    "480" in label -> "SD · 480p"
    "360" in label -> "SD · 360p"
    else -> label.takeIf { it.length < 32 } ?: "الجودة المتاحة"
}
internal fun sourceKey(query: SourceQuery) = "source:${query.type.path}:${query.tmdbId}:${query.season ?: 0}:${query.episode ?: 0}"
internal fun sourceEntry(lookup: SourceLookup, ref: WatchSourceRef): WatchEntry = WatchEntry(
    key = sourceKey(ref.query), kind = if (ref.query.type == MediaType.TV) WatchEntry.EPISODE else WatchEntry.MOVIE,
    itemId = ref.query.episode?.toString() ?: ref.query.tmdbId.toString(), title = lookup.title,
    subtitle = if (ref.query.type == MediaType.TV) "الموسم ${ref.query.season} · الحلقة ${ref.query.episode}" else ref.query.year.toString(),
    image = lookup.backdrop ?: lookup.poster, seriesId = ref.query.tmdbId.toString().takeIf { ref.query.type == MediaType.TV },
    accountId = "watch-sources", tmdbId = ref.query.tmdbId, sourceRef = ref,
)

@Composable
fun SourceSettingsSection() {
    val settings = appContainer().settings
    val saved by settings.sourceCatalogue.collectAsStateWithLifecycle()
    var url by remember(saved) { mutableStateOf(saved) }
    var message by remember { mutableStateOf<String?>(null) }
    SectionTitle("مصادر المشاهدة")
    Text("ابحث عن العمل ثم افتح «المشاهدة» للمواسم والحلقات واختيار المصدر. البحث في Internet Archive للأفلام تلقائي؛ الكتالوج الإضافي اختياري.", style = MaterialTheme.typography.bodySmall)
    OutlinedTextField(url, { url = it; message = null }, label = { Text("كتالوج إضافي اختياري") }, singleLine = true,
        modifier = Modifier.fillMaxWidth().tvTextField(), keyboardOptions = tvKeyboard())
    Button(onClick = { settings.setSourceCatalogue(url); message = "حُفظ الكتالوج" }, modifier = Modifier.focusFrame()) { Text("حفظ المصادر") }
    message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
}
