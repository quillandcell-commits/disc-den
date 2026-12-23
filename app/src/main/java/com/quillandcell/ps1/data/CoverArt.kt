package com.quillandcell.ps1.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.Log
import com.quillandcell.ps1.core.SafVfs
import com.quillandcell.ps1.data.db.AppDatabase
import com.quillandcell.ps1.data.db.GameWithDiscs
import com.quillandcell.ps1.domain.CoverNames
import com.quillandcell.ps1.domain.CueParser
import com.quillandcell.ps1.domain.DiscImage
import com.quillandcell.ps1.domain.GameFormat
import com.quillandcell.ps1.domain.VirtualPaths
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import javax.net.ssl.HttpsURLConnection

/**
 * Automatic cover art, in priority order (a higher source never gets replaced by a lower one):
 *  user's own pick  >  art embedded in the file (PBP ICON0)  >  image next to the game / covers folder
 *  >  downloaded box art (libretro-thumbnails)  >  last frame of the player's own session  >  generated tile.
 *
 * NETWORK: this class is the only code in Disc Den that goes online. It sends one HTTPS GET per
 * game, to raw.githubusercontent.com, with only the game's name in the URL path: no cookies,
 * no identifiers, no analytics. Each image is saved on the phone and never downloaded again.
 * Background passes only download on an unmetered (Wi-Fi) network; "Refresh covers" works on any.
 */
class CoverArt(context: Context, private val db: AppDatabase) {
    private val app = context.applicationContext
    private val dao = db.library()
    private val prefs = app.getSharedPreferences("covers", Context.MODE_PRIVATE)
    private val passLock = Mutex()

    /** Downloaded covers live here (shared between games with the same name; never deleted per game). */
    val cacheDir: File = File(app.filesDir, LibraryRepository.COVER_CACHE_DIR)
    private val coversDir: File get() = File(app.filesDir, "covers").apply { mkdirs() }

    data class State(
        val enabled: Boolean,      // "Download cover art"
        val asked: Boolean,        // the one-time first-launch question was answered
        val running: Boolean = false,
        val lastMessage: String? = null,
    )

    private val _state = MutableStateFlow(State(prefs.getBoolean(KEY_ENABLED, true), prefs.getBoolean(KEY_ASKED, false)))
    val state: StateFlow<State> = _state.asStateFlow()

    fun answerPrompt(download: Boolean) {
        prefs.edit().putBoolean(KEY_ASKED, true).putBoolean(KEY_ENABLED, download).apply()
        _state.update { it.copy(asked = true, enabled = download) }
    }

    fun setEnabled(on: Boolean) {
        prefs.edit().putBoolean(KEY_ENABLED, on).putBoolean(KEY_ASKED, true).apply()
        _state.update { it.copy(enabled = on, asked = true) }
    }

    /** Downloads only once the player has said yes (the prompt or the Settings switch). */
    private val downloadsAllowed get() = _state.value.enabled && _state.value.asked

    /** Games whose downloaded cover the player removed: never downloaded again for that game. */
    fun isDownloadBlocked(gameId: Long) = gameId.toString() in prefs.getStringSet(KEY_NO_DOWNLOAD, emptySet()).orEmpty()
    fun setDownloadBlocked(gameId: Long, blocked: Boolean) {
        val cur = prefs.getStringSet(KEY_NO_DOWNLOAD, emptySet()).orEmpty()
        prefs.edit().putStringSet(KEY_NO_DOWNLOAD, if (blocked) cur + gameId.toString() else cur - gameId.toString()).apply()
    }

    fun cacheBytes(): Long = cacheDir.listFiles()?.sumOf { it.length() } ?: 0L

    /** Deletes every downloaded cover; those games fall back to their other art or the generated tile. */
    suspend fun clearCache() = withContext(Dispatchers.IO) {
        passLock.withLock {
            cacheDir.listFiles()?.forEach { it.delete() }
            dao.clearCoversUnder(cacheDir.absolutePath + File.separator)
            prefs.edit().remove(KEY_MISSES).apply()
        }
    }

    // ---- passes ----------------------------------------------------------------------

    /** Background pass (app start, after a scan): embedded art always, downloads on Wi-Fi only. */
    suspend fun autoPass() = runPass(userInitiated = false)

    /** "Refresh covers": retries games that had no match before, on any connection. */
    suspend fun refresh(): String = runPass(userInitiated = true)

    /** One game, after "Reset cover". */
    suspend fun forGame(gameId: Long): Unit = withContext(Dispatchers.IO) {
        val g = dao.game(gameId) ?: return@withContext
        passLock.withLock { process(g, userInitiated = true, index = lazyIndex()) }
        Unit
    }

