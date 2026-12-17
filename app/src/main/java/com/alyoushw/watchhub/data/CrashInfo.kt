package com.alyoushw.watchhub.data

/** Turns a crash/exit report into plain Arabic for the owner's «الأعطال» tab: what went wrong and where in the app. */
object CrashInfo {
    const val CRASH = "crash"
    const val ANR = "anr"
    const val NATIVE = "native"
    const val MEMORY = "memory"
    const val HEAVY = "heavy"

    fun kindLabel(kind: String): String = when (kind) {
        ANR -> "تعليق"
        NATIVE -> "عطل داخلي"
        MEMORY -> "ذاكرة"
        HEAVY -> "استهلاك"
        else -> "انهيار"
    }

    /** The first exception line of a stack trace (skips the device line the app writes on top). */
    fun errorLine(text: String): String =
        text.lineSequence().map { it.trim() }.firstOrNull { l ->
            !l.startsWith("at ") && Regex("^(Caused by: )?[A-Za-z_][\\w$]*(\\.[\\w$]+)+(:.*)?$").matches(l)
        } ?: text.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() && !it.startsWith("at ") }.orEmpty()

    fun reason(kind: String, text: String): String {
        when (kind) {
            ANR -> return "التطبيق علّق وما رد"
            NATIVE -> return "عطل داخلي في النظام أو المشغّل"
            MEMORY -> return "النظام سكّره لأن ذاكرة الجهاز قليلة"
            HEAVY -> return "النظام سكّره لأنه استهلك كثير"
        }
        val t = text
        return when {
            "OutOfMemoryError" in t -> "الذاكرة امتلت"
            "Window type mismatch" in t || "Window Context" in t -> "نافذة انفتحت في الشاشة الثانية"
            "BadTokenException" in t -> "نافذة انفتحت بعد ما تسكّرت الشاشة"
            "DeadObjectException" in t || "DeadSystemException" in t -> "النظام قطع الاتصال بالتطبيق"
            "SocketTimeoutException" in t || "UnknownHostException" in t || "ConnectException" in t -> "مشكلة في النت"
            "SecurityException" in t -> "صلاحية ناقصة"
            "NullPointerException" in t -> "قيمة فاضية ما كانت متوقعة"
            "IndexOutOfBoundsException" in t || "NoSuchElementException" in t -> "قائمة أقصر من المتوقع"
            "NumberFormatException" in t -> "رقم غير مفهوم"
            "ClassCastException" in t -> "نوع بيانات غير متوقع"
            "IllegalStateException" in t -> "حالة غير متوقعة"
            "IllegalArgumentException" in t -> "قيمة غير صالحة"
            else -> errorLine(t).substringBefore(':').substringAfterLast('.').ifBlank { "سبب غير معروف" }
        }
    }

    private val places = listOf(
        "YouTube" to "يوتيوب",
        "mirror" to "عرض الشاشة",
        "ScreenShare" to "عرض الشاشة",
        "casting" to "الإرسال للتلفاز",
        "Kora" to "المباريات",
        "Match" to "المباريات",
        "League" to "المباريات",
        "SportsHub" to "المباريات",
        "Xtream" to "القنوات",
        "LiveAccounts" to "القنوات",
        "FolderLive" to "القنوات",
        "Player" to "المشغّل",
        "EmbedPlayer" to "المشغّل",
        "Download" to "التحميلات",
        "Anime" to "الأنمي",
        "Series" to "المسلسلات",
        "Episode" to "المسلسلات",
        "Detail" to "صفحة العمل",
        "Search" to "البحث",
        "Settings" to "الإعدادات",
        "Admin" to "صفحة المدير",
        "Home" to "الرئيسية",
        "Hero" to "الرئيسية",
        "ForYou" to "الرئيسية",
        "Update" to "التحديث",
        "CloudSync" to "الحساب",
    )

    /** Where in the app: the first of the app's own frames in the trace, named in plain Arabic. */
    fun place(text: String): String? {
        val frames = Regex("at com\\.alyoushw\\.watchhub\\.([\\w$.]+)").findAll(text).map { it.groupValues[1] }.toList()
        for (f in frames) places.firstOrNull { f.contains(it.first) }?.let { return it.second }
        if (frames.isEmpty()) return if ("DialogWrapper" in text || "Dialog.show" in text) "نافذة منبثقة" else null
        return "التطبيق"
    }

    /** The main thread's part of an ANR dump (where the app was stuck), at most [lines] lines. */
    fun mainThread(dump: String, lines: Int = 30): String {
        val all = dump.lines()
        val start = all.indexOfFirst { it.startsWith("\"main\"") }
        if (start < 0) return ""
        val block = all.drop(start).takeWhile { it.isNotBlank() }.take(lines)
        // The ANR dump writes frames as «  at pkg.Class.method(File.kt:1)»; keep them as stack lines so the place is found.
        return block.joinToString("\n") { l -> l.trim().let { t -> if (t.startsWith("at ")) "\t$t" else t } }
    }

    /** Sites keep only text: a report of another kind starts with «[kind]». */
    fun tagged(kind: String, text: String): String = if (kind == CRASH) text else "[$kind]\n$text"

    fun untag(text: String): Pair<String, String> {
        val m = Regex("^\\[(\\w+)]\n").find(text) ?: return CRASH to text
        return m.groupValues[1] to text.substring(m.range.last + 1)
    }

    /** The first few lines of the trace for the expanded card. */
    fun shortTrace(text: String, lines: Int = 8): String =
        text.lineSequence().map { it.trimEnd() }.filter { it.isNotBlank() }.drop(1).take(lines).joinToString("\n")
}
