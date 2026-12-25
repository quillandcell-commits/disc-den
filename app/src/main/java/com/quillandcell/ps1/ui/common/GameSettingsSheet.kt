package com.quillandcell.ps1.ui.common

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.quillandcell.ps1.DiscDenApp
import com.quillandcell.ps1.data.db.GameSettingsEntity
import com.quillandcell.ps1.discDen
import com.quillandcell.ps1.input.AutoResume
import com.quillandcell.ps1.input.Controls
import com.quillandcell.ps1.input.ExtraButton
import com.quillandcell.ps1.input.PerGame
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * "Game settings": one game's own screen, play and control choices (same design as DS Den 1.2).
 * Every setting starts as "Same as all games"; only the ones the player changes are stored for
 * this game, and everything else keeps following Settings.
 *
 * Two kinds of setting live here: player settings kept in preferences ([PerGame], laid over the
 * global [Controls]) and the options Disc Den already stored per game in the database
 * ([GameSettingsEntity]: null = the built-in default, which is what "all games" use).
 */
object GameSettingsModel {
    data class Choice(val label: String, val value: String)

    /** One row of the sheet. */
    class Setting(
        val section: String,
        val title: String,
        val key: String,
        val choices: List<Choice>,
        /** What every game without its own value uses. */
        val allGames: String,
        /** What this game uses now. */
        val current: String,
        val own: Boolean,
        val label: (String) -> String,
    )

    // Database-backed options: key -> built-in default
    const val SHADER = "db_shader"
    const val RES2X = "db_res2x"
    const val CPU = "db_cpu"
    const val TURBO_CD = "db_turbo_cd"
    const val PAD = "db_pad"
    const val MULTITAP = "db_multitap"
    private val DB_DEFAULTS = mapOf(
        SHADER to "NONE", RES2X to "false", CPU to "0", TURBO_CD to "false", PAD to "DUALSHOCK", MULTITAP to "false",
    )

    private fun dbValue(gs: GameSettingsEntity?, key: String): String? = when (key) {
        SHADER -> gs?.shader
        RES2X -> gs?.internalRes2x?.toString()
        CPU -> gs?.cpuBoost?.toString()
        TURBO_CD -> gs?.turboCd?.toString()
        PAD -> gs?.controllerType
        MULTITAP -> gs?.multitap?.toString()
        else -> null
    }

    private fun withDb(gs: GameSettingsEntity, key: String, v: String?): GameSettingsEntity = when (key) {
        SHADER -> gs.copy(shader = v)
        RES2X -> gs.copy(internalRes2x = v?.toBooleanStrictOrNull())
        CPU -> gs.copy(cpuBoost = v?.toIntOrNull())
        TURBO_CD -> gs.copy(turboCd = v?.toBooleanStrictOrNull())
        PAD -> gs.copy(controllerType = v)
        MULTITAP -> gs.copy(multitap = v?.toBooleanStrictOrNull())
        else -> gs
    }

    private fun onOff(v: String) = if (v == "true") "On" else "Off"
    private fun pct(v: String) = v.toFloatOrNull()?.let { "${(it * 100).roundToInt()}%" } ?: v
    private fun bools(on: String = "On", off: String = "Off") = listOf(Choice(on, "true"), Choice(off, "false"))
    private fun floats(vararg f: Float) = f.map { Choice("${(it * 100).roundToInt()}%", it.toString()) }

    private val ASPECTS = listOf(Choice("4:3", "ORIGINAL"), Choice("Stretch", "STRETCH"), Choice("Integer", "INTEGER"))
    private val SHADERS = listOf(Choice("Clean", "NONE"), Choice("Scanlines", "SCANLINES"), Choice("CRT", "CRT"))
    private val CPUS = listOf(Choice("Off", "0"), Choice("Boost", "1"), Choice("Max", "2"))
    private val PADS = listOf(Choice("DualShock", "DUALSHOCK"), Choice("Digital", "DIGITAL"))
    private val SPEEDS = listOf(Choice("2×", "2"), Choice("3×", "3"), Choice("4×", "4"))
    private val RESUMES = listOf(Choice("Ask", AutoResume.ASK.name), Choice("Always continue", AutoResume.ALWAYS.name),
        Choice("Off (start fresh)", AutoResume.OFF.name))
    private val EXTRAS = ExtraButton.entries.map { Choice(it.label, it.name) }

