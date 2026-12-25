package com.quillandcell.ps1.ui.player

import com.quillandcell.ps1.data.db.CheatEntity
import android.os.SystemClock
import android.view.InputEvent
import android.view.Surface
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.quillandcell.ps1.DiscDenApp
import com.quillandcell.ps1.core.EmulatorException
import com.quillandcell.ps1.core.EmulatorSession
import com.quillandcell.ps1.core.PadType
import com.quillandcell.ps1.core.ShaderPreset
import com.quillandcell.ps1.core.AspectMode
import com.quillandcell.ps1.input.Hotkey
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import com.quillandcell.ps1.billing.Entitlements
import com.quillandcell.ps1.data.SaveStateRepository
import com.quillandcell.ps1.data.db.SaveStateEntity
import com.quillandcell.ps1.data.db.GameSettingsEntity
import com.quillandcell.ps1.input.ConnectedPad
import com.quillandcell.ps1.input.AutoResume
import com.quillandcell.ps1.input.ControlGroup
import com.quillandcell.ps1.input.ExtraButton
import com.quillandcell.ps1.input.Controls
import com.quillandcell.ps1.input.PerGame
import com.quillandcell.ps1.input.GamepadInput
import com.quillandcell.ps1.input.InputMixer
import com.quillandcell.ps1.input.PadState
import com.quillandcell.ps1.input.RumbleOutput
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class PlayerUiState(
    val title: String = "",
    val loading: Boolean = true,
    val error: String? = null,
    val running: Boolean = false,
    val menuOpen: Boolean = false,
    val editingLayout: Boolean = false,
    val discCount: Int = 1,
    val currentDisc: Int = 0,   // 0-based
    val fps: Float = 0f,
    val padType: PadType = PadType.DUALSHOCK,
    val pads: List<ConnectedPad> = emptyList(),
    val touchOverride: Boolean? = null,   // null = automatic (hide while a controller is connected)
    val message: String? = null,
    // ---- Phase 4 ----
    val statesOpen: Boolean = false,
    val states: List<SaveStateEntity> = emptyList(),
    val resumePrompt: SaveStateEntity? = null,   // auto-save found at launch: continue or start over?
    val resumeSilently: Boolean = false,          // Settings > Auto-resume = Always: no dialog, just continue
    val busy: Boolean = false,                   // saving/loading a state
    val fastForward: Boolean = false,
    val rewinding: Boolean = false,
    val internalRes2x: Boolean = false,
    val shader: ShaderPreset = ShaderPreset.NONE,
    val isPro: Boolean = true,
    // ---- v1.1 ----
    val cheatsOpen: Boolean = false,
    val cheats: List<CheatEntity> = emptyList(),
    val cheatsSupported: Boolean = true,
    val multitap: Boolean = false,
    val cpuBoost: Int = 0,          // 0 off, 1 boost, 2 max
    val turboCd: Boolean = false,
    val unzipping: Float? = null,   // first launch of a zipped game: 0..1
    // ---- v1.2: per-game settings ----
    val gameSettingsOpen: Boolean = false,
    /** Picture size picked in the menu while this game has no own value: ask "this game / all games". */
    val aspectScopePrompt: AspectMode? = null,
)

