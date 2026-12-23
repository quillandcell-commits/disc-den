package com.quillandcell.ps1.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CoverNamesTest {
    // Invented names (no real titles needed to test the matching rules).
    private val index = CoverNames.Index(sequenceOf(
        "Starlight Saga (USA) (Disc 1)\tSLUS-90001",
        "Starlight Saga (USA) (Disc 2)\tSLUS-90002",
        "Starlight Saga (Europe) (Disc 1)\tSLES-90001",
        "Starlight Saga (Japan) (Disc 1)\tSLPS-90001",
        "Neon Highway (USA)\tSCUS-90010",
        "Neon Highway (Europe)\tSCES-90010",
        "Neon Highway (USA) (Demo)\tSCUS-90011",
        "Legend of Pixels, The (USA)\tSLUS-90020",
        "Rock & Roll Racer (Europe)\tSLES-90030",
    ))

    @Test fun serialWins() {
        val m = index.find("SLES_900.01", listOf("whatever.chd"))!!
        assertEquals("Starlight Saga (Europe) (Disc 1)", m.name)
        assertEquals(CoverNames.How.SERIAL, m.how)
    }

    @Test fun exactRedumpFileName() {
        val m = index.find(null, listOf("Neon Highway (Europe) (Track 01).bin"))!!
        assertEquals("Neon Highway (Europe)", m.name)
        assertEquals(CoverNames.How.EXACT, m.how)
    }

    @Test fun fuzzyPrefersUsaAndDiscOneAndNoDemo() {
        assertEquals("Neon Highway (USA)", index.find(null, listOf("neon_highway.chd"))!!.name)
        assertEquals("Starlight Saga (USA) (Disc 1)", index.find(null, listOf("Starlight Saga (Disc 2).chd"))!!.name)
    }

    @Test fun fuzzyHonoursRegionTag() {
        assertEquals("Starlight Saga (Japan) (Disc 1)", index.find(null, listOf("Starlight Saga [Japan] (Japan).cue"))!!.name)
    }

    @Test fun articlesAndAmpersands() {
        assertEquals("Legend of Pixels, The (USA)", index.find(null, listOf("The Legend of Pixels.pbp"))!!.name)
        assertEquals("Rock & Roll Racer (Europe)", index.find(null, listOf("Rock and Roll Racer.chd"))!!.name)
    }

    @Test fun noMatch() = assertNull(index.find(null, listOf("Homebrew Thing.chd")))

    @Test fun serialNormalizing() {
        assertEquals("SLUS-01234", CoverNames.normalizeSerial("SLUS_012.34"))
        assertEquals("SLUS-01234", CoverNames.normalizeSerial("slus01234"))
        assertEquals("SCES-00001", CoverNames.normalizeSerial("SCES-00001"))
        assertNull(CoverNames.normalizeSerial("PSX.EXE"))
    }

    @Test fun systemCnf() {
        assertEquals("SLUS-00594", CoverNames.serialFromSystemCnf("BOOT = cdrom:\\SLUS_005.94;1\r\nTCB = 4\r\n"))
        assertEquals("SCES-01234", CoverNames.serialFromSystemCnf("BOOT=cdrom:SCES_012.34;1"))
        assertNull(CoverNames.serialFromSystemCnf("BOOT = cdrom:\\PSX.EXE;1"))
    }

    @Test fun thumbnailUrl() {
        assertEquals("Rock _ Roll_ Racer (Europe).png", CoverNames.thumbnailFile("Rock & Roll: Racer (Europe)"))
        assertEquals(CoverNames.THUMB_BASE + "Rock%20_%20Roll%20Racer%20%28Europe%29.png",
            CoverNames.thumbnailUrl("Rock & Roll Racer (Europe)"))
        assertEquals("https://raw.githubusercontent.com/", CoverNames.THUMB_BASE.substring(0, 34))
    }
}
