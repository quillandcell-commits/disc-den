package com.quillandcell.ps1.input

import android.content.Context
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Groups of on-screen controls the user can move in the layout editor. */
enum class ControlGroup { DPAD, FACE, LSTICK, RSTICK, LSHOULDER, RSHOULDER, START_SELECT, ANALOG, EXTRA }

/** "Continue where you left off?" behaviour when a game with an auto-save starts. */
enum class AutoResume { ASK, ALWAYS, OFF }

/**
 * The optional extra on-screen button: presses several buttons at once (combo), or
 * auto-repeats one face button while held (turbo). Labels use generic shapes as text.
 */
enum class ExtraButton(val label: String, val mask: Int, val turbo: Boolean) {
    OFF("Off", 0, false),
    L1_R1("L1+R1", com.quillandcell.ps1.core.PadButtons.L1 or com.quillandcell.ps1.core.PadButtons.R1, false),
    L2_R2("L2+R2", com.quillandcell.ps1.core.PadButtons.L2 or com.quillandcell.ps1.core.PadButtons.R2, false),
    CROSS_SQUARE("✕+□", com.quillandcell.ps1.core.PadButtons.CROSS or com.quillandcell.ps1.core.PadButtons.SQUARE, false),
    CROSS_CIRCLE("✕+○", com.quillandcell.ps1.core.PadButtons.CROSS or com.quillandcell.ps1.core.PadButtons.CIRCLE, false),
    TURBO_CROSS("Turbo ✕", com.quillandcell.ps1.core.PadButtons.CROSS, true),
    TURBO_SQUARE("Turbo □", com.quillandcell.ps1.core.PadButtons.SQUARE, true),
    TURBO_CIRCLE("Turbo ○", com.quillandcell.ps1.core.PadButtons.CIRCLE, true),
    TURBO_TRIANGLE("Turbo △", com.quillandcell.ps1.core.PadButtons.TRIANGLE, true);

    companion object {
        fun of(name: String?) = entries.firstOrNull { it.name == name } ?: OFF
    }
}

data class Controls(
    val opacity: Float = 0.6f,          // 0.2 .. 1
    val scale: Float = 1f,              // 0.7 .. 1.4
    val haptics: Boolean = true,        // tick on touch-button press
    val rumbleOnPhone: Boolean = true,  // DualShock rumble -> phone vibrator when no controller rumble
    val hideWithController: Boolean = true,
    val rewind: Boolean = false,        // capture rewind history while playing (costs a little CPU/RAM)
    val smooth: Boolean = true,         // bilinear filtering of the game picture
    val dithering: Boolean = true,      // PS1's grainy colour dithering (off = cleaner, "true colour" look)
    val aspect: String = "ORIGINAL",    // AspectMode name
    val ffSpeed: Int = 3,               // fast-forward multiplier, 2..4
    val showFps: Boolean = false,       // small fps counter over the game
    val quickButtons: Boolean = false,  // on-screen Save / Load buttons (slot 1)
    val autoResume: AutoResume = AutoResume.ASK,
    val nintendoLayout: Boolean = false, // swap A/B and X/Y for Nintendo-style controllers
    /** Custom controller mapping: Android key code -> PS1 button bit (0 = does nothing). Wins over the defaults. */
    val keyMap: Map<Int, Int> = emptyMap(),
    val extraButton: ExtraButton = ExtraButton.OFF,
    /** v1.1: saved mapping per physical controller, keyed by InputDevice.descriptor. */
    val profiles: Map<String, PadProfile> = emptyMap(),
    /** dp offsets from the default position, keyed "<p|l>:<GROUP>" (portrait / landscape layouts). */
    val offsets: Map<String, Pair<Float, Float>> = emptyMap(),
) {
    fun offset(landscape: Boolean, g: ControlGroup) = offsets[key(landscape, g)] ?: (0f to 0f)

    /**
     * The mapping to use for one controller: its own profile if it has one, else the defaults
     * (the global Nintendo toggle and remap). Everything else is unchanged.
     */
    fun forDevice(descriptor: String?): Controls {
        val p = descriptor?.let { profiles[it] } ?: return this
        return copy(nintendoLayout = p.nintendoLayout, keyMap = p.keyMap)
    }

    /** Writes a mapping change to [descriptor]'s profile (created from the defaults), or the defaults if null. */
    fun withMapping(descriptor: String?, name: String?, nintendo: Boolean, map: Map<Int, Int>): Controls =
        if (descriptor == null) copy(nintendoLayout = nintendo, keyMap = map)
        else copy(profiles = profiles + (descriptor to PadProfile(name ?: profiles[descriptor]?.name ?: "Controller", nintendo, map)))
    companion object {
        fun key(landscape: Boolean, g: ControlGroup) = (if (landscape) "l:" else "p:") + g.name
    }
}

