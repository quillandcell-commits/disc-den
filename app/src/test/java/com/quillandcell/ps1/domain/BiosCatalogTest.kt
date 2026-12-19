package com.quillandcell.ps1.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BiosCatalogTest {
    @Test fun md5OfKnownInput() {
        assertEquals("900150983cd24fb0d6963f7d28e17f72", BiosCatalog.md5("abc".byteInputStream()))
    }

    @Test fun recognisesScph5501ByHash() {
        val r = BiosCatalog.identify(BiosCatalog.BIOS_SIZE, "490F666E1AFB15B7362B406ED1CEA246")
        assertTrue(r is BiosCatalog.Result.Recognized)
        assertEquals("scph5501.bin", (r as BiosCatalog.Result.Recognized).bios.fileName)
    }

    @Test fun rightSizeUnknownHashIsFlaggedUnknown() {
        assertTrue(BiosCatalog.identify(BiosCatalog.BIOS_SIZE, "0".repeat(32)) is BiosCatalog.Result.UnknownDump)
    }

    @Test fun wrongSizeIsRejected() {
        assertTrue(BiosCatalog.identify(1234, "490f666e1afb15b7362b406ed1cea246") is BiosCatalog.Result.WrongSize)
    }

    @Test fun catalogHashesAreWellFormedAndUnique() {
        val hashes = BiosCatalog.known.map { it.md5 }
        assertTrue(hashes.all { it.matches(Regex("[0-9a-f]{32}")) })
        assertEquals(hashes.size, hashes.toSet().size)
    }
}
