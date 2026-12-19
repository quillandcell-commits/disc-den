package com.quillandcell.ps1.ui.library

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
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
) {
    val visibleGames: List<GameWithDiscs>
        get() = if (query.isBlank()) games else games.filter { it.game.title.contains(query.trim(), ignoreCase = true) }
}

class LibraryViewModel(
    private val repo: LibraryRepository,
    private val cards: com.quillandcell.ps1.data.MemoryCardManager,
) : ViewModel() {
    private val local = MutableStateFlow(Pair("", null as String?))   // query, message
    private val selectedId = MutableStateFlow<Long?>(null)

    val state: StateFlow<LibraryUiState> =
        combine(repo.games, repo.folders, repo.scanning, local, combine(repo.recent, selectedId) { r, s -> r to s }) {
                games, folders, scanning, (q, msg), (recent, sel) ->
            LibraryUiState(loaded = true, games = games, recent = recent, selected = games.firstOrNull { it.game.id == sel },
                hasFolders = folders.isNotEmpty(), scanning = scanning, query = q, message = msg)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LibraryUiState())

    fun select(g: GameWithDiscs?) { selectedId.value = g?.game?.id }

    fun setCover(g: GameWithDiscs, uri: android.net.Uri) = viewModelScope.launch {
        if (!repo.setCover(g.game.id, uri)) say("Couldn't use that image")
    }
    fun clearCover(g: GameWithDiscs) = viewModelScope.launch { repo.clearCover(g.game.id) }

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
