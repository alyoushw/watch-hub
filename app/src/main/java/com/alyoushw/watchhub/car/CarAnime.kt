package com.alyoushw.watchhub.car

import com.alyoushw.watchhub.data.AnimeEpisodeRef
import com.alyoushw.watchhub.data.AnimeifyEpisode
import com.alyoushw.watchhub.data.AnimeifyServer
import com.alyoushw.watchhub.data.AnimeifyTitle
import com.alyoushw.watchhub.data.MediaType
import com.alyoushw.watchhub.data.WatchEntry
import com.alyoushw.watchhub.data.displayName

/** Animeify in the car: the anime list (latest episodes, this season, most watched, films) and one anime's episodes. */
class CarAnimePage : CarPage {
    val tab = androidx.compose.runtime.mutableIntStateOf(0)
}
class CarAnimeTitlePage(val title: AnimeifyTitle) : CarPage

internal val AnimeTabs = listOf("آخر الحلقات", "أنمي الموسم", "الأكثر مشاهدة", "أفلام الأنمي")

private fun qualityRank(label: String): Int = label.uppercase(java.util.Locale.ROOT).let {
    when { "FHD" in it || "1080" in it -> 4; "HD" in it || "720" in it -> 3; "SD" in it || "480" in it -> 2; else -> 1 }
}

/**
 * The order the car tries an episode's servers, as the phone's «تلقائي»: HD first (FHD would stall on a phone's data in
 * a moving car), then the lower ones, then the higher ones; OK last (it stalls), only after all the others.
 */
internal fun animeServerOrder(servers: List<AnimeifyServer>): List<AnimeifyServer> {
    val ok = servers.filter { it.key == "OKLink" }
    val pool = servers.filter { it.key != "OKLink" }.sortedByDescending { qualityRank(it.label) }
    val hd = pool.indexOfFirst { qualityRank(it.label) == 3 }.takeIf { it >= 0 }
        ?: pool.indexOfFirst { qualityRank(it.label) < 3 }.takeIf { it >= 0 } ?: 0
    return pool.drop(hd) + pool.take(hd) + ok
}

/** An episode as the app's history keeps it (the same key as the phone, so «كمّل المشاهدة» is shared). */
internal fun animeEntry(t: AnimeifyTitle, ep: AnimeifyEpisode): WatchEntry {
    val r = AnimeEpisodeRef(t.id, t.malId ?: 0, t.type, t.season, ep.number, "auto",
        detailType = MediaType.ANIME.path, detailId = t.malId ?: 0)
    return WatchEntry(
        key = "animeify:${r.animeId}:${r.episode}", kind = WatchEntry.ANIME,
        itemId = r.episode, title = t.title,
        subtitle = if (r.type == "MOVIE") "فيلم" else "الموسم ${r.season} · الحلقة ${r.episode}", image = t.poster,
        seriesId = r.animeId, accountId = "animeify", animeRef = r,
    )
}

/** The name shown on a card: Arabic or English when there is one. */
internal fun AnimeifyTitle.carName(): String = displayName
