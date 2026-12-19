package com.quillandcell.ps1.core

import android.view.Surface
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.File

/** GPU post-processing presets (gl_renderer.cpp). */
enum class ShaderPreset(val id: Int) { NONE(0), SCANLINES(1), CRT(2) }

/** How the picture fills the screen (gl_renderer.cpp). */
enum class AspectMode(val id: Int) { ORIGINAL(0), STRETCH(1), INTEGER(2) }

/** libretro device ids for the PS1 pad types PCSX-ReARMed offers. */
enum class PadType(val retroDevice: Int) {
    DIGITAL(1),                       // RETRO_DEVICE_JOYPAD ("standard")
    DUALSHOCK((2 shl 8) or 5),        // RETRO_DEVICE_SUBCLASS(RETRO_DEVICE_ANALOG, 1)
}

/**
 * One running game. Thin Kotlin handle over the native EmuSession (which owns
 * the emulation thread). Create with [open]; always [close] or [closeInBackground].
 *
 * libretro cores are process-wide singletons, so opens and closes are serialised
 * by [lifecycle]: a new game (or the self-test) waits until the previous session
 * has been fully torn down, even when that teardown runs in the background.
 */
class EmulatorSession private constructor(@Volatile private var handle: Long) : Closeable {

    companion object {
        internal val lifecycle = Mutex()

        /**
         * Opens the core and loads a game. Throws [EmulatorException] with a user-readable reason.
         * Not cancellable once native work has started: a caller cancelled mid-open must
         * close the returned session itself (see PlayerViewModel).
         *
         * @param gamePath real path, or a virtual "/saf/<folderId>/..." path served by [SafVfs]
         * @param memoryCardFile per-game memory card (.srm); null = don't persist (self-test)
         */
        suspend fun open(
            paths: CorePaths,
            gamePath: String,
            memoryCardFile: File? = null,
            padType: PadType = PadType.DUALSHOCK,
            options: Map<String, String> = emptyMap(),
        ): EmulatorSession = withContext(Dispatchers.IO + NonCancellable) {
            lifecycle.withLock {
                NativeBridge.load()
                val err = arrayOfNulls<String>(1)
                val h = NativeBridge.nativeCreate(NativeBridge.CORE_LIB, paths.system.absolutePath,
                    paths.saves.absolutePath, err)
                if (h == 0L) throw EmulatorException(err[0] ?: "Could not start the emulator core")
                (DEFAULT_OPTIONS + options).forEach { (k, v) -> NativeBridge.nativeSetOption(h, k, v) }
                NativeBridge.nativeLoadGame(h, gamePath, memoryCardFile?.absolutePath ?: "")?.let { msg ->
                    NativeBridge.nativeDestroy(h)
                    throw EmulatorException(msg)
                }
                for (port in 0 until MAX_PORTS) NativeBridge.nativeSetControllerType(h, port, padType.retroDevice)
                EmulatorSession(h)
            }
        }

        /** Sensible zero-config defaults; "auto" BIOS = user's BIOS if imported, else built-in HLE. */
        val DEFAULT_OPTIONS = mapOf(
            "pcsx_rearmed_bios" to "auto",
            "pcsx_rearmed_show_bios_bootlogo" to "disabled",
            "pcsx_rearmed_memcard2" to "disabled",
            "pcsx_rearmed_vibration" to "enabled",
            // DualShock ANALOG toggle = L3+R3 (what the on-screen ANALOG button sends). Kept off the
            // Select+shoulder chords, which are the controller hotkeys.
            "pcsx_rearmed_analog_combo" to "l3+r3",
        )
        const val OPT_ENHANCE = "pcsx_rearmed_neon_enhancement_enable"
        /** "disabled" or "port 1": a multitap on port 1 makes players 1-4 = ports 0-3. */
        const val OPT_MULTITAP = "pcsx_rearmed_multitap"
        const val MAX_PORTS = 4
        /** PSX CPU clock in %: "auto" (~57, real speed) or higher = overclock for smoother slow games. */
        const val OPT_CPU_CLOCK = "pcsx_rearmed_psxclock"
        const val OPT_TURBO_CD = "pcsx_rearmed_cd_turbo"
        const val OPT_DITHERING = "pcsx_rearmed_dithering"
        fun cpuClockValue(boost: Int) = when (boost) { 1 -> "80"; 2 -> "100"; else -> "auto" }
    }

    private inline fun <T> ifOpen(block: (Long) -> T): T? = handle.takeIf { it != 0L }?.let(block)

