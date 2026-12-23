package com.quillandcell.ps1.domain

/**
 * Reads the little metadata a PS1 disc image carries, without the emulator core (pure, unit-tested):
 *  - the serial in SYSTEM.CNF on a raw (.bin, 2352-byte sectors) or cooked (.iso, 2048) image;
 *  - a PSP "EBOOT" .pbp's PARAM.SFO disc id and its ICON0.PNG (the art embedded in the file).
 * CHD files are compressed and keep no serial outside the disc data, so they're matched by name.
 */
object DiscImage {
    /** Random access into a file: [len] bytes at [offset], or fewer/null at the end. */
    fun interface Reader { fun read(offset: Long, len: Int): ByteArray? }

    private val SYNC = byteArrayOf(0, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, 0)

    private class Layout(val sectorSize: Int, val dataOffset: Int)

    private fun layout(r: Reader): Layout? {
        val head = r.read(0, 16) ?: return null
        if (head.size >= 16 && head.copyOfRange(0, 12).contentEquals(SYNC)) {
            // Raw sectors: mode 1 user data starts at 16, mode 2 (XA, what PS1 uses) at 24.
            return Layout(2352, if (head[15].toInt() == 1) 16 else 24)
        }
        return Layout(2048, 0)
    }

    private fun sector(r: Reader, l: Layout, lba: Long): ByteArray? =
        r.read(lba * l.sectorSize + l.dataOffset, 2048)?.takeIf { it.size == 2048 }

    private fun le32(b: ByteArray, o: Int) = (b[o].toLong() and 0xFF) or ((b[o + 1].toLong() and 0xFF) shl 8) or
        ((b[o + 2].toLong() and 0xFF) shl 16) or ((b[o + 3].toLong() and 0xFF) shl 24)
    private fun le16(b: ByteArray, o: Int) = (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8)

    /** The text of SYSTEM.CNF in the image's root directory, or null. */
    fun systemCnf(r: Reader): String? {
        val l = layout(r) ?: return null
        val pvd = sector(r, l, 16) ?: return null
        if (pvd[0].toInt() != 1 || String(pvd, 1, 5, Charsets.US_ASCII) != "CD001") return null
        val rootLba = le32(pvd, 156 + 2)
        val rootLen = le32(pvd, 156 + 10).coerceAtMost(64L * 2048)
        var pos = 0L
        while (pos < rootLen) {
            val sec = sector(r, l, rootLba + pos / 2048) ?: return null
            var o = 0
            while (o < 2048) {
                val recLen = sec[o].toInt() and 0xFF
                if (recLen == 0) break                         // rest of this sector is padding
                if (o + 33 > 2048) break
                val nameLen = sec[o + 32].toInt() and 0xFF
                if (o + 33 + nameLen > 2048) break
                val name = String(sec, o + 33, nameLen, Charsets.US_ASCII).substringBefore(';')
                if (name.equals("SYSTEM.CNF", ignoreCase = true)) {
                    val lba = le32(sec, o + 2)
                    val size = le32(sec, o + 10).toInt().coerceIn(0, 2048)
                    val data = sector(r, l, lba) ?: return null
                    return String(data, 0, size, Charsets.ISO_8859_1)
                }
                o += recLen
            }
            pos += 2048
        }
        return null
    }

    fun serial(r: Reader): String? = systemCnf(r)?.let { CoverNames.serialFromSystemCnf(it) }

    // ---- PBP ------------------------------------------------------------------------

    /** Section offsets of a PBP: PARAM.SFO, ICON0.PNG, ICON1, PIC0, PIC1, SND0, DATA.PSP, DATA.PSAR. */
    class Pbp(val offsets: LongArray) {
        fun section(i: Int): LongRange = offsets[i] until offsets[i + 1]
        val paramSfo get() = section(0)
        val icon0 get() = section(1)
    }

    fun pbp(r: Reader): Pbp? {
        val h = r.read(0, 0x28) ?: return null
        if (h.size < 0x28 || h[0].toInt() != 0 || h[1] != 'P'.code.toByte() || h[2] != 'B'.code.toByte() || h[3] != 'P'.code.toByte()) return null
        val offs = LongArray(8) { le32(h, 8 + it * 4) }
        for (i in 1 until 8) if (offs[i] < offs[i - 1]) return null
        return Pbp(offs)
    }

    /** DISC_ID ("SLUS00594") from a PARAM.SFO blob. */
    fun sfoValue(sfo: ByteArray, wanted: String): String? {
        if (sfo.size < 20 || String(sfo, 1, 3, Charsets.US_ASCII) != "PSF") return null
        val keyTable = le32(sfo, 8).toInt()
        val dataTable = le32(sfo, 12).toInt()
        val count = le32(sfo, 16).toInt().coerceAtMost(256)
        for (i in 0 until count) {
            val e = 20 + i * 16
            if (e + 16 > sfo.size) return null
            val keyOff = keyTable + le16(sfo, e)
            val len = le32(sfo, e + 4).toInt()
            val dataOff = dataTable + le32(sfo, e + 12).toInt()
            var end = keyOff
            while (end < sfo.size && sfo[end].toInt() != 0) end++
            if (keyOff >= sfo.size) continue
            if (String(sfo, keyOff, end - keyOff, Charsets.US_ASCII) == wanted) {
                if (dataOff < 0 || dataOff + len > sfo.size) return null
                return String(sfo, dataOff, len, Charsets.UTF_8).trimEnd('\u0000').trim()
            }
        }
        return null
    }

    fun pbpSerial(r: Reader, p: Pbp): String? {
        val range = p.paramSfo
        val len = (range.last - range.first + 1).toInt()
        if (len !in 20..65536) return null
        val sfo = r.read(range.first, len) ?: return null
        return CoverNames.normalizeSerial(sfoValue(sfo, "DISC_ID"))
    }

    private val PNG_MAGIC = byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte())

    /** The ICON0.PNG bytes embedded in a PBP (the game's own icon art), or null if it has none. */
    fun pbpIcon(r: Reader, p: Pbp): ByteArray? {
        val range = p.icon0
        val len = (range.last - range.first + 1).toInt()
        if (len !in 64..(2 * 1024 * 1024)) return null
        val png = r.read(range.first, len) ?: return null
        return png.takeIf { it.size == len && it.copyOfRange(0, 4).contentEquals(PNG_MAGIC) }
    }
}
