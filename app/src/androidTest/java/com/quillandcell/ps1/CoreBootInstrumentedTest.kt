package com.quillandcell.ps1

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.quillandcell.ps1.core.SelfTest
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Phase 1 acceptance test ON THE DEVICE: the arm64/x86_64 core built by Gradle,
 * loaded through our JNI bridge, boots the bundled homebrew on the HLE BIOS.
 */
@RunWith(AndroidJUnit4::class)
class CoreBootInstrumentedTest {
    @Test fun selfTestBootsWithPictureSoundAndSaveStates() = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val r = SelfTest.run(ctx, frames = 180)
        assertTrue("core error: ${r.error}", r.ok)
        assertEquals(320, r.width)
        assertEquals(240, r.height)
        assertEquals("background colour", 0xFF0000, r.cornerRgb)
        assertEquals("centre box colour", 0x0000FF, r.centerRgb)
        assertEquals(180, r.videoFrames)
        assertTrue("SPU tone missing (rms ${r.audioRms})", r.audioOk)
        assertTrue("save state round trip", r.stateBytes > 0 && r.stateRoundTrip)
    }
}
