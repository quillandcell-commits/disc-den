package com.quillandcell.ps1.domain

/** Minimal PS-X EXE header check for homebrew executables. */
object PsExe {
    const val HEADER_SIZE = 2048

    data class Header(val pc: Long, val loadAddress: Long, val textSize: Long)

    fun parse(bytes: ByteArray): Header? {
        if (bytes.size < HEADER_SIZE) return null
        if (String(bytes, 0, 8, Charsets.US_ASCII) != "PS-X EXE") return null
        fun u32(o: Int) = (bytes[o].toLong() and 0xFF) or ((bytes[o + 1].toLong() and 0xFF) shl 8) or
            ((bytes[o + 2].toLong() and 0xFF) shl 16) or ((bytes[o + 3].toLong() and 0xFF) shl 24)
        val h = Header(pc = u32(0x10), loadAddress = u32(0x18), textSize = u32(0x1C))
        val ramOk = h.loadAddress in 0x80000000L..0x801FFFFFL || h.loadAddress in 0x00000000L..0x001FFFFFL
        return if (ramOk && h.textSize > 0 && h.textSize % 2048 == 0L) h else null
    }
}