    fun start() { ifOpen { NativeBridge.nativeStart(it) } }
    /** Non-blocking: pausing also queues a memory-card flush on the emulation thread. */
    fun setPaused(paused: Boolean) { ifOpen { NativeBridge.nativeSetPaused(it, paused) } }
    /** null blocks (briefly) until the renderer has released the old surface. */
    fun setSurface(surface: Surface?) { ifOpen { NativeBridge.nativeSetSurface(it, surface) } }
    fun setButtons(port: Int, mask: Int) { ifOpen { NativeBridge.nativeSetButtons(it, port, mask) } }
    fun setAnalog(port: Int, stick: Int, x: Int, y: Int) { ifOpen { NativeBridge.nativeSetAnalog(it, port, stick, x, y) } }
    fun setFastForward(on: Boolean) { ifOpen { NativeBridge.nativeSetFastForward(it, on) } }
    fun setFastForwardSpeed(speed: Int) { ifOpen { NativeBridge.nativeSetFastForwardSpeed(it, speed) } }
    fun setSmoothing(on: Boolean) { ifOpen { NativeBridge.nativeSetSmoothing(it, on) } }
    fun setShader(p: ShaderPreset) { ifOpen { NativeBridge.nativeSetShader(it, p.id) } }
    fun setAspectMode(m: AspectMode) { ifOpen { NativeBridge.nativeSetAspectMode(it, m.id) } }
    /** Re-reads the game's .srm into the running game (after importing a memory card). */
    suspend fun reloadMemoryCard(): Boolean = withContext(Dispatchers.IO) { ifOpen { NativeBridge.nativeReloadMemoryCard(it) } ?: false }
    /** Live: real games redraw every frame, so this applies within a frame or two. */
    fun setInternalRes2x(on: Boolean) {
        ifOpen { NativeBridge.nativeSetOption(it, OPT_ENHANCE, if (on) "enabled" else "disabled") }
    }
    /** ~7 MB/s of history at the default interval; [maxMb] caps the total. */
    fun setRewindEnabled(on: Boolean, maxMb: Int = 96, interval: Int = 3) {
        ifOpen { NativeBridge.nativeSetRewindEnabled(it, on, maxMb, interval) }
    }
    /** While true, every displayed frame steps back in time (audio muted). */
    fun setRewinding(on: Boolean) { ifOpen { NativeBridge.nativeSetRewinding(it, on) } }
    val coreVersion: String get() = ifOpen { NativeBridge.nativeCoreVersion(it) } ?: ""

    /** Latest frame as a Bitmap (for save-state thumbnails), or null before the first frame. */
    suspend fun screenshot(): android.graphics.Bitmap? = withContext(Dispatchers.IO) {
        val px = ifOpen { NativeBridge.nativeScreenshot(it) } ?: return@withContext null
        val w = px[0]; val h = px[1]
        if (w <= 0 || h <= 0) return@withContext null
        android.graphics.Bitmap.createBitmap(px, 2, w, w, h, android.graphics.Bitmap.Config.ARGB_8888)
    }

    fun setPadType(type: PadType) { ifOpen { h -> for (p in 0 until MAX_PORTS) NativeBridge.nativeSetControllerType(h, p, type.retroDevice) } }

    /** Any core option, live (the core re-reads options on its next frame). */
    fun setOption(key: String, value: String) { ifOpen { NativeBridge.nativeSetOption(it, key, value) } }

    /** Multitap on port 1 (players 1-4). Games detect it at boot, so callers reset afterwards. */
    fun setMultitap(on: Boolean) { ifOpen { NativeBridge.nativeSetOption(it, OPT_MULTITAP, if (on) "port 1" else "disabled") } }

    /** Active GameShark codes, already normalized. False if the core can't do cheats. */
    suspend fun setCheats(codes: List<String>): Boolean =
        withContext(Dispatchers.IO) { ifOpen { NativeBridge.nativeSetCheats(it, codes.toTypedArray()) } ?: false }
    /** Non-blocking. */
    fun reset() { ifOpen { NativeBridge.nativeReset(it) } }
    val measuredFps: Float get() = ifOpen { NativeBridge.nativeMeasuredFps(it) } ?: 0f
    /** (strong, weak) rumble 0..65535 the game currently requests for [port]. */
    fun rumble(port: Int): Pair<Int, Int> {
        val v = ifOpen { NativeBridge.nativeGetRumble(it, port) } ?: 0
        return (v ushr 16) to (v and 0xFFFF)
    }

    suspend fun saveState(path: String): Boolean = withContext(Dispatchers.IO) { ifOpen { NativeBridge.nativeSaveState(it, path) } ?: false }
    suspend fun loadState(path: String): Boolean = withContext(Dispatchers.IO) { ifOpen { NativeBridge.nativeLoadState(it, path) } ?: false }
    suspend fun discCount(): Int = withContext(Dispatchers.IO) { ifOpen { NativeBridge.nativeDiscCount(it) } ?: 1 }
    suspend fun currentDisc(): Int = withContext(Dispatchers.IO) { ifOpen { NativeBridge.nativeCurrentDisc(it) } ?: 0 }
    suspend fun swapDisc(index: Int): Boolean = withContext(Dispatchers.IO) { ifOpen { NativeBridge.nativeSwapDisc(it, index) } ?: false }
    suspend fun flushMemoryCard(): Boolean = withContext(Dispatchers.IO) { ifOpen { NativeBridge.nativeFlushMemoryCard(it) } ?: false }

    /** Blocking teardown (stops the thread, saves the memory card, unloads). Prefer [closeInBackground] on the UI thread. */
    override fun close() {
        val h = detach() ?: return
        kotlinx.coroutines.runBlocking { lifecycle.withLock { NativeBridge.nativeDestroy(h) } }
    }

    /**
     * Non-blocking teardown for the UI thread: the handle is invalidated immediately (all
     * calls become no-ops) and the native destroy runs on [scope]'s IO pool. The next
     * [open] waits for it via [lifecycle]. Detach the surface first if it is still alive.
     */
    fun closeInBackground(scope: CoroutineScope, beforeDestroy: (suspend (EmulatorSession) -> Unit)? = null) {
        if (closing) return
        closing = true
        scope.launch(Dispatchers.IO + NonCancellable) {
            lifecycle.withLock {
                // e.g. the exit auto-save: runs while the session is still alive, and inside the
                // lock, so relaunching the same game immediately waits for it.
                beforeDestroy?.let { runCatching { it(this@EmulatorSession) } }
                val h = detach() ?: return@withLock
                NativeBridge.nativeDestroy(h)
            }
        }
    }

    @Volatile private var closing = false

    @Synchronized
    private fun detach(): Long? {
        val h = handle
        handle = 0
        return h.takeIf { it != 0L }
    }
}

class EmulatorException(message: String) : Exception(message)
