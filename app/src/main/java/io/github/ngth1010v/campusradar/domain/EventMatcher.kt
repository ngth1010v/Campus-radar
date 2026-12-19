package io.github.ngth1010v.campusradar.domain

import java.time.LocalDate

/** Dedup and change detection between extractions. Pure functions, no storage. */
object EventMatcher {
    const val SAME_ITEM_SIMILARITY = 0.6
    const val CROSS_SOURCE_SIMILARITY = 0.8

    data class Known(val id: Long, val ordinal: Int, val title: String, val fieldsHash: String)
    data class Fresh(val ordinal: Int, val title: String, val fieldsHash: String)

    sealed interface Outcome {
        data class Unchanged(val freshIndex: Int, val id: Long) : Outcome
        data class Changed(val freshIndex: Int, val id: Long) : Outcome
        data class Added(val freshIndex: Int) : Outcome
        data class Removed(val id: Long) : Outcome
    }

    fun similarity(a: String, b: String): Double {
        val ta = TextNormalizer.titleNorm(a).split(' ').filter { it.isNotEmpty() }.toSet()
        val tb = TextNormalizer.titleNorm(b).split(' ').filter { it.isNotEmpty() }.toSet()
        if (ta.isEmpty() && tb.isEmpty()) return 1.0
        return ta.intersect(tb).size.toDouble() / ta.union(tb).size
    }

    /** Re-extraction of the same announcement: pair new events with old ones by title, ordinal as tiebreak. */
    fun reconcile(old: List<Known>, fresh: List<Fresh>): List<Outcome> {
        val free = old.toMutableList()
        val out = ArrayList<Outcome>()
        fresh.forEachIndexed { i, f ->
            val best = free
                .map { it to similarity(it.title, f.title) + if (it.ordinal == f.ordinal) 0.001 else 0.0 }
                .filter { it.second >= SAME_ITEM_SIMILARITY }
                .maxByOrNull { it.second }?.first
                // A single event on both sides is the same event even if its title was reworded.
                ?: free.singleOrNull()?.takeIf { old.size == 1 && fresh.size == 1 }
            if (best == null) out += Outcome.Added(i)
            else {
                free -= best
                out += if (best.fieldsHash == f.fieldsHash) Outcome.Unchanged(i, best.id) else Outcome.Changed(i, best.id)
            }
        }
        free.forEach { out += Outcome.Removed(it.id) }
        return out
    }

    /** The same event announced by two sources or two posts. */
    fun isDuplicate(aDate: LocalDate?, aTitle: String, bDate: LocalDate?, bTitle: String): Boolean =
        aDate != null && aDate == bDate && similarity(aTitle, bTitle) >= CROSS_SOURCE_SIMILARITY

    fun fieldsHash(f: EventFields): String = ContentHasher.sha256(
        listOf(TextNormalizer.titleNorm(f.title), f.start, f.end, f.allDay, f.location?.let(TextNormalizer::titleNorm), f.deadline, f.regUrl)
            .joinToString("|"),
    )

    /** field → (old, new) for the revision history and the change notification. */
    fun diff(old: EventFields, new: EventFields): Map<String, Pair<String?, String?>> = buildMap {
        fun put(k: String, a: Any?, b: Any?) { if (a?.toString() != b?.toString()) put(k, a?.toString() to b?.toString()) }
        put("title", old.title, new.title)
        put("start", old.start, new.start)
        put("end", old.end, new.end)
        put("location", old.location, new.location)
        put("deadline", old.deadline, new.deadline)
        put("regUrl", old.regUrl, new.regUrl)
    }
}
