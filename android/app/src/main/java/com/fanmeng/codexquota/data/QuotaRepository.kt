package com.fanmeng.codexquota.data

import com.fanmeng.codexquota.data.db.AppDatabase
import com.fanmeng.codexquota.data.db.RateLimitSnapshotEntity
import com.fanmeng.codexquota.net.CodexApi
import kotlinx.coroutines.flow.Flow

/**
 * 额度读写。查询与真实请求严格分离：这里只有查询。
 * dataState 必须照实落库（LIVE / CACHE / STALE / FAILED），UI 不许把缓存冒充实时。
 */
class QuotaRepository(private val db: AppDatabase) {

    suspend fun fetchAndPersist(credential: Credential, now: Long): RateSnapshot {
        val snapshot = CodexApi.fetchUsage(credential)
        db.snapshotDao().insert(snapshot.toEntity(credential.accountId, DATA_LIVE, now))
        return snapshot
    }

    suspend fun latest(): RateLimitSnapshotEntity? = db.snapshotDao().latest()

    fun observeLatest(): Flow<RateLimitSnapshotEntity?> = db.snapshotDao().observeLatest()

    fun observeRecent(limit: Int): Flow<List<RateLimitSnapshotEntity>> =
        db.snapshotDao().observeRecent(limit)

    suspend fun markStale(snapshotId: Long) = Unit

    private fun RateSnapshot.toEntity(accountId: String?, dataState: String, now: Long) = RateLimitSnapshotEntity(
        fetchedAt = this.fetchedAt,
        accountId = accountId,
        planType = planType,
        primaryUsedPercent = primary?.usedPercent ?: -1,
        primaryWindowMinutes = primary?.windowMinutes ?: 0,
        primaryResetsAt = primary?.resetsAt ?: 0L,
        secondaryUsedPercent = secondary?.usedPercent ?: -1,
        secondaryWindowMinutes = secondary?.windowMinutes ?: 0,
        secondaryResetsAt = secondary?.resetsAt ?: 0L,
        ordinaryAllowed = allowed,
        limitReached = limitReached,
        dataState = dataState
    )

    companion object {
        const val DATA_LIVE = "LIVE"
        const val DATA_CACHE = "CACHE"
        const val DATA_STALE = "STALE"
        const val DATA_FAILED = "FAILED"
    }
}
