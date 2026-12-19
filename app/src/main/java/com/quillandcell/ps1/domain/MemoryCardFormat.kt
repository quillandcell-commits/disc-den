package com.quillandcell.ps1.domain

/**
 * PS1 memory card images. The raw card is 128 KB (16 blocks x 8 KB) and starts with "MC".
 * Also accepts the DexDrive (.gme) format, which is the raw card behind a 3904-byte header.
 */
object MemoryCardFormat {
    const val CARD_SIZE = 128 * 1024
    private const val GME_HEADER = 3904
    const val MAX_FILE = CARD_SIZE + GME_HEADER

    /** Returns the raw 128 KB card, or null if [bytes] isn't a PS1 memory card. */
    fun extract(bytes: ByteArray): ByteArray? {
        fun isCard(off: Int) = bytes.size >= off + CARD_SIZE && bytes[off] == 'M'.code.toByte() && bytes[off + 1] == 'C'.code.toByte()
        return when {
            bytes.size == CARD_SIZE && isCard(0) -> bytes
            bytes.size == CARD_SIZE + GME_HEADER && isCard(GME_HEADER) -> bytes.copyOfRange(GME_HEADER, GME_HEADER + CARD_SIZE)
            else -> null
        }
    }
}
