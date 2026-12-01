package org.koitharu.kotatsu.suggestions.domain

/** Relevance-first selection with a soft per-source quota and stable native identity deduplication. */
internal object RecommendationRanking {
    fun <T, K, S> select(
        candidates: List<T>,
        excluded: Set<K>,
        limit: Int,
        sourceQuota: Int,
        identity: (T) -> K,
        source: (T) -> S,
        score: (T) -> Float,
    ): List<T> {
        require(limit >= 0 && sourceQuota > 0)
        val ranked = candidates.sortedByDescending(score)
            .filterNot { identity(it) in excluded }
            .distinctBy(identity)
        val counts = HashMap<S, Int>()
        val chosen = ArrayList<T>()
        val deferred = ArrayList<T>()
        for (candidate in ranked) {
            if (chosen.size == limit) break
            val key = source(candidate)
            val count = counts[key] ?: 0
            if (count < sourceQuota) {
                chosen.add(candidate)
                counts[key] = count + 1
            } else {
                deferred.add(candidate)
            }
        }
        return (chosen + deferred.take(limit - chosen.size)).sortedByDescending(score)
    }

    /** Count each matched preference at most once; repeated near-synonyms cannot inflate weight. */
    fun relevance(preferenceCount: Int, matchedIndices: Collection<Int>, candidateTagCount: Int): Float {
        if (preferenceCount <= 0 || candidateTagCount <= 0) return 0f
        val count = minOf(preferenceCount, candidateTagCount)
        val maximum = (2.0 * preferenceCount + 1 - count) * count / 2
        val weight = matchedIndices.asSequence().filter { it in 0 until preferenceCount }
            .distinct().sorted().take(count).sumOf { (preferenceCount - it).toDouble() }
        val normalized = (weight / maximum).coerceIn(0.0, 1.0)
        return (normalized * normalized).toFloat()
    }
}
