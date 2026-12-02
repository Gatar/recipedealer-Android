package com.gatar.recipedealer.recipes

import com.gatar.recipedealer.model.Recipe

/**
 * What text of one recipe version differs from another, for the comparison (user, 2026-12-02: highlighted on the
 * phone, no server work). Lines are aligned by their longest common subsequence (case and spacing ignored); a line
 * without a partner is marked whole; changed lines that sit between the same unchanged neighbours are paired in order
 * and only their differing words are marked.
 */
object RecipeDiff {
    /** Character ranges to highlight in the shown version, per line (empty = same as the other version). */
    data class Marks(
        val title: List<IntRange>,
        val ingredients: List<List<IntRange>>,
        val steps: List<List<IntRange>>,
        val notes: List<List<IntRange>>,
    ) {
        val changedLines: Int get() = listOf(ingredients, steps, notes).sumOf { s -> s.count { it.isNotEmpty() } } +
            if (title.isNotEmpty()) 1 else 0
    }

    fun marks(shown: Recipe, other: Recipe): Marks = Marks(
        title = text(shown.title.orEmpty(), other.title.orEmpty()),
        ingredients = lines(shown.ingredientGroups.flatMap { it.items }, other.ingredientGroups.flatMap { it.items }),
        steps = lines(shown.stepGroups.flatMap { it.items }, other.stepGroups.flatMap { it.items }),
        notes = lines(shown.notes, other.notes),
    )

    /** Per line of [a]: the ranges that differ from [b]. */
    fun lines(a: List<String>, b: List<String>): List<List<IntRange>> {
        val pairs = lcs(a.map(::normalize), b.map(::normalize))
        val result = MutableList(a.size) { emptyList<IntRange>() }
        // the gaps between matched lines: unmatched lines of both sides, paired in order
        var ai = 0
        var bi = 0
        for ((ma, mb) in pairs + (a.size to b.size)) {
            val gapA = (ai until ma).toList()
            val gapB = (bi until mb).toList()
            gapA.forEachIndexed { k, i ->
                result[i] = gapB.getOrNull(k)?.let { j -> text(a[i], b[j]) } ?: whole(a[i])
            }
            ai = ma + 1
            bi = mb + 1
        }
        return result
    }

    /** Ranges of [a]'s words that are not in [b] (in order), neighbouring ones joined over the space between. */
    fun text(a: String, b: String): List<IntRange> {
        if (normalize(a) == normalize(b)) return emptyList()
        val wa = words(a)
        val wb = words(b)
        if (wb.isEmpty()) return whole(a)
        val kept = lcs(wa.map { it.second }, wb.map { it.second }).map { it.first }.toSet()
        val ranges = mutableListOf<IntRange>()
        wa.forEachIndexed { k, (range, _) ->
            if (k in kept) return@forEachIndexed
            val last = ranges.lastOrNull()
            if (last != null && k > 0 && (k - 1) !in kept) ranges[ranges.size - 1] = last.first..range.last
            else ranges += range
        }
        return ranges
    }

    private fun whole(s: String) = if (s.isEmpty()) emptyList() else listOf(s.indices)

    private val WORD = Regex("\\S+")

    /** Words with their position; compared without case and surrounding punctuation. */
    private fun words(s: String) = WORD.findAll(s).map { it.range to it.value.lowercase().trim(',', '.', ';', ':', '!', '?', '(', ')') }.toList()

    private fun normalize(s: String) = s.trim().replace(Regex("\\s+"), " ").lowercase()

    /** Index pairs of a longest common subsequence, in order. */
    private fun <T> lcs(a: List<T>, b: List<T>): List<Pair<Int, Int>> {
        val n = a.size
        val m = b.size
        val len = Array(n + 1) { IntArray(m + 1) }
        for (i in n - 1 downTo 0) for (j in m - 1 downTo 0) {
            len[i][j] = if (a[i] == b[j]) len[i + 1][j + 1] + 1 else maxOf(len[i + 1][j], len[i][j + 1])
        }
        val pairs = mutableListOf<Pair<Int, Int>>()
        var i = 0
        var j = 0
        while (i < n && j < m) {
            when {
                a[i] == b[j] -> { pairs += i to j; i++; j++ }
                len[i + 1][j] >= len[i][j + 1] -> i++
                else -> j++
            }
        }
        return pairs
    }
}
