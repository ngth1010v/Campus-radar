package io.github.ngth1010v.campusradar.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Fts4
import androidx.room.Index
import androidx.room.PrimaryKey
import io.github.ngth1010v.campusradar.domain.Decision
import io.github.ngth1010v.campusradar.domain.FetchMode
import io.github.ngth1010v.campusradar.domain.ItemState
import io.github.ngth1010v.campusradar.domain.QueueReason
import io.github.ngth1010v.campusradar.domain.SourceKind
import io.github.ngth1010v.campusradar.domain.SourceStatus

// All times are epoch millis UTC; wall-clock meaning is always Asia/Ho_Chi_Minh (domain.VN_ZONE).

@Entity(tableName = "source", indices = [Index(value = ["canonical_url"], unique = true)])
data class SourceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val url: String,
    @ColumnInfo(name = "canonical_url") val canonicalUrl: String,
    val label: String,
    val kind: SourceKind,
    @ColumnInfo(name = "fetch_mode") val fetchMode: FetchMode = FetchMode.AUTO,
    @ColumnInfo(name = "feed_url") val feedUrl: String? = null,
    val paused: Boolean = false,
    @ColumnInfo(name = "interval_min") val intervalMin: Int = 60,
    /** false = "send everything to AI": skip the keyword pre-filter. */
    @ColumnInfo(name = "prefilter_enabled") val prefilterEnabled: Boolean = true,
    @ColumnInfo(name = "include_keywords") val includeKeywords: String,
    @ColumnInfo(name = "exclude_keywords") val excludeKeywords: String = "",
    /** Extra hosts whose links count as announcements, comma separated. */
    @ColumnInfo(name = "allowed_hosts") val allowedHosts: String = "",
    /** New-item alerts only, never sent to AI (e.g. the site's robots.txt asks AI crawlers to stay away). */
    @ColumnInfo(name = "local_only") val localOnly: Boolean = false,
    /** Plain-HTTP opt-in for school sites without HTTPS. */
    @ColumnInfo(name = "allow_http") val allowHttp: Boolean = false,
    val etag: String? = null,
    @ColumnInfo(name = "last_modified") val lastModified: String? = null,
    @ColumnInfo(name = "page_hash") val pageHash: String? = null,
    @ColumnInfo(name = "last_link_count") val lastLinkCount: Int = 0,
    @ColumnInfo(name = "last_text_len") val lastTextLen: Int = 0,
    @ColumnInfo(name = "last_checked_at") val lastCheckedAt: Long? = null,
    @ColumnInfo(name = "last_success_at") val lastSuccessAt: Long? = null,
    @ColumnInfo(name = "last_change_at") val lastChangeAt: Long? = null,
    @ColumnInfo(name = "last_new_item_at") val lastNewItemAt: Long? = null,
    val status: SourceStatus = SourceStatus.NEW,
    @ColumnInfo(name = "status_detail") val statusDetail: String? = null,
    @ColumnInfo(name = "consecutive_failures") val consecutiveFailures: Int = 0,
    @ColumnInfo(name = "next_allowed_at") val nextAllowedAt: Long = 0,
    @ColumnInfo(name = "created_at") val createdAt: Long,
)

@Entity(
    tableName = "seen_item",
    indices = [Index(value = ["source_id", "item_key"], unique = true)],
    foreignKeys = [ForeignKey(entity = SourceEntity::class, parentColumns = ["id"], childColumns = ["source_id"], onDelete = ForeignKey.CASCADE)],
)
data class SeenItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "source_id") val sourceId: Long,
    @ColumnInfo(name = "item_key") val itemKey: String,
    val url: String,
    val title: String? = null,
    @ColumnInfo(name = "published_at") val publishedAt: Long? = null,
    @ColumnInfo(name = "content_hash") val contentHash: String? = null,
    val state: ItemState,
    @ColumnInfo(name = "first_seen_at") val firstSeenAt: Long,
    @ColumnInfo(name = "last_seen_at") val lastSeenAt: Long,
    @ColumnInfo(name = "extract_attempts") val extractAttempts: Int = 0,
)

@Entity(
    tableName = "extraction_queue",
    foreignKeys = [ForeignKey(entity = SeenItemEntity::class, parentColumns = ["id"], childColumns = ["item_id"], onDelete = ForeignKey.CASCADE)],
)
data class ExtractionJobEntity(
    @PrimaryKey @ColumnInfo(name = "item_id") val itemId: Long,
    val reason: QueueReason,
    @ColumnInfo(name = "enqueued_at") val enqueuedAt: Long,
    @ColumnInfo(name = "next_attempt_at") val nextAttemptAt: Long,
    val attempts: Int = 0,
    @ColumnInfo(name = "last_error") val lastError: String? = null,
)

