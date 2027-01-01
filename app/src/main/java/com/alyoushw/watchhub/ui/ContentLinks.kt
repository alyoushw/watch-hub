package com.alyoushw.watchhub.ui

import android.net.Uri
import com.alyoushw.watchhub.data.MediaType
import com.alyoushw.watchhub.data.RowSource
import com.alyoushw.watchhub.data.TmdbApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.LocalDate

/**
 * One genre across films, series and anime. TMDB numbers film and series genres differently (and series have no
 * «romance», «horror» … genre at all), so each genre carries both ids, and a keyword when one side has no genre.
 */
data class GenreDef(
    val key: String,
    val label: String,
    val emoji: String,
    val movie: Int?,
    val tv: Int?,
    /** English TMDB keyword used where a side has no genre of its own. */
    val keyword: String? = null,
)

object Genres {
    val all = listOf(
        GenreDef("action", "أكشن", "⚔️", 28, 10759),
        GenreDef("adventure", "مغامرة", "🧭", 12, 10759),
        GenreDef("comedy", "كوميدي", "😂", 35, 35),
        GenreDef("drama", "دراما", "🎭", 18, 18),
        GenreDef("romance", "رومانسي", "💕", 10749, null, "romance"),
        GenreDef("crime", "جريمة", "🕵️", 80, 80),
        GenreDef("mystery", "غموض", "🔍", 9648, 9648),
        GenreDef("thriller", "إثارة", "😱", 53, null, "thriller"),
        GenreDef("horror", "رعب", "👻", 27, null, "horror"),
        GenreDef("scifi", "خيال علمي", "🚀", 878, 10765),
        GenreDef("fantasy", "فانتازيا", "🧙", 14, 10765),
        GenreDef("family", "عائلي", "👨‍👩‍👧", 10751, 10751),
        GenreDef("animation", "رسوم متحركة", "🎨", 16, 16),
        GenreDef("history", "تاريخي", "🏛️", 36, null, "history"),
        GenreDef("war", "حربي", "🪖", 10752, 10768),
        GenreDef("documentary", "وثائقي", "🎥", 99, 99),
        GenreDef("music", "موسيقي", "🎵", 10402, null, "musical"),
        GenreDef("western", "غربي", "🤠", 37, 37),
        GenreDef("kids", "أطفال", "🧸", null, 10762),
        GenreDef("reality", "برامج واقع", "📺", null, 10764),
        GenreDef("soap", "مسلسلات طويلة", "🎞️", null, 10766),
        GenreDef("talk", "برامج حوارية", "🎙️", null, 10767),
        GenreDef("news", "أخبار", "📰", null, 10763),
        GenreDef("tvmovie", "فيلم تلفزيوني", "📼", 10770, null),
    )

    fun byKey(key: String) = all.firstOrNull { it.key == key }

    fun forTmdb(type: MediaType, id: Int): GenreDef? =
        if (type == MediaType.TV) all.firstOrNull { it.tv == id } else all.firstOrNull { it.movie == id }

    /** The genres a film or series list can be filtered by (each TMDB genre once). */
    fun forType(type: MediaType): List<GenreDef> =
        all.filter { (if (type == MediaType.TV) it.tv else it.movie) != null }.distinctBy { if (type == MediaType.TV) it.tv else it.movie }

    /** Home's «browse by genre» chips. */
    val featured = listOf("action", "comedy", "romance", "drama", "horror", "crime", "mystery", "scifi", "fantasy", "family", "history", "documentary")
        .mapNotNull { byKey(it) }
}

/** Something a title is linked to: a genre, a network, a studio, a country, a year, a film series. */
@Serializable
data class ContentLink(val kind: String, val id: String, val title: String, val preferAnime: Boolean = false) {
    fun route(): String = "link/" + Uri.encode(LinkJson.encodeToString(serializer(), this))

    companion object {
        const val GENRE = "genre"
        const val NETWORK = "network"
        const val COMPANY = "company"
        const val COUNTRY = "country"
        const val YEAR = "year"
        const val COLLECTION = "collection"

        fun genre(type: MediaType, tmdbId: Int, name: String): ContentLink {
            val def = Genres.forTmdb(type, tmdbId)
            return ContentLink(GENRE, def?.key ?: "${type.path}:$tmdbId", name.ifBlank { def?.label.orEmpty() })
        }

        fun decode(raw: String): ContentLink? = runCatching { LinkJson.decodeFromString(serializer(), raw) }.getOrNull()
    }
}

private val LinkJson = Json { ignoreUnknownKeys = true }

/** One tab of a linked page: its name and where its titles come from. */
data class LinkTab(val label: String, val type: MediaType, val params: Map<String, String>)

