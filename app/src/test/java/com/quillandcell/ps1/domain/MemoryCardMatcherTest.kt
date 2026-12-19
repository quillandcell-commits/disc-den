package com.quillandcell.ps1.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryCardMatcherTest {
    private val games = listOf(
        MemoryCardMatcher.Game("legend", listOf("RPG/Legend of X (USA).chd", "Legend of X (USA)"), serial = "SLUS-00594"),
        MemoryCardMatcher.Game("saga", listOf("Saga/Star Saga (Disc 1).cue", "Saga/Star Saga (Disc 2).cue", "Star Saga: Part 2")),
        MemoryCardMatcher.Game("racer-us", listOf("Racer (USA).chd")),
        MemoryCardMatcher.Game("racer-eu", listOf("Racer (Europe).chd")),
    )

    @Test fun retroArchNameMatches() {
        val r = MemoryCardMatcher.match(listOf("Legend of X (USA).srm"), games)
        assertEquals(mapOf("Legend of X (USA).srm" to "legend"), r.matches)
    }

    @Test fun duckStationSlotOneAndSerialMatch() {
        val r = MemoryCardMatcher.match(listOf("SLUS-00594_1.mcd", "Star Saga (Disc 1)_1.mcd", "Star Saga (Disc 1)_2.mcd"), games)
        assertEquals("legend", r.matches["SLUS-00594_1.mcd"])
        assertEquals("saga", r.matches["Star Saga (Disc 1)_1.mcd"])
        assertEquals(listOf("Star Saga (Disc 1)_2.mcd"), r.slot2)
    }

    @Test fun discDenExportTitleWithUnderscoresMatches() {
        val r = MemoryCardMatcher.match(listOf("Star Saga_ Part 2.srm"), games)
        assertEquals("saga", r.matches["Star Saga_ Part 2.srm"])
    }

    @Test fun looseNameMatchesOnlyWhenUnambiguous() {
        val r = MemoryCardMatcher.match(listOf("Legend of X.mcr", "Racer.mcr"), games)
        assertEquals("legend", r.matches["Legend of X.mcr"])
        assertEquals(listOf("Racer.mcr"), r.unmatched)
    }

    @Test fun oneCardPerGameExactNameWins() {
        val r = MemoryCardMatcher.match(listOf("Legend of X.mcd", "Legend of X (USA).srm"), games)
        assertEquals("legend", r.matches["Legend of X (USA).srm"])
        assertEquals(listOf("Legend of X.mcd"), r.unmatched)
    }

    @Test fun nonCardsIgnoredAndUnknownReported() {
        val r = MemoryCardMatcher.match(listOf("readme.txt", "epsxe000.mcr"), games)
        assertTrue(r.matches.isEmpty())
        assertEquals(listOf("epsxe000.mcr"), r.unmatched)
    }

    @Test fun serialNormalisation() {
        assertEquals("SLUS00594", MemoryCardMatcher.serialIn("Legend [slus_005.94]"))
    }
}
