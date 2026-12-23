package com.quillandcell.ps1.domain

/**
 * Identifies a game in the Redump-based PS1 name list (from libretro-database, CC BY-SA 4.0)
 * so its box art can be fetched from the libretro-thumbnails collection. Pure and unit-tested.
 *
 * Order: the disc's serial (read from SYSTEM.CNF or a PBP's PARAM.SFO — the same way
 * RetroArch's scanner identifies PS1 discs), then an exact Redump file name, then a
 * cleaned-up title match.
 */
object CoverNames {
    /** The only host the app ever talks to. Only the game name goes in the request (the URL path). */
    const val THUMB_BASE = "https://raw.githubusercontent.com/libretro-thumbnails/Sony_-_PlayStation/master/Named_Boxarts/"

    enum class How { SERIAL, EXACT, FUZZY }
    data class Match(val name: String, val how: How)

    /** libretro-thumbnails naming rule: these characters become "_" in file names. */
    fun thumbnailFile(name: String): String = name.replace(Regex("""[&*/:`<>?\\|"]"""), "_") + ".png"

    fun thumbnailUrl(name: String): String = THUMB_BASE + encodePathSegment(thumbnailFile(name))

    /** RFC 3986 percent-encoding of one path segment (UTF-8); unreserved characters stay as they are. */
    fun encodePathSegment(s: String): String = buildString {
        for (b in s.toByteArray(Charsets.UTF_8)) {
            val c = b.toInt() and 0xFF
            val ch = c.toChar()
            if (ch in 'A'..'Z' || ch in 'a'..'z' || ch in '0'..'9' || ch in "-._~") append(ch)
            else append('%').append("0123456789ABCDEF"[c shr 4]).append("0123456789ABCDEF"[c and 15])
        }
    }

    private val serialRe = Regex("""([A-Za-z]{4})[\s_\-]?(\d{3})[.\s]?(\d{2})""")

    /** "SLUS_012.34", "slus-01234", "SLUS01234" -> "SLUS-01234"; null if it isn't one. */
    fun normalizeSerial(raw: String?): String? {
        val m = serialRe.find(raw ?: return null) ?: return null
        return m.groupValues[1].uppercase() + "-" + m.groupValues[2] + m.groupValues[3]
    }

    private val bootRe = Regex("""BOOT\d?\s*=\s*cdrom\d?:\\?\\?([^;\r\n]+)""", RegexOption.IGNORE_CASE)

    /** Serial from a SYSTEM.CNF ("BOOT = cdrom:\SLUS_012.34;1"); null for a plain PSX.EXE. */
    fun serialFromSystemCnf(text: String): String? {
        val boot = bootRe.find(text)?.groupValues?.get(1)?.substringAfterLast('\\')?.trim() ?: return null
        return normalizeSerial(boot)
    }

    private val tagRe = Regex("""\(([^)]*)\)""")
    private val bracketRe = Regex("""\([^)]*\)|\[[^\]]*\]""")
    private val trackRe = Regex("""\s*\(Track \d+\)""", RegexOption.IGNORE_CASE)

    /** Fuzzy key: no tags, no articles, letters/digits only. "Legend, The (USA) (Disc 1)" -> "legend". */
    fun key(name: String): String = name.replace(bracketRe, " ").lowercase()
        .replace("&", " and ")
        .replace(Regex("""[^a-z0-9]+"""), " ")
        .split(' ').filter { it.isNotEmpty() && it != "the" && it != "a" }
        .joinToString(" ")

    /** Region words in a name's tags: "(USA, Europe)" -> {usa, europe}. */
    fun regions(name: String): Set<String> = tagRe.findAll(name)
        .flatMap { it.groupValues[1].split(',').asSequence() }
        .map { it.trim().lowercase() }
        .filter { it in KNOWN_REGIONS }.toSet()

    private val KNOWN_REGIONS = setOf("usa", "europe", "japan", "world", "uk", "germany", "france", "spain",
        "italy", "korea", "asia", "australia", "brazil", "canada", "netherlands", "sweden")

    private fun discNumber(name: String): Int? = Regex("""\(Disc (\d+)\)""", RegexOption.IGNORE_CASE).find(name)?.groupValues?.get(1)?.toInt()

    /** Base name of a disc file: no folder, no extension, no "(Track 01)". */
    fun baseName(fileName: String): String {
        val n = fileName.substringAfterLast('/')
        val ext = n.substringAfterLast('.', "")
        val noExt = if (ext.length in 2..4 && ext.all(Char::isLetterOrDigit)) n.substringBeforeLast('.') else n
        return noExt.replace(trackRe, "").trim()
    }

    class Index(lines: Sequence<String>) {
        private val bySerial = HashMap<String, String>()
        private val byExact = HashMap<String, String>()
        private val byKey = HashMap<String, MutableList<String>>()

        init {
            for (line in lines) {
                val tab = line.indexOf('\t')
                val name = (if (tab < 0) line else line.substring(0, tab)).trim()
                if (name.isEmpty()) continue
                byExact.putIfAbsent(name.lowercase(), name)
                byKey.getOrPut(key(name)) { ArrayList(2) } += name
                if (tab >= 0) line.substring(tab + 1).split(',', ' ').mapNotNull { normalizeSerial(it) }
                    .forEach { bySerial.putIfAbsent(it, name) }
            }
        }

        val size get() = byExact.size

        /**
         * @param serial the disc's serial if it could be read.
         * @param names the game's disc file names (disc 1 first) and its title.
         */
        fun find(serial: String?, names: List<String>): Match? {
            normalizeSerial(serial)?.let { s -> bySerial[s]?.let { return Match(it, How.SERIAL) } }
            val bases = names.map(::baseName).filter { it.isNotBlank() }.distinct()
            for (b in bases) byExact[b.lowercase()]?.let { if ((discNumber(it) ?: 1) == 1) return Match(it, How.EXACT) }
            for (b in bases) {
                val candidates = byKey[key(b)] ?: continue
                pickBest(candidates, regions(b))?.let { return Match(it, How.FUZZY) }
            }
            return null
        }

        private fun pickBest(candidates: List<String>, wanted: Set<String>): String? =
            candidates.filter { (discNumber(it) ?: 1) == 1 }.maxByOrNull { n ->
                val r = regions(n)
                var score = 0
                if (wanted.isNotEmpty() && r.any { it in wanted }) score += 100
                score += when {
                    "usa" in r -> 30
                    "europe" in r || "world" in r -> 20
                    "japan" in r -> 10
                    else -> 0
                }
                val tags = n.lowercase()
                if (listOf("(demo", "(beta", "(proto", "(sample", "(kiosk").any { it in tags }) score -= 50
                if ("(rev" in tags) score -= 1   // prefer the first release name when all else is equal
                score
            }
    }
}
