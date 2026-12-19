package com.quillandcell.ps1.ui.coretest

import androidx.compose.ui.platform.LocalContext
import com.quillandcell.ps1.ui.common.launchSafely
import android.app.Activity
import androidx.activity.compose.BackHandler
import com.quillandcell.ps1.ui.common.EmulatorSurface
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.quillandcell.ps1.core.SelfTest

@Composable
fun CoreTestScreen(onBack: () -> Unit, onOpenLicenses: () -> Unit, vm: CoreTestViewModel = viewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()

    LifecycleStartEffect(Unit) {
        vm.onVisible(true)
        onStopOrDispose { vm.onVisible(false) }
    }

    val playing = state.playing
    if (playing != null) {
        GameView(playing, onSurface = vm::onSurface, onExit = vm::stopGame)
    } else {
        TestHarness(state, vm, onBack, onOpenLicenses)
    }

    state.message?.let { msg ->
        AlertDialog(
            onDismissRequest = vm::dismissMessage,
            confirmButton = { TextButton(onClick = vm::dismissMessage) { Text("OK") } },
            text = { Text(msg) },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TestHarness(state: CoreTestUiState, vm: CoreTestViewModel, onBack: () -> Unit, onOpenLicenses: () -> Unit) {
    val ctx = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(vm::bootPickedFile)
    }
    Scaffold(topBar = {
        TopAppBar(
            title = { Text("Diagnostics") },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
        )
    }) { inner ->
        Column(
            Modifier.fillMaxSize().padding(inner).verticalScroll(rememberScrollState()).padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // widthIn keeps it readable on tablets / unfolded foldables
            Column(Modifier.widthIn(max = 640.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "Boots PCSX-ReARMed through our libretro bridge using the built-in HLE BIOS " +
                        "and a tiny original test program bundled with the app.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                SelfTestCard(state.selfTest, onRun = vm::runSelfTest)
                Button(onClick = vm::bootSelfTestOnScreen, enabled = !state.booting, modifier = Modifier.fillMaxWidth()) {
                    Text("Boot self-test on screen (with sound)")
                }
                FilledTonalButton(onClick = { picker.launchSafely(ctx, arrayOf("*/*")) }, enabled = !state.booting, modifier = Modifier.fillMaxWidth()) {
                    Text("Open a homebrew .exe…")
                }
                OutlinedButton(onClick = onOpenLicenses, modifier = Modifier.fillMaxWidth()) {
                    Text("Open-source licenses")
                }
            }
        }
    }
}

@Composable
private fun SelfTestCard(st: SelfTestState, onRun: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Headless self-test", style = MaterialTheme.typography.titleMedium)
            when (st) {
                SelfTestState.Idle -> Text("Runs 180 frames off-screen and checks picture, sound and save states.")
                SelfTestState.Running -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.padding(end = 12.dp)); Text("Running…")
                }
                is SelfTestState.Done -> SelfTestReport(st.result)
            }
            Button(onClick = onRun, enabled = st != SelfTestState.Running) { Text("Run self-test") }
        }
    }
}

@Composable
private fun SelfTestReport(r: SelfTest.Result) {
    fun mark(ok: Boolean) = if (ok) "✓" else "✗"
    val lines = buildList {
        add("${mark(r.passed)} OVERALL: ${if (r.passed) "PASS" else "FAIL"}")
        if (r.error != null) add("✗ ${r.error}")
        add("${mark(r.ok)} core booted the program on HLE BIOS")
        add("${mark(r.pictureOk)} video ${r.width}x${r.height}  corner #%06X  centre #%06X".format(r.cornerRgb, r.centerRgb))
        add("${mark(r.audioOk)} audio ${r.audioFrames} frames, rms %.0f, %.0f Hz @ %.2f fps".format(r.audioRms, r.sampleRate, r.fps))
        add("${mark(r.stateRoundTrip)} save state ${r.stateBytes / 1024} KB, restore ${if (r.stateRoundTrip) "ok" else "failed"}")
    }
    Text(lines.joinToString("\n"), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun GameView(playing: PlayingState, onSurface: (android.view.Surface?) -> Unit, onExit: () -> Unit) {
    BackHandler(onBack = onExit)   // back gesture leaves the game
    val view = LocalView.current
    DisposableEffect(Unit) {       // immersive while playing
        val window = (view.context as Activity).window
        val ctl = WindowCompat.getInsetsController(window, view)
        ctl.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        ctl.hide(WindowInsetsCompat.Type.systemBars())
        onDispose { ctl.show(WindowInsetsCompat.Type.systemBars()) }
    }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        EmulatorSurface(onSurface, Modifier.fillMaxSize())
        Text(
            "${playing.title} · %.1f fps%s".format(playing.fps, if (playing.paused) " · paused" else ""),
            color = Color.White,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.safeDrawingPadding().padding(8.dp)
                .background(Color.Black.copy(alpha = 0.5f)).padding(horizontal = 8.dp, vertical = 4.dp),
        )
        OutlinedButton(onClick = onExit, modifier = Modifier.align(Alignment.TopEnd).safeDrawingPadding().padding(8.dp)) {
            Text("Exit", color = Color.White)
        }
    }
}
