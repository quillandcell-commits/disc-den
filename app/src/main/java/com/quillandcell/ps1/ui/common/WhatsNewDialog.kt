package com.quillandcell.ps1.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.quillandcell.ps1.discDen

/** One-time "What's new" after an update (never on a fresh install). */
@Composable
fun WhatsNewDialog() {
    val app = LocalContext.current.discDen
    val notes by app.whatsNew.pending.collectAsStateWithLifecycle()
    val n = notes ?: return
    val ok = remember { FocusRequester() }
    InitialFocus(ok)
    AlertDialog(
        onDismissRequest = { app.whatsNew.dismiss() },
        title = { Text("What's new in Disc Den ${n.version}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                n.items.forEach { item ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("•", style = MaterialTheme.typography.bodyMedium)
                        Text(item, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { app.whatsNew.dismiss() }, modifier = Modifier.focusOutline().focusRequester(ok)) { Text("Got it") }
        },
    )
}
