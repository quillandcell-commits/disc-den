package com.quillandcell.ps1.input

import com.quillandcell.ps1.core.PadButtons as B
import org.junit.Assert.assertEquals
import org.junit.Test

class HotkeyFilterTest {
    private val fired = mutableListOf<Hotkey>()
    private val f = HotkeyFilter { fired += it }

    @Test fun selectAloneStillReachesTheGame() {
        assertEquals(B.SELECT, f.filter(B.SELECT))
        assertEquals(0, f.filter(0))
        assertEquals(emptyList<Hotkey>(), fired)
    }

    @Test fun selectR1QuickSavesAndHidesTheChord() {
        f.filter(B.SELECT)
        assertEquals(0, f.filter(B.SELECT or B.R1))           // game sees nothing
        assertEquals(listOf(Hotkey.QUICK_SAVE), fired)
        assertEquals(0, f.filter(B.R1))                       // still hidden until let go
        assertEquals(0, f.filter(0))
        assertEquals(B.R1, f.filter(B.R1))                    // a fresh R1 press is normal again
    }

    @Test fun selectL2HoldsRewindUntilReleased() {
        f.filter(B.SELECT)
        f.filter(B.SELECT or B.L2)
        f.filter(B.SELECT or B.L2)
        assertEquals(listOf(Hotkey.REWIND_START), fired)
        f.filter(B.SELECT)
        assertEquals(listOf(Hotkey.REWIND_START, Hotkey.REWIND_STOP), fired)
    }

    @Test fun otherButtonsPassThroughDuringAChord() {
        f.filter(B.SELECT)
        assertEquals(B.CROSS, f.filter(B.SELECT or B.R2 or B.CROSS))
        assertEquals(listOf(Hotkey.FAST_FORWARD_TOGGLE), fired)
    }

    @Test fun resetStopsAnActiveRewind() {
        f.filter(B.SELECT); f.filter(B.SELECT or B.L2)
        f.reset()
        assertEquals(Hotkey.REWIND_STOP, fired.last())
    }

    @Test fun selectPlusStartOpensMenuAndHidesBothFromTheGame() {
        val fired = mutableListOf<Hotkey>()
        val f = HotkeyFilter { fired += it }
        assertEquals(com.quillandcell.ps1.core.PadButtons.SELECT, f.filter(com.quillandcell.ps1.core.PadButtons.SELECT))
        val both = com.quillandcell.ps1.core.PadButtons.SELECT or com.quillandcell.ps1.core.PadButtons.START
        assertEquals(0, f.filter(both))
        assertEquals(listOf(Hotkey.MENU), fired)
    }
}
