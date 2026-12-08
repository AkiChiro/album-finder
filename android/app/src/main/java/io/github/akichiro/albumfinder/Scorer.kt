package io.github.akichiro.albumfinder

import java.text.Normalizer

/** One row of Seeker's search results, as read from the screen. */
data class ResultRow(
    val folder: String,
    val user: String = "",
    val speed: String = "",
    val type: String = "",
    val avail: String = "",
    val count: String = "",
)

/** The album we want: every known title (original, other languages), artist, expected track count. */
data class Target(val titles: List<String>, val artist: String = "", val tracks: Int = 0)

/**
 * Picks the best Soulseek folder for an album. Pure Kotlin so it can be unit-tested off-device.
 * Rules: the folder name must match the album; then FLAC (if preferred) > MP3 320 > other,
 * a free upload slot beats a queue, faster users win, folders missing many tracks lose.
 */
object Scorer {
    private val sep = Regex("[\\s\\p{P}\\p{S}]+")
    private val discFolder = Regex("^(cd|disc|disk)\\s*\\d+$", RegexOption.IGNORE_CASE)
    private val digits = Regex("\\d+")

    fun compact(s: String): String = Normalizer.normalize(s, Normalizer.Form.NFKC).lowercase().replace(sep, "")

    private fun tokens(s: String): List<String> =
        Normalizer.normalize(s, Normalizer.Form.NFKC).lowercase().split(sep)
            // drop 1-letter Latin tokens ("e", "3") but keep single CJK characters
            .filter { it.isNotEmpty() && (it.length > 1 || it[0].code > 0x2E7F) }

    /** 0..1: how well a folder name matches one of the album titles. */
    fun match(folder: String, titles: List<String>): Double {
        val f = compact(folder)
        if (f.isEmpty()) return 0.0
        // "CD1": the album name sits in the parent folder, which Seeker does not show
        if (discFolder.matches(folder.trim())) return 0.7
        var best = 0.0
        for (t in titles) {
            val a = compact(t)
            if (a.isEmpty()) continue
            if (f.contains(a)) return 1.0
            val tk = tokens(t)
            if (tk.isEmpty()) continue
            best = maxOf(best, tk.count { f.contains(it) }.toDouble() / tk.size)
        }
        return best
    }

    fun firstInt(s: String): Int? = digits.find(s.replace(",", "").replace(".", ""))?.value?.toIntOrNull()

    /** Higher is better; null means "not this album". */
    fun score(r: ResultRow, t: Target, preferFlac: Boolean): Double? {
        val m = match(r.folder, t.titles)
        if (m < 0.6) return null
        var s = m * 40
        val type = r.type.lowercase()
        s += when {
            "flac" in type || "alac" in type || "wav" in type || "ape" in type -> if (preferFlac) 30.0 else 12.0
            "mp3" in type && "320" in type -> 20.0
            "mp3" in type -> 8.0
            else -> 6.0
        }
        // Seeker leaves "availability" empty when the user has a free upload slot, else shows the queue length
        s += if (r.avail.isBlank()) 25.0 else -minOf(firstInt(r.avail) ?: 10, 100) * 0.3
        firstInt(r.speed)?.let { s += minOf(it / 200.0, 15.0) }
        val n = firstInt(r.count)
        if (n != null && t.tracks > 0) {
            if (n < t.tracks * 0.6) s -= 25.0          // folder is missing many tracks
            else if (n > t.tracks * 4) s -= 10.0       // probably a whole discography
        }
        return s
    }

    /** Index into [rows] of the best match and its score, or null when nothing matches the album. */
    fun pick(rows: List<ResultRow>, t: Target, preferFlac: Boolean): Pair<Int, Double>? =
        rows.withIndex()
            .mapNotNull { (i, r) -> score(r, t, preferFlac)?.let { i to it } }
            .maxByOrNull { it.second }
}
