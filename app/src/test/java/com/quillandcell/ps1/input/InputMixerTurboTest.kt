package com.quillandcell.ps1.input

import com.quillandcell.ps1.core.PadButtons as B
import org.junit.Assert.assertEquals
import org.junit.Test

class InputMixerTurboTest {
    @Test fun turboPressesImmediatelyThenAlternatesEachTick() {
        val sent = mutableListOf<Int>()
        val m = InputMixer { port, s -> if (port == 0) sent += s.buttons }
        m.setTouch(PadState(turbo = B.CROSS))
        assertEquals(B.CROSS, sent.last())
        m.tick(0); assertEquals(0, sent.last())
        m.tick(40); assertEquals(B.CROSS, sent.last())
        m.setTouch(PadState())
        assertEquals(0, sent.last())
    }

    @Test fun comboAndHeldButtonsAreNotPulsed() {
        val sent = mutableListOf<Int>()
        val m = InputMixer { port, s -> if (port == 0) sent += s.buttons }
        m.setTouch(PadState(buttons = B.L1 or B.R1, turbo = B.SQUARE))
        m.tick(0)
        assertEquals(B.L1 or B.R1, sent.last())
    }
}
