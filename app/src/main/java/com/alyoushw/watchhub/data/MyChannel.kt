package com.alyoushw.watchhub.data

/** One entry of «قنواتي»: a whole IPTV folder (category) or one channel, of one account. */
data class MyChannel(val folder: Boolean, val accountId: String, val id: String, val name: String) {
    fun same(o: MyChannel) = folder == o.folder && accountId == o.accountId && id == o.id
    fun encode() = listOf(if (folder) "f" else "c", accountId, id, name.replace('\n', ' ').replace(SEP, ' ')).joinToString(SEP.toString())

    companion object {
        private const val SEP = '\u0001'
        fun decode(line: String): MyChannel? {
            val p = line.split(SEP)
            if (p.size != 4 || p[2].isBlank()) return null
            return MyChannel(p[0] == "f", p[1], p[2], p[3])
        }
    }
}
