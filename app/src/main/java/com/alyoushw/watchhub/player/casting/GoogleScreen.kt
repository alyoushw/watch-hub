package com.alyoushw.watchhub.player.casting

import android.app.Activity
import androidx.appcompat.view.ContextThemeWrapper
import androidx.core.content.ContextCompat
import androidx.mediarouter.app.MediaRouteChooserDialog
import androidx.mediarouter.media.MediaRouteSelector
import com.google.android.gms.cast.CastMediaControlIntent
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.cast.framework.CastSession
import com.google.android.gms.cast.framework.SessionManagerListener
import com.alyoushw.watchhub.mirror.ScreenTarget

/** «عرض الشاشة» → a Google Cast screen kept connected: every video the phone plays can go to it. */
internal object GoogleScreen {
    private var listening = false

    private val listener = object : SessionManagerListener<CastSession> {
        override fun onSessionStarted(session: CastSession, id: String) = ScreenTarget.setGoogle(name(session))
        override fun onSessionResumed(session: CastSession, suspended: Boolean) = ScreenTarget.setGoogle(name(session))
        override fun onSessionEnded(session: CastSession, code: Int) = ScreenTarget.setGoogle(null)
        override fun onSessionStartFailed(session: CastSession, code: Int) {}
        override fun onSessionResumeFailed(session: CastSession, code: Int) {}
        override fun onSessionStarting(session: CastSession) {}
        override fun onSessionResuming(session: CastSession, id: String) {}
        override fun onSessionEnding(session: CastSession) {}
        override fun onSessionSuspended(session: CastSession, code: Int) {}
    }

    private fun name(s: CastSession) = s.castDevice?.friendlyName?.takeIf { it.isNotBlank() } ?: "Google Cast"

    fun pick(activity: Activity, onError: (String) -> Unit) {
        val fail = "تعذّر تشغيل Google Cast على الجوال. حدّث خدمات Google Play ثم أعد المحاولة."
        try {
            CastContext.getSharedInstance(activity, ContextCompat.getMainExecutor(activity))
                .addOnSuccessListener { ctx ->
                    if (activity.isFinishing) return@addOnSuccessListener
                    if (!listening) { listening = true; ctx.sessionManager.addSessionManagerListener(listener, CastSession::class.java) }
                    val now = ctx.sessionManager.currentCastSession
                    if (now?.isConnected == true) { ScreenTarget.setGoogle(name(now)); return@addOnSuccessListener }
                    try {
                        MediaRouteChooserDialog(ContextThemeWrapper(activity, androidx.appcompat.R.style.Theme_AppCompat_Dialog)).apply {
                            routeSelector = MediaRouteSelector.Builder().addControlCategory(
                                CastMediaControlIntent.categoryForCast(CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID)).build()
                            show()
                            setTitle("Google Cast · اختر جهازاً")
                        }
                    } catch (_: Exception) { onError("تعذّر فتح قائمة أجهزة Google Cast.") }
                }
                .addOnFailureListener { onError(fail) }
        } catch (_: Exception) { onError(fail) }
    }

    fun forget(activity: Activity) {
        ScreenTarget.setGoogle(null)
        try {
            CastContext.getSharedInstance(activity, ContextCompat.getMainExecutor(activity))
                .addOnSuccessListener { it.sessionManager.endCurrentSession(true) }
        } catch (_: Exception) { }
    }
}
