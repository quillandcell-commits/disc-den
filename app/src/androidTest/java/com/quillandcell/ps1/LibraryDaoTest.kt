package com.quillandcell.ps1

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.quillandcell.ps1.data.db.AppDatabase
import com.quillandcell.ps1.data.db.DiscEntity
import com.quillandcell.ps1.data.db.GameEntity
import com.quillandcell.ps1.data.db.LibraryFolderEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LibraryDaoTest {
    private lateinit var db: AppDatabase

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext,
            AppDatabase::class.java).build()
    }

    @After fun tearDown() = db.close()

    private fun disc(n: Int) = DiscEntity(gameId = 0, discNumber = n, documentUri = "content://x/ff7_$n",
        fileName = "FF7 (Disc $n).chd", format = "CHD", sizeBytes = 1, lastModified = 0)

    @Test fun multiDiscGameIsOneRowWithOrderedDiscs() = runTest {
        val dao = db.library()
        val folder = dao.insertFolder(LibraryFolderEntity(treeUri = "content://tree/psx", displayName = "PSX", addedAt = 0))
        val game = GameEntity(folderId = folder, groupKey = "ff7", title = "FF7", discCount = 3, addedAt = 0)
        dao.replaceGame(game, listOf(disc(3), disc(1), disc(2)))

        val games = dao.observeGames().first()
        assertEquals(1, games.size)
        assertEquals(listOf(1, 2, 3), games.single().orderedDiscs.map { it.discNumber })
    }

    @Test fun rescanKeepsPlayHistoryAndFavorite() = runTest {
        val dao = db.library()
        val folder = dao.insertFolder(LibraryFolderEntity(treeUri = "content://tree/psx", displayName = "PSX", addedAt = 0))
        val id = dao.replaceGame(GameEntity(folderId = folder, groupKey = "ff7", title = "FF7", discCount = 1, addedAt = 0), listOf(disc(1)))
        dao.setFavorite(id, true)
        dao.recordPlay(id, at = 1234, addSec = 60)

        dao.replaceGame(GameEntity(folderId = folder, groupKey = "ff7", title = "FF7", discCount = 2, addedAt = 99), listOf(disc(1), disc(2)))
        val g = dao.game(id)!!
        assertTrue(g.game.favorite)
        assertEquals(1234L, g.game.lastPlayedAt)
        assertEquals(60L, g.game.playTimeSec)
        assertEquals(2, g.discs.size)
    }

    @Test fun deletingFolderCascades() = runTest {
        val dao = db.library()
        val folder = dao.insertFolder(LibraryFolderEntity(treeUri = "content://tree/psx", displayName = "PSX", addedAt = 0))
        dao.replaceGame(GameEntity(folderId = folder, groupKey = "ff7", title = "FF7", discCount = 1, addedAt = 0), listOf(disc(1)))
        dao.deleteFolder(folder)
        assertEquals(0, dao.observeGames().first().size)
    }

    @Test fun pruneWithEmptyKeepListEmptiesTheFolder() = runTest {
        val dao = db.library()
        val folder = dao.insertFolder(LibraryFolderEntity(treeUri = "content://tree/psx", displayName = "PSX", addedAt = 0))
        dao.replaceGame(GameEntity(folderId = folder, groupKey = "ff7", title = "FF7", discCount = 1, addedAt = 0), listOf(disc(1)))
        dao.pruneGames(folder, emptyList())
        assertEquals(0, dao.observeGames().first().size)
    }

    @Test fun applyScanHandlesDiscMovingToAnotherGroup() = runTest {
        val dao = db.library()
        val folder = dao.insertFolder(LibraryFolderEntity(treeUri = "content://tree/psx", displayName = "PSX", addedAt = 0))
        // scan 1: the file was its own game
        dao.applyScan(folder, listOf(
            GameEntity(folderId = folder, groupKey = "loose", title = "Loose", discCount = 1, addedAt = 0) to listOf(disc(2))), 1)
        // scan 2: user renamed things; same document now belongs to "ff7" (unique document_uri must not clash)
        dao.applyScan(folder, listOf(
            GameEntity(folderId = folder, groupKey = "ff7", title = "FF7", discCount = 2, addedAt = 0) to listOf(disc(1), disc(2))), 2)
        val games = dao.observeGames().first()
        assertEquals(listOf("ff7"), games.map { it.game.groupKey })
        assertEquals(2, games.single().discs.size)
        assertEquals(2L, dao.folder(folder)!!.lastScanAt)
    }
}
