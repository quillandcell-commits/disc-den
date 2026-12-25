package com.quillandcell.ps1.ui.player

import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.remember
import androidx.compose.foundation.selection.toggleable
import com.quillandcell.ps1.ui.common.InitialFocus
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import com.quillandcell.ps1.ui.common.focusOutline
import com.quillandcell.ps1.ui.common.launchSafely
import android.app.Activity
import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.material3.FilterChip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import com.quillandcell.ps1.input.ExtraButton
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.quillandcell.ps1.core.PadType
import com.quillandcell.ps1.core.ShaderPreset
import com.quillandcell.ps1.core.AspectMode
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import com.quillandcell.ps1.discDen
import com.quillandcell.ps1.input.Controls
import com.quillandcell.ps1.input.GamepadRouter
import com.quillandcell.ps1.ui.common.EmulatorSurface
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerScreen(gameId: Long, onExit: () -> Unit, resume: Boolean = false) {
    val app = LocalContext.current.discDen
    // Scoped to this back-stack entry (AppRoot): a fresh ViewModel for every launch.
    val vm: PlayerViewModel = viewModel { PlayerViewModel(app, gameId, resume) }
    val state by vm.state.collectAsStateWithLifecycle()
    val controls by vm.controls.collectAsStateWithLifecycle()
    val exit = { vm.exit(); onExit() }
    val view = LocalView.current

    // Back opens the menu while playing (so a stray swipe doesn't quit); back again exits.
    BackHandler {
        when {
            state.resumePrompt != null -> vm.answerResume(false)
            state.statesOpen -> vm.closeStates()
            state.cheatsOpen -> vm.closeCheats()
            state.editingLayout -> vm.finishEditLayout()
            state.menuOpen || !state.running -> exit()
            else -> vm.openMenu()
        }
    }
    LifecycleStartEffect(Unit) {
        vm.onVisible(true)
        onStopOrDispose { vm.onVisible(false) }
    }
    // Physical controllers: MainActivity -> GamepadRouter -> this game while it's on screen.
    DisposableEffect(vm) {
        val handler: (android.view.InputEvent) -> Boolean = vm::onInputEvent
        GamepadRouter.handler = handler
        onDispose { if (GamepadRouter.handler === handler) GamepadRouter.handler = null }
    }
    ImmersiveMode()
    // Controller players may not touch the screen for a long time: don't let it dim/lock.
    DisposableEffect(state.running) {
        view.keepScreenOn = state.running
        onDispose { view.keepScreenOn = false }
    }

    val showTouch = state.running && (state.touchOverride ?: !(controls.hideWithController && state.pads.isNotEmpty()))
    val dualShock = state.padType == PadType.DUALSHOCK
    val haptic = { view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); Unit }

    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
        val landscape = maxWidth > maxHeight
        if (showTouch && !landscape) {
            // Portrait: game on top, controls in the space below it.
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxWidth().safeDrawingPadding().aspectRatio(4f / 3f)) {
                    EmulatorSurface(vm::onSurface, Modifier.fillMaxSize())
                }
                TouchController(
                    controls = controls, landscape = false, dualShock = dualShock, editing = state.editingLayout,
                    onState = vm::onTouchState, onAnalogToggle = vm::onAnalogToggle, onHaptic = haptic,
                    onMoveGroup = { g, dx, dy -> vm.moveGroup(false, g, dx, dy) }, onMoveFinished = vm::persistControls,
                    modifier = Modifier.fillMaxWidth().weight(1f).navigationBarsPadding(),
                )
            }
        } else {
            EmulatorSurface(vm::onSurface, Modifier.fillMaxSize())
            if (showTouch) TouchController(
                controls = controls, landscape = true, dualShock = dualShock, editing = state.editingLayout,
                onState = vm::onTouchState, onAnalogToggle = vm::onAnalogToggle, onHaptic = haptic,
                onMoveGroup = { g, dx, dy -> vm.moveGroup(true, g, dx, dy) }, onMoveFinished = vm::persistControls,
                modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.displayCutout.union(WindowInsets.navigationBars)),
            )
        }

        val unzip = state.unzipping
        if (unzip != null && state.loading) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = MaterialTheme.shapes.large,
                modifier = Modifier.align(Alignment.Center).padding(32.dp),
            ) {
                Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Unzipping ${state.title.ifEmpty { "game" }}…", style = MaterialTheme.typography.titleMedium)
                    LinearProgressIndicator(progress = { unzip }, modifier = Modifier.fillMaxWidth())
                    Text("${(unzip * 100).toInt()}% · first launch only — next time it starts instantly.",
                        style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = exit, modifier = Modifier.align(Alignment.End).focusOutline()) { Text("Cancel") }
                }
            }
        } else if (state.loading) CircularProgressIndicator(Modifier.align(Alignment.Center))

        if (state.running && !state.editingLayout) FilledIconButton(
            onClick = vm::openMenu,
            colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color.Black.copy(alpha = 0.45f)),
            modifier = Modifier.align(Alignment.TopEnd).safeDrawingPadding().padding(8.dp).focusOutline(),
        ) { Icon(Icons.Filled.MoreVert, contentDescription = "Menu", tint = Color.White) }

        if (state.running && controls.showFps && !state.editingLayout) Text(
            "%.0f fps".format(state.fps), color = Color.White, style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.align(Alignment.TopCenter).safeDrawingPadding().padding(top = 12.dp)
                .background(Color.Black.copy(alpha = 0.45f), MaterialTheme.shapes.small)
                .padding(horizontal = 8.dp, vertical = 2.dp),
        )

        if (state.running && !state.editingLayout) SpeedButtons(
            state = state, rewindOn = controls.rewind, ffSpeed = controls.ffSpeed,
            onRewind = vm::setRewinding, onFastForward = { vm.setFastForward(!state.fastForward) },
            quickButtons = controls.quickButtons, onQuickSave = vm::quickSave, onQuickLoad = vm::quickLoad,
            // Landscape: centred over the picture, clear of the L1/L2 buttons on the left.
            modifier = Modifier.align(if (landscape) Alignment.TopCenter else Alignment.TopStart).safeDrawingPadding().padding(8.dp),
        )

        if (state.editingLayout) EditLayoutBar(
            onReset = { vm.resetLayout(landscape) }, onDone = vm::finishEditLayout,
            modifier = Modifier.align(Alignment.TopCenter).safeDrawingPadding().padding(8.dp),
        )

        state.message?.let { msg ->
            LaunchedEffect(msg) { delay(2200); vm.messageShown() }
            Text(msg, color = Color.White, style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.align(Alignment.Center).padding(24.dp)
                    .background(Color.Black.copy(alpha = 0.65f)).padding(horizontal = 12.dp, vertical = 6.dp))
        }
    }

    if (state.menuOpen) {
        ModalBottomSheet(onDismissRequest = vm::closeMenu, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            GameMenu(state, controls, vm, exit)
        }
    }

    if (state.cheatsOpen) {
        ModalBottomSheet(onDismissRequest = vm::closeCheats, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            CheatsSheet(state, vm)
        }
    }

    if (state.gameSettingsOpen) {
        com.quillandcell.ps1.ui.common.GameSettingsSheet(
            gameId = vm.gameId, gameTitle = state.title,
            onChanged = { vm.reapplyGameOptions() },   // the game is paused; changes apply now
            onDismiss = vm::closeGameSettings,          // closing it resumes play
        )
    }

    state.aspectScopePrompt?.let { m ->
        val label = when (m) { AspectMode.ORIGINAL -> "4:3"; AspectMode.STRETCH -> "Stretch"; AspectMode.INTEGER -> "Integer" }
        val thisGame = remember { FocusRequester() }
        InitialFocus(thisGame)
        AlertDialog(
            onDismissRequest = { vm.answerAspectScope(null) },
            title = { Text("Picture size: $label") },
            text = { Text("Use it for ${state.title} only, or for all games?") },
            confirmButton = {
                TextButton(modifier = Modifier.focusOutline().focusRequester(thisGame), onClick = { vm.answerAspectScope(true) }) { Text("This game only") }
            },
            dismissButton = { TextButton(modifier = Modifier.focusOutline(), onClick = { vm.answerAspectScope(false) }) { Text("All games") } },
        )
    }

    if (state.statesOpen) {
        ModalBottomSheet(onDismissRequest = vm::closeStates, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            SaveStatesSheet(state, vm)
        }
    }

    state.resumePrompt?.takeIf { !state.resumeSilently }?.let { auto ->
        val continueFocus = remember { FocusRequester() }
        InitialFocus(continueFocus)
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Continue where you left off?") },
            text = { Text("Saved " + android.text.format.DateUtils.getRelativeTimeSpanString(auto.createdAt) + ".") },
            confirmButton = { TextButton(modifier = Modifier.focusOutline().focusRequester(continueFocus), onClick = { vm.answerResume(true) }) { Text("Continue") } },
            dismissButton = { TextButton(modifier = Modifier.focusOutline(), onClick = { vm.answerResume(false) }) { Text("Start over") } },
        )
    }

    state.error?.let { msg ->
        AlertDialog(
            onDismissRequest = exit,
            confirmButton = { TextButton(modifier = Modifier.focusOutline(), onClick = exit) { Text("Back to library") } },
            title = { Text("Can't start game") },
            text = { Text(msg) },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun GameMenu(state: PlayerUiState, controls: Controls, vm: PlayerViewModel, exit: () -> Unit) {
    val ctx = LocalContext.current
    val resumeFocus = remember { FocusRequester() }
    InitialFocus(resumeFocus)   // controller players land on Resume; D-pad scrolls the rest
    val exportCard = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) {
        it?.let(vm::exportMemoryCard)
    }
    val importCard = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(vm::importMemoryCard) }
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(state.title, style = MaterialTheme.typography.titleLarge)
        Text("%.1f fps".format(state.fps), style = MaterialTheme.typography.labelMedium)
        FilledTonalButton(onClick = vm::closeMenu, modifier = Modifier.focusOutline().focusRequester(resumeFocus).fillMaxWidth()) { Text("Resume") }

        HorizontalDivider()
        Text("Save states", style = MaterialTheme.typography.titleSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(onClick = { vm.quickSave(); vm.closeMenu() }, modifier = Modifier.focusOutline().weight(1f)) { Text("Quick save") }
            OutlinedButton(onClick = { vm.quickLoad(); vm.closeMenu() }, modifier = Modifier.focusOutline().weight(1f)) { Text("Quick load") }
        }
        FilledTonalButton(onClick = vm::openStates, modifier = Modifier.focusOutline().fillMaxWidth()) {
            Text("All save states (${state.states.size})")
        }

        OutlinedButton(onClick = vm::openCheats, modifier = Modifier.focusOutline().fillMaxWidth()) {
            val on = state.cheats.count { it.enabled }
            Text(if (on > 0) "Cheats ($on on)" else "Cheats…")
        }

        HorizontalDivider()
        Text("Speed", style = MaterialTheme.typography.titleSmall)
        ToggleRow("Fast-forward" + proTag(state), state.fastForward) { vm.setFastForward(it) }
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            val speeds = listOf(2, 3, 4)
            speeds.forEachIndexed { i, x ->
                SegmentedButton(modifier = Modifier.focusOutline(8), selected = controls.ffSpeed == x, onClick = { vm.setFastForwardSpeed(x) },
                    shape = SegmentedButtonDefaults.itemShape(i, speeds.size),
                ) { Text("$x×") }
            }
        }
        ToggleRow("Rewind (hold ⏪)" + proTag(state), controls.rewind) { vm.setRewindEnabled(it) }
        ToggleRow("Show FPS counter", controls.showFps) { vm.setShowFps(it) }
        Text("CPU boost (this game)", style = MaterialTheme.typography.labelLarge)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            listOf("Off", "Boost", "Max").forEachIndexed { i, label ->
                SegmentedButton(
                    modifier = Modifier.focusOutline(8), selected = state.cpuBoost == i, onClick = { vm.setCpuBoost(i) },
                    shape = SegmentedButtonDefaults.itemShape(i, 3),
                ) { Text(label) }
            }
        }
        Text("Smooths out slowdown in games that dropped frames on the original console. Some games glitch " +
            "or freeze when boosted — if that happens, set it back to Off.", style = MaterialTheme.typography.bodySmall)
        ToggleRow("Fast CD loading (this game)", state.turboCd) { vm.setTurboCd(it) }
        Text("Shorter loading screens. A few games time scenes to the real disc speed and may hang — turn it " +
            "off if this game misbehaves.", style = MaterialTheme.typography.bodySmall)

        HorizontalDivider()
        Text("Screen and controls", style = MaterialTheme.typography.titleSmall)
        val app = ctx.discDen
        val own by remember(vm.gameId) { com.quillandcell.ps1.ui.common.GameSettingsModel.ownCount(app, vm.gameId) }
            .collectAsStateWithLifecycle(initialValue = 0)
        FilledTonalButton(onClick = vm::openGameSettings, modifier = Modifier.focusOutline().fillMaxWidth()) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Game settings")
                Text(if (own > 0) com.quillandcell.ps1.ui.common.GameSettingsModel.ownCountText(own)
                    else "Screen, speed and controls just for this game", style = MaterialTheme.typography.labelSmall)
            }
        }

        HorizontalDivider()
        Text("Video", style = MaterialTheme.typography.titleSmall)
        ToggleRow("2× internal resolution", state.internalRes2x) { vm.setInternalRes2x(it) }
        Text("Sharper 3D. Needs a recent phone; applies on the next redrawn frame.", style = MaterialTheme.typography.bodySmall)
        Text("Screen filter" + proTag(state), style = MaterialTheme.typography.labelLarge)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            ShaderPreset.entries.forEachIndexed { i, p ->
                SegmentedButton(modifier = Modifier.focusOutline(8), selected = state.shader == p, onClick = { vm.setShader(p) },
                    shape = SegmentedButtonDefaults.itemShape(i, ShaderPreset.entries.size),
                ) { Text(when (p) { ShaderPreset.NONE -> "Clean"; ShaderPreset.SCANLINES -> "Scanlines"; ShaderPreset.CRT -> "CRT" }) }
            }
        }
        ToggleRow("Smooth pixels", controls.smooth) { vm.setSmooth(it) }
        ToggleRow("Dithering (original grainy shading)", controls.dithering) { vm.setDithering(it) }
        Text("Picture size", style = MaterialTheme.typography.labelLarge)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            AspectMode.entries.forEachIndexed { i, m ->
                SegmentedButton(modifier = Modifier.focusOutline(8), selected = controls.aspect == m.name, onClick = { vm.setAspect(m) },
                    shape = SegmentedButtonDefaults.itemShape(i, AspectMode.entries.size),
                ) { Text(when (m) { AspectMode.ORIGINAL -> "4:3"; AspectMode.STRETCH -> "Stretch"; AspectMode.INTEGER -> "Integer" }) }
            }
        }

        HorizontalDivider()
        Text("Memory card", style = MaterialTheme.typography.titleSmall)
        Text("Back up or move this game's saves. Works with RetroArch (.srm), DuckStation (.mcd) and ePSXe (.mcr) cards.",
            style = MaterialTheme.typography.bodySmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(onClick = { exportCard.launchSafely(ctx, vm.exportName()) }, modifier = Modifier.focusOutline().weight(1f)) { Text("Export…") }
            OutlinedButton(onClick = { importCard.launchSafely(ctx, arrayOf("*/*")) }, modifier = Modifier.focusOutline().weight(1f)) { Text("Import…") }
        }

        if (state.discCount > 1) {
            HorizontalDivider()
            Text("Swap disc", style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (i in 0 until state.discCount) {
                    if (i == state.currentDisc) {
                        FilledTonalButton(modifier = Modifier.focusOutline(), onClick = {}, enabled = false) { Text("Disc ${i + 1} ✓") }
                    } else {
                        FilledTonalButton(modifier = Modifier.focusOutline(), onClick = { vm.swapDisc(i) }) { Text("Disc ${i + 1}") }
                    }
                }
            }
            Text("Swap when the game asks for the next disc.", style = MaterialTheme.typography.bodySmall)
        }

        HorizontalDivider()
        Text("Controller", style = MaterialTheme.typography.titleSmall)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            PadType.entries.forEachIndexed { i, t ->
                SegmentedButton(modifier = Modifier.focusOutline(8), selected = state.padType == t, onClick = { vm.setPadType(t) },
                    shape = SegmentedButtonDefaults.itemShape(i, PadType.entries.size),
                ) { Text(if (t == PadType.DUALSHOCK) "DualShock" else "Digital") }
            }
        }
        Text(
            if (state.padType == PadType.DUALSHOCK) "Analog sticks + rumble. Press ANALOG to switch analog mode in games that support it."
            else "Original digital pad: best for older games that don't recognise a DualShock.",
            style = MaterialTheme.typography.bodySmall,
        )
        val p1 = state.pads.firstOrNull { it.port == 0 }
        ToggleRow(
            if (p1 != null) "Nintendo layout for ${p1.name}" else "Nintendo layout (swap A/B and X/Y)",
            controls.forDevice(p1?.descriptor).nintendoLayout,
        ) { vm.setNintendoLayout(it) }
        Text("Turn on if Confirm/Cancel feel swapped on a Switch Pro or 8BitDo controller in Switch mode. " +
            (if (p1 != null) "Saved for this controller only. " else "") +
            "Remap individual buttons in Settings.", style = MaterialTheme.typography.bodySmall)
        ToggleRow("Multitap: players 3 and 4", state.multitap) { vm.setMultitap(it) }
        Text("For party games that support a multitap (look for \"Multitap\" on the game's case). " +
            "Connect up to 4 controllers. Restarts the game; saved for this game.", style = MaterialTheme.typography.bodySmall)
        if (state.pads.isEmpty()) {
            Text("No controller connected — pair one over Bluetooth or plug in USB, it's detected automatically.",
                style = MaterialTheme.typography.bodySmall)
        } else {
            state.pads.forEach { Text("🎮 Player ${it.port + 1}: ${it.name}", style = MaterialTheme.typography.bodyMedium) }
            Text("Hotkeys (hold Select): Start this menu · R2 fast-forward · L2 rewind · R1 quick save · " +
                "L1 quick load. L3+R3 = ANALOG. Home/Back also open this menu; B closes it.", style = MaterialTheme.typography.bodySmall)
        }

        HorizontalDivider()
        Text("Touch controls", style = MaterialTheme.typography.titleSmall)
        val autoVisible = !(controls.hideWithController && state.pads.isNotEmpty())
        ToggleRow("Show touch controls", state.touchOverride ?: autoVisible) { vm.setTouchVisible(it) }
        ToggleRow("Hide when a controller is connected", controls.hideWithController) { v -> vm.updateControls { it.copy(hideWithController = v) } }
        ToggleRow("Haptic feedback", controls.haptics) { v -> vm.updateControls { it.copy(haptics = v) } }
        ToggleRow("Rumble on phone", controls.rumbleOnPhone) { v -> vm.updateControls { it.copy(rumbleOnPhone = v) } }
        ToggleRow("Quick Save / Load buttons (slot 1)", controls.quickButtons) { v -> vm.updateControls { it.copy(quickButtons = v) } }
        Text("Opacity", style = MaterialTheme.typography.labelLarge)
        Slider(value = controls.opacity, onValueChange = { v -> vm.previewControls { it.copy(opacity = v) } },
            onValueChangeFinished = vm::persistControls, valueRange = 0.2f..1f)
        Text("Size", style = MaterialTheme.typography.labelLarge)
        Slider(value = controls.scale, onValueChange = { v -> vm.previewControls { it.copy(scale = v) } },
            onValueChangeFinished = vm::persistControls, valueRange = 0.7f..1.4f)
        Text("Extra button", style = MaterialTheme.typography.labelLarge)
        Text("Adds one on-screen button that presses a combo, or repeats a button fast while you hold it (turbo).",
            style = MaterialTheme.typography.bodySmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ExtraButton.entries.forEach { b ->
                FilterChip(modifier = Modifier.focusOutline(), selected = controls.extraButton == b, onClick = { vm.setExtraButton(b) }, label = { Text(b.label) })
            }
        }
        OutlinedButton(onClick = vm::startEditLayout, modifier = Modifier.focusOutline().fillMaxWidth()) { Text("Edit layout…") }

        HorizontalDivider()
        OutlinedButton(onClick = vm::reset, modifier = Modifier.focusOutline().fillMaxWidth()) { Text("Reset game") }
        OutlinedButton(onClick = exit, modifier = Modifier.focusOutline().fillMaxWidth()) { Text("Exit to library") }
    }
}

