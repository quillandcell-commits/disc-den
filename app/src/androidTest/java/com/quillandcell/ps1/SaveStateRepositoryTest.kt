package com.quillandcell.ps1

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.quillandcell.ps1.core.CorePaths
import com.quillandcell.ps1.core.EmulatorSession
import com.quillandcell.ps1.core.SelfTest
import com.quillandcell.ps1.data.SaveStateRepository
import com.quillandcell.ps1.data.db.AppDatabase
import com.quillandcell.ps1.data.db.GameEntity
import com.quillandcell.ps1.data.db.LibraryFolderEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class SaveStateRepositoryTest {
    @Test fun saveLoadDeleteRoundTrip() = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).build()
        val folder = db.library().insertFolder(LibraryFolderEntity(treeUri = "t", displayName = "x", addedAt = 0))
        val gameId = db.library().replaceGame(GameEntity(folderId = folder, groupKey = "selftest", title = "Self-test",
            discCount = 1, addedAt = 0), emptyList())
        val repo = SaveStateRepository(db, CorePaths(ctx))
        val session = EmulatorSession.open(CorePaths(ctx), SelfTest.exeFile(ctx).absolutePath)
        try {
            assertTrue(repo.save(gameId, "selftest", 1, 1, session))
            val row = repo.observe(gameId).first().single()
            assertEquals(1, row.slot)
            assertTrue(File(row.statePath).length() > 1_000_000)          // ~4.4 MB PCSX state
            assertTrue(row.coreVersion.startsWith("PCSX-ReARMed"))
            assertEquals(SaveStateRepository.LoadResult.Ok, repo.load(row, session))
            assertTrue(repo.save(gameId, "selftest", 1, 1, session))       // overwrite keeps one row
            assertEquals(1, repo.observe(gameId).first().size)
            repo.delete(row)
            assertEquals(0, repo.observe(gameId).first().size)
            assertTrue(!File(row.statePath).exists())
        } finally {
            session.close()
            db.close()
        }
    }
}
