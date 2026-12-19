package com.quillandcell.ps1.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ParsersTest {
    @Test fun m3uSkipsCommentsBomAndBlankLines() {
        val text = "﻿#EXTM3U\r\nDisc 1.chd\r\n\r\n  sub\\Disc 2.chd  \r\n"
        assertEquals(listOf("Disc 1.chd", "sub/Disc 2.chd"), M3uParser.parse(text))
    }

    @Test fun m3uRoundTrip() {
        val discs = listOf("A (Disc 1).chd", "A (Disc 2).chd")
        assertEquals(discs, M3uParser.parse(M3uParser.write(discs)))
    }

    @Test fun cueQuotedAndUnquoted() {
        val cue = """
            FILE "Game (Track 1).bin" BINARY
              TRACK 01 MODE2/2352
                INDEX 01 00:00:00
            FILE track2.bin BINARY
              TRACK 02 AUDIO
        """.trimIndent()
        assertEquals(listOf("Game (Track 1).bin", "track2.bin"), CueParser.referencedFiles(cue))
    }

    @Test fun formatDetection() {
        assertEquals(GameFormat.CHD, GameFormat.of("x.CHD"))
        assertEquals(GameFormat.PBP, GameFormat.of("EBOOT.PBP"))
        assertEquals(GameFormat.M3U, GameFormat.of("a.m3u"))
        assertNull(GameFormat.of("notes.txt"))
    }

    @Test fun psExeHeader() {
        val ok = ByteArray(4096).also {
            "PS-X EXE".toByteArray().copyInto(it)
            it[0x18 + 2] = 0x01; it[0x18 + 3] = 0x80.toByte()        // load 0x80010000
            it[0x1C + 1] = 0x08                                        // size 2048
        }
        assertNotNull(PsExe.parse(ok))
        assertNull(PsExe.parse(ByteArray(4096)))
        assertNull(PsExe.parse(ByteArray(10)))
    }
}
