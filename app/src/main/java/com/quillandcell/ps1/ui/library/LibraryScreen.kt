package com.quillandcell.ps1.ui.library

import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material3.Surface
import androidx.compose.foundation.lazy.itemsIndexed as rowItemsIndexed
import androidx.compose.foundation.lazy.grid.itemsIndexed
import com.quillandcell.ps1.ui.common.rememberControllerConnected
import com.quillandcell.ps1.ui.common.InitialFocus
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import com.quillandcell.ps1.ui.common.focusOutline
import androidx.compose.runtime.produceState
import com.quillandcell.ps1.ui.common.launchSafely
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items as rowItems
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import android.text.format.DateUtils
import com.quillandcell.ps1.data.db.GameWithDiscs
import com.quillandcell.ps1.domain.Playtime
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.quillandcell.ps1.discDen
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.RadioButton
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.quillandcell.ps1.ui.common.CoverPrompt
import com.quillandcell.ps1.ui.common.LibraryIcons

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(onPlay: (Long) -> Unit, onOpenSettings: () -> Unit, onBack: (() -> Unit)? = null) {
    val ctx = LocalContext.current
    val app = ctx.discDen
    val vm: LibraryViewModel = viewModel { LibraryViewModel(app.library, app.memoryCards, app.libraryPrefs, app.covers) }
    val state by vm.state.collectAsStateWithLifecycle()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let(vm::onFolderPicked)
    }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(state.message) {
        state.message?.let { snackbar.showSnackbar(it); vm.messageShown() }
    }
    val scroll = TopAppBarDefaults.enterAlwaysScrollBehavior()
    val controller = rememberControllerConnected()
    val firstTile = remember { FocusRequester() }

    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            TopAppBar(
                title = { Text(if (onBack != null) "My library" else "Disc Den") },
                navigationIcon = {
                    if (onBack != null) IconButton(modifier = Modifier.focusOutline(), onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                scrollBehavior = scroll,
                actions = {
                    if (state.games.isNotEmpty()) {
                        var sortOpen by remember { mutableStateOf(false) }
                        Box {
                            IconButton(modifier = Modifier.focusOutline(), onClick = { sortOpen = true }) {
                                Icon(LibraryIcons.Sort, contentDescription = "Sort: ${state.sort.label}")
                            }
                            DropdownMenu(expanded = sortOpen, onDismissRequest = { sortOpen = false }) {
                                LibrarySort.entries.forEach { s ->
                                    DropdownMenuItem(
                                        text = { Text(s.label) },
                                        leadingIcon = { RadioButton(selected = state.sort == s, onClick = null) },
                                        onClick = { vm.setSort(s); sortOpen = false },
                                    )
                                }
                            }
                        }
                        val toList = state.view == LibraryView.GRID
                        IconButton(modifier = Modifier.focusOutline(), onClick = { vm.setView(if (toList) LibraryView.LIST else LibraryView.GRID) }) {
                            Icon(if (toList) LibraryIcons.List else LibraryIcons.Grid,
                                contentDescription = if (toList) "Show as list" else "Show as grid")
                        }
                    }
                    IconButton(modifier = Modifier.focusOutline(), onClick = onOpenSettings) { Icon(Icons.Filled.Settings, contentDescription = "Settings") }
                    if (state.hasFolders) {
                        var moreOpen by remember { mutableStateOf(false) }
                        Box {
                            IconButton(modifier = Modifier.focusOutline(), onClick = { moreOpen = true }) {
                                Icon(Icons.Filled.MoreVert, contentDescription = "More")
                            }
                            DropdownMenu(expanded = moreOpen, onDismissRequest = { moreOpen = false }) {
                                DropdownMenuItem(text = { Text("Rescan folders") }, enabled = !state.scanning,
                                    leadingIcon = { Icon(Icons.Filled.Refresh, contentDescription = null) },
                                    onClick = { moreOpen = false; vm.rescan() })
                                DropdownMenuItem(text = { Text(if (state.coversBusy) "Refreshing covers…" else "Refresh covers") },
                                    enabled = !state.coversBusy,
                                    onClick = { moreOpen = false; vm.refreshCovers() })
                            }
                        }
                    }
                },
            )
        },
        floatingActionButton = {
            if (state.hasFolders) ExtendedFloatingActionButton(modifier = Modifier.focusOutline(), onClick = { picker.launchSafely(ctx, null) },
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text("Add folder") },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = { if (controller && state.games.isNotEmpty()) ControllerHints() },
    ) { inner ->
        var settingsFor by rememberSaveable { mutableStateOf<Long?>(null) }
        state.selected?.let { g ->
            GameDetailsSheet(g, vm, onPlay = { onPlay(g.game.id) }, onGameSettings = { vm.select(null); settingsFor = g.game.id })
        }
        settingsFor?.let { id ->
            val title = state.games.firstOrNull { it.game.id == id }?.game?.title
            if (title == null) settingsFor = null
            else com.quillandcell.ps1.ui.common.GameSettingsSheet(gameId = id, gameTitle = title, onDismiss = { settingsFor = null })
        }
        CoverPrompt()
        com.quillandcell.ps1.ui.common.WhatsNewDialog()
        com.quillandcell.ps1.ui.common.ReviewPromptEffect()
        Column(Modifier.fillMaxSize().padding(inner)) {
            if (state.scanning || state.coversBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
            when {
                !state.loaded -> Unit
                !state.hasFolders -> EmptyLibrary(onAddFolder = { picker.launchSafely(ctx, null) })
                state.games.isEmpty() && !state.scanning -> NoGamesFound(onRescan = vm::rescan, onAddFolder = { picker.launchSafely(ctx, null) })
                else -> {
                    OutlinedTextField(
                        value = state.query, onValueChange = vm::setQuery, singleLine = true,
                        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                        placeholder = { Text("Search ${state.games.size} games") },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                    // Grid: 2 columns on phones, 4-6 on tablets. List: 1 column on phones, 2-3 on tablets.
                    val list = state.view == LibraryView.LIST
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = if (list) 340.dp else 148.dp),
                        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 96.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(if (list) 8.dp else 12.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        if (state.showRecentStrip) {
                            item(span = { GridItemSpan(maxLineSpan) }, key = "recent") {
                                RecentStrip(state.recent, onPlay = { onPlay(it.game.id) }, onLongPress = vm::select, firstFocus = firstTile)
                            }
                            item(span = { GridItemSpan(maxLineSpan) }, key = "all") {
                                Text("All games", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 4.dp))
                            }
                        }
                        val gridGetsFocus = !state.showRecentStrip
                        val visible = state.visibleGames
                        if (visible.isEmpty() && state.query.isNotBlank()) {
                            item(span = { GridItemSpan(maxLineSpan) }, key = "nomatch") {
                                Text("No games match \"${state.query.trim()}\".", style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.padding(16.dp))
                            }
                        }
                        itemsIndexed(visible, key = { _, g -> g.game.id }) { i, g ->
                            val m = if (i == 0 && gridGetsFocus) Modifier.focusRequester(firstTile) else Modifier
                            if (list) GameRow(g, onPlay = { onPlay(g.game.id) }, onLongPress = { vm.select(g) }, modifier = m)
                            else GameTile(g, onPlay = { onPlay(g.game.id) }, onLongPress = { vm.select(g) }, modifier = m)
                        }
                    }
                    if (state.selected == null) InitialFocus(firstTile)
                }
            }
        }
    }
}

