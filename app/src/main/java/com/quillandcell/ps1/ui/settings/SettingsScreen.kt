package com.quillandcell.ps1.ui.settings

import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import androidx.compose.runtime.produceState
import androidx.compose.foundation.text.selection.SelectionContainer
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import com.quillandcell.ps1.data.AutoBackup
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.material3.FilterChip
import androidx.compose.foundation.layout.FlowRow
import com.quillandcell.ps1.ui.common.rememberConnectedPads
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.toggleable
import com.quillandcell.ps1.ui.common.InitialFocus
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import com.quillandcell.ps1.ui.common.focusOutline
import androidx.compose.material3.TextButton
import androidx.compose.material3.AlertDialog
import com.quillandcell.ps1.ui.common.launchSafely
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.quillandcell.ps1.discDen
import com.quillandcell.ps1.domain.BiosCatalog
import com.quillandcell.ps1.input.AutoResume
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(onBack: () -> Unit, onOpenLicenses: () -> Unit, onOpenDiagnostics: () -> Unit) {
    val context = LocalContext.current
    val app = context.discDen
    val version = remember {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: ""
    }
    val vm: SettingsViewModel = viewModel { SettingsViewModel(app.library, app.bios, app.memoryCards, app.backups) }
    val controls by app.controls.state.collectAsStateWithLifecycle()
    var remapOpen by remember { mutableStateOf(false) }
    var padTarget by remember { mutableStateOf<String?>(null) }   // null = defaults for all controllers
    val exportAll = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) {
        it?.let(vm::exportAllCards)
    }
    val importCards = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) {
        it?.let(vm::importCardsFolder)
    }
    val backupAll = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) {
        it?.let(vm::backupAll)
    }
    var restoreUri by remember { mutableStateOf<android.net.Uri?>(null) }
    val coversFolder by app.library.coversFolder.collectAsStateWithLifecycle()
    val zipLimit by app.zips.limitGb.collectAsStateWithLifecycle()
    var zipRefresh by remember { mutableStateOf(0) }
    val zipUsed by produceState(-1L, zipRefresh) { value = withContext(Dispatchers.IO) { app.zips.usedBytes() } }
    val coversFolderName = remember(coversFolder) { app.library.coversFolderName() }
    val coversPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) {
        it?.let { u -> app.library.setCoversFolder(u); vm.rescan() }
    }
    val auto by app.autoBackup.state.collectAsStateWithLifecycle()
    val autoTargetName = remember(auto.folder, auto.file) { app.autoBackup.targetName(auto) }
    val scope = rememberCoroutineScope()
    val autoFolderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) {
        it?.let { u -> app.autoBackup.setFolder(u); if (auto.mode == AutoBackup.Mode.OFF) app.autoBackup.setMode(AutoBackup.Mode.DAILY) }
    }
    val autoFilePicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) {
        it?.let { u -> app.autoBackup.setFile(u); if (auto.mode == AutoBackup.Mode.OFF) app.autoBackup.setMode(AutoBackup.Mode.DAILY) }
    }
    val restorePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { restoreUri = it }
    val state by vm.state.collectAsStateWithLifecycle()
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { it?.let(vm::addFolder) }
    val biosPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(vm::importBios) }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(state.message) { state.message?.let { snackbar.showSnackbar(it); vm.messageShown() } }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = { IconButton(modifier = Modifier.focusOutline(), onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { inner ->
        restoreUri?.let { uri ->
            val cancelFocus = remember { FocusRequester() }
            InitialFocus(cancelFocus)   // the safe choice first
            AlertDialog(
                onDismissRequest = { restoreUri = null },
                title = { Text("Restore this backup?") },
                text = { Text("Memory cards and save states in the backup replace the ones on this phone for the same " +
                    "games. Replaced memory cards are kept as a .bak copy. Other games are not touched.") },
                confirmButton = { TextButton(modifier = Modifier.focusOutline(), onClick = { vm.restoreAll(uri); restoreUri = null }) { Text("Restore") } },
                dismissButton = { TextButton(modifier = Modifier.focusOutline().focusRequester(cancelFocus), onClick = { restoreUri = null }) { Text("Cancel") } },
            )
        }
        if (remapOpen) RemapDialog(
            controls = controls.forDevice(padTarget),
            onChange = { m ->
                val name = controls.profiles[padTarget]?.name ?: connectedPadName(padTarget)
                app.controls.update { it.withMapping(padTarget, name, it.forDevice(padTarget).nintendoLayout, m) }
            },
            onDismiss = { remapOpen = false },
        )
        Column(Modifier.fillMaxSize().padding(inner)) {
            if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Column(Modifier.widthIn(max = 720.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Section("Game folders") {
                        if (state.folders.isEmpty()) Text("No folders yet.", style = MaterialTheme.typography.bodyMedium)
                        state.folders.forEach { f ->
                            ListItem(
                                headlineContent = { Text(f.displayName) },
                                supportingContent = { Text(f.lastScanAt?.let { "Scanned " + android.text.format.DateUtils.getRelativeTimeSpanString(it) } ?: "Not scanned yet") },
                                trailingContent = {
                                    IconButton(modifier = Modifier.focusOutline(), onClick = { vm.removeFolder(f) }) { Icon(Icons.Filled.Delete, contentDescription = "Remove ${f.displayName}") }
                                },
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilledTonalButton(modifier = Modifier.focusOutline(), onClick = { folderPicker.launchSafely(context, null) }) { Text("Add folder") }
                            if (state.folders.isNotEmpty()) OutlinedButton(modifier = Modifier.focusOutline(), onClick = vm::rescan, enabled = !state.busy) { Text("Rescan all") }
                        }
                    }

                    Section("Playing") {
                        Text("When a game has a session saved from last time", style = MaterialTheme.typography.labelLarge)
                        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                            AutoResume.entries.forEachIndexed { i, m ->
                                SegmentedButton(modifier = Modifier.focusOutline(8), selected = controls.autoResume == m,
                                    onClick = { app.controls.update { it.copy(autoResume = m) } },
                                    shape = SegmentedButtonDefaults.itemShape(i, AutoResume.entries.size),
                                ) { Text(when (m) { AutoResume.ASK -> "Ask"; AutoResume.ALWAYS -> "Continue"; AutoResume.OFF -> "Start fresh" }) }
                            }
                        }
                        Text(
                            when (controls.autoResume) {
                                AutoResume.ASK -> "Ask whether to continue or start over."
                                AutoResume.ALWAYS -> "Jump straight back in where you left off, no question."
                                AutoResume.OFF -> "Always boot to the title screen. Your in-game saves and save states are kept."
                            },
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }

                    Section("Controllers") {
                        // Which controller these settings are for: the defaults, or one pad's own profile.
                        val pads = rememberConnectedPads()
                        val saved = controls.profiles.filterKeys { k -> pads.none { it.first == k } }
                        val targets = listOf<Pair<String?, String>>(null to "All controllers") +
                            pads.map { it.first to it.second } + saved.map { (k, p) -> k to "${p.name} (not connected)" }
                        if (padTarget != null && targets.none { it.first == padTarget }) padTarget = null
                        val targetName = targets.firstOrNull { it.first == padTarget }?.second?.removeSuffix(" (not connected)")
                        val effective = controls.forDevice(padTarget)
                        if (targets.size > 1) {
                            Text("Settings for", style = MaterialTheme.typography.labelLarge)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                targets.forEach { (d, label) ->
                                    FilterChip(selected = padTarget == d, onClick = { padTarget = d }, label = { Text(label) },
                                        modifier = Modifier.focusOutline())
                                }
                            }
                            Text(
                                when {
                                    padTarget == null -> "Used by every controller that doesn't have its own settings."
                                    padTarget in controls.profiles -> "This controller has its own settings."
                                    else -> "Using the defaults. Change something below to give it its own settings."
                                },
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        Row(
                            Modifier.fillMaxWidth().focusOutline(12)
                                .toggleable(value = effective.nintendoLayout, role = Role.Switch, onValueChange = { v ->
                                    app.controls.update { it.withMapping(padTarget, targetName, v, it.forDevice(padTarget).keyMap) }
                                })
                                .padding(horizontal = 4.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text("Nintendo layout", style = MaterialTheme.typography.bodyLarge)
                                Text("Swap A/B and X/Y for Switch Pro or 8BitDo (Switch mode) controllers.",
                                    style = MaterialTheme.typography.bodySmall)
                            }
                            Switch(checked = effective.nintendoLayout, onCheckedChange = null)
                        }
                        OutlinedButton(onClick = { remapOpen = true }, modifier = Modifier.focusOutline().fillMaxWidth()) {
                            Text(if (effective.keyMap.isEmpty()) "Remap buttons…" else "Remap buttons… (customized)")
                        }
                        if (padTarget != null && padTarget in controls.profiles) {
                            TextButton(onClick = { val d = padTarget; app.controls.update { it.copy(profiles = it.profiles - d!!) } },
                                modifier = Modifier.focusOutline()) { Text("Forget this controller's settings") }
                        }
                    }

                    Section("Backup & restore") {
                        Text("Save every memory card and save state (with thumbnails) to one .zip — keep it in Drive, " +
                            "on a PC, anywhere — and restore it on this or a new phone.", style = MaterialTheme.typography.bodySmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilledTonalButton(modifier = Modifier.focusOutline(), onClick = { backupAll.launchSafely(context, vm.backupName()) }, enabled = !state.busy) {
                                Text("Back up…")
                            }
                            OutlinedButton(modifier = Modifier.focusOutline(), onClick = { restorePicker.launchSafely(context, arrayOf("application/zip", "application/octet-stream")) },
                                enabled = !state.busy) { Text("Restore…") }
                        }
                        HorizontalDivider()
                        Text("Automatic backup", style = MaterialTheme.typography.labelLarge)
                        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                            AutoBackup.Mode.entries.forEachIndexed { i, m ->
                                SegmentedButton(
                                    selected = auto.mode == m, onClick = { app.autoBackup.setMode(m) },
                                    shape = SegmentedButtonDefaults.itemShape(i, AutoBackup.Mode.entries.size),
                                    modifier = Modifier.focusOutline(8),
                                ) { Text(when (m) { AutoBackup.Mode.OFF -> "Off"; AutoBackup.Mode.AFTER_PLAY -> "After playing"; AutoBackup.Mode.DAILY -> "Daily" }) }
                            }
                        }
                        Text(
                            when {
                                !auto.hasTarget -> "Pick where backups go. A folder keeps the last ${auto.keep} backups; " +
                                    "Google Drive works as a single file that's replaced each time (Drive uploads it — " +
                                    "Disc Den itself never goes online)."
                                auto.folder != null -> "Saving to folder \"${autoTargetName ?: "chosen folder"}\" — keeps the last ${auto.keep}."
                                else -> "Saving to \"${autoTargetName ?: "chosen file"}\" — replaced each time."
                            },
                            style = MaterialTheme.typography.bodySmall,
                        )
                        if (auto.mode != AutoBackup.Mode.OFF && !auto.hasTarget)
                            Text("Automatic backup is on but has nowhere to save yet.", color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { autoFolderPicker.launchSafely(context, null) }, modifier = Modifier.focusOutline()) {
                                Text("Choose folder…")
                            }
                            OutlinedButton(onClick = { autoFilePicker.launchSafely(context, "Disc Den backup.zip") }, modifier = Modifier.focusOutline()) {
                                Text("Use one file (Drive)…")
                            }
                            if (auto.hasTarget) FilledTonalButton(
                                onClick = {
                                    scope.launch {
                                        val r = app.autoBackup.run()
                                        snackbar.showSnackbar(r.fold({ "Backed up to ${autoTargetName ?: "your backup location"}." },
                                            { it.message ?: "Backup failed" }))
                                    }
                                },
                                enabled = !auto.running, modifier = Modifier.focusOutline(),
                            ) { Text(if (auto.running) "Backing up…" else "Back up now") }
                        }
                        when {
                            auto.lastError != null -> Text("Last automatic backup failed: ${auto.lastError}",
                                color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                            auto.lastAt > 0 -> Text("Last backup " + android.text.format.DateUtils.getRelativeTimeSpanString(auto.lastAt) + ".",
                                style = MaterialTheme.typography.bodySmall)
                        }
                        HorizontalDivider()
                        Text("Memory cards only, for another emulator (RetroArch .srm; rename to .mcd for DuckStation).",
                            style = MaterialTheme.typography.bodySmall)
                        OutlinedButton(modifier = Modifier.focusOutline(), onClick = { exportAll.launchSafely(context, vm.exportAllName()) }, enabled = !state.busy) {
                            Text("Export memory cards…")
                        }
                        Text("Coming from RetroArch, DuckStation or another phone? Pick the folder with your memory " +
                            "cards and each one is matched to its game by name. Cards it replaces are kept as .bak.",
                            style = MaterialTheme.typography.bodySmall)
                        OutlinedButton(modifier = Modifier.focusOutline(), onClick = { importCards.launchSafely(context, null) }, enabled = !state.busy) {
                            Text("Import memory cards from a folder…")
                        }
                    }

                    Section("Zipped games (.zip / .7z)") {
                        Text("Games in .zip and .7z files are unzipped the first time you play them, then kept so they start " +
                            "instantly. When the space below fills up, the games you played longest ago are removed " +
                            "(your original files are never touched).", style = MaterialTheme.typography.bodySmall)
                        Text("Space for unzipped games", style = MaterialTheme.typography.labelLarge)
                        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                            listOf(2, 4, 8, 16).forEachIndexed { i, gb ->
                                SegmentedButton(
                                    selected = zipLimit == gb, onClick = { app.zips.setLimitGb(gb) },
                                    shape = SegmentedButtonDefaults.itemShape(i, 4), modifier = Modifier.focusOutline(8),
                                ) { Text("$gb GB") }
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                if (zipUsed < 0) "Checking…" else "Using " + android.text.format.Formatter.formatShortFileSize(context, zipUsed),
                                style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f),
                            )
                            OutlinedButton(
                                onClick = { scope.launch { app.zips.clear(); zipRefresh++ } },
                                enabled = zipUsed > 0, modifier = Modifier.focusOutline(),
                            ) { Text("Clear") }
                        }
                        Text("Tip: converting games to .chd (with the free chdman tool on a PC) makes them smaller and " +
                            "start instantly, with no unzipping.", style = MaterialTheme.typography.bodySmall)
                    }

                    Section("Cover art") {
                        val coverState by app.covers.state.collectAsStateWithLifecycle()
                        var cacheRefresh by remember { mutableStateOf(0) }
                        val cacheBytes by produceState(0L, cacheRefresh, coverState.running) {
                            value = withContext(Dispatchers.IO) { app.covers.cacheBytes() }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Download cover art", style = MaterialTheme.typography.bodyLarge)
                                Text("Box art from the libretro-thumbnails collection. Only game names are sent, to fetch " +
                                    "images. No accounts or tracking. Covers download on Wi-Fi and are saved on this phone, " +
                                    "so each one downloads once.", style = MaterialTheme.typography.bodySmall)
                            }
                            Switch(checked = coverState.enabled && coverState.asked, onCheckedChange = { app.covers.setEnabled(it) },
                                modifier = Modifier.focusOutline())
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { scope.launch { val m = app.covers.refresh(); if (m.isNotEmpty()) snackbar.showSnackbar(m); cacheRefresh++ } },
                                enabled = !coverState.running, modifier = Modifier.focusOutline()) {
                                Text(if (coverState.running) "Refreshing…" else "Refresh covers")
                            }
                            OutlinedButton(onClick = { scope.launch { app.covers.clearCache(); cacheRefresh++; snackbar.showSnackbar("Cover cache cleared") } },
                                enabled = !coverState.running && cacheBytes > 0, modifier = Modifier.focusOutline()) {
                                Text("Clear cover cache" + if (cacheBytes > 0) " (${android.text.format.Formatter.formatShortFileSize(context, cacheBytes)})" else "")
                            }
                        }
                        Text("Your own pictures always come first: an image next to a game with the same name " +
                            "(Game.chd + Game.png), a cover.jpg in a game's own folder, or a \"covers\" / \"boxart\" " +
                            "folder inside your game folder. Long-press a game to set or reset its cover.",
                            style = MaterialTheme.typography.bodySmall)
                        Text(
                            if (coversFolder == null) "You can also add a separate folder of covers — for example the one " +
                                "ES-DE downloads into (ES-DE/downloaded_media/psx/covers)."
                            else "Also using covers from \"${coversFolderName ?: "your covers folder"}\".",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { coversPicker.launchSafely(context, null) }, modifier = Modifier.focusOutline()) {
                                Text(if (coversFolder == null) "Add covers folder…" else "Change…")
                            }
                            if (coversFolder != null) TextButton(onClick = { app.library.clearCoversFolder() }, modifier = Modifier.focusOutline()) {
                                Text("Remove")
                            }
                        }
                    }

                    Section("PS1 BIOS (optional)") {
                        val active = state.bios.firstOrNull()
                        Text(
                            if (active == null) "Using the built-in BIOS. Most games run fine with it."
                            else "Using your BIOS: ${active.model} (${active.region}).",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Text(
                            "For the best compatibility you can import a BIOS dumped from your own console. " +
                                "It's checked against known-good dumps (" +
                                BiosCatalog.known.map { it.fileName }.distinct().joinToString() + ") before use.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        state.bios.forEach { b ->
                            ListItem(
                                headlineContent = { Text(b.model ?: b.fileName) },
                                supportingContent = { Text("${b.fileName} · ${b.region} · MD5 verified") },
                                trailingContent = { IconButton(modifier = Modifier.focusOutline(), onClick = { vm.deleteBios(b) }) { Icon(Icons.Filled.Delete, contentDescription = "Remove BIOS") } },
                            )
                        }
                        FilledTonalButton(modifier = Modifier.focusOutline(), onClick = { biosPicker.launchSafely(context, arrayOf("*/*")) }, enabled = !state.busy) { Text("Import your BIOS…") }
                    }

                    Section("Launch from ES-DE, Daijisho, Beacon") {
                        Text("Frontends can start games straight into Disc Den. Add Disc Den as a custom emulator in your " +
                            "frontend with these details, and add the same game folder here in Disc Den once.",
                            style = MaterialTheme.typography.bodySmall)
                        SelectionContainer {
                            Text("Package: ${context.packageName}\nActivity: com.quillandcell.ps1.MainActivity\n" +
                                "Action: android.intent.action.VIEW\nData: the game file (ES-DE: %ROMSAF%)",
                                style = MaterialTheme.typography.bodySmall, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
                        }
                        Text("When you exit a game started this way, you go straight back to your frontend.",
                            style = MaterialTheme.typography.bodySmall)
                    }

                    if (com.quillandcell.ps1.ui.common.hasDenApps()) Section("More from the Den") {
                        com.quillandcell.ps1.ui.common.DenSettingsRows(Modifier.fillMaxWidth())
                    }

                    Section("About") {
                        OutlinedButton(onClick = onOpenDiagnostics, modifier = Modifier.focusOutline().fillMaxWidth()) { Text("Diagnostics (core self-test)") }
                        OutlinedButton(onClick = onOpenLicenses, modifier = Modifier.focusOutline().fillMaxWidth()) { Text("Open-source licenses") }
                        OutlinedButton(onClick = {
                            val i = android.content.Intent(android.content.Intent.ACTION_SENDTO,
                                android.net.Uri.parse("mailto:support@quillandcell.com?subject=" + android.net.Uri.encode("Disc Den $version")))
                            runCatching { context.startActivity(i) }
                        }, modifier = Modifier.focusOutline().fillMaxWidth()) { Text("Contact support") }
                        Text("Disc Den $version · Quill and Cell LLC", style = MaterialTheme.typography.bodySmall)
                        Text("No ads, no tracking, no accounts. Disc Den only goes online to download cover art, and only if you allow it. " +
                            "No games, BIOS or box art are included — use your own legally obtained files.",
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            HorizontalDivider()
            content()
        }
    }
}

private fun connectedPadName(descriptor: String?): String? = descriptor?.let { d ->
    android.view.InputDevice.getDeviceIds().toList().mapNotNull { android.view.InputDevice.getDevice(it) }
        .firstOrNull { it.descriptor == d }?.name
}
