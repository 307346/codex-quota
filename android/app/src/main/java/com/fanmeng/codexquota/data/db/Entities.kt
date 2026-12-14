package com.fanmeng.codexquota.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 需求 §8 的五张表。所有时间字段都是 **Unix 秒**（服务端 resetsAt 也是秒）。
 * 任何 token 都不落这里——凭据只存一个指向 Keystore 密文的引用。
 */

@Entity(tableName = "settings")
data class SettingsEntity(
    @PrimaryKey val id: Int = 1,
    val enabled: Boolean = false,
    val startLocalTime: String = "05:00",
    val cutoffLocalTime: String = "22:00",
    val timezoneId: String = "Asia/Shanghai",
    val bufferSeconds: Int = 90,
    val activeCredentialId: String? = null,
    val weeklySafetyThreshold: Int = 95,
    /** SKIP = 错过就等明天；CATCH_UP = 仍在窗口内则补执行 */
    val missedExecutionPolicy: String = "CATCH_UP",
    /** 上次探测到的主模型 slug（来自 /codex/models），空表示还没探测 */
    val modelSlug: String = "",
    val updatedAt: Long = 0L
)

@Entity(
    tableName = "credential_record",
    indices = [Index(value = ["sourceType"], unique = true), Index(value = ["role"])]
)
data class CredentialRecordEntity(
    @PrimaryKey val id: String,
    /** auth_json | device_code */
    val sourceType: String,
    val enabled: Boolean = true,
    /** PRIMARY | STANDBY */
    val role: String = "STANDBY",
    /** 账户 ID 的 SHA-256 摘要，用于展示与同一性判断，不暴露原值 */
    val identityHash: String?,
    /** 仅在本地库保留，用于同账户判定；不是令牌 */
    val accountId: String?,
    /** SAVED_UNVERIFIED | ENABLED_VALID | NEEDS_REFRESH | INVALID | DISABLED */
    val state: String = "SAVED_UNVERIFIED",
    val verifiedAt: Long = 0L,
    val refreshedAt: Long = 0L,
    /** SecureStore 里的密文 key（cred_<sourceType>），DB 不含密文本身 */
    val encryptedBlobRef: String
)

@Entity(tableName = "rate_limit_snapshot", indices = [Index(value = ["fetchedAt"])])
data class RateLimitSnapshotEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val fetchedAt: Long,
    val accountId: String?,
    val planType: String,
    val primaryUsedPercent: Int,
    val primaryWindowMinutes: Int,
    val primaryResetsAt: Long,
    val secondaryUsedPercent: Int,
    val secondaryWindowMinutes: Int,
    val secondaryResetsAt: Long,
    val ordinaryAllowed: Boolean,
    val limitReached: Boolean,
    /** LIVE | CACHE | STALE | FAILED —— UI 必须照实显示，不许把缓存冒充实时 */
    val dataState: String,
    val rawSchemaVersion: Int = 1
)

@Entity(
    tableName = "trigger_attempt",
    indices = [
        Index(value = ["accountId", "serverWindowKey"], unique = false),
        Index(value = ["result"]),
        Index(value = ["startedAt"])
    ]
)
data class TriggerAttemptEntity(
    @PrimaryKey val attemptId: String,
    val scheduledAt: Long,
    val startedAt: Long,
    val finishedAt: Long?,
    /** AUTO | MANUAL */
    val source: String,
    val credentialId: String,
    val accountId: String?,
    /** `${accountId}:${窗口起始 resetsAt}` —— 去重键，不按自然日 */
    val serverWindowKey: String,
    /** IN_FLIGHT | SUCCESS | HTTP_ERROR | NETWORK_ERROR | SKIPPED | REJECTED */
    val result: String,
    val exitStatus: String?,
    val confirmedResetAt: Long?,
    val errorCode: String?,
    val retryable: Boolean = false
)

@Entity(tableName = "schedule_state")
data class ScheduleStateEntity(
    @PrimaryKey val id: Int = 1,
    /** 12 态枚举名，见 SchedulerState */
    val state: String = "DISABLED",
    val nextCheckAt: Long = 0L,
    /** ACTIVATE | CHECK | WAIT_TOMORROW | NONE */
    val nextActionKind: String = "NONE",
    val reason: String = "",
    val lastReconcileAt: Long = 0L,
    val scheduleRevision: Int = 0,
    /** RETRY_QUERY 连续次数，驱动 5/15/30 分钟退避 */
    val retryCount: Int = 0
)