/** A controller's own button mapping (v1.1). */
data class PadProfile(val name: String, val nintendoLayout: Boolean, val keyMap: Map<Int, Int>) {
    fun encode(descriptor: String): String =
        listOf(descriptor, name.replace(SEP, ' '), if (nintendoLayout) "1" else "0",
            keyMap.entries.joinToString(",") { "${it.key}=${it.value}" }).joinToString(SEP.toString())

    companion object {
        private const val SEP = '\u001F'
        fun decode(s: String): Pair<String, PadProfile>? {
            val f = s.split(SEP)
            if (f.size != 4 || f[0].isEmpty()) return null
            val map = f[3].split(',').mapNotNull { e ->
                val k = e.substringBefore('=').toIntOrNull(); val v = e.substringAfter('=').toIntOrNull()
                if (k != null && v != null) k to v else null
            }.toMap()
            return f[0] to PadProfile(f[1], f[2] == "1", map)
        }
    }
}

/**
 * The player settings a game can have its own value for ("Game settings"). Values are kept as
 * strings ("g:<gameId>:<key>" in the same SharedPreferences) and laid over the global [Controls].
 */
object PerGame {
    const val ASPECT = "aspect"
    const val SMOOTH = "smooth"
    const val DITHERING = "dithering"
    const val FF_SPEED = "ff_speed"
    const val AUTO_RESUME = "auto_resume"
    const val OPACITY = "opacity"
    const val SCALE = "scale"
    const val EXTRA = "extra_button"
    val KEYS = listOf(ASPECT, SMOOTH, DITHERING, FF_SPEED, AUTO_RESUME, OPACITY, SCALE, EXTRA)

    fun get(c: Controls, key: String): String = when (key) {
        ASPECT -> c.aspect
        SMOOTH -> c.smooth.toString()
        DITHERING -> c.dithering.toString()
        FF_SPEED -> c.ffSpeed.toString()
        AUTO_RESUME -> c.autoResume.name
        OPACITY -> c.opacity.toString()
        SCALE -> c.scale.toString()
        EXTRA -> c.extraButton.name
        else -> ""
    }

    /** [c] with [key] set to [v]; a value that doesn't parse leaves [c] unchanged. */
    fun with(c: Controls, key: String, v: String): Controls = when (key) {
        ASPECT -> c.copy(aspect = v)
        SMOOTH -> v.toBooleanStrictOrNull()?.let { c.copy(smooth = it) } ?: c
        DITHERING -> v.toBooleanStrictOrNull()?.let { c.copy(dithering = it) } ?: c
        FF_SPEED -> v.toIntOrNull()?.let { c.copy(ffSpeed = it.coerceIn(2, 4)) } ?: c
        AUTO_RESUME -> AutoResume.entries.firstOrNull { it.name == v }?.let { c.copy(autoResume = it) } ?: c
        OPACITY -> v.toFloatOrNull()?.let { c.copy(opacity = it.coerceIn(0.2f, 1f)) } ?: c
        SCALE -> v.toFloatOrNull()?.let { c.copy(scale = it.coerceIn(0.7f, 1.4f)) } ?: c
        EXTRA -> c.copy(extraButton = ExtraButton.of(v))
        else -> c
    }

    /** The settings a game actually plays with: its own values over the global ones. */
    fun overlay(global: Controls, own: Map<String, String>): Controls =
        own.entries.fold(global) { acc, (k, v) -> if (k in KEYS) with(acc, k, v) else acc }

