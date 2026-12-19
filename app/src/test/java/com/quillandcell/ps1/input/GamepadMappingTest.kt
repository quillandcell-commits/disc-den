package com.quillandcell.ps1.input

import android.view.KeyEvent
import com.quillandcell.ps1.core.PadButtons as B
import org.junit.Assert.assertEquals
import org.junit.Test

/** Positional mapping: bottom face button = Cross on Xbox, DualSense, 8BitDo (X-input), Backbone... */
class GamepadMappingTest {
    @Test fun faceButtonsArePositional() {
        assertEquals(B.CROSS, GamepadInput.keyToButton(KeyEvent.KEYCODE_BUTTON_A))
        assertEquals(B.CIRCLE, GamepadInput.keyToButton(KeyEvent.KEYCODE_BUTTON_B))
        assertEquals(B.SQUARE, GamepadInput.keyToButton(KeyEvent.KEYCODE_BUTTON_X))
        assertEquals(B.TRIANGLE, GamepadInput.keyToButton(KeyEvent.KEYCODE_BUTTON_Y))
    }

    @Test fun shouldersSticksAndSystemButtons() {
        assertEquals(B.L1, GamepadInput.keyToButton(KeyEvent.KEYCODE_BUTTON_L1))
        assertEquals(B.R2, GamepadInput.keyToButton(KeyEvent.KEYCODE_BUTTON_R2))
        assertEquals(B.L3, GamepadInput.keyToButton(KeyEvent.KEYCODE_BUTTON_THUMBL))
        assertEquals(B.START, GamepadInput.keyToButton(KeyEvent.KEYCODE_BUTTON_START))
        assertEquals(B.SELECT, GamepadInput.keyToButton(KeyEvent.KEYCODE_BUTTON_SELECT))
    }

    @Test fun dpadIncludingDiagonalKeys() {
        assertEquals(B.UP, GamepadInput.keyToButton(KeyEvent.KEYCODE_DPAD_UP))
        assertEquals(B.DOWN or B.RIGHT, GamepadInput.keyToButton(KeyEvent.KEYCODE_DPAD_DOWN_RIGHT))
    }

    @Test fun unrelatedKeysAreIgnored() {
        assertEquals(0, GamepadInput.keyToButton(KeyEvent.KEYCODE_VOLUME_UP))
        assertEquals(0, GamepadInput.keyToButton(KeyEvent.KEYCODE_A))
    }

    @Test fun nintendoLayoutSwapsFaceButtonsOnly() {
        val c = Controls(nintendoLayout = true)
        assertEquals(B.CIRCLE, GamepadInput.mapKey(KeyEvent.KEYCODE_BUTTON_A, c))
        assertEquals(B.CROSS, GamepadInput.mapKey(KeyEvent.KEYCODE_BUTTON_B, c))
        assertEquals(B.TRIANGLE, GamepadInput.mapKey(KeyEvent.KEYCODE_BUTTON_X, c))
        assertEquals(B.SQUARE, GamepadInput.mapKey(KeyEvent.KEYCODE_BUTTON_Y, c))
        assertEquals(B.L1, GamepadInput.mapKey(KeyEvent.KEYCODE_BUTTON_L1, c))
    }

    @Test fun customRemapWinsOverLayout() {
        val c = Controls(nintendoLayout = true, keyMap = mapOf(KeyEvent.KEYCODE_BUTTON_A to B.START, KeyEvent.KEYCODE_BUTTON_L1 to 0))
        assertEquals(B.START, GamepadInput.mapKey(KeyEvent.KEYCODE_BUTTON_A, c))
        assertEquals(0, GamepadInput.mapKey(KeyEvent.KEYCODE_BUTTON_L1, c))
        assertEquals(B.CROSS, GamepadInput.mapKey(KeyEvent.KEYCODE_BUTTON_B, c))
    }
}