    private fun labelOf(choices: List<Choice>, fallback: (String) -> String = { it }): (String) -> String = { v ->
        choices.firstOrNull { it.value == v }?.label
            ?: choices.firstOrNull { c -> c.value.toFloatOrNull()?.let { f -> v.toFloatOrNull() == f } == true }?.label
            ?: fallback(v)
    }

    fun settings(app: DiscDenApp, gameId: Long, global: Controls, own: Map<String, String>, gs: GameSettingsEntity?): List<Setting> {
        val mine = PerGame.overlay(global, own)
        fun pref(section: String, title: String, key: String, choices: List<Choice>, fallback: (String) -> String = { it }) =
            Setting(section, title, key, choices, PerGame.get(global, key), PerGame.get(mine, key), key in own,
                labelOf(choices, fallback))
        fun db(section: String, title: String, key: String, choices: List<Choice>, fallback: (String) -> String = { it }): Setting {
            val v = dbValue(gs, key)
            return Setting(section, title, key, choices, DB_DEFAULTS.getValue(key), v ?: DB_DEFAULTS.getValue(key), v != null,
                labelOf(choices, fallback))
        }
        return listOf(
            pref("Screen", "Picture size", PerGame.ASPECT, ASPECTS),
            db("Screen", "Screen filter", SHADER, SHADERS),
            pref("Screen", "Smooth pixels", PerGame.SMOOTH, bools("On (softer)", "Off (sharp pixels)"), ::onOff),
            pref("Screen", "Dithering", PerGame.DITHERING, bools("On (original grainy shading)", "Off (cleaner colour)"), ::onOff),
            db("Screen", "2× internal resolution", RES2X, bools(), ::onOff),
            pref("Play", "Fast-forward speed", PerGame.FF_SPEED, SPEEDS),
            db("Play", "CPU boost", CPU, CPUS),
            db("Play", "Fast CD loading", TURBO_CD, bools(), ::onOff),
            pref("Play", "Continue where you left off", PerGame.AUTO_RESUME, RESUMES),
            db("Controls", "Controller", PAD, PADS),
            db("Controls", "Multitap (players 3 and 4)", MULTITAP, bools(), ::onOff),
            pref("Controls", "Button opacity", PerGame.OPACITY, floats(0.3f, 0.45f, 0.6f, 0.8f, 1f), ::pct),
            pref("Controls", "Button size", PerGame.SCALE, floats(0.7f, 0.85f, 1f, 1.2f, 1.4f), ::pct),
            pref("Controls", "Extra button", PerGame.EXTRA, EXTRAS),
        )
    }

    fun isDb(key: String) = key in DB_DEFAULTS

    /** Gives the game its own [value] for [key], or back to "Same as all games" with null. */
    suspend fun set(app: DiscDenApp, gameId: Long, key: String, value: String?) {
        if (isDb(key)) {
            val dao = app.db.settings()
            dao.upsert(withDb(dao.get(gameId) ?: GameSettingsEntity(gameId), key, value))
        } else app.controls.setOwn(gameId, key, value)
    }

    /** "Use all-games settings". Keeps the memory-card and BIOS choices, which aren't settings here. */
    suspend fun clear(app: DiscDenApp, gameId: Long) {
        app.controls.clearOwn(gameId)
        val dao = app.db.settings()
        dao.get(gameId)?.let { gs -> dao.upsert(DB_DEFAULTS.keys.fold(gs) { acc, k -> withDb(acc, k, null) }) }
    }

    /** How many settings this game has its own value for. */
    fun ownCount(app: DiscDenApp, gameId: Long): Flow<Int> =
        combine(app.controls.own, app.db.settings().observe(gameId)) { o, gs ->
            o[gameId].orEmpty().size + DB_DEFAULTS.keys.count { dbValue(gs, it) != null }
        }

    fun ownCountText(n: Int) = if (n == 1) "1 setting just for this game" else "$n settings just for this game"
}

