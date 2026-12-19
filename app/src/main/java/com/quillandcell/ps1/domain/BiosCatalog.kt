package com.quillandcell.ps1.domain

import java.io.InputStream
import java.security.MessageDigest

/**
 * Known-good PS1 BIOS dumps, identified by MD5. The app NEVER ships BIOS files:
 * the user imports their own; we only verify the hash and copy it into the
 * core's system directory. Without one, the core's built-in HLE BIOS is used.
 */
object BiosCatalog {
    enum class Region { NTSC_U, PAL, NTSC_J, ANY }

    data class KnownBios(val fileName: String, val model: String, val region: Region, val md5: String)

    // Only file names PCSX-ReARMed searches for (frontend/libretro.c). Hashes match the
    // libretro core-info / Recalbox / Batocera tables.
    val known: List<KnownBios> = listOf(
        KnownBios("scph5501.bin", "SCPH-5501", Region.NTSC_U, "490f666e1afb15b7362b406ed1cea246"),
        KnownBios("scph1001.bin", "SCPH-1001", Region.NTSC_U, "924e392ed05558ffdb115408c263dccf"),
        KnownBios("scph1001.bin", "SCPH-1001 (v2.0)", Region.NTSC_U, "dc2b9bf8da62ec93e868cfd29f0d067d"),
        KnownBios("scph7001.bin", "SCPH-7001", Region.NTSC_U, "1e68c231d0896b7eadcad1d7d8e76129"),
        KnownBios("scph101.bin", "SCPH-101 (PS one)", Region.NTSC_U, "6e3735ff4c7dc899ee98981385f6f3d0"),
        KnownBios("scph5502.bin", "SCPH-5502", Region.PAL, "32736f17079d0b2b7024407c39bd3050"),
        KnownBios("scph5500.bin", "SCPH-5500", Region.NTSC_J, "8dd7d5296a650fac7319bce665a6a53c"),
        KnownBios("psxonpsp660.bin", "PSP-extracted (region-free)", Region.ANY, "c53ca5908936d412331790f4426c6c33"),
    )

    const val BIOS_SIZE = 512 * 1024L

    sealed interface Result {
        data class Recognized(val bios: KnownBios) : Result
        data class UnknownDump(val md5: String) : Result      // right size, unknown hash: rejected on import
        data class WrongSize(val size: Long) : Result         // not a PS1 BIOS
    }

    fun md5(input: InputStream): String {
        val digest = MessageDigest.getInstance("MD5")
        val buf = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            digest.update(buf, 0, n)
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun identify(size: Long, md5: String): Result {
        if (size != BIOS_SIZE) return Result.WrongSize(size)
        val hit = known.firstOrNull { it.md5.equals(md5, ignoreCase = true) }
        return if (hit != null) Result.Recognized(hit) else Result.UnknownDump(md5.lowercase())
    }
}