    private suspend fun runPass(userInitiated: Boolean): String = withContext(Dispatchers.IO) {
        if (passLock.isLocked && !userInitiated) return@withContext ""
        passLock.withLock {
            _state.update { it.copy(running = true) }
            try {
                if (userInitiated) prefs.edit().remove(KEY_MISSES).apply()
                val index = lazyIndex()
                var found = 0
                var offline = false
                for (g in dao.allGamesWithDiscs()) {
                    when (process(g, userInitiated, index)) {
                        Result.ADDED -> found++
                        Result.OFFLINE -> { offline = true }
                        else -> Unit
                    }
                }
                val msg = when {
                    !userInitiated -> ""
                    !downloadsAllowed && found == 0 -> "Cover downloads are off — turn on \"Download cover art\" in Settings."
                    offline && found == 0 -> "No internet connection — covers will download later."
                    found == 0 -> "Covers are up to date."
                    else -> "Added $found cover${if (found == 1) "" else "s"}."
                }
                _state.update { it.copy(lastMessage = msg) }
                msg
            } finally {
                _state.update { it.copy(running = false) }
            }
        }
    }

    private enum class Result { NONE, ADDED, MISS, OFFLINE }

    private var index: CoverNames.Index? = null
    private fun lazyIndex(): () -> CoverNames.Index = {
        index ?: loadIndex().also { index = it }
    }

    /**
     * The build tools unpack .gz assets when packaging (covers/ps1_names.tsv.gz ends up in the APK
     * as covers/ps1_names.tsv), so read the plain file first and fall back to the .gz form.
     */
    private fun loadIndex(): CoverNames.Index {
        runCatching {
            return app.assets.open(NAMES_ASSET_PLAIN).use { it.bufferedReader(Charsets.UTF_8).useLines { l -> CoverNames.Index(l) } }
        }
        return runCatching {
            app.assets.open(NAMES_ASSET).use { GZIPInputStream(it).bufferedReader(Charsets.UTF_8).useLines { l -> CoverNames.Index(l) } }
        }.getOrElse { Log.w(TAG, "name list missing: ${it.javaClass.simpleName}"); CoverNames.Index(emptySequence()) }
    }

    private suspend fun process(g: GameWithDiscs, userInitiated: Boolean, index: () -> CoverNames.Index): Result {
        val rank = LibraryRepository.coverRank(g.game.coverPath, cacheDir)
        if (rank >= LibraryRepository.RANK_EMBEDDED) return Result.NONE
        val disc = g.orderedDiscs.firstOrNull() ?: return Result.NONE
        val folder = dao.folder(g.game.folderId) ?: return Result.NONE
        SafVfs.registerFolder(folder.id, Uri.parse(folder.treeUri))

        // Identify the disc once (serial "" = looked, none found).
        var serial = g.game.serial
        var icon: ByteArray? = null
        if (serial == null || disc.format == GameFormat.PBP.name) {
            val probe = runCatching { probe(folder.id, disc) }.getOrNull()
            icon = probe?.second
            if (serial == null) {
                serial = probe?.first ?: ""
                dao.setSerial(g.game.id, serial)
            }
        }

        // (a) art embedded in the game file
        if (icon != null) {
            val out = saveScaled(icon, File(coversDir, "${LibraryRepository.EMBEDDED_COVER_PREFIX}${g.game.id}_${System.currentTimeMillis()}.jpg"))
            if (out != null) {
                LibraryRepository.deleteOwnedCover(g.game.coverPath, cacheDir)
                dao.setCover(g.game.id, out.absolutePath)
                return Result.ADDED
            }
        }
        // (b) local images are picked up by the folder scan; they outrank downloads.
        if (rank >= LibraryRepository.RANK_DOWNLOADED) return Result.NONE

        // (c) download
        if (!downloadsAllowed) return Result.NONE
        if (isDownloadBlocked(g.game.id)) return Result.NONE
        val match = index().find(serial, g.orderedDiscs.map { it.fileName } + g.game.title) ?: return Result.MISS
        val file = File(cacheDir, "net_" + sha1(match.name).take(20) + ".jpg")
        if (!file.exists()) {
            val misses = prefs.getStringSet(KEY_MISSES, emptySet()).orEmpty()
            if (match.name in misses) return Result.MISS
            if (if (userInitiated) !online() else !unmetered()) return Result.OFFLINE
            when (val r = download(CoverNames.thumbnailUrl(match.name))) {
                is Download.Ok -> {
                    cacheDir.mkdirs()
                    if (saveScaled(r.bytes, file) == null) return Result.MISS
                }
                Download.NotFound -> {
                    prefs.edit().putStringSet(KEY_MISSES, (misses + match.name).toList().takeLast(5000).toSet()).apply()
                    return Result.MISS
                }
                Download.Failed -> return Result.OFFLINE
            }
        }
        LibraryRepository.deleteOwnedCover(g.game.coverPath, cacheDir)
        dao.setCover(g.game.id, file.absolutePath)
        return Result.ADDED
    }

    // ---- disc probing (local only) ---------------------------------------------------------

