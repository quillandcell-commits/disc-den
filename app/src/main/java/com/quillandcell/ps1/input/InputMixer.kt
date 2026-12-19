package com.quillandcell.ps1.input

import com.quillandcell.ps1.core.PadButtons

/** One PS1 pad's live state as the core sees it. Sticks are -32767..32767 (y down = positive). */
data class PadState(
    val buttons: Int = 0,
    val lx: Int = 0, val ly: Int = 0,
    val rx: Int = 0, val ry: Int = 0,
    /** Touch overlay only: buttons held on a TURBO button; the mixer pulses them on and off. */
    val turbo: Int = 0,
)

/**
 * Merges the touch overlay (always port 1 / index 0) with up to two physical
 * controllers, and pushes only changes to the emulator. Thread-confined to the
 * main thread (touch + KeyEvent/MotionEvent callbacks all arrive there).
 */
class InputMixer(private val sink: (port: Int, PadState) -> Unit) {
    private var touch = PadState()
    private val physical = Array(PORTS) { PadState() }
    private val sent = arrayOfNulls<PadState>(PORTS)
    private var analogPulseUntil = 0L
    private var turboPhase = false

    fun setTouch(state: PadState) {
        if (state.turbo != 0 && touch.turbo == 0) turboPhase = true   // first press lands immediately
        touch = state
        flush(0)
    }
    fun setPhysical(port: Int, state: PadState) {
        if (port !in 0 until PORTS) return
        physical[port] = state
        flush(port)
    }

    /**
     * DualShock ANALOG button: the core toggles analog mode on the L3+R3 chord
     * (pcsx_rearmed_analog_combo), so hold that chord for a few frames.
     */
    fun pulseAnalogToggle(nowMs: Long) { analogPulseUntil = nowMs + ANALOG_PULSE_MS; flush(0) }

    /** Call periodically (e.g. every frame tick) so a pulse is released on time. */
    fun tick(nowMs: Long) {
        if (analogPulseUntil != 0L && nowMs >= analogPulseUntil) { analogPulseUntil = 0L; flush(0) }
        // Turbo: press on one tick, release on the next (~12 presses/s at the 25 Hz ticker).
        if (touch.turbo != 0) { turboPhase = !turboPhase; flush(0) } else turboPhase = false
    }

    fun releaseAll() {
        touch = PadState()
        physical.fill(PadState())
        analogPulseUntil = 0L
        for (p in 0 until PORTS) flush(p)
    }

    private fun merged(port: Int, nowMs: Long = System.currentTimeMillis()): PadState {
        val p = physical[port]
        if (port != 0) return p
        var buttons = PadGeometry.cleanDpad(p.buttons or touch.buttons)
        if (touch.turbo != 0 && turboPhase) buttons = buttons or touch.turbo
        if (analogPulseUntil != 0L && nowMs < analogPulseUntil) buttons = buttons or ANALOG_CHORD
        // a moved physical stick wins over the touch stick, per stick
        val left = if (p.lx != 0 || p.ly != 0) p.lx to p.ly else touch.lx to touch.ly
        val right = if (p.rx != 0 || p.ry != 0) p.rx to p.ry else touch.rx to touch.ry
        return PadState(buttons, left.first, left.second, right.first, right.second)   // turbo already folded in
    }

    private fun flush(port: Int) {
        val m = merged(port)
        if (m != sent[port]) { sent[port] = m; sink(port, m) }
    }

    companion object {
        const val PORTS = 4   // players 1-4 (3 and 4 only reach the game with a multitap)
        const val ANALOG_PULSE_MS = 120L
        const val ANALOG_CHORD = PadButtons.L3 or PadButtons.R3
    }
}
