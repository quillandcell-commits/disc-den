package com.quillandcell.ps1.core

import android.view.Surface

/**
 * JNI declarations for libps1bridge.so. Only [EmulatorSession] and [SelfTest]
 * should call these directly.
 */
internal object NativeBridge {
    /** Bare soname: the Android linker finds it inside our APK; loaded first by [load]. */
    const val CORE_LIB = "libpcsx_rearmed_libretro.so"

    @Volatile private var loaded = false

    fun load() {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            System.loadLibrary("pcsx_rearmed_libretro")  // GPL core (from :core-pcsx)
            System.loadLibrary("ps1bridge")              // our frontend; dlopen()s the core by name
            nativeInitLogging()
            nativeInstallSafVfs()                         // "/saf/..." paths -> SafVfs (SAF file descriptors)
            loaded = true
        }
    }

    external fun nativeInitLogging()
    external fun nativeInstallSafVfs()
    external fun nativeFlushMemoryCard(handle: Long): Boolean
    external fun nativeCreate(coreLib: String, systemDir: String, saveDir: String, errorOut: Array<String?>): Long
    external fun nativeSetOption(handle: Long, key: String, value: String)
    external fun nativeLoadGame(handle: Long, path: String, memoryCardPath: String): String?
    external fun nativeStart(handle: Long)
    external fun nativeSetPaused(handle: Long, paused: Boolean)
    external fun nativeDestroy(handle: Long)
    external fun nativeSetSurface(handle: Long, surface: Surface?)
    external fun nativeSetButtons(handle: Long, port: Int, mask: Int)
    external fun nativeSetAnalog(handle: Long, port: Int, stick: Int, x: Int, y: Int)
    external fun nativeSetFastForward(handle: Long, on: Boolean)
    external fun nativeSetFastForwardSpeed(handle: Long, speed: Int)
    external fun nativeSetCheats(handle: Long, codes: Array<String>): Boolean
    external fun nativeSetSmoothing(handle: Long, on: Boolean)
    external fun nativeSaveState(handle: Long, path: String): Boolean
    external fun nativeLoadState(handle: Long, path: String): Boolean
    external fun nativeDiscCount(handle: Long): Int
    external fun nativeCurrentDisc(handle: Long): Int
    external fun nativeSwapDisc(handle: Long, index: Int): Boolean
    external fun nativeReset(handle: Long)
    external fun nativeMeasuredFps(handle: Long): Float
    external fun nativeSetControllerType(handle: Long, port: Int, device: Int)
    external fun nativeGetRumble(handle: Long, port: Int): Int
    external fun nativeSetShader(handle: Long, mode: Int)
    external fun nativeSetRewindEnabled(handle: Long, on: Boolean, maxMb: Int, interval: Int)
    external fun nativeSetRewinding(handle: Long, on: Boolean)
    external fun nativeScreenshot(handle: Long): IntArray?
    external fun nativeCoreVersion(handle: Long): String
    external fun nativeReloadMemoryCard(handle: Long): Boolean
    external fun nativeSetAspectMode(handle: Long, mode: Int)
    external fun nativeSelfTest(coreLib: String, exePath: String, workDir: String, frames: Int, errorOut: Array<String?>): DoubleArray
}
