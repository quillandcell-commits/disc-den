package com.quillandcell.ps1.domain

/**
 * GameShark / Action Replay codes for PCSX-ReARMed (pure, unit-tested).
 *
 * A PS1 code is pairs of 8 hex digits (type + address) and 4 hex digits (value):
 *   8009D260 FFFF
 *   D0094F24 0004 + 80094F28 0063     (conditional lines chain)
 * People paste them with spaces, dashes, line breaks, "+" separators or no gap at all, so we
 * pull out the hex, rebuild "AAAAAAAA VVVV" pairs and join lines with '+' (the libretro form).
 */
object CheatCode {
    const val MAX_LINES = 256

    sealed interface Parsed {
        data class Ok(val code: String, val lines: Int) : Parsed
        data class Bad(val reason: String) : Parsed
    }

    fun parse(text: String): Parsed {
        val tokens = Regex("[0-9A-Fa-f]+").findAll(text).map { it.value.uppercase() }.toList()
        if (tokens.isEmpty()) return Parsed.Bad("Type a code like 8009D260 FFFF.")
        val hex = ArrayList<String>()
        for (t in tokens) when (t.length) {
            8, 4 -> hex += t
            12 -> { hex += t.substring(0, 8); hex += t.substring(8) }      // "8009D260FFFF"
            else -> return Parsed.Bad("\"$t\" isn't part of a PS1 code (expected 8 digits, a space, then 4).")
        }
        if (hex.size % 2 != 0) return Parsed.Bad("A line is missing its value (each line is 8 digits + 4 digits).")
        val lines = hex.chunked(2).map { (a, v) ->
            if (a.length != 8 || v.length != 4) return Parsed.Bad("Each line must be 8 digits, then 4 digits.")
            "$a $v"
        }
        if (lines.size > MAX_LINES) return Parsed.Bad("That code is too long.")
        return Parsed.Ok(lines.joinToString("+"), lines.size)
    }

    /** One code per line for display / editing. */
    fun pretty(code: String) = code.replace('+', '\n')

    data class ChtEntry(val description: String, val code: String, val enabled: Boolean)

    /**
     * RetroArch .cht (the format the libretro-database and most code sites use):
     *   cheats = 2
     *   cheat0_desc = "Infinite HP"
     *   cheat0_code = "800F1234 03E7+800F1236 03E7"
     *   cheat0_enable = false
     * Unparseable codes are counted, not fatal.
     */
    fun parseCht(text: String): Pair<List<ChtEntry>, Int> {
        val kv = HashMap<String, String>()
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            val eq = line.indexOf('=')
            if (eq <= 0) continue
            kv[line.substring(0, eq).trim().lowercase()] = line.substring(eq + 1).trim().removeSurrounding("\"")
        }
        val n = kv["cheats"]?.toIntOrNull()
            ?: (kv.keys.mapNotNull { Regex("""cheat(\d+)_code""").matchEntire(it)?.groupValues?.get(1)?.toIntOrNull() }.maxOrNull()?.plus(1) ?: 0)
        val out = ArrayList<ChtEntry>()
        var bad = 0
        for (i in 0 until n.coerceAtMost(10_000)) {
            val codeText = kv["cheat${i}_code"] ?: continue
            when (val p = parse(codeText)) {
                is Parsed.Ok -> out += ChtEntry(
                    description = (kv["cheat${i}_desc"] ?: "").ifBlank { "Cheat ${i + 1}" }.take(120),
                    code = p.code,
                    enabled = kv["cheat${i}_enable"].equals("true", ignoreCase = true),
                )
                is Parsed.Bad -> bad++
            }
        }
        return out to bad
    }

    fun toCht(entries: List<ChtEntry>): String = buildString {
        append("cheats = ${entries.size}\n\n")
        entries.forEachIndexed { i, e ->
            append("cheat${i}_desc = \"${e.description.replace("\"", "'")}\"\n")
            append("cheat${i}_code = \"${e.code}\"\n")
            append("cheat${i}_enable = ${e.enabled}\n\n")
        }
    }
}