    /**
     * Splits an edit made while playing one game. A changed setting the game has its own value
     * for updates that value; every other change goes to the global settings.
     * Returns (new global, new own values).
     */
    fun split(global: Controls, own: Map<String, String>, edited: Controls): Pair<Controls, Map<String, String>> {
        val before = overlay(global, own)
        var newGlobal = edited
        val newOwn = own.toMutableMap()
        for (k in KEYS) {
            if (k in own) {
                newGlobal = with(newGlobal, k, get(global, k))       // the global value stays as it was
                if (get(edited, k) != get(before, k)) newOwn[k] = get(edited, k)
            }
        }
        return newGlobal to newOwn
    }
}

/** Global on-screen controller settings (SharedPreferences; tiny and synchronous-safe). */
class ControlsSettings(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("controls", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(load())
    /** The global settings (Settings screen). A game plays with [forGame]. */
    val state: StateFlow<Controls> = _state.asStateFlow()

    /** Each game's own values ("Game settings"): gameId -> key -> value. */
    private val _own = MutableStateFlow(loadOwn())
    val own: StateFlow<Map<Long, Map<String, String>>> = _own.asStateFlow()

    fun ownFor(gameId: Long): Map<String, String> = _own.value[gameId].orEmpty()
    fun hasOwn(gameId: Long, key: String) = key in ownFor(gameId)

    /** What [gameId] plays with right now. */
    fun effective(gameId: Long): Controls = PerGame.overlay(_state.value, ownFor(gameId))
    fun forGame(gameId: Long): Flow<Controls> =
        combine(_state, _own) { c, o -> PerGame.overlay(c, o[gameId].orEmpty()) }.distinctUntilChanged()

    /** Gives [gameId] its own value for [key], or removes it with null. */
    fun setOwn(gameId: Long, key: String, value: String?) {
        if (key !in PerGame.KEYS) return
        val m = ownFor(gameId).toMutableMap()
        if (value == null) m.remove(key) else m[key] = value
        putOwn(gameId, m, persist = true)
    }

    /** "Use all-games settings": drops every value of this game's own. */
    fun clearOwn(gameId: Long) = putOwn(gameId, emptyMap(), persist = true)

    /** Forgets the own settings of games no longer in the library. */
    fun forgetMissing(existing: Set<Long>) {
        _own.value.keys.filter { it !in existing }.forEach { putOwn(it, emptyMap(), persist = true) }
    }

    /**
     * A change made while playing [gameId]: settings the game has its own value for change that
     * value; everything else changes the global settings (and so every game without its own).
     */
    fun updateFor(gameId: Long, transform: (Controls) -> Controls) {
        val (g, o) = PerGame.split(_state.value, ownFor(gameId), transform(effective(gameId)))
        _state.value = g
        save(g)
        putOwn(gameId, o, persist = true)
    }

    /** Live slider drag while playing [gameId] (in memory); follow with [persist]. */
    fun previewFor(gameId: Long, transform: (Controls) -> Controls) {
        val (g, o) = PerGame.split(_state.value, ownFor(gameId), transform(effective(gameId)))
        _state.value = g
        putOwn(gameId, o, persist = false)
    }

    private fun putOwn(gameId: Long, values: Map<String, String>, persist: Boolean) {
        _own.value = if (values.isEmpty()) _own.value - gameId else _own.value + (gameId to values.toMap())
        if (persist) persistOwn(gameId)
    }

    private fun persistOwn(gameId: Long) {
        val e = prefs.edit()
        val values = ownFor(gameId)
        PerGame.KEYS.forEach { k -> values[k]?.let { e.putString(ownKey(gameId, k), it) } ?: e.remove(ownKey(gameId, k)) }
        e.apply()
    }

    private fun ownKey(gameId: Long, key: String) = "g:$gameId:$key"

    private fun loadOwn(): Map<Long, Map<String, String>> {
        val out = mutableMapOf<Long, MutableMap<String, String>>()
        for ((k, v) in prefs.all) {
            if (!k.startsWith("g:") || v !is String) continue
            val id = k.substringAfter("g:").substringBefore(':').toLongOrNull() ?: continue
            val key = k.substringAfter("g:").substringAfter(':')
            if (key in PerGame.KEYS) out.getOrPut(id) { mutableMapOf() }[key] = v
        }
        return out
    }

    /** In-memory only (slider drags); follow with [persist]. */
    fun preview(transform: (Controls) -> Controls) { _state.value = transform(_state.value) }

    fun update(transform: (Controls) -> Controls) {
        val next = transform(_state.value)
        _state.value = next
        save(next)
    }

    /** Live drag: updates the in-memory state only (called per pointer move). Call [persist] when the drag ends. */
    fun moveGroup(landscape: Boolean, g: ControlGroup, dxDp: Float, dyDp: Float) {
        val c = _state.value
        val (x, y) = c.offset(landscape, g)
        _state.value = c.copy(offsets = c.offsets + (Controls.key(landscape, g) to ((x + dxDp) to (y + dyDp))))
    }

    /** Writes the current in-memory state to disk (end of a drag / leaving the layout editor). */
    fun persist() { save(_state.value); _own.value.keys.forEach(::persistOwn) }

    fun resetLayout(landscape: Boolean) = update { c ->
        c.copy(offsets = c.offsets.filterKeys { !it.startsWith(if (landscape) "l:" else "p:") })
    }

    private fun load() = Controls(
        opacity = prefs.getFloat("opacity", 0.6f),
        scale = prefs.getFloat("scale", 1f),
        haptics = prefs.getBoolean("haptics", true),
        rumbleOnPhone = prefs.getBoolean("rumble_phone", true),
        hideWithController = prefs.getBoolean("hide_with_controller", true),
        rewind = prefs.getBoolean("rewind", false),
        smooth = prefs.getBoolean("smooth", true),
        dithering = prefs.getBoolean("dithering", true),
        aspect = prefs.getString("aspect", "ORIGINAL") ?: "ORIGINAL",
        ffSpeed = prefs.getInt("ff_speed", 3).coerceIn(2, 4),
        showFps = prefs.getBoolean("show_fps", false),
        quickButtons = prefs.getBoolean("quick_buttons", false),
        autoResume = AutoResume.entries.firstOrNull { it.name == prefs.getString("auto_resume", null) } ?: AutoResume.ASK,
        nintendoLayout = prefs.getBoolean("nintendo_layout", false),
        keyMap = prefs.getStringSet("key_map", emptySet()).orEmpty().mapNotNull { e ->
            val k = e.substringBefore('=').toIntOrNull()
            val v = e.substringAfter('=').toIntOrNull()
            if (k != null && v != null) k to v else null
        }.toMap(),
        extraButton = ExtraButton.of(prefs.getString("extra_button", null)),
        profiles = prefs.getStringSet("pad_profiles", emptySet()).orEmpty().mapNotNull(PadProfile::decode).toMap(),
        offsets = prefs.getStringSet("offsets", emptySet()).orEmpty().mapNotNull { e ->
            // "p:DPAD=12.0,-30.5"
            val k = e.substringBefore('=')
            val v = e.substringAfter('=').split(',').mapNotNull { it.toFloatOrNull() }
            if (v.size == 2) k to (v[0] to v[1]) else null
        }.toMap(),
    )

    private fun save(c: Controls) = prefs.edit()
        .putFloat("opacity", c.opacity)
        .putFloat("scale", c.scale)
        .putBoolean("haptics", c.haptics)
        .putBoolean("rumble_phone", c.rumbleOnPhone)
        .putBoolean("hide_with_controller", c.hideWithController)
        .putBoolean("rewind", c.rewind)
        .putBoolean("smooth", c.smooth)
        .putBoolean("dithering", c.dithering)
        .putString("aspect", c.aspect)
        .putInt("ff_speed", c.ffSpeed)
        .putBoolean("show_fps", c.showFps)
        .putBoolean("quick_buttons", c.quickButtons)
        .putString("auto_resume", c.autoResume.name)
        .putBoolean("nintendo_layout", c.nintendoLayout)
        .putStringSet("key_map", c.keyMap.map { (k, v) -> "$k=$v" }.toSet())
        .putString("extra_button", c.extraButton.name)
        .putStringSet("pad_profiles", c.profiles.map { (d, p) -> p.encode(d) }.toSet())
        .putStringSet("offsets", c.offsets.map { (k, v) -> "$k=${v.first},${v.second}" }.toSet())
        .apply()
}
