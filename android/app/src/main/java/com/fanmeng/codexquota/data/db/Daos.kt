package com.fanmeng.codexquota.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface SettingsDao {
    @Query("SELECT * FROM settings WHERE id = 1")
    fun observe(): Flow<SettingsEntity?>

    @Query("SELECT * FROM settings WHERE id = 1")
    suspend fun get(): SettingsEntity?

    @Upsert
    suspend fun upsert(settings: SettingsEntity)

    @Query("UPDATE settings SET activeCredentialId = :credentialId WHERE id = 1")
    suspend fun setActiveCredential(credentialId: String?)

    @Query("UPDATE settings SET modelSlug = :modelSlug WHERE id = 1")
    suspend fun setModelSlug(modelSlug: String)
}

@Dao
interface CredentialDao {
    @Query("SELECT * FROM credential_record ORDER BY CASE role WHEN 'PRIMARY' THEN 0 ELSE 1 END, sourceType")
    fun observeAll(): Flow<List<CredentialRecordEntity>>

    @Query("SELECT * FROM credential_record ORDER BY CASE role WHEN 'PRIMARY' THEN 0 ELSE 1 END, sourceType")
    suspend fun getAll(): List<CredentialRecordEntity>

    @Query("SELECT * FROM credential_record WHERE id = :id")
    suspend fun get(id: String): CredentialRecordEntity?

    @Query("SELECT * FROM credential_record WHERE sourceType = :sourceType LIMIT 1")
    suspend fun bySource(sourceType: String): CredentialRecordEntity?

    @Upsert
    suspend fun upsert(record: CredentialRecordEntity)

    @Query("UPDATE credential_record SET state = :state, verifiedAt = :verifiedAt WHERE id = :id")
    suspend fun updateState(id: String, state: String, verifiedAt: Long)

    @Query("UPDATE credential_record SET refreshedAt = :refreshedAt, state = 'ENABLED_VALID' WHERE id = :id")
    suspend fun markRefreshed(id: String, refreshedAt: Long)

    @Query("UPDATE credential_record SET role = 'STANDBY'")
    suspend fun demoteAll()

    @Query("UPDATE credential_record SET role = :role WHERE id = :id")
    suspend fun setRole(id: String, role: String)

    @Query("DELETE FROM credential_record WHERE id = :id")
    suspend fun delete(id: String)
}

@Dao
interface SnapshotDao {
    @Query("SELECT * FROM rate_limit_snapshot ORDER BY fetchedAt DESC LIMIT 1")
    fun observeLatest(): Flow<RateLimitSnapshotEntity?>

    @Query("SELECT * FROM rate_limit_snapshot ORDER BY fetchedAt DESC LIMIT 1")
    suspend fun latest(): RateLimitSnapshotEntity?

    @Query("SELECT * FROM rate_limit_snapshot ORDER BY fetchedAt DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<RateLimitSnapshotEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(snapshot: RateLimitSnapshotEntity): Long

    @Query("SELECT COUNT(*) FROM rate_limit_snapshot WHERE fetchedAt >= :since")
    suspend fun countSince(since: Long): Int
}

@Dao
interface AttemptDao {
    @Query("SELECT * FROM trigger_attempt ORDER BY startedAt DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<TriggerAttemptEntity>>

    @Query("SELECT * FROM trigger_attempt ORDER BY startedAt DESC LIMIT :limit")
    suspend fun recent(limit: Int): List<TriggerAttemptEntity>

    @Query("SELECT * FROM trigger_attempt WHERE startedAt >= :since ORDER BY startedAt DESC")
    suspend fun since(since: Long): List<TriggerAttemptEntity>

    @Query("SELECT * FROM trigger_attempt WHERE serverWindowKey = :windowKey AND result IN ('IN_FLIGHT','SUCCESS','HTTP_ERROR') ORDER BY startedAt DESC LIMIT 1")
    suspend fun settledOrInFlightForWindow(windowKey: String): TriggerAttemptEntity?

    @Query("SELECT * FROM trigger_attempt WHERE serverWindowKey = :windowKey ORDER BY startedAt DESC LIMIT 1")
    suspend fun anyForWindow(windowKey: String): TriggerAttemptEntity?

    @Query("SELECT * FROM trigger_attempt WHERE result = 'IN_FLIGHT' ORDER BY startedAt DESC LIMIT 1")
    suspend fun latestInFlight(): TriggerAttemptEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(attempt: TriggerAttemptEntity)

    @Query(
        "UPDATE trigger_attempt SET result = :result, finishedAt = :finishedAt, exitStatus = :exitStatus, " +
            "confirmedResetAt = :confirmedResetAt, errorCode = :errorCode, retryable = :retryable " +
            "WHERE attemptId = :attemptId"
    )
    suspend fun finish(
        attemptId: String,
        result: String,
        finishedAt: Long,
        exitStatus: String?,
        confirmedResetAt: Long?,
        errorCode: String?,
        retryable: Boolean
    )

    /** 崩溃恢复：上次进程死在 IN_FLIGHT，不能当成没发过。 */
    @Query("UPDATE trigger_attempt SET result = 'NETWORK_ERROR', finishedAt = :now, errorCode = 'PROCESS_DIED', retryable = false WHERE result = 'IN_FLIGHT'")
    suspend fun closeOrphanInFlight(now: Long)
}

@Dao
interface ScheduleStateDao {
    @Query("SELECT * FROM schedule_state WHERE id = 1")
    fun observe(): Flow<ScheduleStateEntity?>

    @Query("SELECT * FROM schedule_state WHERE id = 1")
    suspend fun get(): ScheduleStateEntity?

    @Upsert
    suspend fun upsert(state: ScheduleStateEntity)
}
