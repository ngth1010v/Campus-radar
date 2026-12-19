package io.github.ngth1010v.campusradar.data.repo

import io.github.ngth1010v.campusradar.data.db.ItemDao
import io.github.ngth1010v.campusradar.data.db.SourceDao
import io.github.ngth1010v.campusradar.data.db.SourceEntity
import io.github.ngth1010v.campusradar.domain.PreFilter
import io.github.ngth1010v.campusradar.domain.QueueReason
import io.github.ngth1010v.campusradar.domain.SourceKind
import io.github.ngth1010v.campusradar.domain.UrlCanonicalizer
import io.github.ngth1010v.campusradar.source.ProbeOutcome
import io.github.ngth1010v.campusradar.source.ProbeResult
import io.github.ngth1010v.campusradar.source.SourceProber
import io.github.ngth1010v.campusradar.sync.SyncScheduler
import kotlinx.coroutines.flow.Flow

class SourceRepository(
    private val dao: SourceDao,
    private val items: ItemDao,
    private val prober: SourceProber,
    private val scheduler: SyncScheduler,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    fun observeAll(): Flow<List<SourceEntity>> = dao.observeAll()
    fun observe(id: Long): Flow<SourceEntity?> = dao.observe(id)
    fun observeQueueSize(): Flow<Int> = items.observeQueueSize()

    suspend fun probe(url: String): ProbeOutcome = prober.probe(url)

    suspend fun exists(url: String): Boolean = UrlCanonicalizer.canonicalize(url)?.let { dao.byCanonical(it) } != null

    /** Saves the source and checks it right away. First check = baseline: only the newest 3 items reach the AI. */
    suspend fun add(p: ProbeResult, label: String, kind: SourceKind, useFeed: Boolean, localOnly: Boolean): Long {
        val url = if (useFeed && p.feedUrl != null) p.feedUrl else p.url
        val canonical = UrlCanonicalizer.canonicalize(url) ?: url
        dao.byCanonical(canonical)?.let { return it.id }
        val id = dao.insert(
            SourceEntity(
                url = url, canonicalUrl = canonical, label = label.ifBlank { p.title }.take(80),
                kind = if (useFeed && p.feedUrl != null) SourceKind.FEED else kind,
                fetchMode = p.fetchMode, feedUrl = if (useFeed) p.feedUrl else null,
                includeKeywords = PreFilter.DEFAULT_INCLUDE.joinToString(", "),
                localOnly = localOnly, allowHttp = p.allowHttp, createdAt = clock(),
            ),
        )
        scheduler.ensurePeriodic()
        scheduler.syncNow(id)
        return id
    }

    suspend fun update(s: SourceEntity) = dao.update(s)

    suspend fun setPaused(s: SourceEntity, paused: Boolean) = dao.update(s.copy(paused = paused, nextAllowedAt = 0))

    suspend fun remove(id: Long) = dao.delete(id)

    suspend fun checkNow(s: SourceEntity) {
        dao.update(s.copy(nextAllowedAt = 0))
        scheduler.syncNow(s.id)
    }

    /** "Try AI on the newest item": one manual extraction that skips the daily budget. */
    suspend fun tryAiOnNewest(sourceId: Long): Boolean {
        val newest = items.forSource(sourceId).minByOrNull { it.id } ?: return false
        items.deleteJob(newest.id)
        items.enqueue(io.github.ngth1010v.campusradar.data.db.ExtractionJobEntity(newest.id, QueueReason.MANUAL_TEST, clock(), clock()))
        scheduler.extractNow()
        return true
    }
}
