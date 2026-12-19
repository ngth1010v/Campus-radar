package io.github.ngth1010v.campusradar.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface SourceDao {
    @Query("SELECT * FROM source ORDER BY created_at")
    fun observeAll(): Flow<List<SourceEntity>>

    @Query("SELECT * FROM source ORDER BY created_at")
    suspend fun all(): List<SourceEntity>

    @Query("SELECT * FROM source WHERE id = :id")
    suspend fun get(id: Long): SourceEntity?

    @Query("SELECT * FROM source WHERE id = :id")
    fun observe(id: Long): Flow<SourceEntity?>

    @Query("SELECT * FROM source WHERE canonical_url = :canonical")
    suspend fun byCanonical(canonical: String): SourceEntity?

    @Query("SELECT * FROM source WHERE paused = 0 AND next_allowed_at <= :now ORDER BY next_allowed_at")
    suspend fun due(now: Long): List<SourceEntity>

    @Insert
    suspend fun insert(s: SourceEntity): Long

    @Update
    suspend fun update(s: SourceEntity)

    @Query("DELETE FROM source WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface ItemDao {
    @Query("SELECT * FROM seen_item WHERE source_id = :sourceId AND item_key = :key")
    suspend fun get(sourceId: Long, key: String): SeenItemEntity?

    @Query("SELECT * FROM seen_item WHERE id = :id")
    suspend fun byId(id: Long): SeenItemEntity?

    @Query("SELECT * FROM seen_item WHERE source_id = :sourceId")
    suspend fun forSource(sourceId: Long): List<SeenItemEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(i: SeenItemEntity): Long

    @Update
    suspend fun update(i: SeenItemEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun enqueue(job: ExtractionJobEntity): Long

    @Update
    suspend fun updateJob(job: ExtractionJobEntity)

    @Query("DELETE FROM extraction_queue WHERE item_id = :itemId")
    suspend fun deleteJob(itemId: Long)

    /** Manual tests jump the queue; otherwise oldest first. */
    @Query("SELECT * FROM extraction_queue WHERE next_attempt_at <= :now ORDER BY CASE reason WHEN 'MANUAL_TEST' THEN 0 ELSE 1 END, enqueued_at LIMIT :limit")
    suspend fun readyJobs(now: Long, limit: Int): List<ExtractionJobEntity>

    @Query("SELECT MIN(next_attempt_at) FROM extraction_queue")
    suspend fun nextJobAt(): Long?

    @Query("SELECT COUNT(*) FROM extraction_queue")
    fun observeQueueSize(): Flow<Int>

    @Query("SELECT COUNT(*) FROM extraction_queue")
    suspend fun queueSize(): Int
}

@Dao
interface EventDao {
    @Query("SELECT * FROM event WHERE decision IN ('PENDING','SNOOZED') ORDER BY needs_check, COALESCE(start_at, reg_deadline_at, created_at)")
    fun observeWaiting(): Flow<List<EventEntity>>

    @Query("SELECT * FROM event WHERE decision = 'ACCEPTED' AND COALESCE(end_at, start_at, reg_deadline_at, :now) >= :now ORDER BY COALESCE(start_at, reg_deadline_at)")
    fun observeUpcoming(now: Long): Flow<List<EventEntity>>

    @Query("SELECT * FROM event ORDER BY created_at DESC LIMIT :limit")
    fun observeAll(limit: Int): Flow<List<EventEntity>>

    @Query("SELECT event.* FROM event JOIN event_fts ON event.id = event_fts.rowid WHERE event_fts MATCH :query ORDER BY event.created_at DESC LIMIT :limit")
    fun search(query: String, limit: Int): Flow<List<EventEntity>>

    /** Calendar screen: everything not declined whose span or deadline touches [from, to). */
    @Query(
        """SELECT * FROM event WHERE decision != 'DECLINED' AND is_notice = 0 AND (
            (start_at IS NOT NULL AND start_at < :to AND COALESCE(end_at, start_at) + 86400000 >= :from)
            OR (reg_deadline_at >= :from AND reg_deadline_at < :to))""",
    )
    fun observeBetween(from: Long, to: Long): Flow<List<EventEntity>>

    @Query("SELECT COUNT(*) FROM event WHERE decision IN ('PENDING','SNOOZED')")
    fun observeWaitingCount(): Flow<Int>

    @Query("SELECT * FROM event WHERE id = :id")
    suspend fun get(id: Long): EventEntity?

    @Query("SELECT * FROM event WHERE id = :id")
    fun observe(id: Long): Flow<EventEntity?>

    @Query("SELECT * FROM event WHERE item_id = :itemId ORDER BY ordinal")
    suspend fun forItem(itemId: Long): List<EventEntity>

    @Query("SELECT * FROM event WHERE start_at BETWEEN :from AND :to AND item_id != :exceptItem")
    suspend fun startingBetween(from: Long, to: Long, exceptItem: Long): List<EventEntity>

    @Query("SELECT * FROM event WHERE decision = 'PENDING' AND notified = 0")
    suspend fun unnotified(): List<EventEntity>

    @Query("SELECT * FROM event WHERE decision IN ('PENDING','ACCEPTED','SNOOZED')")
    suspend fun active(): List<EventEntity>

    @Query("SELECT * FROM event WHERE cal_event_id IS NOT NULL AND cal_via_intent = 0")
    suspend fun inCalendar(): List<EventEntity>

    @Query("DELETE FROM event WHERE COALESCE(end_at, start_at, reg_deadline_at, created_at) < :cutoff")
    suspend fun deleteEndedBefore(cutoff: Long): Int

    @Insert
    suspend fun insert(e: EventEntity): Long

    @Update
    suspend fun update(e: EventEntity)

    @Insert
    suspend fun insertRevision(r: EventRevisionEntity): Long

    @Query("SELECT * FROM event_revision WHERE event_id = :eventId ORDER BY detected_at DESC")
    fun observeRevisions(eventId: Long): Flow<List<EventRevisionEntity>>

    @Query("UPDATE event_revision SET acknowledged = 1 WHERE event_id = :eventId")
    suspend fun acknowledgeRevisions(eventId: Long)
}

@Dao
interface UsageDao {
    @Query("SELECT * FROM llm_usage WHERE day_key = :day AND provider = :provider")
    suspend fun get(day: String, provider: String): LlmUsageEntity?

    @Query("SELECT * FROM llm_usage WHERE day_key = :day AND provider = :provider")
    fun observe(day: String, provider: String): Flow<LlmUsageEntity?>

    @Upsert
    suspend fun upsert(u: LlmUsageEntity)
}

@Dao
interface SettingDao {
    @Query("SELECT value FROM setting WHERE `key` = :key")
    suspend fun get(key: String): String?

    @Query("SELECT value FROM setting WHERE `key` = :key")
    fun observe(key: String): Flow<String?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(s: SettingEntity)

    @Query("DELETE FROM setting WHERE `key` = :key")
    suspend fun remove(key: String)
}
