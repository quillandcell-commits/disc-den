package com.quillandcell.ps1.input

import com.quillandcell.ps1.core.PadButtons as B
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PadGeometryTest {
    @Test fun dpadEightWayAndDeadZone() {
        assertEquals(0, PadGeometry.dpadMask(2f, 2f, 100f))
        assertEquals(B.UP, PadGeometry.dpadMask(0f, -60f, 100f))
        assertEquals(B.RIGHT, PadGeometry.dpadMask(60f, 5f, 100f))
        assertEquals(B.DOWN or B.LEFT, PadGeometry.dpadMask(-50f, 50f, 100f))
        assertEquals(B.UP or B.RIGHT, PadGeometry.dpadMask(45f, -45f, 100f))
    }

    @Test fun faceButtonsAndRollingThumb() {
        assertEquals(B.CROSS, PadGeometry.faceMask(0f, 48f, 48f, 36f))
        assertEquals(B.TRIANGLE, PadGeometry.faceMask(3f, -50f, 48f, 36f))
        // between cross and circle -> both (thumb roll)
        assertEquals(B.CROSS or B.CIRCLE, PadGeometry.faceMask(24f, 24f, 48f, 36f))
        assertEquals(0, PadGeometry.faceMask(0f, 0f, 48f, 36f))
    }

    @Test fun touchStickClampsToBase() {
        assertEquals(32767 to 0, PadGeometry.stickValue(500f, 0f, 50f))
        assertEquals(0 to -16383, PadGeometry.stickValue(0f, -25f, 50f))   // half deflection
        val (x, y) = PadGeometry.stickValue(100f, 100f, 50f)
        assertTrue(x in 23160..23180 && y in 23160..23180)   // 45 degrees on the rim
    }

    @Test fun physicalStickDeadZoneIsRadialAndRescaled() {
        assertEquals(0 to 0, PadGeometry.physicalStick(0.1f, 0.1f))
        assertEquals(32767 to 0, PadGeometry.physicalStick(1f, 0f))
        val (x, _) = PadGeometry.physicalStick(0.2f, 0f)
        assertTrue(x in 1..3000)   // just past the dead zone = small, not a jump
    }

    @Test fun oppositeDirectionsCancel() {
        assertEquals(B.UP, PadGeometry.cleanDpad(B.LEFT or B.RIGHT or B.UP))
        assertEquals(B.CROSS, PadGeometry.cleanDpad(B.UP or B.DOWN or B.CROSS))
    }

    @Test fun mixerMergesAndOnlySendsChanges() {
        val sent = mutableListOf<Pair<Int, PadState>>()
        val mixer = InputMixer { port, s -> sent += port to s }
        mixer.setTouch(PadState(buttons = B.CROSS))
        mixer.setPhysical(0, PadState(buttons = B.START, lx = 1000))
        mixer.setPhysical(0, PadState(buttons = B.START, lx = 1000))   // duplicate: not re-sent
        assertEquals(2, sent.size)
        assertEquals(B.CROSS or B.START, sent.last().second.buttons)
        assertEquals(1000, sent.last().second.lx)
        mixer.setPhysical(1, PadState(buttons = B.CIRCLE))
        assertEquals(1, sent.last().first)
    }

    @Test fun analogTogglePulsesTheChordThenReleases() {
        var last = PadState()
        val mixer = InputMixer { _, s -> last = s }
        val now = System.currentTimeMillis()
        mixer.pulseAnalogToggle(now)
        assertEquals(InputMixer.ANALOG_CHORD, last.buttons and InputMixer.ANALOG_CHORD)
        mixer.tick(now + InputMixer.ANALOG_PULSE_MS + 1)
        assertEquals(0, last.buttons)
    }
}