private fun proTag(state: PlayerUiState) = if (state.isPro) "" else "  · Pro"

/** ⏪ hold-to-rewind and ⏩ fast-forward toggle, top-left over the game. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SpeedButtons(
    state: PlayerUiState, rewindOn: Boolean, ffSpeed: Int,
    onRewind: (Boolean) -> Unit, onFastForward: () -> Unit,
    quickButtons: Boolean = false, onQuickSave: () -> Unit = {}, onQuickLoad: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (quickButtons) {
            HudChip("Save", "Quick save to slot 1", onQuickSave)
            HudChip("Load", "Quick load slot 1", onQuickLoad)
        }
        if (rewindOn) Surface(
            color = if (state.rewinding) MaterialTheme.colorScheme.primary else Color.Black.copy(alpha = 0.45f),
            shape = MaterialTheme.shapes.extraLarge,
            modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                .semantics {
                    contentDescription = "Rewind, hold to go back in time"
                    role = Role.Button
                    stateDescription = if (state.rewinding) "Rewinding" else ""
                }
                .pointerInput(Unit) {
                    detectTapGestures(onPress = {
                        onRewind(true)
                        try { tryAwaitRelease() } finally { onRewind(false) }
                    })
                },
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text("⏪", color = Color.White, modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp).clearAndSetSemantics {})
            }
        }
        if (state.isPro) Surface(
            color = if (state.fastForward) MaterialTheme.colorScheme.primary else Color.Black.copy(alpha = 0.45f),
            shape = MaterialTheme.shapes.extraLarge,
            onClick = onFastForward,
            modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).semantics {
                contentDescription = "Fast-forward $ffSpeed times"
                stateDescription = if (state.fastForward) "On" else "Off"
            },
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(if (state.fastForward) "⏩ $ffSpeed×" else "⏩", color = Color.White,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp).clearAndSetSemantics {})
            }
        }
    }
}

@Composable
private fun HudChip(label: String, description: String, onClick: () -> Unit) {
    Surface(
        color = Color.Black.copy(alpha = 0.45f),
        shape = MaterialTheme.shapes.extraLarge,
        onClick = onClick,
        modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).semantics { contentDescription = description },
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(label, color = Color.White, style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp).clearAndSetSemantics {})
        }
    }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    // The whole row is one toggle: a bigger touch target, and one D-pad stop that A flips.
    Row(
        Modifier.fillMaxWidth().focusOutline(12)
            .toggleable(value = checked, onValueChange = onChange, role = Role.Switch)
            .padding(horizontal = 4.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun EditLayoutBar(onReset: () -> Unit, onDone: () -> Unit, modifier: Modifier = Modifier) {
    Surface(modifier, color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = MaterialTheme.shapes.large, tonalElevation = 4.dp) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Drag controls to move them", style = MaterialTheme.typography.labelLarge)
            TextButton(modifier = Modifier.focusOutline(), onClick = onReset) { Text("Reset") }
            FilledTonalButton(modifier = Modifier.focusOutline(), onClick = onDone) { Text("Done") }
        }
    }
}

@Composable
private fun ImmersiveMode() {
    val view = LocalView.current
    DisposableEffect(Unit) {
        val window = (view.context as Activity).window
        val ctl = WindowCompat.getInsetsController(window, view)
        ctl.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        ctl.hide(WindowInsetsCompat.Type.systemBars())
        onDispose { ctl.show(WindowInsetsCompat.Type.systemBars()) }
    }
}
