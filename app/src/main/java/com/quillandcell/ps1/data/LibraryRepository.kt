package com.quillandcell.ps1.data

import com.quillandcell.ps1.core.ExternalLaunch
import com.quillandcell.ps1.domain.CoverMatcher
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import com.quillandcell.ps1.core.CorePaths
import com.quillandcell.ps1.core.SafVfs
import com.quillandcell.ps1.data.db.AppDatabase
import com.quillandcell.ps1.data.db.DiscEntity
import com.quillandcell.ps1.data.db.GameEntity
import com.quillandcell.ps1.data.db.GameWithDiscs
import com.quillandcell.ps1.data.db.LibraryFolderEntity
import com.quillandcell.ps1.domain.GameFormat
import com.quillandcell.ps1.domain.LaunchPlan
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

class LibraryRepository(
    context: Context, private val db: AppDatabase, private val paths: CorePaths,
    private val zips: ZipCache = ZipCache(context),
) {
    private val app = context.applicationContext

    /**
     * Called with the ids still in the library after games may have been removed (folder removed,
     * or files gone at a rescan), so their own "Game settings" can be forgotten.
     */
    var onGamesRemoved: ((existingIds: Set<Long>) -> Unit)? = null

    private suspend fun gamesRemoved() {
        val cb = onGamesRemoved ?: return
        runCatching { cb(dao.allGameIds().toSet()) }
    }
    private val dao = db.library()
    private val scanner = LibraryScanner(app.contentResolver)
    private val scanMutex = Mutex()

    val games: Flow<List<GameWithDiscs>> = dao.observeGames()
    val recent: Flow<List<GameWithDiscs>> = dao.observeRecent(10)
    val folders: Flow<List<LibraryFolderEntity>> = dao.observeFolders()

    private val prefs = app.getSharedPreferences("library", Context.MODE_PRIVATE)
    private val _coversFolder = MutableStateFlow(prefs.getString("covers_tree", null)?.let(Uri::parse))
    /** Optional extra folder of cover images (e.g. ES-DE's downloaded_media/psx/covers). */
    val coversFolder: StateFlow<Uri?> = _coversFolder.asStateFlow()

    private val _scanning = MutableStateFlow(false)
    val scanning: StateFlow<Boolean> = _scanning.asStateFlow()

    data class ScanSummary(val games: Int, val failedFolders: List<String>)

    /** Persists the grant, registers the folder with the VFS and scans it. */
    suspend fun addFolder(treeUri: Uri): ScanSummary = withContext(Dispatchers.IO) {
        app.contentResolver.takePersistableUriPermission(treeUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val name = displayName(treeUri)
        var id = dao.insertFolder(LibraryFolderEntity(treeUri = treeUri.toString(), displayName = name,
            addedAt = System.currentTimeMillis()))
        if (id <= 0) id = dao.allFolders().first { it.treeUri == treeUri.toString() }.id   // already added
        SafVfs.registerFolder(id, treeUri)
        rescan(listOf(id))
    }

    suspend fun removeFolder(folder: LibraryFolderEntity) = withContext(Dispatchers.IO) {
        dao.deleteFolder(folder.id)   // cascades to games/discs/states rows (memory cards are kept)
        gamesRemoved()
        SafVfs.unregisterFolder(folder.id)
        runCatching {
            app.contentResolver.releasePersistableUriPermission(Uri.parse(folder.treeUri), Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    suspend fun rescanAll(): ScanSummary = rescan(dao.allFolders().map { it.id })

    private suspend fun rescan(folderIds: List<Long>): ScanSummary = withContext(Dispatchers.IO) {
        scanMutex.withLock {
            _scanning.value = true
            try {
                SafVfs.clearCache()
                var total = 0
                val failed = mutableListOf<String>()
                // The player's separate covers folder, read once per rescan (missing access = just skip it).
                val extraCovers = _coversFolder.value?.let { runCatching { scanner.scanImages(it) }.getOrNull() }.orEmpty()
                for (id in folderIds) {
                    val folder = dao.folder(id) ?: continue
                    val tree = Uri.parse(folder.treeUri)
                    val result = runCatching { scanner.scan(tree) }.getOrNull()
                    val found = result?.games
                    if (found == null) {
                        failed += folder.displayName   // permission revoked or folder deleted
                        continue
                    }
                    val now = System.currentTimeMillis()
                    dao.applyScan(id, found.map { g ->
                        GameEntity(folderId = id, groupKey = g.groupKey, title = g.title, discCount = g.discCount,
                            playlistUri = g.playlist?.documentUri, playlistPath = g.playlist?.relativePath,
                            addedAt = now) to
                            g.discs.mapIndexed { i, d ->
                                DiscEntity(gameId = 0, discNumber = i + 1, documentUri = d.documentUri,
                                    fileName = d.fileName, relativePath = d.relativePath,
                                    format = GameFormat.of(d.fileName)?.name ?: "UNKNOWN",
                                    sizeBytes = d.sizeBytes, lastModified = d.lastModified)
                            }
                    }, now)
                    total += found.size
                    runCatching { importLocalCovers(id, result!!, extraCovers) }
                }
                gamesRemoved()   // files that vanished were pruned above
                ScanSummary(total, failed)
            } finally {
                _scanning.value = false
            }
        }
    }

    /** Re-registers every saved folder with the VFS (call at app start). */
    suspend fun registerFoldersWithVfs() = withContext(Dispatchers.IO) {
        dao.allFolders().forEach { SafVfs.registerFolder(it.id, Uri.parse(it.treeUri)) }
    }

    data class Launch(val game: GameWithDiscs, val corePath: String, val memoryCard: File)

    /**
     * Builds everything needed to start [gameId]; writes a cache .m3u for multi-disc games.
     * Zipped discs are unzipped first ([onUnzip] reports 0..1; [cancelled] aborts).
     */
    suspend fun prepareLaunch(
        gameId: Long, onUnzip: (Float) -> Unit = {}, cancelled: () -> Boolean = { false },
    ): Launch? = withContext(Dispatchers.IO) {
        val g = dao.game(gameId) ?: return@withContext null
        val folder = dao.folder(g.game.folderId) ?: return@withContext null
        SafVfs.registerFolder(folder.id, Uri.parse(folder.treeUri))
        val m3u = File(paths.playlists, "game_${g.game.id}.m3u")
        val discs = g.orderedDiscs
        fun isArchive(f: String) = f == GameFormat.ZIP.name || f == GameFormat.SEVEN_ZIP.name
        if (discs.any { isArchive(it.format) }) {
            // Each zipped disc -> its unzipped image(s); other discs keep their folder path.
            val boot = ArrayList<String>()
            val ownKeys = discs.filter { isArchive(it.format) }
                .map { zips.keyFor(Uri.parse(it.documentUri), it.sizeBytes, it.lastModified) }.toSet()
            discs.forEachIndexed { i, d ->
                if (isArchive(d.format)) {
                    zips.open(Uri.parse(d.documentUri), d.sizeBytes, d.lastModified, sevenZip = d.format == GameFormat.SEVEN_ZIP.name,
                        onProgress = { p -> onUnzip((i + p) / discs.size) }, cancelled = cancelled, protect = ownKeys)
                        .forEach { boot += it.absolutePath }
                } else boot += com.quillandcell.ps1.domain.VirtualPaths.build(folder.id, d.relativePath.ifEmpty { d.fileName })
            }
            val corePath = if (boot.size == 1) boot[0] else m3u.absolutePath.also {
                m3u.writeText(com.quillandcell.ps1.domain.M3uParser.write(boot))
            }
            return@withContext Launch(g, corePath, paths.memoryCard(LaunchPlan.memoryCardName(g.game.groupKey)))
        }
        val target = LaunchPlan.plan(
            folderId = folder.id,
            discs = g.orderedDiscs.map { LaunchPlan.Disc(it.discNumber, it.relativePath.ifEmpty { it.fileName }) },
            userPlaylistRelPath = g.game.playlistPath,
            cacheM3uPath = m3u.absolutePath,
        )
        target.generatedPlaylist?.let { m3u.writeText(it) }
        Launch(g, target.corePath, paths.memoryCard(LaunchPlan.memoryCardName(g.game.groupKey)))
    }

    suspend fun recordPlay(gameId: Long, seconds: Long) =
        dao.recordPlay(gameId, System.currentTimeMillis(), seconds)

    suspend fun setFavorite(gameId: Long, fav: Boolean) = dao.setFavorite(gameId, fav)

    /**
     * The library game a frontend asked to launch, matched by document id (same file, however the
     * URI was built), else by file name when exactly one game has it. Null = not in the library.
     */
    suspend fun findGameForLaunch(uri: Uri): Long? = withContext(Dispatchers.IO) {
        val files = dao.launchFiles()
        ExternalLaunch.docKey(uri)?.let { key ->
            files.firstOrNull { f -> ExternalLaunch.docKey(Uri.parse(f.uri)) == key }?.let { return@withContext it.gameId }
            // Same storage, different provider wrapper: compare the document id alone.
            files.firstOrNull { f -> ExternalLaunch.docKey(Uri.parse(f.uri))?.second == key.second }?.let { return@withContext it.gameId }
        }
        val name = launchDisplayName(uri)?.lowercase() ?: return@withContext null
        val matches = files.filter { it.fileName?.substringAfterLast('/')?.lowercase() == name }.map { it.gameId }.distinct()
        matches.singleOrNull()
    }

    private fun launchDisplayName(uri: Uri): String? = when (uri.scheme) {
        "file" -> uri.lastPathSegment
        else -> runCatching {
            app.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null }
        }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/')
    }

    /** id + group key of every game (backup restore maps state folders back to games). */
    suspend fun allGames() = dao.allGameKeys()

    private val coverCache get() = File(app.filesDir, COVER_CACHE_DIR)

    /** Copies a user-picked image (downscaled JPEG) as the game's cover ("Set cover…"). Always wins. */
    suspend fun setCover(gameId: Long, image: Uri): Boolean = withContext(Dispatchers.IO) {
        val g = dao.game(gameId) ?: return@withContext false
        val bmp = runCatching { decodeScaled(image, 600) }.getOrNull() ?: return@withContext false
        val dir = File(app.filesDir, "covers").apply { mkdirs() }
        // new file name each time so the UI reloads it
        val out = File(dir, "${LaunchPlan.memoryCardName(g.game.groupKey).removeSuffix(".srm")}_${System.currentTimeMillis()}.jpg")
        out.outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 88, it) }
        deleteOwnedCover(g.game.coverPath, coverCache)
        dao.setCover(gameId, out.absolutePath)
        true
    }

    /**
     * Gameplay cover: when the player leaves a game, its last frame becomes the tile art,
     * but only while the game has no better art (box art, an embedded icon, their own image).
     */
    suspend fun setAutoCover(gameId: Long, frame: android.graphics.Bitmap) = withContext(Dispatchers.IO) {
        val g = dao.game(gameId) ?: return@withContext
        val old = g.game.coverPath
        if (coverRank(old, coverCache) > RANK_AUTO) return@withContext   // any real art wins over a gameplay frame
        val scaled = if (frame.width > 600) android.graphics.Bitmap.createScaledBitmap(frame, 600, frame.height * 600 / frame.width, true) else frame
        val dir = File(app.filesDir, "covers").apply { mkdirs() }
        val out = File(dir, "$AUTO_COVER_PREFIX${LaunchPlan.memoryCardName(g.game.groupKey).removeSuffix(".srm")}_${System.currentTimeMillis()}.jpg")
        runCatching { out.outputStream().use { scaled.compress(android.graphics.Bitmap.CompressFormat.JPEG, 88, it) } }
            .onFailure { out.delete(); return@withContext }
        deleteOwnedCover(old, coverCache)
        dao.setCover(gameId, out.absolutePath)
    }

    fun setCoversFolder(tree: Uri) {
        runCatching { app.contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        _coversFolder.value?.takeIf { it != tree }?.let { old ->
            runCatching { app.contentResolver.releasePersistableUriPermission(old, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        }
        _coversFolder.value = tree
        prefs.edit().putString("covers_tree", tree.toString()).apply()
    }

    fun clearCoversFolder() {
        _coversFolder.value?.let { old ->
            runCatching { app.contentResolver.releasePersistableUriPermission(old, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        }
        _coversFolder.value = null
        prefs.edit().remove("covers_tree").apply()
    }

    fun coversFolderName(): String? = _coversFolder.value?.let { displayName(it) }

    /**
     * The player's own cover images (next to the games, in a covers-style subfolder, or in the
     * separate covers folder) become tile art. Never replaces a cover they picked by hand or art
     * embedded in the game file; does replace downloaded box art and a gameplay cover.
     */
    private suspend fun importLocalCovers(folderId: Long, scan: LibraryScanner.Result, extra: List<CoverMatcher.Image>) {
        if (scan.images.isEmpty() && extra.isEmpty()) return
        val index = CoverMatcher.Index(scan.images, extra)
        fun dirOf(g: com.quillandcell.ps1.domain.LibraryGame) = g.discs.first().relativePath.substringBeforeLast('/', "")
        val perDir = scan.games.groupingBy(::dirOf).eachCount()
        val coversDir = File(app.filesDir, "covers").apply { mkdirs() }
        for (g in scan.games) {
            val dir = dirOf(g)
            val names = g.discs.map { it.relativePath } + listOfNotNull(g.playlist?.relativePath) + g.title
            val image = index.find(names, dir, perDir[dir] == 1) ?: continue
            val entity = dao.findGame(folderId, g.groupKey) ?: continue
            val cur = entity.coverPath?.takeIf { it != NO_COVER }?.let(::File)
            val rank = coverRank(entity.coverPath, coverCache)
            if (rank > RANK_FOUND) continue                                   // their own pick / embedded art wins
            if (rank == RANK_FOUND && cur?.exists() == true) continue          // already imported
            val bmp = runCatching { decodeScaled(Uri.parse(image), 600) }.getOrNull() ?: continue
            val out = File(coversDir, "$FOUND_COVER_PREFIX${LaunchPlan.memoryCardName(g.groupKey).removeSuffix(".srm")}_${System.currentTimeMillis()}.jpg")
            if (runCatching { out.outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 88, it) } }.isFailure) {
                out.delete(); continue
            }
            deleteOwnedCover(entity.coverPath, coverCache)
            dao.setCover(entity.id, out.absolutePath)
        }
    }

    /**
     * "Reset cover": forgets whatever cover the game has and lets the automatic sources choose again
     * (embedded art, an image next to the game, downloaded box art, else the generated tile).
     * Rescans the game's folder so a local image is found again; the caller then runs the cover pass.
     */
    suspend fun resetCover(gameId: Long): Unit = withContext(Dispatchers.IO) {
        val g = dao.game(gameId)?.game ?: return@withContext
        deleteOwnedCover(g.coverPath, coverCache)
        dao.setCover(gameId, null)
        rescan(listOf(g.folderId))
        Unit
    }

    private fun decodeScaled(uri: Uri, maxSide: Int): android.graphics.Bitmap? {
        val r = app.contentResolver
        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        r.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= maxSide && bounds.outHeight / (sample * 2) >= maxSide) sample *= 2
        val opts = android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }
        return r.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, opts) }
    }

    private fun displayName(tree: Uri): String = runCatching {
        val doc = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        app.contentResolver.query(doc, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull() ?: tree.lastPathSegment?.substringAfterLast(':') ?: "Games"

    companion object {
        const val AUTO_COVER_PREFIX = "auto_"
        const val FOUND_COVER_PREFIX = "found_"   // the player's own image found next to the game
        const val NO_COVER = "none"               // older versions: the player removed a found cover
        const val EMBEDDED_COVER_PREFIX = "emb_"  // ICON0 art inside the player's own .pbp
        const val COVER_CACHE_DIR = "cover_cache" // downloaded box art, shared between games, kept until cleared

        const val RANK_NONE = 0
        const val RANK_AUTO = 1
        const val RANK_DOWNLOADED = 2
        const val RANK_FOUND = 3
        const val RANK_EMBEDDED = 4
        const val RANK_USER = 5

        /** Where a cover came from, as a priority: a source only ever replaces a lower one. */
        fun coverRank(path: String?, cacheDir: File): Int {
            if (path == null || path == NO_COVER) return RANK_NONE
            val f = File(path)
            return when {
                f.parentFile?.absolutePath == cacheDir.absolutePath -> RANK_DOWNLOADED
                f.name.startsWith(AUTO_COVER_PREFIX) -> RANK_AUTO
                f.name.startsWith(FOUND_COVER_PREFIX) -> RANK_FOUND
                f.name.startsWith(EMBEDDED_COVER_PREFIX) -> RANK_EMBEDDED
                else -> RANK_USER
            }
        }

        /** Deletes a game's own cover file; downloaded covers are shared and only go with "Clear cover cache". */
        fun deleteOwnedCover(path: String?, cacheDir: File) {
            if (path == null || path == NO_COVER) return
            val f = File(path)
            if (f.parentFile?.absolutePath != cacheDir.absolutePath) f.delete()
        }
    }
}

