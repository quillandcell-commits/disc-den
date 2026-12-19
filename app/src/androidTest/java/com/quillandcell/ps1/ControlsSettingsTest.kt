package com.quillandcell.ps1

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.quillandcell.ps1.input.ControlGroup
import com.quillandcell.ps1.input.ControlsSettings
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ControlsSettingsTest {
    @Test fun layoutAndSlidersPersistAndResetPerOrientation() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        ctx.getSharedPreferences("controls", 0).edit().clear().commit()
        val a = ControlsSettings(ctx)
        a.update { it.copy(opacity = 0.8f, scale = 1.2f, haptics = false) }
        a.moveGroup(landscape = true, g = ControlGroup.FACE, dxDp = 10f, dyDp = -5f)
        a.moveGroup(landscape = true, g = ControlGroup.FACE, dxDp = 2f, dyDp = 1f)
        a.moveGroup(landscape = false, g = ControlGroup.DPAD, dxDp = 3f, dyDp = 3f)
        // drags are in-memory until the drag ends
        assertEquals(0f to 0f, ControlsSettings(ctx).state.value.offset(true, ControlGroup.FACE))
        a.persist()

        val b = ControlsSettings(ctx).state.value   // fresh instance reads prefs back
        assertEquals(0.8f, b.opacity, 0.001f)
        assertEquals(1.2f, b.scale, 0.001f)
        assertEquals(false, b.haptics)
        assertEquals(12f to -4f, b.offset(true, ControlGroup.FACE))
        assertEquals(3f to 3f, b.offset(false, ControlGroup.DPAD))

        ControlsSettings(ctx).resetLayout(landscape = true)
        val c = ControlsSettings(ctx).state.value
        assertEquals(0f to 0f, c.offset(true, ControlGroup.FACE))
        assertEquals(3f to 3f, c.offset(false, ControlGroup.DPAD))   // portrait untouched
    }
}
