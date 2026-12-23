package com.quillandcell.ps1.ui.library

import android.content.Context
import com.quillandcell.ps1.data.db.GameWithDiscs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class LibraryView { GRID, LIST }

enum class LibrarySort(val label: String) {
    AZ("A–Z"),
    RECENT("Recently played"),
    MOST_PLAYED("Most played"),
    ADDED("Recently added"),
}

/** Search + sort (pure, unit-tested). A–Z keeps favourites on top, as the library always has. */
object LibraryOrder {
    fun apply(games: List<GameWithDiscs>, query: String, sort: LibrarySort): List<GameWithDiscs> {
        val q = query.trim()
        val filtered = if (q.isEmpty()) games else games.filter { g ->
            g.game.title.contains(q, ignoreCase = true) || g.discs.any { it.fileName.contains(q, ignoreCase = true) }
        }
        val byTitle = compareBy<GameWithDiscs, String>(String.CASE_INSENSITIVE_ORDER) { it.game.title }
        val cmp: Comparator<GameWithDiscs> = when (sort) {
            LibrarySort.AZ -> compareByDescending<GameWithDiscs> { it.game.favorite }.then(byTitle)
            LibrarySort.RECENT -> compareByDescending<GameWithDiscs> { it.game.lastPlayedAt ?: Long.MIN_VALUE }.then(byTitle)
            LibrarySort.MOST_PLAYED -> compareByDescending<GameWithDiscs> { it.game.playTimeSec }.then(byTitle)
            LibrarySort.ADDED -> compareByDescending<GameWithDiscs> { it.game.addedAt }.then(byTitle)
        }
        return filtered.sortedWith(cmp)
    }
}

/** The library's view and sort, remembered between launches. */
class LibraryPrefs(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("library", Context.MODE_PRIVATE)
    private val _view = MutableStateFlow(runCatching { LibraryView.valueOf(prefs.getString("view", null) ?: "GRID") }.getOrDefault(LibraryView.GRID))
    private val _sort = MutableStateFlow(runCatching { LibrarySort.valueOf(prefs.getString("sort", null) ?: "AZ") }.getOrDefault(LibrarySort.AZ))
    val view: StateFlow<LibraryView> = _view.asStateFlow()
    val sort: StateFlow<LibrarySort> = _sort.asStateFlow()

    fun setView(v: LibraryView) { _view.value = v; prefs.edit().putString("view", v.name).apply() }
    fun setSort(s: LibrarySort) { _sort.value = s; prefs.edit().putString("sort", s.name).apply() }
}
