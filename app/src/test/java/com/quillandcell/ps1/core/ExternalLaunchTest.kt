package com.quillandcell.ps1.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ExternalLaunchTest {
    @Test fun sharedStoragePathsMapToStorageProviderIds() {
        assertEquals("primary:ROMs/psx/Game.chd", ExternalLaunch.pathToDocId("/storage/emulated/0/ROMs/psx/Game.chd"))
        assertEquals("primary:ROMs/Game.cue", ExternalLaunch.pathToDocId("/sdcard//ROMs/Game.cue"))
        assertEquals("1A2B-3C4D:psx/Game.m3u", ExternalLaunch.pathToDocId("/storage/1A2B-3C4D/psx/Game.m3u"))
        assertNull(ExternalLaunch.pathToDocId("/data/data/other/Game.chd"))
    }
}
