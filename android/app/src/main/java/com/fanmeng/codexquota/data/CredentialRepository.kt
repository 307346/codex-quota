package com.fanmeng.codexquota.data

import com.fanmeng.codexquota.data.db.CredentialDao
import com.fanmeng.codexquota.data.db.CredentialRecordEntity
import com.fanmeng.codexquota.net.CodexApi
import com.fanmeng.codexquota.util.AppLog
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.security.MessageDigest

/**
 * 凭据仓库：DB 只存记录与密文引用，明文令牌留在 SecureStore。
 *
 * 需求 §4.C 的两条硬约束都在这里落地：
 *  1. 刷新串行化（单飞锁 + 锁内二次检查），避免主备两份 refresh token 并发轮换失效；
 *  2. 只有同账户才允许自动切换（FailoverPolicy）。
 */
class CredentialRepository(
    private val store: CredentialStore,
    private val dao: CredentialDao
) {
    private val refreshMutex = Mutex()

    fun load(record: CredentialRecordEntity): Credential? = store.load(record.sourceType)

    suspend fun all(): List<CredentialRecordEntity> = dao.getAll()

    /**
     * P0 → P1 迁移：P0 版本只把凭据放在 SecureStore，没有 DB 记录。
     * 这里把已有密文回填成记录，避免升级后"凭据看不见"。
     */
    suspend fun bootstrapFromStore(now: Long): Int {
        if (dao.getAll().isNotEmpty()) return 0
        var migrated = 0
        for (source in listOf(CredentialStore.SOURCE_DEVICE_CODE, CredentialStore.SOURCE_AUTH_JSON)) {
            val credential = store.load(source) ?: continue
            saveCredential(credential, now)
            migrated++
        }
        if (migrated > 0) AppLog.i("从 SecureStore 回填 $migrated 条凭据记录")
        return migrated
    }

    suspend fun saveCredential(credential: Credential, now: Long): CredentialRecordEntity {
        val existing = dao.bySource(credential.source)
        val isFirst = dao.getAll().isEmpty()
        val role = existing?.role ?: if (isFirst) ROLE_PRIMARY else ROLE_STANDBY
        val record = CredentialRecordEntity(
            id = existing?.id ?: credential.source,
            sourceType = credential.source,
            enabled = true,
            role = role,
            identityHash = credential.accountId?.let { sha256(it) },
            accountId = credential.accountId,
            state = STATE_VALID,
            verifiedAt = now,
            refreshedAt = credential.lastRefresh,
            encryptedBlobRef = "cred_${credential.source}"
        )
        store.save(credential)
        dao.upsert(record)
        AppLog.i("credential 保存 source=${credential.source} role=$role account=${credential.accountDigest}")
        return record
    }

    suspend fun setPrimary(recordId: String) {
        dao.demoteAll()
        dao.setRole(recordId, ROLE_PRIMARY)
    }

    suspend fun markInvalid(recordId: String, now: Long) {
        dao.updateState(recordId, STATE_INVALID, now)
    }

    /**
     * 需要时刷新，并且同一时刻只允许一次刷新。
     * 锁内再读一次磁盘上的最新凭据：如果别的协程已经刷过，直接用新的，避免二次轮换。
     */
    suspend fun ensureFresh(record: CredentialRecordEntity, now: Long): Credential {
        val current = load(record) ?: throw IllegalStateException("凭据密文缺失，请重新导入")
        if (!needsRefresh(current, now)) return current

        return refreshMutex.withLock {
            val freshest = load(record) ?: throw IllegalStateException("凭据密文缺失，请重新导入")
            if (!needsRefresh(freshest, now)) return@withLock freshest

            val tokens = CodexApi.refresh(freshest)
            val updated = freshest.copy(
                accessToken = tokens.accessToken,
                refreshToken = tokens.refreshToken ?: freshest.refreshToken,
                idToken = tokens.idToken ?: freshest.idToken,
                accountId = tokens.accountId ?: freshest.accountId,
                lastRefresh = now
            )
            store.save(updated)
            dao.markRefreshed(record.id, now)
            AppLog.i("credential 刷新成功 source=${record.sourceType}")
            updated
        }
    }

    private fun needsRefresh(credential: Credential, now: Long): Boolean {
        val exp = credential.accessToken.let { Jwt.expiry(it) } ?: return false
        return exp - now <= EXPIRY_MARGIN
    }

    private fun sha256(value: String): String =
        MessageDigest.getInstance("SHA-256").digest(value.toByteArray())
            .joinToString("") { "%02x".format(it) }
            .take(32)

    companion object {
        const val ROLE_PRIMARY = "PRIMARY"
        const val ROLE_STANDBY = "STANDBY"
        const val STATE_VALID = "ENABLED_VALID"
        const val STATE_INVALID = "INVALID"
        const val STATE_UNVERIFIED = "SAVED_UNVERIFIED"

        /** 提前 5 分钟刷新，避免请求途中过期。 */
        const val EXPIRY_MARGIN = 300L
    }
}
