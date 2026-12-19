package com.quillandcell.ps1.domain

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MemoryCardFormatTest {
    private fun card() = ByteArray(MemoryCardFormat.CARD_SIZE).also { it[0] = 'M'.code.toByte(); it[1] = 'C'.code.toByte(); it[500] = 7 }

    @Test fun rawCardIsAccepted() {
        val c = card()
        assertArrayEquals(c, MemoryCardFormat.extract(c))
    }

    @Test fun dexDriveHeaderIsStripped() {
        val c = card()
        val gme = ByteArray(3904) + c
        assertArrayEquals(c, MemoryCardFormat.extract(gme))
    }

    @Test fun wrongSizeOrMagicIsRejected() {
        assertNull(MemoryCardFormat.extract(ByteArray(1000)))
        assertNull(MemoryCardFormat.extract(ByteArray(MemoryCardFormat.CARD_SIZE)))   // no "MC"
    }
}
