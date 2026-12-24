package com.alyoushw.watchhub.data

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.alyoushw.watchhub.MainActivity

/**
 * One way to open one match from outside the app (the widget, a reminder): a link of its own, `watchhub://match/<league>/<id>`,
 * and a PendingIntent of its own (its link and its request code differ per match), so Android can never hand back the
 * intent of another match. The app gets it in onCreate (cold start) or onNewIntent (already running).
 */
object MatchLinks {
    fun uri(slug: String, id: String): Uri = Uri.Builder().scheme("watchhub").authority("match").appendPath(slug).appendPath(id).build()

    fun intent(c: Context, slug: String, id: String): Intent =
        Intent(c, MainActivity::class.java).setAction(MatchReminders.ACTION_OPEN_MATCH).setData(uri(slug, id))
            .putExtra("slug", slug).putExtra("id", id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** [salt]: separates the same match asked for by different surfaces (a widget row, a notification). */
    fun pending(c: Context, slug: String, id: String, salt: String = "w"): PendingIntent =
        PendingIntent.getActivity(c, "$salt|$slug|$id".hashCode(), intent(c, slug, id), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    /** (league, match id) from an incoming intent: the link first, the extras as a fallback. */
    fun parse(intent: Intent?): Pair<String, String>? {
        val d = intent?.data
        if (d != null && d.scheme == "watchhub" && d.host == "match") {
            val seg = d.pathSegments
            if (seg.size >= 2 && seg[1].isNotBlank()) return seg[0] to seg[1]
        }
        val slug = intent?.getStringExtra("slug").orEmpty(); val id = intent?.getStringExtra("id").orEmpty()
        return if (id.isNotBlank()) slug to id else null
    }

    /** The request the app acts on; a fresh nonce makes the same match asked twice open twice. */
    fun request(slug: String, id: String): String = "$slug|$id|${System.nanoTime()}"
    fun split(req: String): Pair<String, String>? = req.split('|').takeIf { it.size >= 2 && it[1].isNotBlank() }?.let { it[0] to it[1] }
}
