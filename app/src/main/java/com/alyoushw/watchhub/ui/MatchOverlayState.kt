package com.alyoushw.watchhub.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.alyoushw.watchhub.data.LiveMatch

/**
 * What the matches pages have open on top of the screen: a match's page, the sources chooser, a club, a league. One copy for the
 * whole app (drawn by [MatchOverlaysHost] at the top of the app), so a match asked for by the widget or a reminder opens
 * whatever screen was last used (films, series, IPTV…), and the matches tab and those pages see the same state.
 */
internal class MatchOverlayState {
    var detailMatch by mutableStateOf<LiveMatch?>(null)
    /** The tab the match page opens on (3 = الأحداث, where the goal clips and summaries are); null = the first. */
    var detailTab by mutableStateOf<Int?>(null)
    var openMatch by mutableStateOf<LiveMatch?>(null)
    var club by mutableStateOf<ClubRef?>(null)
    var leaguePage by mutableStateOf<String?>(null)
    var leagueMarks by mutableStateOf<Set<String>>(emptySet())
    /** The league page was opened by the «الترتيب» tab (closing it returns to the matches). */
    var fromTable by mutableStateOf(false)
}
