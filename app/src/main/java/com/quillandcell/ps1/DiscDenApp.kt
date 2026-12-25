package com.quillandcell.ps1

import com.quillandcell.ps1.data.ZipCache
import com.quillandcell.ps1.data.AutoBackup
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import com.quillandcell.ps1.data.BackupManager
import com.quillandcell.ps1.data.CheatRepository
import android.app.Application
import com.quillandcell.ps1.core.CorePaths
import com.quillandcell.ps1.core.SafVfs
import com.quillandcell.ps1.data.BiosManager
import com.quillandcell.ps1.data.LibraryRepository
import com.quillandcell.ps1.data.MemoryCardManager
import com.quillandcell.ps1.data.SaveStateRepository
import com.quillandcell.ps1.data.db.AppDatabase
import com.quillandcell.ps1.input.ControlsSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Tiny manual service locator — no DI framework needed at this size. */
class DiscDenApp : Application() {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val paths by lazy { CorePaths(this) }
    val db by lazy { AppDatabase.get(this) }
    val zips by lazy { ZipCache(this) }
    val library by lazy { LibraryRepository(this, db, paths, zips) }
    val bios by lazy { BiosManager(this, db, paths) }
    val controls by lazy { ControlsSettings(this) }
    val saveStates by lazy { SaveStateRepository(db, paths) }
    val memoryCards by lazy { MemoryCardManager(this, paths) }
    val cheats by lazy { CheatRepository(this, db) }
    val backups by lazy { BackupManager(this, paths, saveStates, library, cheats) }
    val autoBackup by lazy { AutoBackup(this, backups, appScope) }
    val covers by lazy { com.quillandcell.ps1.data.CoverArt(this, db) }
    val libraryPrefs by lazy { com.quillandcell.ps1.ui.library.LibraryPrefs(this) }
    val whatsNew by lazy { com.quillandcell.ps1.data.WhatsNew(this) }

    override fun onCreate() {
        super.onCreate()
        SafVfs.init(this)
        appScope.launch { library.registerFoldersWithVfs() }
        // A game removed from the library takes its own "Game settings" with it. (Options stored in
        // the database go with the game row; the player settings kept in preferences are forgotten here.)
        library.onGamesRemoved = { ids -> controls.forgetMissing(ids) }
        autoBackup.onAppStart()
        // State files are the source of truth: whenever the library changes (scan, folder
        // re-added, backup restored), give any states on disk without a Room row their row back.
        appScope.launch {
            library.games.map { l -> l.map { it.game.id to it.game.groupKey } }
                .distinctUntilChanged()
                .collect { runCatching { saveStates.syncFromDisk(it) } }
        }
        // Covers: embedded art and (on Wi-Fi, if the player said yes) box art for games that
        // have none yet. Runs at start and whenever the set of games changes, not on cover changes.
        appScope.launch {
            library.games.map { l -> l.map { it.game.id }.toSet() }
                .distinctUntilChanged()
                .collect { kotlinx.coroutines.delay(1_500); runCatching { covers.autoPass() } }
        }
        appScope.launch {
            covers.state.map { it.enabled && it.asked }.distinctUntilChanged()
                .collect { on -> if (on) runCatching { covers.autoPass() } }
        }
    }
}

val android.content.Context.discDen: DiscDenApp get() = applicationContext as DiscDenApp
