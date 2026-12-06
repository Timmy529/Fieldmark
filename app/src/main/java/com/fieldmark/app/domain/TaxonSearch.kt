package com.fieldmark.app.domain

import com.fieldmark.app.data.Taxon
import com.fieldmark.app.data.TaxonKind
import java.text.Normalizer

/** Lowercases, strips accents and apostrophes, and turns punctuation into spaces. */
fun normalizeForSearch(text: String): String {
    val decomposed = Normalizer.normalize(text, Normalizer.Form.NFD)
    val sb = StringBuilder(decomposed.length)
    for (ch in decomposed) {
        when {
            Character.getType(ch) == Character.NON_SPACING_MARK.toInt() -> Unit
            ch == '\'' || ch == '’' || ch == 'ʻ' -> Unit
            ch.isLetterOrDigit() -> sb.append(ch.lowercaseChar())
            else -> sb.append(' ')
        }
    }
    return sb.toString().trim().replace(Regex(" +"), " ")
}

/**
 * In-memory search over the species index. Matches common names, scientific names, older
 * names, and 4-letter banding codes (e.g. "AMRO"), and falls back to typo-tolerant matching
 * so "empidax" still finds Empidonax.
 */
class TaxonIndex(val taxa: List<Taxon>) {
    private class Entry(
        val taxon: Taxon,
        val common: String,
        val commonTokens: List<String>,
        val allTokens: List<String>,
        val aliases: List<String>,
        val scientific: String,
        val compact: String,
        val alpha: String,
    )

    private val entries = taxa.map { t ->
        val common = normalizeForSearch(t.commonName)
        val scientific = normalizeForSearch(t.scientificName)
        val aliases = t.aliasList.map(::normalizeForSearch)
        val alpha = t.alphaCode.lowercase()
        val family = normalizeForSearch(t.familyScientific)
        val all = buildList {
            addAll(common.split(' '))
            addAll(scientific.split(' '))
            aliases.forEach { addAll(it.split(' ')) }
            if (alpha.isNotEmpty()) add(alpha)
            if (family.isNotEmpty()) add(family)
        }.filter { it.isNotEmpty() }.distinct()
        Entry(
            taxon = t,
            common = common,
            commonTokens = common.split(' '),
            allTokens = all,
            aliases = aliases,
            scientific = scientific,
            compact = (listOf(common, scientific) + aliases).joinToString("|") { it.replace(" ", "") },
            alpha = alpha,
        )
    }

    private val byId = taxa.associateBy { it.id }

    operator fun get(id: String): Taxon? = byId[id]

    data class Result(val taxa: List<Taxon>, val hiddenHawaiiMatches: Int, val fuzzy: Boolean)

    /**
     * Ranks matches by how well they match, then (when [preferred] is given, e.g. the species
     * recorded in the list's state) puts local birds ahead of out-of-area ones.
     */
    fun search(query: String, includeHawaii: Boolean, limit: Int = 100, preferred: Set<String>? = null): Result {
        val q = normalizeForSearch(query)
        if (q.isEmpty()) return Result(emptyList(), 0, false)
        val qTokens = q.split(' ')
        val qCompact = q.replace(" ", "")

        var scored = entries.mapNotNull { e -> score(e, q, qTokens, qCompact)?.let { e to it } }
        var fuzzy = false
        if (scored.isEmpty() && qCompact.length >= 4) {
            scored = entries.mapNotNull { e -> fuzzyScore(e, qTokens)?.let { e to it } }
            fuzzy = scored.isNotEmpty()
        }

        val visible = scored.filter { includeHawaii || !it.first.taxon.hawaiiOnly }
        val hidden = scored.size - visible.size
        val sorted = visible.sortedWith(
            compareByDescending<Pair<Entry, Int>> { it.second }
                .thenBy { if (preferred == null || it.first.taxon.id in preferred) 0 else 1 }
                .thenBy { kindRank(it.first.taxon) }
                .thenBy { rarityRank(it.first.taxon) }
                .thenBy { it.first.taxon.sortOrder }
        )
        return Result(sorted.take(limit).map { it.first.taxon }, hidden, fuzzy)
    }

    private fun score(e: Entry, q: String, qTokens: List<String>, qCompact: String): Int? {
        if (e.alpha.isNotEmpty() && e.alpha == qCompact) return 1000
        if (e.common == q) return 950
        if (e.aliases.any { it == q }) return 900
        if (e.scientific == q) return 900
        if (e.common.startsWith(q)) return 820
        if (e.aliases.any { it.startsWith(q) }) return 760
        if (e.scientific.startsWith(q)) return 750
        if (qTokens.all { qt -> e.commonTokens.any { it.startsWith(qt) } }) return 650
        if (qTokens.all { qt -> e.allTokens.any { it.startsWith(qt) } }) return 550
        if (qCompact.length >= 3 && e.compact.contains(qCompact)) return 400
        return null
    }

    private fun fuzzyScore(e: Entry, qTokens: List<String>): Int? {
        var total = 0
        for (qt in qTokens) {
            if (qt.length < 3) {
                if (e.allTokens.none { it.startsWith(qt) }) return null
                continue
            }
            val maxDist = if (qt.length <= 5) 1 else 2
            // Whole-word distance ("empidax" vs "empidonax") ranks above matching only a
            // prefix of a longer word ("empidax" vs "empidon" of "empidonomus").
            val bestWhole = e.allTokens.minOf { editDistance(qt, it) }
            val bestPrefix = e.allTokens.filter { it.length > qt.length }
                .minOfOrNull { editDistance(qt, it.take(qt.length)) } ?: Int.MAX_VALUE
            val best = minOf(bestWhole, bestPrefix)
            if (best > maxDist) return null
            total += (maxDist - best) * 10 + if (bestWhole <= maxDist) 5 else 0
        }
        // A misspelled genus most likely means the genus-level "sp." entry.
        if (e.taxon.kind == TaxonKind.GENUS) total += 3
        return 100 + total
    }

    private fun kindRank(t: Taxon) = when (t.kind) {
        TaxonKind.SPECIES -> 0
        TaxonKind.CUSTOM -> 1
        TaxonKind.GENUS, TaxonKind.GROUP -> 2
        TaxonKind.PROVISIONAL -> 3
    }

    private fun rarityRank(t: Taxon) = when (val code = t.abaCode) {
        null -> 3
        6 -> 9
        else -> code
    }
}

/** Optimal string alignment distance (Levenshtein plus adjacent transpositions). */
fun editDistance(a: String, b: String): Int {
    if (a == b) return 0
    if (a.isEmpty()) return b.length
    if (b.isEmpty()) return a.length
    val d = Array(a.length + 1) { IntArray(b.length + 1) }
    for (i in 0..a.length) d[i][0] = i
    for (j in 0..b.length) d[0][j] = j
    for (i in 1..a.length) {
        for (j in 1..b.length) {
            val cost = if (a[i - 1] == b[j - 1]) 0 else 1
            var v = minOf(d[i - 1][j] + 1, d[i][j - 1] + 1, d[i - 1][j - 1] + cost)
            if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) {
                v = minOf(v, d[i - 2][j - 2] + 1)
            }
            d[i][j] = v
        }
    }
    return d[a.length][b.length]
}
