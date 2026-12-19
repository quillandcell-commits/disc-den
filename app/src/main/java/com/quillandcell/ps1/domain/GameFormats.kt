package com.quillandcell.ps1.domain

/** Disc / executable formats the library scanner recognises. */
enum class GameFormat(val extensions: Set<String>, val isPlaylist: Boolean = false, val isCompanion: Boolean = false) {
    CHD(setOf("chd")),
    PBP(setOf("pbp")),                   // PSP "EBOOT" PS1 conversions (can hold several discs)
    CUE(setOf("cue")),                   // describes one or more .bin tracks
    M3U(setOf("m3u"), isPlaylist = true),
    ISO(setOf("iso", "img", "mdf", "toc", "cbn")),
    BIN(setOf("bin"), isCompanion = true),   // usually referenced by a .cue; only playable alone if no cue
    EXE(setOf("exe")),                   // PS-X EXE homebrew
    ZIP(setOf("zip")),                   // zipped disc image(s): unzipped to app cache on first launch
    SEVEN_ZIP(setOf("7z"));              // same, for .7z archives

    val isArchive get() = this == ZIP || this == SEVEN_ZIP

    companion object {
        private val byExt = entries.flatMap { f -> f.extensions.map { it to f } }.toMap()
        fun of(fileName: String): GameFormat? = byExt[fileName.substringAfterLast('.', "").lowercase()]
    }
}
