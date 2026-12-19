package com.quillandcell.ps1

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.quillandcell.ps1.core.CorePaths
import com.quillandcell.ps1.data.MemoryCardManager
import com.quillandcell.ps1.domain.MemoryCardFormat
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class MemoryCardManagerTest {
    @Test fun exportThenImportRoundTripsAndRejectsJunk(): Unit = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val mgr = MemoryCardManager(ctx, CorePaths(ctx))
        val card = ByteArray(MemoryCardFormat.CARD_SIZE).also { it[0] = 'M'.code.toByte(); it[1] = 'C'.code.toByte(); it[1234] = 42 }
        mgr.cardFile("test game a").writeBytes(card)

        val exported = File(ctx.cacheDir, "export_test.srm").apply { delete() }
        assertTrue(mgr.export("test game a", Uri.fromFile(exported)).isSuccess)
        assertArrayEquals(card, exported.readBytes())

        assertTrue(mgr.import("test game b", Uri.fromFile(exported)).isSuccess)
        assertArrayEquals(card, mgr.cardFile("test game b").readBytes())

        val junk = File(ctx.cacheDir, "junk.bin").apply { writeBytes(ByteArray(5000)) }
        assertTrue(mgr.import("test game b", Uri.fromFile(junk)).isFailure)
        assertArrayEquals(card, mgr.cardFile("test game b").readBytes())   // untouched on failure

        mgr.cardFile("test game a").delete(); mgr.cardFile("test game b").delete()
    }
}
