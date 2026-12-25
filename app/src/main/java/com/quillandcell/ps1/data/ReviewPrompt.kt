package com.quillandcell.ps1.data

import android.app.Activity
import android.content.Context
import com.google.android.play.core.review.ReviewManagerFactory

/**
 * One-time Google Play in-app review prompt (same rule across the Den family).
 * Asked once, after the player has had 3 play sessions of at least 5 minutes, and only on the
 * home or library screen (never during play). Google decides whether the card actually shows;
 * the app sends nothing itself and never asks again.
 */
object ReviewPrompt {
    private const val PREFS = "review_prompt"
    private const val KEY_SESSIONS = "long_sessions"
    private const val KEY_ASKED = "asked"
    const val MIN_SESSION_SECS = 5 * 60L
    const val SESSIONS_NEEDED = 3

    /** Counts a finished play session; only ones of 5+ minutes count. */
    fun recordSession(ctx: Context, secs: Long) {
        if (secs < MIN_SESSION_SECS) return
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        p.edit().putInt(KEY_SESSIONS, p.getInt(KEY_SESSIONS, 0) + 1).apply()
    }

    fun shouldAsk(ctx: Context): Boolean {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return isDue(p.getBoolean(KEY_ASKED, false), p.getInt(KEY_SESSIONS, 0))
    }

    /** Pure rule, unit-tested. */
    fun isDue(asked: Boolean, sessions: Int) = !asked && sessions >= SESSIONS_NEEDED

    /** Marks it asked first (so it can never repeat), then hands over to Google Play. */
    fun launch(activity: Activity) {
        activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_ASKED, true).apply()
        runCatching {
            val manager = ReviewManagerFactory.create(activity)
            manager.requestReviewFlow().addOnCompleteListener { task ->
                if (task.isSuccessful && !activity.isFinishing) {
                    runCatching { manager.launchReviewFlow(activity, task.result) }
                }
            }
        }
    }
}
