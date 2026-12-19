package com.quillandcell.ps1.data

import android.content.Context
import android.net.Uri
import com.quillandcell.ps1.core.CorePaths
import com.quillandcell.ps1.data.db.AppDatabase
import com.quillandcell.ps1.data.db.BiosEntity
import com.quillandcell.ps1.domain.BiosCatalog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

/**
 * Optional user BIOS import. The app never ships a BIOS; without one, PCSX-ReARMed's
 * built-in HLE BIOS is used. Imports are MD5-verified and copied (under the file name
 * the core searches for) into the app-private system directory.
 */
class BiosManager(context: Context, private val db: AppDatabase, private val paths: CorePaths) {
    private val resolver = context.applicationContext.contentResolver

    val imported: Flow<List<BiosEntity>> = db.bios().observeAll()

    sealed interface ImportResult {
        data class Imported(val bios: BiosCatalog.KnownBios) : ImportResult
        data class Rejected(val reason: String) : ImportResult
    }

    suspend fun import(uri: Uri): ImportResult = withContext(Dispatchers.IO) {
        val tmp = File(paths.cache, "bios_import.tmp")
        try {
            // copy and hash in one pass; stop early if it's clearly not a BIOS
            val md = MessageDigest.getInstance("MD5")
            var size = 0L
            val opened = resolver.openInputStream(uri)?.use { input ->
                tmp.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        size += n
                        if (size > BiosCatalog.BIOS_SIZE) break
                        md.update(buf, 0, n)
                        out.write(buf, 0, n)
                    }
                }
                true
            }
            if (opened != true) return@withContext ImportResult.Rejected("Couldn't read that file.")
            val md5 = md.digest().joinToString("") { "%02x".format(it) }
            when (val r = BiosCatalog.identify(size, md5)) {
                is BiosCatalog.Result.WrongSize -> ImportResult.Rejected(
                    "That isn't a PS1 BIOS (a BIOS is exactly 512 KB).")
                is BiosCatalog.Result.UnknownDump -> ImportResult.Rejected(
                    "This file is the right size but doesn't match a known-good BIOS dump (MD5 $md5). " +
                        "Supported: " + BiosCatalog.known.joinToString { it.model } + ".")
                is BiosCatalog.Result.Recognized -> {
                    val dest = File(paths.system, r.bios.fileName)
                    if (!tmp.renameTo(dest)) { tmp.copyTo(dest, overwrite = true) }
                    db.bios().replaceForFile(BiosEntity(md5 = md5, fileName = r.bios.fileName, model = r.bios.model,
                        region = r.bios.region.name, recognized = true, importedAt = System.currentTimeMillis()))
                    ImportResult.Imported(r.bios)
                }
            }
        } finally {
            tmp.delete()
        }
    }

    suspend fun delete(bios: BiosEntity) = withContext(Dispatchers.IO) {
        File(paths.system, bios.fileName).delete()
        db.bios().delete(bios.md5)
    }
}
