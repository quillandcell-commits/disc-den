package com.quillandcell.ps1.data

import android.content.Context
import androidx.core.content.pm.PackageInfoCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * "What's new" shown once after an update from Google Play. Never on a fresh install: a new
 * player has nothing to compare against, so the current version is simply recorded as seen.
 * Players coming from 1.0.x have no stored value yet, which is how an update is told apart
 * from a fresh install (first install time != last update time).
 */
class WhatsNew(context: Context) {
    data class Notes(val version: String, val items: List<String>)

    private val prefs = context.getSharedPreferences("whats_new", Context.MODE_PRIVATE)
    private val current: Long
    private val _pending = MutableStateFlow<Notes?>(null)
    val pending: StateFlow<Notes?> = _pending.asStateFlow()

    init {
        val info = runCatching { context.packageManager.getPackageInfo(context.packageName, 0) }.getOrNull()
        current = info?.let { PackageInfoCompat.getLongVersionCode(it) } ?: 0L
        val seen = prefs.getLong(KEY_SEEN, -1L)
        val updated = info != null && info.firstInstallTime != info.lastUpdateTime
        when {
            seen == -1L && !updated -> markSeen()                        // fresh install
            seen < current -> {
                // Everything new since the version this player last saw, newest first.
                val missed = NOTES.entries.filter { it.key in (seen + 1)..current }.sortedByDescending { it.key }
                _pending.value = if (missed.isEmpty()) null
                    else Notes(missed.first().value.version, missed.flatMap { it.value.items })
                if (missed.isEmpty()) markSeen()
            }
        }
    }

    fun dismiss() { markSeen(); _pending.value = null }

    private fun markSeen() { prefs.edit().putLong(KEY_SEEN, current).apply() }

    companion object {
        private const val KEY_SEEN = "seen_version_code"

        /** versionCode -> notes. Add an entry with each release that has something to tell. */
        val NOTES: Map<Long, Notes> = mapOf(
            5L to Notes(
                "1.2",
                listOf(
                    "Game settings: give any game its own picture size, screen filter, speed, controller and touch-button choices. " +
                        "Long-press a game and tap \"Game settings…\", or open it from the in-game menu.",
                    "Everything else keeps following your normal Settings, and \"Use all-games settings\" undoes a game's own choices.",
                ),
            ),
            4L to Notes(
                "1.1",
                listOf(
                    "Grid and list library views, a search box and sorting: A–Z, recently played, most played or recently added.",
                    "Automatic cover art from your own images, the art inside .pbp files, or an optional box art download. Only game names are sent; turn it off any time in Settings.",
                    "Long-press a game to set your own cover or reset it.",
                    "Fixed: after loading a save state, the menu now shows the right disc.",
                    "Your spot is also saved when you leave the app, not only when you exit a game.",
                ),
            ),
        )
    }
}