@Entity(
    tableName = "event",
    indices = [Index("item_id"), Index("source_id"), Index("decision")],
    foreignKeys = [
        ForeignKey(entity = SourceEntity::class, parentColumns = ["id"], childColumns = ["source_id"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = SeenItemEntity::class, parentColumns = ["id"], childColumns = ["item_id"], onDelete = ForeignKey.CASCADE),
    ],
)
data class EventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "item_id") val itemId: Long,
    @ColumnInfo(name = "source_id") val sourceId: Long,
    val ordinal: Int,
    val title: String,
    @ColumnInfo(name = "title_norm") val titleNorm: String,
    @ColumnInfo(name = "start_at") val startAt: Long?,
    @ColumnInfo(name = "end_at") val endAt: Long?,
    @ColumnInfo(name = "all_day") val allDay: Boolean,
    val location: String?,
    @ColumnInfo(name = "location_norm") val locationNorm: String,
    @ColumnInfo(name = "reg_deadline_at") val regDeadlineAt: Long?,
    @ColumnInfo(name = "reg_url") val regUrl: String?,
    @ColumnInfo(name = "source_url") val sourceUrl: String,
    /** Other pages announcing the same event (merged duplicates), newline separated. */
    @ColumnInfo(name = "extra_source_urls") val extraSourceUrls: String = "",
    val confidence: Double,
    @ColumnInfo(name = "needs_check") val needsCheck: Boolean,
    /** CheckReason names, comma separated. */
    @ColumnInfo(name = "check_reasons") val checkReasons: String,
    val decision: Decision = Decision.PENDING,
    @ColumnInfo(name = "snoozed_until") val snoozedUntil: Long? = null,
    @ColumnInfo(name = "fields_hash") val fieldsHash: String,
    @ColumnInfo(name = "cal_event_id") val calEventId: Long? = null,
    @ColumnInfo(name = "cal_id") val calId: Long? = null,
    @ColumnInfo(name = "cal_fields_hash") val calFieldsHash: String? = null,
    /** Added through the calendar app's own screen: we can't update or dedupe it. */
    @ColumnInfo(name = "cal_via_intent") val calViaIntent: Boolean = false,
    @ColumnInfo(name = "changed_unseen") val changedUnseen: Boolean = false,
    @ColumnInfo(name = "maybe_removed") val maybeRemoved: Boolean = false,
    /** Whether the "Are you attending?" notification went out (held back during quiet hours). */
    val notified: Boolean = false,
    /** Local-only / attachment-only cards: an announcement to look at, no dates of its own. */
    @ColumnInfo(name = "is_notice") val isNotice: Boolean = false,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
)

/** Full-text index for the "All" search; typing without diacritics matches because both columns are folded. */
@Fts4(contentEntity = EventEntity::class)
@Entity(tableName = "event_fts")
data class EventFts(
    @ColumnInfo(name = "title_norm") val titleNorm: String,
    @ColumnInfo(name = "location_norm") val locationNorm: String,
)

@Entity(
    tableName = "event_revision",
    indices = [Index("event_id")],
    foreignKeys = [ForeignKey(entity = EventEntity::class, parentColumns = ["id"], childColumns = ["event_id"], onDelete = ForeignKey.CASCADE)],
)
data class EventRevisionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "event_id") val eventId: Long,
    @ColumnInfo(name = "detected_at") val detectedAt: Long,
    /** JSON object: field → [old, new]. */
    val changes: String,
    val acknowledged: Boolean = false,
)

@Entity(tableName = "llm_usage", primaryKeys = ["day_key", "provider"])
data class LlmUsageEntity(
    @ColumnInfo(name = "day_key") val dayKey: String,
    val provider: String,
    val calls: Int = 0,
    @ColumnInfo(name = "input_tokens") val inputTokens: Long = 0,
    @ColumnInfo(name = "output_tokens") val outputTokens: Long = 0,
    @ColumnInfo(name = "rate_limited") val rateLimited: Int = 0,
    @ColumnInfo(name = "quota_exhausted_until") val quotaExhaustedUntil: Long? = null,
)

@Entity(tableName = "setting")
data class SettingEntity(@PrimaryKey val key: String, val value: String)