class PlayerViewModel(
    private val app: DiscDenApp,
    private val gameIdValue: Long,
    /** Home's Resume button: continue from the auto-save without asking, whatever the Settings choice. */
    private val resumeRequested: Boolean = false,
) : ViewModel() {
    private val _state = MutableStateFlow(PlayerUiState())
    val state: StateFlow<PlayerUiState> = _state.asStateFlow()
    /** What this game plays with: its own "Game settings" over the global ones. */
    val controls: StateFlow<Controls> =
        app.controls.forGame(gameId).stateIn(viewModelScope, SharingStarted.Eagerly, app.controls.effective(gameId))
    val gameId: Long get() = gameIdValue

    // Main-thread confined (UI callbacks, input events, and the coroutines below all run on Main).
    private var session: EmulatorSession? = null
    private var surface: Surface? = null
    private var visible = true
    @Volatile private var closed = false   // also polled from the unzip thread
    private var playStartedAt = 0L          // 0 = not counting (loading, background, or exited)
    private var tickJob: Job? = null
    private var groupKey = ""
    private var cheatJob: Job? = null

    private val mixer = InputMixer { port, s -> push(port, s) }
    private val gamepads = GamepadInput(app, onState = { port, s -> mixer.setPhysical(port, s) }, onMenu = ::toggleMenu,
        onHotkey = ::onHotkey, mapping = { controls.value })

    // ---- audio focus + "becoming noisy" (headphones / Bluetooth disconnected) -------------
    private val audio = app.getSystemService(AudioManager::class.java)
    private var focusLost = false
    private val focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_GAME)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build())
        .setOnAudioFocusChangeListener({ change -> onFocusChange(change) }, Handler(Looper.getMainLooper()))
        .build()
    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            if (i.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY && _state.value.running && !_state.value.menuOpen) {
                openMenu()   // pause instead of blasting the game out of the phone speaker
                say("Paused — audio output changed")
            }
        }
    }
    private val rumble = RumbleOutput(app)

    init {
        ContextCompat.registerReceiver(app, noisyReceiver, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
            ContextCompat.RECEIVER_NOT_EXPORTED)
        gamepads.start()
        viewModelScope.launch { gamepads.pads.collect { p -> _state.update { it.copy(pads = p) } } }
        viewModelScope.launch { app.saveStates.observe(gameId).collect { l -> _state.update { it.copy(states = l) } } }
        viewModelScope.launch { Entitlements.isPro.collect { p -> _state.update { it.copy(isPro = p) } } }
        viewModelScope.launch {
            controls.collect { c ->   // this game's player prefs (own over global); applied live
                session?.setRewindEnabled(c.rewind && Entitlements.isPro.value)
                session?.setSmoothing(c.smooth)
                session?.setAspectMode(aspectOf(c))
                session?.setFastForwardSpeed(c.ffSpeed)
                session?.setOption(EmulatorSession.OPT_DITHERING, if (c.dithering) "enabled" else "disabled")
            }
        }
        launchGame()
    }

    /**
     * The native open runs in the APP scope, not viewModelScope: if the user backs out while
     * the game is loading, the open still completes and the session is then closed here,
     * instead of a cancelled coroutine dropping (leaking) an open native session.
     */
    private fun launchGame() = app.appScope.launch(Dispatchers.Main.immediate) {
        try {
            app.db.library().game(gameId)?.let { g -> _state.update { it.copy(title = g.game.title) } }
            val plan = app.library.prepareLaunch(
                gameId,
                onUnzip = { p -> _state.update { it.copy(unzipping = p) } },
                cancelled = { closed },
            ) ?: throw EmulatorException("This game is no longer in your library. Try rescanning.")
            _state.update { it.copy(unzipping = null) }
            val gs = app.db.settings().get(gameId)
            val padType = gs?.controllerType?.let { runCatching { PadType.valueOf(it) }.getOrNull() } ?: PadType.DUALSHOCK
            val res2x = gs?.internalRes2x ?: false
            val multitap = gs?.multitap ?: false
            val cpuBoost = (gs?.cpuBoost ?: 0).coerceIn(0, 2)
            val turboCd = gs?.turboCd ?: false
            val shader = gs?.shader?.let { runCatching { ShaderPreset.valueOf(it) }.getOrNull() } ?: ShaderPreset.NONE
            groupKey = plan.game.game.groupKey
            if (closed) return@launch
            _state.update { it.copy(title = plan.game.game.title, padType = padType, internalRes2x = res2x, shader = shader) }
            val s = EmulatorSession.open(app.paths, plan.corePath, memoryCardFile = plan.memoryCard, padType = padType,
                options = mapOf(
                    EmulatorSession.OPT_ENHANCE to if (res2x) "enabled" else "disabled",
                    EmulatorSession.OPT_MULTITAP to if (multitap) "port 1" else "disabled",
                    EmulatorSession.OPT_CPU_CLOCK to EmulatorSession.cpuClockValue(cpuBoost),
                    EmulatorSession.OPT_TURBO_CD to if (turboCd) "enabled" else "disabled",
                    EmulatorSession.OPT_DITHERING to if (controls.value.dithering) "enabled" else "disabled",
                ))
            _state.update { it.copy(multitap = multitap, cpuBoost = cpuBoost, turboCd = turboCd) }
            gamepads.setMaxPorts(if (multitap) 4 else 2)
            if (closed) { s.closeInBackground(app.appScope); return@launch }
            session = s
            s.setShader(shader)
            s.setRewindEnabled(controls.value.rewind && Entitlements.isPro.value)
            s.setSmoothing(controls.value.smooth)
            s.setAspectMode(aspectOf(controls.value))
            s.setFastForwardSpeed(controls.value.ffSpeed)
            // "Continue where you left off?" — hold the game paused until the player chooses
            // (or, per Settings, continue straight away / always boot fresh).
            val resumeMode = controls.value.autoResume
            val auto = if (resumeMode == AutoResume.OFF && !resumeRequested) null else app.saveStates.get(gameId, SaveStateRepository.AUTO_SLOT)
            if (auto != null) _state.update { it.copy(resumePrompt = auto, resumeSilently = resumeRequested || resumeMode == AutoResume.ALWAYS) }
            s.setSurface(surface)
            s.start()
            updatePause()
            if (!visible) s.setPaused(true) else playStartedAt = SystemClock.elapsedRealtime()
            val discs = s.discCount()
            val current = s.currentDisc()
            if (closed) return@launch
            _state.update { it.copy(loading = false, running = true, discCount = discs, currentDisc = current) }
            startTicker()
            watchCheats()
            if (_state.value.resumeSilently && _state.value.resumePrompt != null) answerResume(true, announce = true)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {   // EmulatorException, or e.g. SecurityException if a folder grant vanished
            if (!closed) _state.update { it.copy(loading = false, error = friendly(e.message)) }
        }
    }

    private fun friendly(msg: String?): String = when {
        msg == null -> "The game couldn't be started."
        msg.contains("rejected", ignoreCase = true) ->
            "The game couldn't be read. The file may be incomplete, in an unsupported format, or the folder " +
                "permission may have been removed (re-add the folder in Settings)."
        else -> msg
    }

    /** ~25 Hz: rumble out, analog-toggle pulse release, fps readout. */
    private fun startTicker() {
        tickJob?.cancel()
        tickJob = viewModelScope.launch {
            var n = 0
            while (isActive) {
                delay(40)
                val s = session ?: break
                mixer.tick(System.currentTimeMillis())
                val c = controls.value
                for (port in 0 until EmulatorSession.MAX_PORTS) {
                    val (strong, weak) = s.rumble(port)
                    val pad = gamepads.deviceForPort(port)
                    rumble.apply(strong, weak, pad, allowPhone = port == 0 && pad == null && c.rumbleOnPhone)
                }
                if (++n % 12 == 0) _state.update { it.copy(fps = s.measuredFps) }
            }
        }
    }

    private fun push(port: Int, s: PadState) {
        val ses = session ?: return
        ses.setButtons(port, s.buttons)
        ses.setAnalog(port, 0, s.lx, s.ly)
        ses.setAnalog(port, 1, s.rx, s.ry)
    }

    // ---- input entry points -------------------------------------------------------------

    fun onTouchState(s: PadState) = mixer.setTouch(s)
    fun onAnalogToggle() {
        mixer.pulseAnalogToggle(System.currentTimeMillis())
        _state.update { it.copy(message = "ANALOG pressed (toggles DualShock analog mode in games that support it)") }
    }
    /** Controller key/motion events while the game is on screen. */
    fun onInputEvent(e: InputEvent): Boolean {
        if (_state.value.menuOpen || _state.value.editingLayout) {
            // let the controller navigate the menu; only MODE/BACK (handled inside) closes it
            return if (e is android.view.KeyEvent && (e.keyCode == android.view.KeyEvent.KEYCODE_BUTTON_MODE ||
                    e.keyCode == android.view.KeyEvent.KEYCODE_BACK)) gamepads.onEvent(e) else false
        }
        return gamepads.onEvent(e)
    }

    // ---- surface / lifecycle -------------------------------------------------------------

    fun onSurface(s: Surface?) {
        surface = s
        session?.setSurface(s)   // null waits until the renderer has let go of the old surface
    }

    fun onVisible(v: Boolean) {
        visible = v
        val s = session ?: return
        updatePause()
        if (v) {
            if (playStartedAt == 0L) playStartedAt = SystemClock.elapsedRealtime()
        } else {
            recordPlayTime()          // and stop counting while in the background
            gamepads.releaseAll()     // no stuck buttons when we come back
            mixer.releaseAll()
            if (_state.value.rewinding) setRewinding(false)
            rumble.stopAll()
            autoSaveInBackground(s)
        }
    }

    /**
     * Going to the background (Home, app switcher, swipe-away) also writes the "where you left off"
     * save, so closing the app from Recents keeps the player's spot, including which disc is in.
     * Skipped while the continue prompt is up (it would overwrite the session not yet restored).
     */
    private fun autoSaveInBackground(s: EmulatorSession) {
        val st = _state.value
        if (closed || !st.running || st.resumePrompt != null) return
        val disc = st.currentDisc + 1
        val key = groupKey
        app.appScope.launch {
            if (session === s) runCatching { app.saveStates.save(gameId, key, SaveStateRepository.AUTO_SLOT, disc, s) }
        }
    }

    private fun updatePause() {
        val st = _state.value
        val paused = !visible || st.menuOpen || st.editingLayout || st.statesOpen || st.cheatsOpen ||
            st.resumePrompt != null || focusLost || st.gameSettingsOpen
        session?.setPaused(paused)
        if (session != null) {
            if (paused && !focusLost) audio.abandonAudioFocusRequest(focusRequest)
            else if (!paused) {
                requestFocus()
                if (focusLost) session?.setPaused(true)   // e.g. a phone call is active
            }
        }
    }

    private fun requestFocus() {
        val r = audio.requestAudioFocus(focusRequest)
        focusLost = r == AudioManager.AUDIOFOCUS_REQUEST_FAILED
    }

    private fun onFocusChange(change: Int) {
        when (change) {
            AudioManager.AUDIOFOCUS_GAIN -> { if (focusLost) { focusLost = false; updatePause() } }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> { focusLost = true; updatePause() }      // call, alarm
            AudioManager.AUDIOFOCUS_LOSS -> { focusLost = false; if (!_state.value.menuOpen) openMenu() }  // another app took over
            // LOSS_TRANSIENT_CAN_DUCK: keep playing; the system ducks us
        }
    }

    private fun onHotkey(h: Hotkey) {
        if (!_state.value.running || _state.value.menuOpen) return
        when (h) {
            Hotkey.FAST_FORWARD_TOGGLE -> setFastForward(!_state.value.fastForward)
            Hotkey.REWIND_START -> setRewinding(true)
            Hotkey.REWIND_STOP -> if (_state.value.rewinding) setRewinding(false)
            Hotkey.QUICK_SAVE -> quickSave()
            Hotkey.QUICK_LOAD -> quickLoad()
            Hotkey.MENU -> openMenu()
        }
    }

    // ---- menu ----------------------------------------------------------------------------

    fun openMenu() {
        _state.update { it.copy(menuOpen = true) }
        gamepads.releaseAll()
        mixer.releaseAll()
        rumble.stopAll()
        updatePause()
    }
    fun closeMenu() { _state.update { it.copy(menuOpen = false) }; updatePause() }
    private fun toggleMenu() { if (_state.value.menuOpen) closeMenu() else if (_state.value.running) openMenu() }

    /** 1-tap disc swap: eject, insert disc [index], close tray. Games prompt for it themselves. */
    fun swapDisc(index: Int) = viewModelScope.launch {
        val s = session ?: return@launch
        val ok = s.swapDisc(index)
        _state.update {
            it.copy(currentDisc = if (ok) index else it.currentDisc,
                message = if (ok) "Disc ${index + 1} inserted" else "Couldn't change disc")
        }
        closeMenu()
    }

    fun reset() { session?.reset(); closeMenu() }   // non-blocking

    fun setPadType(t: PadType) {
        session?.setPadType(t)
        _state.update { it.copy(padType = t) }
        app.appScope.launch {
            val dao = app.db.settings()
            dao.upsert((dao.get(gameId) ?: GameSettingsEntity(gameId)).copy(controllerType = t.name))
        }
    }

    fun setTouchVisible(show: Boolean) = _state.update { it.copy(touchOverride = show) }
    fun updateControls(t: (Controls) -> Controls) = app.controls.updateFor(gameId, t)
    fun previewControls(t: (Controls) -> Controls) = app.controls.previewFor(gameId, t)

    fun startEditLayout() { _state.update { it.copy(menuOpen = false, editingLayout = true) }; updatePause() }
    fun finishEditLayout() {
        app.controls.persist()
        _state.update { it.copy(editingLayout = false) }
        updatePause()
    }
    fun persistControls() = app.controls.persist()
    fun moveGroup(landscape: Boolean, g: ControlGroup, dx: Float, dy: Float) = app.controls.moveGroup(landscape, g, dx, dy)
    fun resetLayout(landscape: Boolean) = app.controls.resetLayout(landscape)

    // ---- cheats (v1.1) ----------------------------------------------------------------------

    /** Keeps the core's cheat list equal to this game's enabled codes, live as they change. */
    private fun watchCheats() {
        cheatJob?.cancel()
        val key = groupKey
        cheatJob = viewModelScope.launch {
            app.cheats.observe(key).collect { list ->
                _state.update { it.copy(cheats = list) }
                val active = list.filter { it.enabled }.map { it.code }
                val s = session ?: return@collect
                val ok = s.setCheats(active)
                if (!ok && active.isNotEmpty()) _state.update { it.copy(cheatsSupported = false) }
            }
        }
    }

    fun openCheats() { _state.update { it.copy(menuOpen = false, cheatsOpen = true) }; updatePause() }
    fun closeCheats() { _state.update { it.copy(cheatsOpen = false) }; updatePause() }

    /** @param onResult null = added, else the reason the code was rejected (shown in the dialog). */
    fun addCheat(description: String, code: String, onResult: (String?) -> Unit) = viewModelScope.launch {
        onResult(app.cheats.add(groupKey, description, code))
    }
    fun updateCheat(c: CheatEntity, description: String, code: String, onResult: (String?) -> Unit) = viewModelScope.launch {
        onResult(app.cheats.update(c, description, code))
    }
    fun toggleCheat(c: CheatEntity, on: Boolean) = viewModelScope.launch { app.cheats.setEnabled(c, on) }
    fun deleteCheat(c: CheatEntity) = viewModelScope.launch { app.cheats.delete(c) }
    fun disableAllCheats() = viewModelScope.launch { app.cheats.disableAll(groupKey) }
    fun importCheats(uri: Uri) = viewModelScope.launch {
        say(app.cheats.importCht(groupKey, uri).fold(
            { r -> buildString {
                append("Imported ${r.added} cheat${if (r.added == 1) "" else "s"} (all off — switch on the ones you want).")
                if (r.duplicates > 0) append(" ${r.duplicates} already in your list.")
                if (r.invalid > 0) append(" ${r.invalid} unreadable.")
            } },
            { it.message ?: "Import failed" },
        ))
    }

    // ---- save states (Phase 4) -------------------------------------------------------------

    fun answerResume(continueGame: Boolean, announce: Boolean = false) = viewModelScope.launch {
        val auto = _state.value.resumePrompt ?: return@launch
        val s = session
        if (continueGame && s != null) {
            val r = app.saveStates.load(auto, s)
            if (r == SaveStateRepository.LoadResult.Ok) syncDiscFromCore(s)
            if (r != SaveStateRepository.LoadResult.Ok) say("Couldn't restore your last session — starting fresh.")
            else if (auto.coreVersion.isNotEmpty() && auto.coreVersion != s.coreVersion) say("Restored (saved with an older emulator version)")
            else if (announce) say("Continuing where you left off")
        }
        _state.update { it.copy(resumePrompt = null, resumeSilently = false) }
        updatePause()
    }

    fun openStates() { _state.update { it.copy(menuOpen = false, statesOpen = true) }; updatePause() }
    fun closeStates() { _state.update { it.copy(statesOpen = false) }; updatePause() }

    /** Free tier: one manual slot; Pro: unlimited. The auto-save never counts. */
    fun canUseSlot(slot: Int) = slot == SaveStateRepository.AUTO_SLOT || _state.value.isPro || slot <= Entitlements.FREE_SLOTS

    fun saveToSlot(slot: Int?) = viewModelScope.launch {
        val s = session ?: return@launch
        val target = slot ?: app.saveStates.nextFreeSlot(gameId).coerceAtLeast(1)
        if (!canUseSlot(target)) { say("More save slots are part of Pro"); return@launch }
        _state.update { it.copy(busy = true) }
        val ok = app.saveStates.save(gameId, groupKey, target, _state.value.currentDisc + 1, s)
        _state.update { it.copy(busy = false) }
        say(if (ok) "Saved to slot $target" else "Couldn't save state")
    }

    fun loadState(st: SaveStateEntity) = viewModelScope.launch {
        val s = session ?: return@launch
        _state.update { it.copy(busy = true) }
        val r = app.saveStates.load(st, s)
        if (r == SaveStateRepository.LoadResult.Ok) syncDiscFromCore(s)
        _state.update { it.copy(busy = false) }
        when (r) {
            SaveStateRepository.LoadResult.Ok -> {
                val what = if (st.slot == 0) "Loaded auto-save" else "Loaded slot ${st.slot}"
                say(if (st.coreVersion.isNotEmpty() && st.coreVersion != s.coreVersion) "$what (saved with an older emulator version)" else what)
                closeStates()
            }
            SaveStateRepository.LoadResult.Missing -> say("That save file is missing")
            SaveStateRepository.LoadResult.Failed -> say("This state couldn't be loaded (made by a different emulator version?)")
        }
    }

    /**
     * A save state carries its own disc: the core switches discs itself while restoring
     * (retro_unserialize uses CdromFrontendId), so we never swap again here. We only read
     * which disc the core now has and show that in the menu, so the disc buttons and the
     * next save (manual or auto) record the right disc.
     */
    private suspend fun syncDiscFromCore(s: EmulatorSession) {
        val disc = s.currentDisc()
        _state.update { if (disc in 0 until maxOf(it.discCount, 1)) it.copy(currentDisc = disc) else it }
    }

    fun deleteState(st: SaveStateEntity) = viewModelScope.launch { app.saveStates.delete(st) }

    /** Menu quick actions: the first manual slot. */
    fun quickSave() = saveToSlot(1)
    fun quickLoad() { _state.value.states.firstOrNull { it.slot == 1 }?.let(::loadState) ?: say("Nothing in slot 1 yet") }

    // ---- speed / video (Phase 4) ------------------------------------------------------------

    fun setFastForward(on: Boolean) {
        if (on && !_state.value.isPro) { say("Fast-forward is part of Pro"); return }
        session?.setFastForward(on)
        _state.update { it.copy(fastForward = on) }
    }

    fun setRewinding(on: Boolean) {
        if (!controls.value.rewind) { if (on) say("Turn on Rewind in the menu first"); return }
        session?.setRewinding(on)
        _state.update { it.copy(rewinding = on) }
    }

    fun setRewindEnabled(on: Boolean) {
        if (on && !_state.value.isPro) { say("Rewind is part of Pro"); return }
        app.controls.updateFor(gameId) { it.copy(rewind = on) }   // applied live by the collector in init
    }

    fun setInternalRes2x(on: Boolean) {
        session?.setInternalRes2x(on)
        _state.update { it.copy(internalRes2x = on) }
        saveGameSettings { it.copy(internalRes2x = on) }
    }

    fun setShader(p: ShaderPreset) {
        if (p != ShaderPreset.NONE && !_state.value.isPro) { say("Shaders are part of Pro"); return }
        session?.setShader(p)
        _state.update { it.copy(shader = p) }
        saveGameSettings { it.copy(shader = p.name) }
    }

    // These change this game's own value if it has one, else the global setting (applied live).
    fun setSmooth(on: Boolean) = app.controls.updateFor(gameId) { it.copy(smooth = on) }
    fun setFastForwardSpeed(x: Int) = app.controls.updateFor(gameId) { it.copy(ffSpeed = x.coerceIn(2, 4)) }
    fun setShowFps(on: Boolean) = app.controls.updateFor(gameId) { it.copy(showFps = on) }
    fun setDithering(on: Boolean) = app.controls.updateFor(gameId) { it.copy(dithering = on) }

    /** Per game. Applies live; some games glitch or hang when overclocked, hence off by default. */
    fun setCpuBoost(level: Int) {
        val l = level.coerceIn(0, 2)
        session?.setOption(EmulatorSession.OPT_CPU_CLOCK, EmulatorSession.cpuClockValue(l))
        _state.update { it.copy(cpuBoost = l) }
        saveGameSettings { it.copy(cpuBoost = l) }
    }

    /** Per game. Applies live; a few games time cutscenes to the real drive speed and can break. */
    fun setTurboCd(on: Boolean) {
        session?.setOption(EmulatorSession.OPT_TURBO_CD, if (on) "enabled" else "disabled")
        _state.update { it.copy(turboCd = on) }
        saveGameSettings { it.copy(turboCd = on) }
    }
    /** Player 1's controller (if any): the in-game Nintendo toggle edits that controller's own profile. */
    fun player1Pad() = _state.value.pads.firstOrNull { it.port == 0 }

    fun setNintendoLayout(on: Boolean) {
        gamepads.releaseAll()
        val pad = player1Pad()
        app.controls.updateFor(gameId) { c -> c.withMapping(pad?.descriptor, pad?.name, on, c.forDevice(pad?.descriptor).keyMap) }
    }

    /** Multitap on port 1 = players 1-4. Games look for it at boot, so the game restarts. */
    fun setMultitap(on: Boolean) {
        session?.setMultitap(on)
        gamepads.setMaxPorts(if (on) 4 else 2)
        _state.update { it.copy(multitap = on) }
        saveGameSettings { it.copy(multitap = on) }
        session?.reset()
        closeMenu()
        say(if (on) "Multitap on — game restarted so it can see players 3 and 4" else "Multitap off — game restarted")
    }
    fun setExtraButton(b: ExtraButton) = app.controls.updateFor(gameId) { it.copy(extraButton = b) }

    /**
     * Picture size from the in-game menu. If this game already has its own size, that's updated;
     * otherwise the player is asked whether the choice is for this game only or for all games.
     */
    fun setAspect(m: AspectMode) {
        if (app.controls.hasOwn(gameId, PerGame.ASPECT)) app.controls.updateFor(gameId) { it.copy(aspect = m.name) }
        else if (m.name != controls.value.aspect) _state.update { it.copy(aspectScopePrompt = m) }
    }

    fun answerAspectScope(thisGameOnly: Boolean?) {
        val m = _state.value.aspectScopePrompt ?: return
        _state.update { it.copy(aspectScopePrompt = null) }
        when (thisGameOnly) {
            true -> app.controls.setOwn(gameId, PerGame.ASPECT, m.name)
            false -> app.controls.update { it.copy(aspect = m.name) }
            null -> Unit   // cancelled
        }
    }

    // ---- v1.2: "Game settings" ------------------------------------------------------------

    /** Opens this game's settings; the game stays paused until it's closed. */
    fun openGameSettings() { _state.update { it.copy(menuOpen = false, gameSettingsOpen = true) }; updatePause() }

    /** Closing "Game settings" goes straight back to playing. */
    fun closeGameSettings() { _state.update { it.copy(gameSettingsOpen = false, menuOpen = false) }; updatePause() }

    /**
     * Re-reads this game's stored options (screen filter, 2× resolution, CPU boost, fast CD,
     * controller, multitap) after "Game settings" changed them, and applies the differences now.
     * The player settings (picture size, smoothing, …) follow [controls] on their own.
     */
    fun reapplyGameOptions() = viewModelScope.launch {
        val gs = app.db.settings().get(gameId)
        val st = _state.value
        val s = session
        val pad = gs?.controllerType?.let { runCatching { PadType.valueOf(it) }.getOrNull() } ?: PadType.DUALSHOCK
        if (pad != st.padType) { s?.setPadType(pad); _state.update { it.copy(padType = pad) } }
        val res = gs?.internalRes2x ?: false
        if (res != st.internalRes2x) { s?.setInternalRes2x(res); _state.update { it.copy(internalRes2x = res) } }
        var shader = gs?.shader?.let { runCatching { ShaderPreset.valueOf(it) }.getOrNull() } ?: ShaderPreset.NONE
        if (shader != ShaderPreset.NONE && !st.isPro) shader = ShaderPreset.NONE
        if (shader != st.shader) { s?.setShader(shader); _state.update { it.copy(shader = shader) } }
        val cpu = (gs?.cpuBoost ?: 0).coerceIn(0, 2)
        if (cpu != st.cpuBoost) {
            s?.setOption(EmulatorSession.OPT_CPU_CLOCK, EmulatorSession.cpuClockValue(cpu)); _state.update { it.copy(cpuBoost = cpu) }
        }
        val turbo = gs?.turboCd ?: false
        if (turbo != st.turboCd) {
            s?.setOption(EmulatorSession.OPT_TURBO_CD, if (turbo) "enabled" else "disabled"); _state.update { it.copy(turboCd = turbo) }
        }
        val mt = gs?.multitap ?: false
        if (mt != st.multitap) {
            s?.setMultitap(mt)
            gamepads.setMaxPorts(if (mt) 4 else 2)
            _state.update { it.copy(multitap = mt) }
            s?.reset()
            say(if (mt) "Multitap on — game restarted so it can see players 3 and 4" else "Multitap off — game restarted")
        }
    }

    private fun aspectOf(c: Controls) = runCatching { AspectMode.valueOf(c.aspect) }.getOrDefault(AspectMode.ORIGINAL)

    // ---- memory card export / import -------------------------------------------------------

    fun exportName() = app.memoryCards.exportName(_state.value.title)

    fun exportMemoryCard(dest: Uri) = viewModelScope.launch {
        session?.flushMemoryCard()   // make sure the file has the latest in-game saves
        say(app.memoryCards.export(groupKey, dest).fold({ "Memory card exported" }, { it.message ?: "Export failed" }))
    }

    fun importMemoryCard(src: Uri) = viewModelScope.launch {
        val r = app.memoryCards.import(groupKey, src)
        if (r.isFailure) { say(r.exceptionOrNull()?.message ?: "Import failed"); return@launch }
        session?.reloadMemoryCard()
        // games cache the card directory: a reset makes them see the imported saves
        session?.reset()
        closeMenu()
        say("Memory card imported — game restarted to read it")
    }

    private fun saveGameSettings(t: (GameSettingsEntity) -> GameSettingsEntity) = app.appScope.launch {
        val dao = app.db.settings()
        dao.upsert(t(dao.get(gameId) ?: GameSettingsEntity(gameId)))
    }

    private fun say(m: String) = _state.update { it.copy(message = m) }

    fun messageShown() = _state.update { it.copy(message = null) }

    private fun recordPlayTime() {
        if (playStartedAt == 0L) return
        val secs = (SystemClock.elapsedRealtime() - playStartedAt) / 1000
        playStartedAt = 0L
        if (secs > 0) app.appScope.launch { app.library.recordPlay(gameId, secs) }
        com.quillandcell.ps1.data.ReviewPrompt.recordSession(app, secs)
    }

    /**
     * Leaves the game without blocking on teardown. The only wait is detaching the surface
     * (at most one frame; required so nothing draws after surfaceDestroyed); stopping the
     * thread, saving the memory card and unloading the core happen on a background thread.
     */
    fun exit() {
        if (closed) return
        closed = true
        recordPlayTime()
        tickJob?.cancel()
        rumble.stopAll()
        gamepads.stop()
        runCatching { app.unregisterReceiver(noisyReceiver) }
        audio.abandonAudioFocusRequest(focusRequest)
        val s = session ?: return
        session = null
        s.setSurface(null)
        // Auto-save "where you left off" — unless the player is still on the continue prompt
        // (saving then would overwrite the session they haven't restored yet).
        val autoSave = _state.value.resumePrompt == null && _state.value.running
        val disc = _state.value.currentDisc + 1
        val key = groupKey
        s.closeInBackground(app.appScope) { live ->
            if (autoSave) app.saveStates.save(gameId, key, SaveStateRepository.AUTO_SLOT, disc, live)
            if (autoSave) live.screenshot()?.let { app.library.setAutoCover(gameId, it) }
            app.autoBackup.onSessionEnded()   // launches separately: never holds up the next game
        }
    }

    override fun onCleared() = exit()
}