@Composable
private fun RecentStrip(
    recent: List<GameWithDiscs>, onPlay: (GameWithDiscs) -> Unit, onLongPress: (GameWithDiscs) -> Unit,
    firstFocus: FocusRequester,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Recently played", style = MaterialTheme.typography.titleSmall)
        // Keyed items keep the old first item in view when a game moves to the front,
        // which would hide the game just played off-screen. Snap back to the start instead.
        val rowState = rememberLazyListState()
        val firstId = recent.firstOrNull()?.game?.id
        LaunchedEffect(firstId) { rowState.scrollToItem(0) }
        LazyRow(state = rowState, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            rowItemsIndexed(recent, key = { _, g -> g.game.id }) { i, g ->
                GameTile(g, onPlay = { onPlay(g) }, onLongPress = { onLongPress(g) },
                    modifier = Modifier.width(120.dp).then(if (i == 0) Modifier.focusRequester(firstFocus) else Modifier))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GameDetailsSheet(g: GameWithDiscs, vm: LibraryViewModel, onPlay: () -> Unit, onGameSettings: () -> Unit) {
    val ctx = LocalContext.current
    val own by remember(g.game.id) { com.quillandcell.ps1.ui.common.GameSettingsModel.ownCount(ctx.discDen, g.game.id) }
        .collectAsStateWithLifecycle(initialValue = 0)
    // File check off the main thread (StrictMode); re-checked when the sheet opens for another game.
    val hasCard by produceState(false, g.game.groupKey) { value = vm.hasMemoryCardAsync(g) }
    val coverPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let { u -> vm.setCover(g, u) } }
    val exportCard = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) {
        it?.let { u -> vm.exportCard(g, u) }
    }
    val importCard = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let { u -> vm.importCard(g, u) } }
    val playFocus = remember { FocusRequester() }
    InitialFocus(playFocus)
    ModalBottomSheet(onDismissRequest = { vm.select(null) }) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(g.game.title, style = MaterialTheme.typography.titleLarge)
            val played = Playtime.format(g.game.playTimeSec).ifEmpty { "Not played yet" }
            val last = g.game.lastPlayedAt?.let { " · last played " + DateUtils.getRelativeTimeSpanString(it) } ?: ""
            Text("$played$last", style = MaterialTheme.typography.bodyMedium)
            Text(g.orderedDiscs.joinToString { it.fileName }, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Button(onClick = { vm.select(null); onPlay() }, modifier = Modifier.focusOutline().focusRequester(playFocus).fillMaxWidth()) { Text("Play") }
            OutlinedButton(onClick = { vm.toggleFavorite(g) }, modifier = Modifier.focusOutline().fillMaxWidth()) {
                Text(if (g.game.favorite) "Remove from favourites" else "Add to favourites")
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(onClick = { coverPicker.launchSafely(ctx, arrayOf("image/*")) }, modifier = Modifier.focusOutline().weight(1f)) { Text("Set cover…") }
                vm.coverAction(g)?.let { act -> OutlinedButton(onClick = { vm.coverAction(g, act) }, modifier = Modifier.focusOutline().weight(1f)) { Text(act.label) } }
            }
            OutlinedButton(onClick = onGameSettings, modifier = Modifier.focusOutline().fillMaxWidth()) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Game settings…")
                    if (own > 0) Text(com.quillandcell.ps1.ui.common.GameSettingsModel.ownCountText(own),
                        style = MaterialTheme.typography.labelSmall)
                }
            }
            Text("Memory card", style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(onClick = { exportCard.launchSafely(ctx, vm.exportName(g)) }, enabled = hasCard,
                    modifier = Modifier.focusOutline().weight(1f)) { Text("Export…") }
                OutlinedButton(onClick = { importCard.launchSafely(ctx, arrayOf("*/*")) }, modifier = Modifier.focusOutline().weight(1f)) { Text("Import…") }
            }
            Text("Standard 128 KB card: works with RetroArch (.srm), DuckStation (.mcd), ePSXe (.mcr).",
                style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun EmptyLibrary(onAddFolder: () -> Unit) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 480.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("💿", style = MaterialTheme.typography.displayLarge)
            Text("Point Disc Den at your games", style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
            Text(
                "Choose the folder where you keep your own PS1 game backups. Disc Den reads " +
                    ".chd, .pbp, .cue/.bin, .m3u and .iso files and groups multi-disc games automatically. " +
                    "Nothing is copied and no storage permission is needed.",
                style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center,
            )
            Button(modifier = Modifier.focusOutline(), onClick = onAddFolder) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Text("  Add game folder")
            }
        }
    }
}

@Composable
private fun NoGamesFound(onRescan: () -> Unit, onAddFolder: () -> Unit) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 480.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("No games found", style = MaterialTheme.typography.headlineSmall)
            Text("Make sure the folder contains .chd, .pbp, .cue/.bin, .m3u or .iso files (sub-folders are fine).",
                style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
            Button(modifier = Modifier.focusOutline(), onClick = onRescan) { Text("Scan again") }
            Button(modifier = Modifier.focusOutline(), onClick = onAddFolder) { Text("Add another folder") }
        }
    }
}

/** Shown while a controller is connected: what the face buttons do here. */
@Composable
private fun ControllerHints() {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, tonalElevation = 2.dp) {
        Row(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterHorizontally),
        ) {
            listOf("A" to "Play", "Y" to "Options", "B" to "Back").forEach { (k, v) ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Surface(shape = androidx.compose.foundation.shape.CircleShape, color = MaterialTheme.colorScheme.primary) {
                        Text(k, color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp))
                    }
                    Text(v, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}
