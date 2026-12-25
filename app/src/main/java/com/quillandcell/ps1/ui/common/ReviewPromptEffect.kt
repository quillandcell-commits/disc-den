package com.quillandcell.ps1.ui.common

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.quillandcell.ps1.data.ReviewPrompt
import com.quillandcell.ps1.discDen
import kotlinx.coroutines.delay

/** Shows the one-time Play review card on the home/library screen when it's due (never over What's New). */
@Composable
fun ReviewPromptEffect() {
    val ctx = LocalContext.current
    val whatsNew by ctx.discDen.whatsNew.pending.collectAsStateWithLifecycle()
    LaunchedEffect(whatsNew) {
        if (whatsNew != null || !ReviewPrompt.shouldAsk(ctx)) return@LaunchedEffect
        delay(1500)   // let the screen settle first
        ctx.findActivity()?.let { ReviewPrompt.launch(it) }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
