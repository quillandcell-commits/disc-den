package com.quillandcell.ps1.ui.common

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.quillandcell.ps1.discDen

/**
 * The one-time question, asked the first time the player has games. Nothing is downloaded until
 * it is answered. "Yes" is the default (focused) choice; the dialog needs an answer.
 */
@Composable
fun CoverPrompt() {
    val app = LocalContext.current.discDen
    val covers = app.covers
    val state by covers.state.collectAsStateWithLifecycle()
    val games by app.library.games.collectAsStateWithLifecycle(initialValue = emptyList())
    val whatsNew by app.whatsNew.pending.collectAsStateWithLifecycle()
    if (state.asked || games.isEmpty() || whatsNew != null) return   // one dialog at a time
    val yes = remember { FocusRequester() }
    InitialFocus(yes)
    AlertDialog(
        onDismissRequest = {},
        title = { Text("Cover art") },
        text = { Text("Download cover art for your games? Only game names are sent, to fetch images. No accounts or tracking.") },
        confirmButton = {
            Button(onClick = { covers.answerPrompt(true) }, modifier = Modifier.focusOutline().focusRequester(yes)) { Text("Yes") }
        },
        dismissButton = {
            TextButton(onClick = { covers.answerPrompt(false) }, modifier = Modifier.focusOutline()) { Text("No thanks") }
        },
    )
}
