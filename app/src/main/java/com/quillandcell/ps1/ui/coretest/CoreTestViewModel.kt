package com.quillandcell.ps1.ui.coretest

import android.app.Application
import android.net.Uri
import android.view.Surface
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.quillandcell.ps1.core.CorePaths
import com.quillandcell.ps1.core.EmulatorException
import com.quillandcell.ps1.core.EmulatorSession
import com.quillandcell.ps1.core.SelfTest
import com.quillandcell.ps1.domain.PsExe
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

// ---- UI state (single immutable object, rendered by CoreTestScreen) ----------------
sealed interface SelfTestState {
    data object Idle : SelfTestState
    data object Running : SelfTestState
    data class Done(val result: SelfTest.Result) : SelfTestState
}

data class PlayingState(val title: String, val fps: Float = 0f, val paused: Boolean = false)

data class CoreTestUiState(
    val selfTest: SelfTestState = SelfTestState.Idle,
    val playing: PlayingState? = null,
    val booting: Boolean = false,
    val message: String? = null,
)

/** Unidirectional: UI sends intents (functions below) -> VM updates [state] -> UI re-renders. */
class CoreTestViewModel(app: Application) : AndroidViewModel(app) {
    private val paths = CorePaths(app)
    private val _state = MutableStateFlow(CoreTestUiState())
    val state: StateFlow<CoreTestUiState> = _state.asStateFlow()

    private var session: EmulatorSession? = null
    private var cleared = false
    private val appScope get() = getApplication<com.quillandcell.ps1.DiscDenApp>().appScope
    private var surface: Surface? = null
    private var fpsJob: Job? = null

    fun runSelfTest() {
        if (_state.value.selfTest == SelfTestState.Running || session != null || _state.value.booting) return
        _state.update { it.copy(selfTest = SelfTestState.Running) }
        viewModelScope.launch {
            val r = SelfTest.run(getApplication())
            _state.update { it.copy(selfTest = SelfTestState.Done(r)) }
        }
    }

    fun bootSelfTestOnScreen() = boot("Self-test program") { SelfTest.exeFile(getApplication()) }

    /** Phase 1 accepts PS-X EXE homebrew only. Disc images come with the SAF library in Phase 2. */
    fun bootPickedFile(uri: Uri) = boot("Homebrew") {
        val bytes = getApplication<Application>().contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: throw EmulatorException("Couldn't read that file.")
        if (PsExe.parse(bytes) == null) throw EmulatorException(
            "That isn't a PS-X EXE homebrew file. Disc images (.chd, .cue/.bin, .pbp, .m3u) arrive with the game library in Phase 2.")
        File(paths.cache, "picked.exe").apply { writeBytes(bytes) }
    }

    private fun boot(title: String, prepare: suspend () -> File) {
        // Guard against double-taps while EmulatorSession.open() is still in flight.
        if (session != null || _state.value.booting) return
        _state.update { it.copy(booting = true) }
        // App scope: a finished open is never lost to cancellation (see PlayerViewModel).
        appScope.launch(Dispatchers.Main.immediate) {
            try {
                val file = withContext(Dispatchers.IO) { prepare() }
                val s = EmulatorSession.open(paths, file.absolutePath)
                if (cleared) { s.closeInBackground(appScope); return@launch }
                session = s
                s.setSurface(surface)
                s.start()
                _state.update { it.copy(playing = PlayingState(title)) }
                startFpsPolling()
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                _state.update { it.copy(message = e.message ?: "Couldn't start") }
            } finally {
                _state.update { it.copy(booting = false) }
            }
        }
    }

    private fun startFpsPolling() {
        fpsJob?.cancel()
        fpsJob = viewModelScope.launch {
            while (isActive) {
                delay(500)
                val fps = session?.measuredFps ?: break
                _state.update { s -> s.copy(playing = s.playing?.copy(fps = fps)) }
            }
        }
    }

    fun stopGame() {
        fpsJob?.cancel()
        session?.let { s ->
            s.setSurface(null)                // stop drawing (<= 1 frame)
            s.closeInBackground(appScope)     // teardown off the main thread
        }
        session = null
        _state.update { it.copy(playing = null) }
    }

    /** From the SurfaceView callbacks (null = destroyed; blocks until the renderer released it). */
    fun onSurface(s: Surface?) {
        surface = s
        session?.setSurface(s)
    }

    /** App went to background / came back: pause emulation and audio. */
    fun onVisible(visible: Boolean) {
        val s = session ?: return
        s.setPaused(!visible)
        _state.update { st -> st.copy(playing = st.playing?.copy(paused = !visible)) }
    }

    fun dismissMessage() = _state.update { it.copy(message = null) }

    override fun onCleared() {
        cleared = true
        stopGame()
    }
}
