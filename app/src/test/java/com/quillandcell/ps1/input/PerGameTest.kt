package com.quillandcell.ps1.input

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PerGameTest {
    private val global = Controls(aspect = "ORIGINAL", smooth = true, ffSpeed = 3, opacity = 0.6f)

    @Test fun noOwnValuesMeansGlobal() {
        assertEquals(global, PerGame.overlay(global, emptyMap()))
    }

    @Test fun ownValuesWinOverGlobal() {
        val c = PerGame.overlay(global, mapOf(PerGame.ASPECT to "STRETCH", PerGame.SMOOTH to "false", PerGame.SCALE to "1.2"))
        assertEquals("STRETCH", c.aspect)
        assertFalse(c.smooth)
        assertEquals(1.2f, c.scale)
        assertEquals(3, c.ffSpeed)   // not overridden
    }

    @Test fun badOwnValueIsIgnored() {
        val c = PerGame.overlay(global, mapOf(PerGame.FF_SPEED to "fast", PerGame.SMOOTH to "maybe"))
        assertEquals(3, c.ffSpeed)
        assertTrue(c.smooth)
    }

    @Test fun editOfOwnedSettingUpdatesOwnValueOnly() {
        val own = mapOf(PerGame.ASPECT to "STRETCH")
        val edited = PerGame.overlay(global, own).copy(aspect = "INTEGER")
        val (g, o) = PerGame.split(global, own, edited)
        assertEquals("ORIGINAL", g.aspect)           // global untouched
        assertEquals("INTEGER", o[PerGame.ASPECT])
    }

    @Test fun editOfNotOwnedSettingGoesGlobal() {
        val own = mapOf(PerGame.ASPECT to "STRETCH")
        val edited = PerGame.overlay(global, own).copy(ffSpeed = 4, haptics = false)
        val (g, o) = PerGame.split(global, own, edited)
        assertEquals(4, g.ffSpeed)
        assertFalse(g.haptics)
        assertEquals("ORIGINAL", g.aspect)           // owned key keeps its global value
        assertEquals(own, o)
    }

    @Test fun everyKeyRoundTrips() {
        val c = Controls(aspect = "INTEGER", smooth = false, dithering = false, ffSpeed = 4, autoResume = AutoResume.OFF,
            opacity = 0.8f, scale = 0.85f, extraButton = ExtraButton.TURBO_CROSS)
        PerGame.KEYS.forEach { k ->
            assertEquals(k, PerGame.get(c, k), PerGame.get(PerGame.with(Controls(), k, PerGame.get(c, k)), k))
        }
    }
}
