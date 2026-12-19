package io.github.ngth1010v.campusradar.sync

import io.github.ngth1010v.campusradar.data.db.CampusRadarDatabase
import io.github.ngth1010v.campusradar.data.db.EventEntity
import io.github.ngth1010v.campusradar.data.db.EventRevisionEntity
import io.github.ngth1010v.campusradar.data.db.ExtractionJobEntity
import io.github.ngth1010v.campusradar.data.db.SeenItemEntity
import io.github.ngth1010v.campusradar.data.db.SourceEntity
import io.github.ngth1010v.campusradar.data.repo.SettingRepository
import io.github.ngth1010v.campusradar.domain.AnnouncementInput
import io.github.ngth1010v.campusradar.domain.CheckReason
import io.github.ngth1010v.campusradar.domain.Decision
import io.github.ngth1010v.campusradar.domain.EventFields
import io.github.ngth1010v.campusradar.domain.EventMatcher
import io.github.ngth1010v.campusradar.domain.FetchMode
import io.github.ngth1010v.campusradar.domain.ItemState
import io.github.ngth1010v.campusradar.domain.PreFilter
import io.github.ngth1010v.campusradar.domain.QueueReason
import io.github.ngth1010v.campusradar.domain.SourceKind
import io.github.ngth1010v.campusradar.domain.SourceStatus
import io.github.ngth1010v.campusradar.domain.TextNormalizer
import io.github.ngth1010v.campusradar.domain.VN_ZONE
import io.github.ngth1010v.campusradar.domain.ValidatedEvent
import io.github.ngth1010v.campusradar.domain.toEpochMs
import io.github.ngth1010v.campusradar.domain.toVnDate
import io.github.ngth1010v.campusradar.domain.toVnDateTime
import io.github.ngth1010v.campusradar.llm.ExtractOutcome
import io.github.ngth1010v.campusradar.llm.LlmBudget
import io.github.ngth1010v.campusradar.llm.LlmExtractor
import io.github.ngth1010v.campusradar.llm.LlmProvider
import io.github.ngth1010v.campusradar.llm.LlmResult
import io.github.ngth1010v.campusradar.source.ItemLoad
import io.github.ngth1010v.campusradar.source.PollResult
import io.github.ngth1010v.campusradar.source.SourceFactory
import io.github.ngth1010v.campusradar.source.SourceItem
import kotlinx.coroutines.delay
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.putJsonArray

/** Side effects the pipeline triggers: notifications and reminder scheduling. */
interface Alerts {
    suspend fun newEvents(events: List<EventEntity>)
    suspend fun eventChanged(event: EventEntity, changes: Map<String, Pair<String?, String?>>)
    suspend fun sourceProblem(source: SourceEntity)
}

sealed interface DrainResult {
    data object Done : DrainResult
    data object NoProvider : DrainResult
    /** Stopped by budget, quota, rate limit or a rejected key; [until] = when to try again, null = wait for the user. */
    data class Paused(val until: Long?) : DrainResult
}

/**
 * The whole background pipeline, minus scheduling: poll a source → diff items → pre-filter → queue →
 * re-fetch + extract → reconcile events. Pure DB + network; the workers only call it.
 */