object LinkSources {
    fun today(): String = LocalDate.now().toString()
    fun daysAgo(n: Long): String = LocalDate.now().minusDays(n).toString()

    /** TMDB sort for a tab: 0 most popular, 1 newest, 2 best rated. */
    fun sortParams(type: MediaType, sort: Int): Map<String, String> = when (sort) {
        1 -> if (type == MediaType.MOVIE) mapOf("sort_by" to "primary_release_date.desc", "primary_release_date.lte" to today(), "vote_count.gte" to "3")
        else mapOf("sort_by" to "first_air_date.desc", "first_air_date.lte" to today(), "vote_count.gte" to "3")
        2 -> mapOf("sort_by" to "vote_average.desc", "vote_count.gte" to if (type == MediaType.MOVIE) "150" else "60")
        else -> mapOf("sort_by" to "popularity.desc")
    }

    fun source(tab: LinkTab, sort: Int): RowSource = RowSource.Discover(tab.type, tab.params + sortParams(tab.type, sort), streamableOnly = false)

    /** The tabs of a linked page (films / series / anime as they apply). Keywords are looked up for genres series lack. */
    suspend fun tabs(api: TmdbApi, link: ContentLink): List<LinkTab> = when (link.kind) {
        ContentLink.GENRE -> genreTabs(api, link)
        ContentLink.NETWORK -> listOf(LinkTab("مسلسلات", MediaType.TV, mapOf("with_networks" to link.id)))
        ContentLink.COMPANY -> listOf(
            LinkTab("أفلام", MediaType.MOVIE, mapOf("with_companies" to link.id)),
            LinkTab("مسلسلات", MediaType.TV, mapOf("with_companies" to link.id)),
        )
        ContentLink.COUNTRY -> listOf(
            LinkTab("أفلام", MediaType.MOVIE, mapOf("with_origin_country" to link.id)),
            LinkTab("مسلسلات", MediaType.TV, mapOf("with_origin_country" to link.id)),
        )
        ContentLink.YEAR -> listOf(
            LinkTab("أفلام", MediaType.MOVIE, mapOf("primary_release_year" to link.id)),
            LinkTab("مسلسلات", MediaType.TV, mapOf("first_air_date_year" to link.id)),
            LinkTab("أنمي", MediaType.TV, mapOf("first_air_date_year" to link.id, "with_genres" to "16", "with_original_language" to "ja")),
        )
        else -> emptyList()
    }

    private suspend fun genreTabs(api: TmdbApi, link: ContentLink): List<LinkTab> {
        val def = Genres.byKey(link.id)
        if (def == null) {
            // A genre this table does not know: only its own side.
            val type = MediaType.fromPath(link.id.substringBefore(':')) ?: return emptyList()
            return listOf(LinkTab(if (type == MediaType.MOVIE) "أفلام" else "مسلسلات", type, mapOf("with_genres" to link.id.substringAfter(':'))))
        }
        val keywordIds = if (def.keyword != null && (def.movie == null || def.tv == null)) {
            runCatching { api.keywordIds(def.keyword) }.getOrDefault(emptyList())
        } else emptyList()
        val kw = keywordIds.joinToString("|").ifBlank { null }
        fun side(id: Int?): Map<String, String>? = when {
            id != null -> mapOf("with_genres" to "$id")
            kw != null -> mapOf("with_keywords" to kw)
            else -> null
        }
        val tabs = mutableListOf<LinkTab>()
        side(def.movie)?.let { tabs += LinkTab("أفلام", MediaType.MOVIE, it) }
        side(def.tv)?.let { tabs += LinkTab("مسلسلات", MediaType.TV, it) }
        if (def.key != "animation") {
            val anime = when {
                def.tv != null -> mapOf("with_genres" to "16,${def.tv}")
                kw != null -> mapOf("with_genres" to "16", "with_keywords" to kw)
                else -> null
            }
            anime?.let { tabs += LinkTab("أنمي", MediaType.TV, it + ("with_original_language" to "ja")) }
            if (def.movie != null) tabs += LinkTab("أفلام أنمي", MediaType.MOVIE, mapOf("with_genres" to "16,${def.movie}", "with_original_language" to "ja"))
        } else {
            tabs += LinkTab("أنمي", MediaType.TV, mapOf("with_genres" to "16", "with_original_language" to "ja"))
        }
        // From the anime section a genre shows only anime (series, then films): never live-action tabs.
        return if (link.preferAnime) tabs.filter { it.label.startsWith("أنمي") || it.label.startsWith("أفلام أنمي") }.ifEmpty { tabs } else tabs
    }
}
