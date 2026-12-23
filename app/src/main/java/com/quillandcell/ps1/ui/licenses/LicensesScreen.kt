package com.quillandcell.ps1.ui.licenses

import com.quillandcell.ps1.ui.common.focusOutline
import androidx.compose.material3.Icon
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** GPL compliance: full license texts + where to get the corresponding source. */
private data class Notice(val name: String, val license: String, val asset: String, val url: String)

private val NOTICES = listOf(
    Notice("PCSX-ReARMed (libretro core)", "GPL-2.0-or-later", "licenses/pcsx_rearmed_GPL-2.0.txt",
        "https://github.com/libretro/pcsx_rearmed"),
    Notice("Lightrec (x86_64 recompiler)", "LGPL-2.1-or-later", "licenses/lightrec_LGPL-2.1.txt",
        "https://github.com/pcercuei/lightrec"),
    Notice("GNU Lightning (x86_64 code generator)", "LGPL-3.0-or-later", "licenses/gnu_lightning_LGPL-3.0.txt",
        "https://www.gnu.org/software/lightning/"),
    Notice("GNU GPL version 3 (referenced by LGPL-3.0)", "GPL-3.0", "licenses/GPL-3.0.txt",
        "https://www.gnu.org/licenses/gpl-3.0.html"),
    Notice("libchdr (.chd support)", "BSD-3-Clause", "licenses/libchdr_BSD-3.txt",
        "https://github.com/rtissera/libchdr"),
    Notice("libretro API header", "MIT", "licenses/libretro_api_MIT.txt",
        "https://github.com/libretro/libretro-common"),
    Notice("libretro-common (file & text helpers)", "MIT", "licenses/libretro_common_MIT.txt",
        "https://github.com/libretro/libretro-common"),
    Notice("Zstandard (.chd decompression)", "BSD-3-Clause", "licenses/zstd_BSD-3.txt",
        "https://github.com/facebook/zstd"),
    Notice("Apache Commons Compress (.7z support)", "Apache-2.0", "licenses/commons_compress_Apache-2.0.txt",
        "https://commons.apache.org/proper/commons-compress/"),
    Notice("Apache Commons IO & Lang (used by Commons Compress)", "Apache-2.0", "licenses/commons_io_lang_Apache-2.0.txt",
        "https://commons.apache.org/"),
    Notice("XZ for Java (LZMA decoding)", "0BSD", "licenses/xz_java_0BSD.txt",
        "https://tukaani.org/xz/java.html"),
    Notice("libretro-database PS1 name list (cover matching; adapted: names and serials only)", "CC-BY-SA-4.0",
        "licenses/libretro_database_CC-BY-SA-4.0.txt", "https://github.com/libretro/libretro-database"),
)

/** Where THIS app's complete corresponding source is published (create before release). */
const val APP_SOURCE_URL = "https://github.com/quillandcell-commits/disc-den"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LicensesScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val uri = LocalUriHandler.current
    var expanded by rememberSaveable { mutableStateOf<String?>(null) }
    Scaffold(topBar = {
        TopAppBar(
            title = { Text("Open-source licenses") },
            navigationIcon = { IconButton(modifier = Modifier.focusOutline(), onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
        )
    }) { inner ->
        LazyColumn(
            Modifier.fillMaxSize().padding(inner),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            item {
                Column(Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(16.dp)) {
                    Text(
                        "Disc Den includes the PCSX-ReARMed emulator core and other free software. " +
                            "Disc Den itself is free software too: you may get, study, modify and share its " +
                            "complete source code under the GNU GPL.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    TextButton(modifier = Modifier.focusOutline(), onClick = { uri.openUri(APP_SOURCE_URL) }) { Text("Source code: $APP_SOURCE_URL") }
                    Text(
                        "No BIOS, games, or box art are included. You must use your own legally obtained files.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            items(NOTICES, key = { it.asset }) { n ->
                val text = remember(n.asset) { ctx.assets.open(n.asset).bufferedReader().use { it.readText() } }
                Card(
                    Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
                        .clickable { expanded = if (expanded == n.asset) null else n.asset },
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Text(n.name, style = MaterialTheme.typography.titleSmall)
                        Text(n.license, style = MaterialTheme.typography.labelMedium)
                        TextButton(modifier = Modifier.focusOutline(), onClick = { uri.openUri(n.url) }) { Text(n.url) }
                        if (expanded == n.asset) {
                            Text(text, fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 14.sp)
                        } else {
                            Text("Tap to read the full license", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }
}