class SyncEngine(
    private val db: CampusRadarDatabase,
    private val sources: SourceFactory,
    private val settings: SettingRepository,
    private val provider: suspend () -> LlmProvider?,
    private val budget: LlmBudget,
    private val alerts: Alerts,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val sourceDao = db.sourceDao()
    private val itemDao = db.itemDao()
    private val eventDao = db.eventDao()

    data class CheckSummary(val status: SourceStatus, val newItems: Int)

    // ---- polling ---------------------------------------------------------------------------

    suspend fun checkSource(s: SourceEntity): CheckSummary {
        val now = clock()
        return when (val r = sources.create(s).poll()) {
            is PollResult.Failed -> {
                val failures = s.consecutiveFailures + 1
                val gone = r.detail == "HTTP 404" || r.detail == "HTTP 410"
                val wait = when {
                    r.retryAfterMs != null -> maxOf(r.retryAfterMs, HOUR)
                    gone -> DAY
                    else -> (HOUR shl minOf(failures - 1, 5)).coerceAtMost(DAY)
                }
                val updated = s.copy(
                    status = r.status, statusDetail = r.detail, consecutiveFailures = failures,
                    lastCheckedAt = now, nextAllowedAt = now + wait,
                )
                sourceDao.update(updated)
                if (failures == 3) alerts.sourceProblem(updated)
                CheckSummary(r.status, 0)
            }
            PollResult.NotModified -> {
                sourceDao.update(ok(s, now))
                CheckSummary(SourceStatus.OK, 0)
            }
            is PollResult.Items -> processItems(s, r, now)
        }
    }

    private fun ok(s: SourceEntity, now: Long): SourceEntity {
        val quietLong = (s.lastChangeAt ?: s.createdAt) < now - 21 * DAY
        return s.copy(
            status = if (quietLong) SourceStatus.NO_CHANGE_LONG else SourceStatus.OK, statusDetail = null,
            consecutiveFailures = 0, lastCheckedAt = now, lastSuccessAt = now, nextAllowedAt = now + s.intervalMin * MINUTE,
        )
    }

    private suspend fun processItems(s: SourceEntity, r: PollResult.Items, now: Long): CheckSummary {
        val baseline = s.pageHash == null && itemDao.forSource(s.id).isEmpty()
        val changed = r.pageHash != s.pageHash
        var newCount = 0
        val filter = PreFilter(PreFilter.parseKeywords(s.includeKeywords), PreFilter.parseKeywords(s.excludeKeywords))

        if (changed) {
            r.items.forEachIndexed { index, item ->
                val existing = itemDao.get(s.id, item.key)
                if (existing == null) {
                    val firstRun = baseline && index >= BASELINE_EXTRACT
                    val entity = SeenItemEntity(
                        sourceId = s.id, itemKey = item.key, url = item.url, title = item.title,
                        publishedAt = item.publishedAt?.atStartOfDay(VN_ZONE)?.toInstant()?.toEpochMilli(),
                        contentHash = item.contentHash, state = if (firstRun) ItemState.BASELINE else ItemState.NEW,
                        firstSeenAt = now, lastSeenAt = now,
                    )
                    val id = itemDao.insert(entity)
                    if (!firstRun && id > 0) {
                        newCount++
                        admit(s, entity.copy(id = id), item, filter, QueueReason.NEW, now)
                    }
                } else {
                    val contentChanged = item.contentHash != null && existing.contentHash != null && item.contentHash != existing.contentHash
                    val updated = existing.copy(lastSeenAt = now, contentHash = item.contentHash ?: existing.contentHash, title = item.title ?: existing.title)
                    itemDao.update(updated)
                    if (contentChanged && existing.state in setOf(ItemState.EXTRACTED, ItemState.NO_EVENT, ItemState.BASELINE)) {
                        admit(s, updated, item, filter, QueueReason.CHANGED, now)
                    }
                }
            }
        }
        if (s.kind == SourceKind.LISTING) recheckActiveDetails(s, now)

        val suspect = (s.kind == SourceKind.LISTING && s.lastLinkCount >= 5 && r.linkCount == 0) ||
            (s.kind == SourceKind.PAGE && s.lastTextLen > 500 && r.textLength < s.lastTextLen / 5)
        val base = ok(s, now)
        sourceDao.update(
            base.copy(
                status = if (suspect) SourceStatus.PARSER_SUSPECT else base.status,
                fetchMode = if (r.usedWebView && s.fetchMode == FetchMode.AUTO) FetchMode.WEBVIEW else s.fetchMode,
                pageHash = r.pageHash, etag = r.etag, lastModified = r.lastModified,
                lastLinkCount = r.linkCount, lastTextLen = r.textLength,
                lastChangeAt = if (changed) now else s.lastChangeAt,
                lastNewItemAt = if (newCount > 0) now else s.lastNewItemAt,
            ),
        )
        return CheckSummary(if (suspect) SourceStatus.PARSER_SUSPECT else SourceStatus.OK, newCount)
    }

    /** Detail pages of listing items whose events are still ahead: the time or room may get edited. */
    private suspend fun recheckActiveDetails(s: SourceEntity, now: Long) {
        val itemIds = eventDao.active().filter { it.sourceId == s.id && (it.startAt ?: it.regDeadlineAt ?: 0) > now }
            .map { it.itemId }.distinct().take(MAX_DETAIL_RECHECKS)
        for (id in itemIds) {
            val item = itemDao.byId(id) ?: continue
            val load = sources.create(s).loadItem(item.url) as? ItemLoad.Ok ?: continue
            if (item.contentHash != null && load.hash != item.contentHash) {
                itemDao.update(item.copy(contentHash = load.hash, lastSeenAt = now))
                enqueue(item.id, QueueReason.CHANGED, now)
            } else if (item.contentHash == null) {
                itemDao.update(item.copy(contentHash = load.hash))
            }
        }
    }

    /** Pre-filter, then either queue for AI or (local-only sources) show a plain "new announcement" card. */
    private suspend fun admit(s: SourceEntity, item: SeenItemEntity, si: SourceItem, filter: PreFilter, reason: QueueReason, now: Long) {
        val title = si.title.orEmpty()
        if (reason == QueueReason.NEW && s.prefilterEnabled && !filter.matches(title)) {
            itemDao.update(item.copy(state = ItemState.FILTERED_OUT))
            return
        }
        if (s.localOnly) {
            if (reason == QueueReason.NEW) {
                val e = notice(s, item, title.ifEmpty { item.url }, CheckReason.LOCAL_ONLY, now)
                alerts.newEvents(listOf(e))
            }
            itemDao.update(item.copy(state = ItemState.EXTRACTED))
            return
        }
        itemDao.update(item.copy(state = ItemState.QUEUED))
        enqueue(item.id, reason, now)
    }

    suspend fun enqueue(itemId: Long, reason: QueueReason, now: Long = clock()) {
        itemDao.enqueue(ExtractionJobEntity(itemId, reason, now, now))
    }

    // ---- extraction ------------------------------------------------------------------------

    suspend fun drainQueue(maxJobs: Int = 25): DrainResult {
        val p = provider() ?: return DrainResult.NoProvider
        val extractor = LlmExtractor({ p }, budget)
        var rateLimitWaits = 0
        repeat(maxJobs) {
            val now = clock()
            val job = itemDao.readyJobs(now, 1).firstOrNull()
                ?: return itemDao.nextJobAt()?.let { DrainResult.Paused(it) } ?: DrainResult.Done
            budget.blockedUntil(p, manual = job.reason == QueueReason.MANUAL_TEST)?.let { return DrainResult.Paused(it) }

            val item = itemDao.byId(job.itemId) ?: run { itemDao.deleteJob(job.itemId); return@repeat }
            val source = sourceDao.get(item.sourceId) ?: run { itemDao.deleteJob(job.itemId); return@repeat }
            val load = sources.create(source).loadItem(item.url)
            if (load !is ItemLoad.Ok) {
                retryLater(job, item, now, "load")
                return@repeat
            }
            val c = load.content
            val today = now.toVnDate()
            val input = AnnouncementInput(
                url = item.url, title = c.title.ifEmpty { item.title.orEmpty() },
                publishedAt = c.publishedAt ?: item.publishedAt?.toVnDate(),
                links = c.links.map { it.url } + c.attachments.map { it.url }, text = c.text, fetchedOn = today,
            )
            // Details only in an attached PDF/image: v1 flags it instead of reading the file.
            if (c.text.length < ATTACHMENT_ONLY_TEXT && c.attachments.isNotEmpty()) {
                if (eventDao.forItem(item.id).isEmpty()) {
                    alerts.newEvents(listOf(notice(source, item, input.title, CheckReason.ATTACHMENT_ONLY, now, c.attachments.first().url)))
                }
                finish(job.itemId, item.copy(state = ItemState.EXTRACTED, contentHash = load.hash))
                return@repeat
            }
            when (val out = extractor.extract(input)) {
                is ExtractOutcome.Ok -> {
                    reconcile(source, item, out.events, now)
                    finish(job.itemId, item.copy(state = if (out.events.isEmpty()) ItemState.NO_EVENT else ItemState.EXTRACTED, contentHash = load.hash))
                }
                ExtractOutcome.Malformed -> {
                    if (job.attempts + 1 >= MAX_ATTEMPTS) {
                        alerts.newEvents(listOf(notice(source, item, input.title, CheckReason.UNREADABLE, now)))
                        finish(job.itemId, item.copy(state = ItemState.FAILED))
                    } else {
                        itemDao.updateJob(job.copy(attempts = job.attempts + 1, nextAttemptAt = now + DAY, lastError = "malformed"))
                    }
                }
                is ExtractOutcome.Stop -> when (val r = out.result) {
                    is LlmResult.RateLimited -> {
                        if (++rateLimitWaits > 3) return DrainResult.Paused(now + (r.retryAfterMs ?: MINUTE))
                        delay((r.retryAfterMs ?: MINUTE).coerceAtMost(2 * MINUTE))
                    }
                    is LlmResult.QuotaExhausted -> return DrainResult.Paused(r.resetAt ?: (now + 6 * HOUR))
                    LlmResult.AuthFailed -> {
                        settings.put(SettingRepository.Keys.KEY_REJECTED, true)
                        return DrainResult.Paused(null)
                    }
                    LlmResult.Unavailable -> return DrainResult.NoProvider
                    is LlmResult.Transient -> return DrainResult.Paused(now + 15 * MINUTE)
                    is LlmResult.BadRequest -> retryLater(job, item, now, r.detail)
                    is LlmResult.Ok -> Unit
                }
            }
        }
        return DrainResult.Paused(clock() + MINUTE)
    }

    private suspend fun retryLater(job: ExtractionJobEntity, item: SeenItemEntity, now: Long, error: String) {
        if (job.attempts + 1 >= MAX_ATTEMPTS) finish(job.itemId, item.copy(state = ItemState.FAILED))
        else itemDao.updateJob(job.copy(attempts = job.attempts + 1, nextAttemptAt = now + HOUR * (job.attempts + 1), lastError = error.take(80)))
    }

    private suspend fun finish(itemId: Long, item: SeenItemEntity) {
        itemDao.update(item.copy(extractAttempts = item.extractAttempts + 1))
        itemDao.deleteJob(itemId)
    }

    // ---- reconciliation --------------------------------------------------------------------

    private suspend fun reconcile(source: SourceEntity, item: SeenItemEntity, events: List<ValidatedEvent>, now: Long) {
        val existing = eventDao.forItem(item.id).filterNot { it.isNotice }
        val fresh = events.mapIndexed { i, v -> EventMatcher.Fresh(i, v.fields.title, EventMatcher.fieldsHash(v.fields)) }
        val known = existing.map { EventMatcher.Known(it.id, it.ordinal, it.title, it.fieldsHash) }
        val added = ArrayList<EventEntity>()
        for (o in EventMatcher.reconcile(known, fresh)) when (o) {
            is EventMatcher.Outcome.Added -> {
                val v = events[o.freshIndex]
                val dup = findDuplicate(v.fields, item.id)
                if (dup != null) {
                    val urls = (dup.extraSourceUrls.lines() + item.url).filter { it.isNotBlank() && it != dup.sourceUrl }.distinct()
                    eventDao.update(dup.copy(extraSourceUrls = urls.joinToString("\n"), updatedAt = now))
                } else {
                    val e = toEntity(v, o.freshIndex, source, item, now)
                    added += e.copy(id = eventDao.insert(e))
                }
            }
            is EventMatcher.Outcome.Changed -> {
                val old = existing.first { it.id == o.id }
                val v = events[o.freshIndex]
                val changes = EventMatcher.diff(fieldsOf(old), v.fields)
                val updated = toEntity(v, o.freshIndex, source, item, now).copy(
                    id = old.id, decision = old.decision, snoozedUntil = old.snoozedUntil, calEventId = old.calEventId,
                    calId = old.calId, calFieldsHash = old.calFieldsHash, calViaIntent = old.calViaIntent,
                    extraSourceUrls = old.extraSourceUrls, notified = old.notified, createdAt = old.createdAt,
                    changedUnseen = true, maybeRemoved = false,
                )
                eventDao.update(updated)
                eventDao.insertRevision(EventRevisionEntity(eventId = old.id, detectedAt = now, changes = changesJson(changes)))
                if (old.decision != Decision.DECLINED) alerts.eventChanged(updated, changes)
            }
            is EventMatcher.Outcome.Removed -> existing.first { it.id == o.id }.let { if (!it.maybeRemoved) eventDao.update(it.copy(maybeRemoved = true, updatedAt = now)) }
            is EventMatcher.Outcome.Unchanged -> Unit
        }
        if (added.isNotEmpty()) alerts.newEvents(added)
    }

    private suspend fun findDuplicate(f: EventFields, itemId: Long): EventEntity? {
        val day = f.start?.toLocalDate() ?: return null
        val from = day.atStartOfDay(VN_ZONE).toInstant().toEpochMilli()
        return eventDao.startingBetween(from, from + DAY - 1, itemId)
            .firstOrNull { EventMatcher.isDuplicate(day, f.title, it.startAt?.toVnDate(), it.title) }
    }

    private fun toEntity(v: ValidatedEvent, ordinal: Int, s: SourceEntity, item: SeenItemEntity, now: Long): EventEntity {
        val f = v.fields
        return EventEntity(
            itemId = item.id, sourceId = s.id, ordinal = ordinal, title = f.title, titleNorm = TextNormalizer.titleNorm(f.title),
            startAt = f.start?.toEpochMs(), endAt = f.end?.toEpochMs(), allDay = f.allDay, location = f.location,
            locationNorm = TextNormalizer.titleNorm(f.location.orEmpty()), regDeadlineAt = f.deadline?.toEpochMs(),
            regUrl = f.regUrl, sourceUrl = item.url, confidence = v.confidence, needsCheck = v.needsCheck,
            checkReasons = v.reasons.joinToString(",") { it.name }, fieldsHash = EventMatcher.fieldsHash(f),
            createdAt = now, updatedAt = now,
        )
    }

    private suspend fun notice(s: SourceEntity, item: SeenItemEntity, title: String, reason: CheckReason, now: Long, link: String? = null): EventEntity {
        val e = EventEntity(
            itemId = item.id, sourceId = s.id, ordinal = 99, title = title.take(200), titleNorm = TextNormalizer.titleNorm(title),
            startAt = null, endAt = null, allDay = false, location = null, locationNorm = "", regDeadlineAt = null,
            regUrl = link, sourceUrl = item.url, confidence = 0.0, needsCheck = true, checkReasons = reason.name,
            fieldsHash = "", isNotice = true, createdAt = now, updatedAt = now,
        )
        return e.copy(id = eventDao.insert(e))
    }

    /** Housekeeping: past events auto-removed 30 days after they end (privacy policy §3). */
    suspend fun cleanup() = eventDao.deleteEndedBefore(clock() - 30 * DAY)

    companion object {
        const val MINUTE = 60_000L
        const val HOUR = 60 * MINUTE
        const val DAY = 24 * HOUR
        const val BASELINE_EXTRACT = 3
        const val MAX_ATTEMPTS = 3
        const val MAX_DETAIL_RECHECKS = 3
        const val ATTACHMENT_ONLY_TEXT = 300

        fun fieldsOf(e: EventEntity) = EventFields(
            title = e.title, start = e.startAt?.toVnDateTime(), end = e.endAt?.toVnDateTime(), allDay = e.allDay,
            location = e.location, deadline = e.regDeadlineAt?.toVnDateTime(), regUrl = e.regUrl,
        )

        fun changesJson(changes: Map<String, Pair<String?, String?>>) = buildJsonObject {
            changes.forEach { (k, v) -> putJsonArray(k) { add(kotlinx.serialization.json.JsonPrimitive(v.first)); add(kotlinx.serialization.json.JsonPrimitive(v.second)) } }
        }.toString()
    }
}
