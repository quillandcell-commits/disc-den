package com.quillandcell.ps1.data

import android.content.Context
import android.net.Uri
import com.quillandcell.ps1.core.CorePaths
import com.quillandcell.ps1.domain.LaunchPlan
import com.quillandcell.ps1.domain.MemoryCardFormat
import com.quillandcell.ps1.domain.MemoryCardMatcher
import android.provider.DocumentsContract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Export / import a game's memory card via the Storage Access Framework. Exported files are
 * the raw 128 KB PS1 card image, readable by RetroArch (.srm), DuckStation (.mcd), ePSXe (.mcr).
 */
class MemoryCardManager(context: Context, private val paths: CorePaths) {
    private val resolver = context.applicationContext.contentResolver

    fun cardFile(groupKey: String): File = paths.memoryCard(LaunchPlan.memoryCardName(groupKey))
    fun hasCard(groupKey: String) = cardFile(groupKey).length() > 0

    /** Suggested file name for the export picker. */
    fun exportName(title: String) = title.replace(Regex("""[\\/:*?"<>|]"""), "_").trim() + ".srm"

    suspend fun export(groupKey: String, dest: Uri): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val f = cardFile(groupKey)
            require(f.exists()) { "This game has no memory card yet." }
            resolver.openOutputStream(dest, "wt")?.use { out -> f.inputStream().use { it.copyTo(out) } }
                ?: error("Couldn't write there.")
            Unit   // copyTo returns the byte count; export() yields Result<Unit>
        }
    }

    /** Validates then replaces the game's card (the previous one is kept as .bak). */
    suspend fun import(groupKey: String, src: Uri): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val bytes = resolver.openInputStream(src)?.use { it.readBytes(MemoryCardFormat.MAX_FILE) }
                ?: error("Couldn't read that file.")
            val card = MemoryCardFormat.extract(bytes)
                ?: error("That isn't a PS1 memory card (expected a 128 KB .srm / .mcd / .mcr / .gme file).")
            writeCard(groupKey, card)
        }
    }

    data class BulkResult(val imported: Int, val unmatched: List<String>, val invalid: List<String>, val slot2: Int)

    /**
     * Imports every memory card in a folder (and its sub-folders, 3 levels) that matches a game
     * in the library by name or serial. Each replaced card is kept as .bak. Nothing is written
     * for cards that don't match or aren't valid PS1 cards.
     */
    suspend fun importFolder(tree: Uri, games: List<MemoryCardMatcher.Game>): Result<BulkResult> = withContext(Dispatchers.IO) {
        runCatching {
            val files = LinkedHashMap<String, Uri>()   // relative path -> uri
            fun walk(docId: String, prefix: String, depth: Int) {
                val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId)
                resolver.query(children, arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_MIME_TYPE,
                    DocumentsContract.Document.COLUMN_SIZE,
                ), null, null, null)?.use { c ->
                    while (c.moveToNext()) {
                        val id = c.getString(0) ?: continue
                        val name = c.getString(1) ?: continue
                        if (c.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR) {
                            if (depth < 3 && !name.startsWith(".")) walk(id, "$prefix$name/", depth + 1)
                        } else if (MemoryCardMatcher.isCard(name) && c.getLong(3) <= MemoryCardFormat.MAX_FILE + 4096) {
                            if (files.size < 2000) files["$prefix$name"] = DocumentsContract.buildDocumentUriUsingTree(tree, id)
                        }
                    }
                } ?: error("Couldn't read that folder.")
            }
            walk(DocumentsContract.getTreeDocumentId(tree), "", 0)
            require(files.isNotEmpty()) { "No memory cards in that folder (looked for .srm, .mcd, .mcr, .gme, .mc files)." }
            val r = MemoryCardMatcher.match(files.keys.toList(), games)
            var imported = 0
            val invalid = ArrayList<String>()
            for ((path, groupKey) in r.matches) {
                val bytes = runCatching { resolver.openInputStream(files.getValue(path))?.use { it.readBytes(MemoryCardFormat.MAX_FILE) } }.getOrNull()
                val card = bytes?.let { MemoryCardFormat.extract(it) }
                if (card == null) { invalid += path.substringAfterLast('/'); continue }
                writeCard(groupKey, card)
                imported++
            }
            BulkResult(imported, r.unmatched.map { it.substringAfterLast('/') }, invalid, r.slot2.size)
        }
    }

    private fun writeCard(groupKey: String, card: ByteArray) {
        run {
            val f = cardFile(groupKey)
            if (f.exists()) f.copyTo(File(f.path + ".bak"), overwrite = true)
            val tmp = File(f.path + ".tmp")
            tmp.writeBytes(card)
            if (!tmp.renameTo(f)) { tmp.copyTo(f, overwrite = true); tmp.delete() }
        }
    }

    /**
     * Every game's memory card in one .zip (named after the game) for moving to a new phone or
     * another emulator. [titles] maps a card's file name to its game title. Returns the card count.
     */
    suspend fun exportAll(dest: Uri, titles: Map<String, String>): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val cards = paths.saves.listFiles { f -> f.isFile && f.name.endsWith(".srm") && f.length() > 0 }
                .orEmpty().sortedBy { it.name }
            require(cards.isNotEmpty()) { "No memory cards yet — play a game and save in it first." }
            val used = HashSet<String>()
            resolver.openOutputStream(dest, "wt")?.use { raw ->
                java.util.zip.ZipOutputStream(raw.buffered()).use { zip ->
                    for (f in cards) {
                        val base = titles[f.name]?.let { exportName(it).removeSuffix(".srm") } ?: f.nameWithoutExtension
                        var name = "$base.srm"
                        var n = 2
                        while (!used.add(name.lowercase())) name = "$base ($n).srm".also { n++ }
                        zip.putNextEntry(java.util.zip.ZipEntry(name).apply { time = f.lastModified() })
                        f.inputStream().use { it.copyTo(zip) }
                        zip.closeEntry()
                    }
                }
            } ?: error("Couldn't write there.")
            cards.size
        }
    }

    /** Suggested name for the all-cards backup. */
    fun exportAllName(): String =
        "Disc Den memory cards " + java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date()) + ".zip"

    private fun java.io.InputStream.readBytes(limit: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(64 * 1024)
        while (true) {
            val n = read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
            require(out.size() <= limit) { "File is too large to be a memory card." }
        }
        return out.toByteArray()
    }
}
