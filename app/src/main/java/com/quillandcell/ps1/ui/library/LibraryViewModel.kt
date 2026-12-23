package com.quillandcell.ps1.ui.library

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.quillandcell.ps1.data.CoverArt
import com.quillandcell.ps1.data.LibraryRepository
import com.quillandcell.ps1.data.db.GameWithDiscs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class LibraryUiState(
    val loaded: Boolean = false,
    val games: List<GameWithDiscs> = emptyList(),
    val recent: List<GameWithDiscs> = emptyList(),
    val selected: GameWithDiscs? = null,   // long-press details sheet
    val hasFolders: Boolean = false,
    val scanning: Boolean = false,
    val query: String = "",
    val message: String? = null,
    val view: LibraryView = LibraryView.GRID,
    val sort: LibrarySort = LibrarySort.AZ,
    val coversBusy: Boolean = false,
) {
    val visibleGames: List<GameWithDiscs> get() = LibraryOrder.apply(games, query, sort)
    /** The "Recently played" strip is redundant while sorting by it, and hidden while searching. */
    val showRecentStrip get() = query.isBlank() && recent.isNotEmpty() && sort != LibrarySort.RECENT
}

class LibraryViewModel(
    private val repo: LibraryRepository,
    private val cards: com.quillandcell.ps1.data.MemoryCardManager,
    private val prefs: LibraryPrefs,
    private val covers: CoverArt,
) : ViewModel() {
    private val local = MutableStateFlow(Pair("", null as String?))   // query, message
    private val selectedId = MutableStateFlow<Long?>(null)

    private val base = combine(repo.games, repo.folders, repo.scanning, local, combine(repo.recent, selectedId) { r, s -> r to s }) {
            games, folders, scanning, (q, msg), (recent, sel) ->
        LibraryUiState(loaded = true, games = games, recent = recent, selected = games.firstOrNull { it.game.id == sel },
            hasFolders = folders.isNotEmpty(), scanning = scanning, query = q, message = msg)
    }

    val state: StateFlow<LibraryUiState> =
        combine(base, prefs.view, prefs.sort, covers.state) { s, view, sort, c ->
            s.copy(view = view, sort = sort, coversBusy = c.running)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LibraryUiState())

    fun select(g: GameWithDiscs?) { selectedId.value = g?.game?.id }

    fun setView(v: LibraryView) = prefs.setView(v)
    fun setSort(s: LibrarySort) = prefs.setSort(s)

    fun setCover(g: GameWithDiscs, uri: android.net.Uri) = viewModelScope.launch {
        if (!repo.setCover(g.game.id, uri)) say("Couldn't use that image")
    }

    /** Forget the chosen cover; the automatic sources pick again. */
    /** What the second cover button does for this game (null = no button). */
    enum class CoverAction(val label: String) { RESET("Reset cover"), REMOVE("Remove cover"), AUTOMATIC("Use automatic cover") }

    fun coverAction(g: GameWithDiscs): CoverAction? {
        val rank = LibraryRepository.coverRank(g.game.coverPath, covers.cacheDir)
        return when {
            rank == LibraryRepository.RANK_DOWNLOADED -> CoverAction.REMOVE
            rank > LibraryRepository.RANK_NONE -> CoverAction.RESET
            covers.isDownloadBlocked(g.game.id) -> CoverAction.AUTOMATIC
            else -> null
        }
    }

    fun coverAction(g: GameWithDiscs, action: CoverAction) = viewModelScope.launch {
        when (action) {
            // A wrong downloaded box art: drop it and don't fetch it again for this game.
            CoverAction.REMOVE -> { covers.setDownloadBlocked(g.game.id, true); repo.resetCover(g.game.id) }
            // Own/local/embedded cover: back to the automatic choice (downloads allowed again).
            CoverAction.RESET, CoverAction.AUTOMATIC -> {
                covers.setDownloadBlocked(g.game.id, false)
                repo.resetCover(g.game.id)
                covers.forGame(g.game.id)
            }
        }
    }

    fun refreshCovers() = viewModelScope.launch {
        val msg = covers.refresh()
        if (msg.isNotEmpty()) say(msg)
    }

    suspend fun hasMemoryCardAsync(g: GameWithDiscs): Boolean =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { cards.hasCard(g.game.groupKey) }
    fun exportName(g: GameWithDiscs) = cards.exportName(g.game.title)
    fun exportCard(g: GameWithDiscs, dest: android.net.Uri) = viewModelScope.launch {
        say(cards.export(g.game.groupKey, dest).fold({ "Memory card exported" }, { it.message ?: "Export failed" }))
    }
    fun importCard(g: GameWithDiscs, src: android.net.Uri) = viewModelScope.launch {
        say(cards.import(g.game.groupKey, src).fold({ "Memory card imported" }, { it.message ?: "Import failed" }))
    }

    fun onFolderPicked(uri: Uri) = viewModelScope.launch {
        val r = runCatching { repo.addFolder(uri) }
        say(r.fold({ "Found ${it.games} game${if (it.games == 1) "" else "s"}." }, { "Couldn't add that folder: ${it.message}" }))
    }

    fun rescan() = viewModelScope.launch {
        val r = repo.rescanAll()
        say(buildString {
            append("Library updated: ${r.games} game${if (r.games == 1) "" else "s"}.")
            if (r.failedFolders.isNotEmpty()) append(" Couldn't read: ${r.failedFolders.joinToString()} — re-add it in Settings.")
        })
    }

    fun toggleFavorite(g: GameWithDiscs) = viewModelScope.launch { repo.setFavorite(g.game.id, !g.game.favorite) }
    fun setQuery(q: String) = local.update { it.copy(first = q) }
    fun messageShown() = local.update { it.copy(second = null) }
    private fun say(m: String) = local.update { it.copy(second = m) }
}
