package com.quillandcell.ps1.core

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Headless boot of the bundled, original (CC0) homebrew `selftest/ps1emu_selftest.exe`:
 * expects a red 320x240 screen with a blue box in the middle and an audible SPU tone.
 */
object SelfTest {
    data class Result(
        val ok: Boolean, val error: String?, val width: Int, val height: Int,
        val centerRgb: Int, val cornerRgb: Int, val videoFrames: Int, val audioFrames: Int,
        val audioRms: Double, val fps: Double, val sampleRate: Double, val stateBytes: Long,
        val stateRoundTrip: Boolean,
    ) {
        val pictureOk get() = width == 320 && height == 240 && cornerRgb == 0xFF0000 && centerRgb == 0x0000FF
        val audioOk get() = audioRms > 1000 && videoFrames > 0 &&
            kotlin.math.abs(audioFrames.toDouble() / videoFrames - sampleRate / fps) < 20
        val passed get() = ok && pictureOk && audioOk && stateBytes > 0 && stateRoundTrip
    }

    fun exeFile(context: Context): File {
        val out = File(context.cacheDir, "selftest/ps1emu_selftest.exe")
        out.parentFile?.mkdirs()   // 4 KB: always refresh so app updates never test a stale copy
        context.assets.open("selftest/ps1emu_selftest.exe").use { i -> out.outputStream().use { i.copyTo(it) } }
        return out
    }

    suspend fun run(context: Context, frames: Int = 180): Result = withContext(Dispatchers.IO) {
      EmulatorSession.lifecycle.withLock {   // the core is a singleton: never overlap a game session
        NativeBridge.load()
        val work = File(context.cacheDir, "selftest/work").apply { mkdirs() }
        val err = arrayOfNulls<String>(1)
        val v = NativeBridge.nativeSelfTest(NativeBridge.CORE_LIB, exeFile(context).absolutePath,
            work.absolutePath, frames, err)
        Result(ok = v[0] == 1.0, error = err[0], width = v[1].toInt(), height = v[2].toInt(),
            centerRgb = v[3].toInt(), cornerRgb = v[4].toInt(), videoFrames = v[5].toInt(),
            audioFrames = v[6].toInt(), audioRms = v[7], fps = v[8], sampleRate = v[9],
            stateBytes = v[10].toLong(), stateRoundTrip = v[11] == 1.0)
      }
    }
}
