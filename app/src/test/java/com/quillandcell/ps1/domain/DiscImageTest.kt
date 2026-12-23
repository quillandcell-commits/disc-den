package com.quillandcell.ps1.domain

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DiscImageTest {
    private fun reader(bytes: ByteArray) = DiscImage.Reader { off, len ->
        if (off >= bytes.size) null else bytes.copyOfRange(off.toInt(), minOf(bytes.size, (off + len).toInt()))
    }

    private fun putLe32(b: ByteArray, o: Int, v: Int) { for (i in 0..3) b[o + i] = (v shr (8 * i)).toByte() }

    /** A tiny ISO 9660 image: PVD at 16, root dir at 18, SYSTEM.CNF at 19. */
    private fun cookedIso(cnf: String, extraFirst: String? = null): ByteArray {
        val img = ByteArray(20 * 2048)
        val pvd = 16 * 2048
        img[pvd] = 1; "CD001".toByteArray().copyInto(img, pvd + 1)
        putLe32(img, pvd + 156 + 2, 18); putLe32(img, pvd + 156 + 10, 2048)
        var o = 18 * 2048
        fun rec(name: String, lba: Int, size: Int) {
            val n = name.toByteArray()
            val len = 33 + n.size + (if ((33 + n.size) % 2 == 1) 1 else 0)
            img[o] = len.toByte(); putLe32(img, o + 2, lba); putLe32(img, o + 10, size)
            img[o + 32] = n.size.toByte(); n.copyInto(img, o + 33); o += len
        }
        rec("\u0000", 18, 2048)
        extraFirst?.let { rec(it, 0, 0) }
        val data = cnf.toByteArray()
        rec("SYSTEM.CNF;1", 19, data.size)
        data.copyInto(img, 19 * 2048)
        return img
    }

    /** Same image as raw mode 2 sectors (2352 bytes: sync, header, 8-byte subheader, data, EDC/ECC). */
    private fun raw(cooked: ByteArray): ByteArray {
        val n = cooked.size / 2048
        val out = ByteArray(n * 2352)
        for (s in 0 until n) {
            val base = s * 2352
            out[base] = 0; for (i in 1..10) out[base + i] = -1; out[base + 11] = 0
            out[base + 15] = 2
            cooked.copyInto(out, base + 24, s * 2048, s * 2048 + 2048)
        }
        return out
    }

    @Test fun serialFromCookedIso() =
        assertEquals("SLUS-90001", DiscImage.serial(reader(cookedIso("BOOT = cdrom:\\SLUS_900.01;1\r\n", extraFirst = "ABC.TXT;1"))))

    @Test fun serialFromRawBin() =
        assertEquals("SCES-90010", DiscImage.serial(reader(raw(cookedIso("BOOT=cdrom:\\SCES_900.10;1")))))

    @Test fun homebrewWithoutSerial() = assertNull(DiscImage.serial(reader(cookedIso("BOOT = cdrom:\\PSX.EXE;1"))))

    @Test fun notAnIso() = assertNull(DiscImage.serial(reader(ByteArray(40000))))

    @Test fun pbpIconAndDiscId() {
        val sfo = buildSfo("DISC_ID" to "SLUS90020", "TITLE" to "Test")
        val icon = byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte()) + ByteArray(100) { 7 }
        val header = ByteArray(0x28)
        "\u0000PBP".toByteArray().copyInto(header)
        val sfoOff = 0x28; val iconOff = sfoOff + sfo.size; val end = iconOff + icon.size
        val offs = intArrayOf(sfoOff, iconOff, end, end, end, end, end, end)
        offs.forEachIndexed { i, v -> putLe32(header, 8 + i * 4, v) }
        val file = header + sfo + icon + ByteArray(16)
        val r = reader(file)
        val p = DiscImage.pbp(r)!!
        assertEquals("SLUS-90020", DiscImage.pbpSerial(r, p))
        assertArrayEquals(icon, DiscImage.pbpIcon(r, p))
    }

    @Test fun pbpWithoutIcon() {
        val header = ByteArray(0x28)
        "\u0000PBP".toByteArray().copyInto(header)
        for (i in 0 until 8) putLe32(header, 8 + i * 4, 0x28)
        val r = reader(header + ByteArray(8))
        assertNull(DiscImage.pbpIcon(r, DiscImage.pbp(r)!!))
    }

    private fun buildSfo(vararg entries: Pair<String, String>): ByteArray {
        val keys = java.io.ByteArrayOutputStream(); val data = java.io.ByteArrayOutputStream()
        val idx = ByteArray(entries.size * 16)
        entries.forEachIndexed { i, (k, v) ->
            val kOff = keys.size(); keys.write(k.toByteArray()); keys.write(0)
            val vb = v.toByteArray() + 0; val dOff = data.size(); data.write(vb)
            val e = i * 16
            idx[e] = kOff.toByte(); idx[e + 1] = (kOff shr 8).toByte()
            idx[e + 2] = 4; idx[e + 3] = 2
            putLe32(idx, e + 4, vb.size); putLe32(idx, e + 8, vb.size); putLe32(idx, e + 12, dOff)
        }
        val keyStart = 20 + idx.size; val dataStart = keyStart + keys.size()
        val h = ByteArray(20); "\u0000PSF".toByteArray().copyInto(h)
        putLe32(h, 4, 0x101); putLe32(h, 8, keyStart); putLe32(h, 12, dataStart); putLe32(h, 16, entries.size)
        return h + idx + keys.toByteArray() + data.toByteArray()
    }
}
