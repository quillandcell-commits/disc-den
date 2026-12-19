package com.quillandcell.ps1.core

import android.content.Context
import java.io.File

/** App-private directories the core reads/writes. Nothing here is user-visible storage. */
class CorePaths(context: Context) {
    val system: File = File(context.filesDir, "system").apply { mkdirs() }     // imported BIOS
    val saves: File = File(context.filesDir, "memcards").apply { mkdirs() }    // virtual memory cards
    val states: File = File(context.filesDir, "states").apply { mkdirs() }     // save states + thumbs
    val cache: File = File(context.cacheDir, "core").apply { mkdirs() }
    val playlists: File = File(context.cacheDir, "playlists").apply { mkdirs() }  // generated multi-disc .m3u
    fun memoryCard(fileName: String) = File(saves, fileName)
}
