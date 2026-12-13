package com.alyoushw.watchhub.data

import java.io.File

/**
 * A small saved finder for an account's films or series, for TVs: each name is cleaned up once (when the list is
 * saved) instead of at every title page. A lookup then only compares ready keys line by line and keeps just the
 * few items that can match, so a TV no longer rebuilds tens of thousands of names each time a film page opens.
 *
 * One line per item: tmdb \t name \t arabic \t cores (joined by \u0001) \t the item as JSON.
 */
internal object XtreamFinder {
    const val VERSION = 1
    private const val SEP = '\u0001'

    private fun clean(s: String) = s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ').replace(SEP, ' ')

    /** The keys of one item, exactly as the in-memory index makes them. */
    class Keys(val tmdb: String, val name: String, val arabic: String, val cores: List<String>)

    fun keysOf(item: XtreamItem, normalize: (String) -> String, arabicOf: (String) -> String, coreOf: (String) -> String): Keys {
        val n = normalize(item.name)
        val a = arabicOf(item.name)
        return Keys(item.tmdb?.takeIf { it.isNotBlank() }.orEmpty(), n, a.takeIf { it.length >= 3 }.orEmpty(),
            listOf(coreOf(n), coreOf(a)).filter { it.length >= 3 }.distinct())
    }

    fun write(file: File, list: List<XtreamItem>, encode: (XtreamItem) -> String, keys: (XtreamItem) -> Keys) {
        runCatching {
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, file.name + ".tmp")
            java.util.zip.GZIPOutputStream(tmp.outputStream().buffered(64 * 1024)).bufferedWriter().use { w ->
                for (item in list) {
                    val k = keys(item)
                    w.append(clean(k.tmdb)).append('\t').append(clean(k.name)).append('\t').append(clean(k.arabic)).append('\t')
                        .append(k.cores.joinToString(SEP.toString()) { clean(it) }).append('\t').append(encode(item)).append('\n')
                }
            }
            if (!tmp.renameTo(file)) tmp.delete()
        }
    }

    /** Ready when it was written after the saved list it was made from. */
    fun fresh(finder: File?, list: File?): Boolean =
        finder != null && list != null && finder.exists() && list.exists() && finder.lastModified() >= list.lastModified()

    /**
     * The items that can match: same TMDB id, same name, same Arabic name or core, or a core whose words all sit in
     * one of the wanted names and make more than half of it (the word-by-word fallback). Null when the file can't be read.
     */
    fun scan(
        file: File, tmdb: String, wanted: Set<String>, arabic: Set<String>, core: Set<String>, wantedWords: List<Set<String>>,
        words: (String) -> Set<String>, decode: (String) -> XtreamItem?,
    ): List<Pair<XtreamItem, Keys>>? = runCatching {
        val out = ArrayList<Pair<XtreamItem, Keys>>()
        java.util.zip.GZIPInputStream(file.inputStream().buffered(64 * 1024)).bufferedReader().useLines { lines ->
            for (line in lines) {
                val p = line.split('\t', limit = 5)
                if (p.size < 5) continue
                val cores = if (p[3].isEmpty()) emptyList() else p[3].split(SEP)
                val hit = (p[0].isNotEmpty() && p[0] == tmdb) || p[1] in wanted || (p[2].isNotEmpty() && p[2] in arabic) ||
                    cores.any { it in core } ||
                    cores.any { c ->
                        val w = words(c)
                        w.sumOf { it.length } >= 6 && w.any { it.length >= 4 } &&
                            wantedWords.any { it.containsAll(w) && w.sumOf { x -> x.length } * 2 > it.sumOf { x -> x.length } }
                    }
                if (!hit) continue
                val item = decode(p[4]) ?: continue
                out += item to Keys(p[0], p[1], p[2], cores)
            }
        }
        out
    }.getOrNull()
}
