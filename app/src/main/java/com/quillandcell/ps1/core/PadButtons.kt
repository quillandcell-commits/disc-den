package com.quillandcell.ps1.core

/** Bit positions = libretro RETRO_DEVICE_ID_JOYPAD_* (PlayStation labels). */
object PadButtons {
    const val CROSS = 1 shl 0      // B
    const val SQUARE = 1 shl 1     // Y
    const val SELECT = 1 shl 2
    const val START = 1 shl 3
    const val UP = 1 shl 4
    const val DOWN = 1 shl 5
    const val LEFT = 1 shl 6
    const val RIGHT = 1 shl 7
    const val CIRCLE = 1 shl 8     // A
    const val TRIANGLE = 1 shl 9   // X
    const val L1 = 1 shl 10
    const val R1 = 1 shl 11
    const val L2 = 1 shl 12
    const val R2 = 1 shl 13
    const val L3 = 1 shl 14
    const val R3 = 1 shl 15
}
