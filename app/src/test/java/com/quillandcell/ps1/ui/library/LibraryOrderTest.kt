package com.quillandcell.ps1.ui.library

import com.quillandcell.ps1.data.db.DiscEntity
import com.quillandcell.ps1.data.db.GameEntity
import com.quillandcell.ps1.data.db.GameWithDiscs
import org.junit.Assert.assertEquals
import org.junit.Test

class LibraryOrderTest {
    private fun g(id: Long, title: String, last: Long? = null, time: Long = 0, added: Long = 0, fav: Boolean = false) =
        GameWithDiscs(
            GameEntity(id = id, folderId = 1, groupKey = title.lowercase(), title = title, discCount = 1,
                lastPlayedAt = last, playTimeSec = time, favorite = fav, addedAt = added),
            listOf(DiscEntity(id = id, gameId = id, discNumber = 1, documentUri = "u$id", fileName = "$title.chd",
                format = "CHD", sizeBytes = 1, lastModified = 1)),
        )

    private val games = listOf(
        g(1, "neon highway", last = 300, time = 50, added = 10),
        g(2, "Crystal Caverns", last = null, time = 0, added = 30),
        g(3, "Pixel Meadow", last = 100, time = 900, added = 20, fav = true),
        g(4, "Starlight Saga", last = 200, time = 10, added = 40),
    )
    private fun ids(s: LibrarySort, q: String = "") = LibraryOrder.apply(games, q, s).map { it.game.id }

    @Test fun azFavouritesFirstThenCaseInsensitive() = assertEquals(listOf(3L, 2L, 1L, 4L), ids(LibrarySort.AZ))
    @Test fun recentlyPlayedNeverPlayedLast() = assertEquals(listOf(1L, 4L, 3L, 2L), ids(LibrarySort.RECENT))
    @Test fun mostPlayed() = assertEquals(listOf(3L, 1L, 4L, 2L), ids(LibrarySort.MOST_PLAYED))
    @Test fun recentlyAdded() = assertEquals(listOf(4L, 2L, 3L, 1L), ids(LibrarySort.ADDED))
    @Test fun searchTitleAndFileName() {
        assertEquals(listOf(2L), ids(LibrarySort.AZ, "cavern"))
        assertEquals(listOf(4L), ids(LibrarySort.AZ, "saga.chd"))
        assertEquals(emptyList<Long>(), ids(LibrarySort.AZ, "zzz"))
    }
}