/**
 * The "Game settings" sheet. [onChanged] runs after every change (an open game applies it straight
 * away); [onDismiss] when the player closes it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GameSettingsSheet(gameId: Long, gameTitle: String, onChanged: () -> Unit = {}, onDismiss: () -> Unit) {
    val app = LocalContext.current.discDen
    val scope = rememberCoroutineScope()
    val global by app.controls.state.collectAsStateWithLifecycle()
    val ownAll by app.controls.own.collectAsStateWithLifecycle()
    val gs by app.db.settings().observe(gameId).collectAsStateWithLifecycle(initialValue = null)
    val settings = GameSettingsModel.settings(app, gameId, global, ownAll[gameId].orEmpty(), gs)
    val ownCount = settings.count { it.own }
    var picking by remember { mutableStateOf<GameSettingsModel.Setting?>(null) }
    var confirmClear by remember { mutableStateOf(false) }
    val firstRow = remember { FocusRequester() }
    InitialFocus(firstRow)

    fun change(key: String, value: String?) = scope.launch {
        GameSettingsModel.set(app, gameId, key, value)
        onChanged()
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 8.dp)) {
                Text("Game settings", style = MaterialTheme.typography.titleLarge)
                Text("$gameTitle · changes here apply to this game only", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            var section = ""
            settings.forEachIndexed { i, st ->
                if (st.section != section) {
                    section = st.section
                    if (i > 0) HorizontalDivider(Modifier.padding(vertical = 4.dp))
                    Text(section, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
                }
                val value = st.label(st.current)
                SettingRow(
                    title = st.title,
                    subtitle = if (st.own) "This game: $value" else "Same as all games: $value",
                    highlight = st.own,
                    modifier = if (i == 0) Modifier.focusRequester(firstRow) else Modifier,
                ) { picking = st }
            }
            if (ownCount > 0) {
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                SettingRow(
                    title = "Use all-games settings",
                    subtitle = "Clears this game's $ownCount own setting${if (ownCount == 1) "" else "s"}",
                    danger = true,
                ) { confirmClear = true }
            }
        }
    }

    picking?.let { st ->
        ChoiceDialog(st, onPick = { v -> picking = null; change(st.key, v) }, onDismiss = { picking = null })
    }
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Use all-games settings?") },
            text = { Text("$gameTitle will follow your normal Settings again for all $ownCount of its own settings.") },
            confirmButton = {
                TextButton(modifier = Modifier.focusOutline(), onClick = {
                    confirmClear = false
                    scope.launch { GameSettingsModel.clear(app, gameId); onChanged() }
                }) { Text("Use all-games settings", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(modifier = Modifier.focusOutline(), onClick = { confirmClear = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun SettingRow(
    title: String, subtitle: String, highlight: Boolean = false, danger: Boolean = false,
    modifier: Modifier = Modifier, onClick: () -> Unit,
) {
    Column(
        modifier.fillMaxWidth().focusOutline().clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 10.dp),
    ) {
        Text(title, style = MaterialTheme.typography.bodyLarge,
            color = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
        Text(subtitle, style = MaterialTheme.typography.bodySmall,
            color = when {
                danger -> MaterialTheme.colorScheme.error
                highlight -> MaterialTheme.colorScheme.primary
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            })
    }
}

@Composable
private fun ChoiceDialog(st: GameSettingsModel.Setting, onPick: (String?) -> Unit, onDismiss: () -> Unit) {
    val first = remember { FocusRequester() }
    InitialFocus(first)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(st.title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                ChoiceRow("Same as all games (${st.label(st.allGames)})", selected = !st.own,
                    modifier = Modifier.focusRequester(first)) { onPick(null) }
                st.choices.forEach { c ->
                    val selected = st.own && (c.value == st.current ||
                        (c.value.toFloatOrNull() != null && c.value.toFloatOrNull() == st.current.toFloatOrNull()))
                    ChoiceRow(c.label, selected) { onPick(c.value) }
                }
            }
        },
        confirmButton = { TextButton(modifier = Modifier.focusOutline(), onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun ChoiceRow(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        modifier.fillMaxWidth().focusOutline().selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        RadioButton(selected = selected, onClick = null, modifier = Modifier.size(24.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}