    /** (serial, embedded icon) for the first disc; both null when the format carries neither. */
    private fun probe(folderId: Long, d: com.quillandcell.ps1.data.db.DiscEntity): Pair<String?, ByteArray?> {
        val fmt = GameFormat.entries.firstOrNull { it.name == d.format } ?: return null to null
        return when (fmt) {
            GameFormat.PBP -> withReader(openDoc(d.documentUri)) { r ->
                val p = DiscImage.pbp(r) ?: return@withReader null to null
                DiscImage.pbpSerial(r, p) to DiscImage.pbpIcon(r, p)
            }
            GameFormat.BIN, GameFormat.ISO -> withReader(openDoc(d.documentUri)) { r -> DiscImage.serial(r) to null }
            GameFormat.CUE -> {
                val cue = openDoc(d.documentUri)?.use { pfd ->
                    FileInputStream(pfd.fileDescriptor).use { input ->
                        val buf = ByteArray(256 * 1024); var n = 0
                        while (n < buf.size) { val r = input.read(buf, n, buf.size - n); if (r < 0) break; n += r }
                        String(buf, 0, n, Charsets.UTF_8)
                    }
                } ?: return null to null
                val track = CueParser.referencedFiles(cue).firstOrNull() ?: return null to null
                val dir = d.relativePath.ifEmpty { d.fileName }.substringBeforeLast('/', "")
                val path = if (dir.isEmpty()) track else "$dir/$track"
                val fd = SafVfs.openFd(VirtualPaths.build(folderId, path), false)
                if (fd < 0) return null to null
                withReader(ParcelFileDescriptor.adoptFd(fd)) { r -> DiscImage.serial(r) to null }
            }
            else -> null to null   // CHD / M3U / ZIP / 7Z / EXE: matched by name
        }
    }

    private fun openDoc(uri: String): ParcelFileDescriptor? =
        runCatching { app.contentResolver.openFileDescriptor(Uri.parse(uri), "r") }.getOrNull()

    private fun <T> withReader(pfd: ParcelFileDescriptor?, block: (DiscImage.Reader) -> Pair<T?, ByteArray?>): Pair<T?, ByteArray?> {
        pfd ?: return null to null
        return pfd.use { p ->
            FileInputStream(p.fileDescriptor).use { stream ->
                val ch = stream.channel
                block(DiscImage.Reader { offset, len ->
                    runCatching {
                        val buf = ByteBuffer.allocate(len)
                        var pos = offset
                        while (buf.hasRemaining()) { val n = ch.read(buf, pos); if (n <= 0) break; pos += n }
                        buf.array().copyOf(buf.position())
                    }.getOrNull()
                })
            }
        }
    }

    // ---- network (the only place) --------------------------------------------------------

    private sealed interface Download {
        class Ok(val bytes: ByteArray) : Download
        data object NotFound : Download
        data object Failed : Download
    }

    private fun download(url: String): Download {
        require(url.startsWith(CoverNames.THUMB_BASE)) { "covers come from one fixed host only" }
        var c: HttpsURLConnection? = null
        return try {
            c = (URL(url).openConnection() as HttpsURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 20_000
                useCaches = false
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", "DiscDen")   // no app version, device or user details
                setRequestProperty("Accept", "image/png")
            }
            when (c.responseCode) {
                HttpURLConnection.HTTP_OK -> c.inputStream.use { input ->
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val n = input.read(buf); if (n < 0) break
                        out.write(buf, 0, n)
                        if (out.size() > MAX_IMAGE_BYTES) return Download.Failed
                    }
                    Download.Ok(out.toByteArray())
                }
                HttpURLConnection.HTTP_NOT_FOUND -> Download.NotFound
                else -> Download.Failed
            }
        } catch (e: Exception) {
            Log.i(TAG, "cover download failed: ${e.javaClass.simpleName}")
            Download.Failed
        } finally {
            c?.disconnect()
        }
    }

    private fun caps() = app.getSystemService(ConnectivityManager::class.java)?.let { cm -> cm.getNetworkCapabilities(cm.activeNetwork) }
    private fun online() = caps()?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    private fun unmetered() = caps()?.let {
        it.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) && it.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    } == true

    // ---- images ----------------------------------------------------------------------------

    /** Decodes, downsizes to 600 px and saves as JPEG; null if the bytes aren't an image. */
    private fun saveScaled(bytes: ByteArray, out: File): File? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= 600 && bounds.outHeight / (sample * 2) >= 600) sample *= 2
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        return runCatching {
            out.parentFile?.mkdirs()
            out.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 88, it) }
            out
        }.getOrElse { out.delete(); null }
    }

    private fun sha1(s: String) = MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    companion object {
        private const val TAG = "CoverArt"
        private const val KEY_ENABLED = "download"
        private const val KEY_ASKED = "asked"
        private const val KEY_MISSES = "misses"
        private const val KEY_NO_DOWNLOAD = "no_download_ids"
        private const val NAMES_ASSET = "covers/ps1_names.tsv.gz"
        private const val NAMES_ASSET_PLAIN = "covers/ps1_names.tsv"
        private const val MAX_IMAGE_BYTES = 4 * 1024 * 1024
    }
}
