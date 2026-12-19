package com.quillandcell.ps1.ui.settings

import com.quillandcell.ps1.data.BackupManager
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.quillandcell.ps1.data.BiosManager
import com.quillandcell.ps1.data.LibraryRepository
import com.quillandcell.ps1.data.MemoryCardManager
import com.quillandcell.ps1.domain.LaunchPlan
import kotlinx.coroutines.flow.first
import com.quillandcell.ps1.data.db.BiosEntity
import com.quillandcell.ps1.data.db.LibraryFolderEntity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SettingsUiState(
    val folders: List<LibraryFolderEntity> = emptyList(),
    val bios: List<BiosEntity> = emptyList(),
    val busy: Boolean = false,
    val message: String? = null,
)

class SettingsViewModel(
    private val library: LibraryRepository,
    private val biosManager: BiosManager,
    private val memoryCards: MemoryCardManager,
    private val backups: BackupManager,
) : ViewModel() {
    private val busy = MutableStateFlow(false)
    private val message = MutableStateFlow<String?>(null)

    val state: StateFlow<SettingsUiState> =
        combine(library.folders, biosManager.imported, busy, message, library.scanning) { f, b, bz, m, scanning ->
            SettingsUiState(f, b, bz || scanning, m)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsUiState())

    fun addFolder(uri: Uri) = viewModelScope.launch {
        val r = runCatching { library.addFolder(uri) }
        message.value = r.fold({ "Folder added: ${it.games} games found." }, { "Couldn't add folder: ${it.message}" })
    }

    fun removeFolder(f: LibraryFolderEntity) = viewModelScope.launch {
        library.removeFolder(f)
        message.value = "Removed \"${f.displayName}\" (your files and memory cards were not touched)."
    }

    fun rescan() = viewModelScope.launch {
        val r = library.rescanAll()
        message.value = buildString {
            append("Library updated: ${r.games} game${if (r.games == 1) "" else "s"}.")
            if (r.failedFolders.isNotEmpty()) append(" Couldn't read: ${r.failedFolders.joinToString()} — remove it and add it again to restore access.")
        }
    }

    fun importBios(uri: Uri) = viewModelScope.launch {
        busy.value = true
        message.value = when (val r = biosManager.import(uri)) {
            is BiosManager.ImportResult.Imported -> "Verified ${r.bios.model} — it will be used for new game sessions."
            is BiosManager.ImportResult.Rejected -> r.reason
        }
        busy.value = false
    }

    fun deleteBios(b: BiosEntity) = viewModelScope.launch {
        biosManager.delete(b)
        message.value = "Removed ${b.model ?: b.fileName}."
    }

    fun exportAllName() = memoryCards.exportAllName()
    fun backupName() = backups.backupName()

    fun backupAll(dest: Uri) = viewModelScope.launch {
        busy.value = true
        message.value = backups.backup(dest).fold(
            { s -> "Backed up ${plural(s.cards, "memory card")} and ${plural(s.states, "save state")}." },
            { it.message ?: "Backup failed" },
        )
        busy.value = false
    }

    fun restoreAll(src: Uri) = viewModelScope.launch {
        busy.value = true
        message.value = backups.restore(src).fold(
            { s ->
                buildString {
                    append("Restored ${plural(s.cards, "memory card")} and ${plural(s.states, "save state")}.")
                    if (s.cheats > 0) append(" Added ${plural(s.cheats, "cheat")}.")
                    if (s.waitingForGames > 0) append(" ${plural(s.waitingForGames, "game")} not in your library yet — " +
                        "their states appear when you add those games.")
                    if (s.skipped > 0) append(" Skipped ${plural(s.skipped, "unrecognised file")}.")
                }
            },
            { it.message ?: "Restore failed" },
        )
        busy.value = false
    }

    private fun plural(n: Int, word: String) = "$n $word" + if (n == 1) "" else "s"

    fun exportAllCards(dest: Uri) = viewModelScope.launch {
        busy.value = true
        val titles = library.games.first().associate { LaunchPlan.memoryCardName(it.game.groupKey) to it.game.title }
        message.value = memoryCards.exportAll(dest, titles).fold(
            { n -> "Exported $n memory card${if (n == 1) "" else "s"}." },
            { it.message ?: "Export failed" },
        )
        busy.value = false
    }

    /** Imports every card in a folder that matches a library game by name or serial. */
    fun importCardsFolder(tree: Uri) = viewModelScope.launch {
        busy.value = true
        message.value = com.quillandcell.ps1.ui.common.importMemoryCardFolder(library, memoryCards, tree)
        busy.value = false
    }

    fun messageShown() { message.value = null }
}
