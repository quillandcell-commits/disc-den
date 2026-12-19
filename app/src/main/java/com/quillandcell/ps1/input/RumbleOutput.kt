package com.quillandcell.ps1.input

import android.content.Context
import android.os.Build
import android.os.CombinedVibration
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.InputDevice
import androidx.annotation.RequiresApi

/**
 * Plays the game's DualShock rumble.
 *  - Controller with 2+ motors (DualSense, Xbox...) on Android 12+: the heavy (strong) and
 *    light (weak) motors are driven independently with a CombinedVibration, like a DualShock.
 *  - Controller with one motor: the stronger of the two.
 *  - No controller rumble: the phone vibrator (touch player, if enabled).
 * Driven by polling (~every 40 ms); each poll re-arms a short pulse, so rumble stops by
 * itself if polling stops.
 */
class RumbleOutput(context: Context) {
    private val phone: Vibrator? = if (Build.VERSION.SDK_INT >= 31) {
        context.getSystemService(VibratorManager::class.java)?.defaultVibrator
    } else {
        @Suppress("DEPRECATION") context.getSystemService(Vibrator::class.java)
    }
    private val activeVibrators = HashSet<Vibrator>()
    private val activeManagers = HashSet<Any>()   // VibratorManager (API 31+)

    /** strong/weak: 0..65535 from the core. */
    fun apply(strong: Int, weak: Int, controller: InputDevice?, allowPhone: Boolean) {
        if (controller != null && Build.VERSION.SDK_INT >= 31 && applyDualMotor(strong, weak, controller)) return
        val target = controllerVibrator(controller) ?: if (allowPhone) phone else null
        if (target == null || !target.hasVibrator()) return
        val level = maxOf(strong, weak) shr 8   // 0..255
        if (level == 0) {
            if (target in activeVibrators) { target.cancel(); activeVibrators -= target }
            return
        }
        target.vibrate(VibrationEffect.createOneShot(PULSE_MS, amplitude(target, level)))
        activeVibrators += target
    }

    /** @return true if handled (the controller has two or more motors). */
    @RequiresApi(31)
    private fun applyDualMotor(strong: Int, weak: Int, d: InputDevice): Boolean {
        val vm = d.vibratorManager
        val ids = vm.vibratorIds
        if (ids.size < 2) return false
        val s = strong shr 8
        val w = weak shr 8
        if (s == 0 && w == 0) {
            if (vm in activeManagers) { vm.cancel(); activeManagers -= vm }
            return true
        }
        // Convention used by Android's gamepad drivers: first motor = low-frequency (heavy/left),
        // second = high-frequency (light/right) — the DualShock's strong/weak motors.
        val combo = CombinedVibration.startParallel()
        if (s > 0) combo.addVibrator(ids[0], VibrationEffect.createOneShot(PULSE_MS, amplitude(vm.getVibrator(ids[0]), s)))
        if (w > 0) combo.addVibrator(ids[1], VibrationEffect.createOneShot(PULSE_MS, amplitude(vm.getVibrator(ids[1]), w)))
        vm.vibrate(combo.combine())
        activeManagers += vm
        return true
    }

    private fun amplitude(v: Vibrator, level: Int) =
        if (v.hasAmplitudeControl()) level.coerceIn(1, 255) else VibrationEffect.DEFAULT_AMPLITUDE

    fun stopAll() {
        activeVibrators.forEach { it.cancel() }
        activeVibrators.clear()
        if (Build.VERSION.SDK_INT >= 31) activeManagers.forEach { (it as VibratorManager).cancel() }
        activeManagers.clear()
    }

    private fun controllerVibrator(d: InputDevice?): Vibrator? {
        if (d == null) return null
        return if (Build.VERSION.SDK_INT >= 31) {
            d.vibratorManager.vibratorIds.firstOrNull()?.let { d.vibratorManager.getVibrator(it) }
        } else {
            @Suppress("DEPRECATION") d.vibrator.takeIf { it.hasVibrator() }
        }
    }

    companion object { const val PULSE_MS = 70L }
}
