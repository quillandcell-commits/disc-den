package com.quillandcell.ps1.ui.common

import android.net.Uri
import com.quillandcell.ps1.data.LibraryRepository
import com.quillandcell.ps1.data.MemoryCardManager
import com.quillandcell.ps1.domain.LaunchPlan
import com.quillandcell.ps1.domain.MemoryCardMatcher
import kotlinx.coroutines.flow.first

private fun plural(n: Int, word: String) = "$n $word" + if (n == 1) "" else "s"

/** Shared by Home and Settings: imports a folder of cards and returns the message to show. */
suspend fun importMemoryCardFolder(library: LibraryRepository, cards: MemoryCardManager, tree: Uri): String {
    val games = library.games.first().map { g ->
        MemoryCardMatcher.Game(
            groupKey = g.game.groupKey,
            names = listOfNotNull(g.game.title, g.game.playlistPath) +
                g.orderedDiscs.flatMap { listOf(it.fileName, it.relativePath) }.filter { it.isNotEmpty() },
            serial = g.game.serial,
        )
    }
    return cards.importFolder(tree, games).fold(
        { r ->
            buildString {
                append(if (r.imported == 0) "No cards matched a game in your library."
                    else "Imported ${plural(r.imported, "memory card")} (any card it replaced was kept as a .bak).")
                if (r.unmatched.isNotEmpty()) {
                    append(" ${plural(r.unmatched.size, "card")} didn't match a game: ")
                    append(r.unmatched.take(3).joinToString())
                    if (r.unmatched.size > 3) append(", …")
                    append(" — rename a card to the game's file name and import again, or import it from the game's options.")
                }
                if (r.invalid.isNotEmpty()) append(" Skipped ${plural(r.invalid.size, "file")} that aren't PS1 memory cards.")
                if (r.slot2 > 0) append(" Skipped ${plural(r.slot2, "slot-2 card")} (each game uses one card).")
            }
        },
        { it.message ?: "Import failed" },
    )
}

/** Shared by Home and Settings: exports every card to one .zip and returns the message to show. */
suspend fun exportAllMemoryCards(library: LibraryRepository, cards: MemoryCardManager, dest: Uri): String {
    val titles = library.games.first().associate { LaunchPlan.memoryCardName(it.game.groupKey) to it.game.title }
    return cards.exportAll(dest, titles).fold(
        { n -> "Exported ${plural(n, "memory card")}." },
        { it.message ?: "Export failed" },
    )
}
