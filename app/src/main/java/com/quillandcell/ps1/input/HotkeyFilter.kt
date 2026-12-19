package com.quillandcell.ps1.input

import com.quillandcell.ps1.core.PadButtons

enum class Hotkey { FAST_FORWARD_TOGGLE, REWIND_START, REWIND_STOP, QUICK_SAVE, QUICK_LOAD, MENU }

/**
 * Controller hotkeys while playing (hold SELECT, then press):
 *   Select+R2 = fast-forward on/off   Select+L2 = rewind while held
 *   Select+R1 = quick save            Select+L1 = quick load
 *   Select+Start = pause menu (handhelds whose Home key the system keeps for itself)
 *
 * Buttons used in a chord are hidden from the game until released, so the game never sees
 * a stray R1/L1. SELECT on its own still reaches the game normally. Pure logic (unit-tested).
 */
class HotkeyFilter(private val onHotkey: (Hotkey) -> Unit) {
    private var prev = 0
    private var suppressed = 0
    private var rewinding = false

    /** @return the button mask the game should see. */
    fun filter(raw: Int): Int {
        val newly = raw and prev.inv()
        if (raw and PadButtons.SELECT != 0) {
            for ((bit, hk) in CHORDS) {
                if (newly and bit != 0) {
                    suppressed = suppressed or PadButtons.SELECT or bit
                    if (hk == Hotkey.REWIND_START) rewinding = true
                    onHotkey(hk)
                }
            }
        }
        if (rewinding && (raw and PadButtons.L2 == 0 || raw and PadButtons.SELECT == 0)) {
            rewinding = false
            onHotkey(Hotkey.REWIND_STOP)
        }
        suppressed = suppressed and raw            // stop hiding buttons once they're let go
        prev = raw
        return raw and suppressed.inv()
    }

    fun reset() {
        if (rewinding) onHotkey(Hotkey.REWIND_STOP)
        rewinding = false
        prev = 0
        suppressed = 0
    }

    companion object {
        val CHORDS = listOf(
            PadButtons.R2 to Hotkey.FAST_FORWARD_TOGGLE,
            PadButtons.L2 to Hotkey.REWIND_START,
            PadButtons.R1 to Hotkey.QUICK_SAVE,
            PadButtons.L1 to Hotkey.QUICK_LOAD,
            PadButtons.START to Hotkey.MENU,
        )
    }
}
