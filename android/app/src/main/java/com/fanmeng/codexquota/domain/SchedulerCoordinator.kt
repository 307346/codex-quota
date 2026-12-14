package com.fanmeng.codexquota.domain

import com.fanmeng.codexquota.data.Credential
import com.fanmeng.codexquota.data.CredentialRepository
import com.fanmeng.codexquota.data.QuotaRepository
import com.fanmeng.codexquota.data.RateSnapshot
import com.fanmeng.codexquota.data.ApiException
import com.fanmeng.codexquota.data.db.AppDatabase
import com.fanmeng.codexquota.data.db.ScheduleStateEntity
import com.fanmeng.codexquota.data.db.SettingsEntity
import com.fanmeng.codexquota.data.db.TriggerAttemptEntity
import com.fanmeng.codexquota.net.CodexApi
import com.fanmeng.codexquota.util.AppLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

internal fun SettingsEntity.toEngineConfig() = EngineConfig(
    enabled = enabled,
    timezoneId = timezoneId,
    startMinuteOfDay = SchedulerCoordinator.parseMinute(startLocalTime, 5 * 60),
    cutoffMinuteOfDay = SchedulerCoordinator.parseMinute(cutoffLocalTime, 22 * 60),
    bufferSeconds = bufferSeconds,
    weeklySafetyThreshold = weeklySafetyThreshold,
    missedExecutionPolicy = missedExecutionPolicy
)

/**
 * 调度协调器：把我读到的「设置 / 凭据 / 额度 / 历史 attempt」喂给纯状态机，
 * 再把决定落库、排闹钟、发通知。所有真实副作用都从这里出去，方便单点排查。
 */
class SchedulerCoordinator(
    private val db: AppDatabase,
    private val credentials: CredentialRepository,
    private val quota: QuotaRepository,
    private val scheduleSink: ScheduleSink,
    private val notifySink: NotifySink,
    private val now: () -> Long = { System.currentTimeMillis() / 1000 }
) {
    private val reconcileMutex = Mutex()
    @Volatile private var bootstrapped = false

    suspend fun reconcile(
        reason: String,
        allowTrigger: Boolean = true,
        force: Boolean = false,
        queryOnly: Boolean = false
    ): Decision =
        reconcileMutex.withLock {
            val nowSec = now()
            var settings = loadSettings()
            if (!bootstrapped) {
                val migrated = credentials.bootstrapFromStore(nowSec)
                if (migrated > 0 && settings.activeCredentialId == null) {
                    val first = db.credentialDao().getAll().firstOrNull()
                    if (first != null) {
                        db.settingsDao().setActiveCredential(first.id)
                        settings = loadSettings()
                    }
                }
                bootstrapped = true
            }
            val previous = db.scheduleStateDao().get()
            val retryCount = previous?.retryCount ?: 0
            val engine = ReconcileEngine(
                if (queryOnly) settings.toEngineConfig().copy(enabled = true) else settings.toEngineConfig()
            )

            // 1) 先做不需要网络的判断（未开始 / 已过截止 / 关闭 / 配置错误）
            //    queryOnly（前台自动查询）必须真的查一次，不能被 enabled=false 短路（需求 §1.6）
            if (!queryOnly) {
                val pre = engine.reconcile(nowSec, null, AttemptContext(retryCount = retryCount))
                if (pre.state in PRE_NETWORK_STATES) {
                    return@withLock finish(pre, nowSec, settings, retryCount, persist = !queryOnly)
                }
            }

            // 2) 凭据
            val records = db.credentialDao().getAll().filter { it.enabled }
            val active = records.firstOrNull { it.id == settings.activeCredentialId } ?: records.firstOrNull()
            if (active == null) {
                notifySink.notify("需要登录", "没有可用凭据，自动循环已暂停")
                return@withLock finish(
                    Decision(SchedulerState.PAUSED_AUTH_REQUIRED, NextActionKind.NONE, null, "没有可用凭据"),
                    nowSec, settings, 0, persist = !queryOnly
                )
            }

            val credential: Credential = try {
                credentials.ensureFresh(active, nowSec)
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                AppLog.w("刷新凭据时无法联网，保留现有凭据并重查")
                return@withLock finish(
                    engine.reconcile(nowSec, QuotaResult.Failed(true, "刷新凭据时无法联网"), AttemptContext(retryCount = retryCount)),
                    nowSec, settings, retryCount, persist = !queryOnly
                )
            } catch (e: Exception) {
                AppLog.e("凭据刷新失败: ${e.message}", e)
                credentials.markInvalid(active.id, nowSec)
                notifySink.notify("凭据失效", "请重新登录或重新导入 auth.json")
                return@withLock finish(
                    Decision(SchedulerState.PAUSED_AUTH_REQUIRED, NextActionKind.NONE, null, "凭据刷新失败：${e.message}"),
                    nowSec, settings, 0, persist = !queryOnly
                )
            }

            // 3) 查询额度（只查，不发消息）
            val snapshot: RateSnapshot = try {
                quota.fetchAndPersist(credential, nowSec)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val failure = if (e is ApiException && e.code == 401) {
                    QuotaResult.AuthRequired
                } else {
                    QuotaResult.Failed(retryable = true, reason = e.message ?: "额度查询失败")
                }
                AppLog.w("额度查询失败 reason=$reason: ${e.message}")
                return@withLock finish(
                    engine.reconcile(nowSec, failure, AttemptContext(retryCount = retryCount)),
                    nowSec, settings, retryCount, persist = !queryOnly
                )
            }

            // 4) 时钟偏差保护（需求 §9「系统时间不准」）
            if (!ClockGuard.isTrustworthy(snapshot.serverDate, nowSec)) {
                val skew = ClockGuard.skewSeconds(snapshot.serverDate, nowSec)
                AppLog.w("时钟偏差 ${skew}s 超过阈值，禁止自动发送")
                return@withLock finish(
                    Decision(
                        SchedulerState.RETRY_QUERY, NextActionKind.CHECK, nowSec + 300,
                        "本地时钟与服务端偏差 ${skew}s，先不发送"
                    ),
                    nowSec, settings, retryCount, persist = !queryOnly
                )
            }

            // 5) attempt 上下文
            val zone = engine.zone()
            val windowKey = windowKeyOf(credential.accountId, snapshot.primary?.resetsAt, nowSec, zone)
            val inFlight = db.attemptDao().latestInFlight()
            val settled = db.attemptDao().settledOrInFlightForWindow(windowKey)
            val lastAttempt = db.attemptDao().recent(1).firstOrNull()
            val context = AttemptContext(
                windowKey = windowKey,
                hasInFlight = inFlight != null && inFlight.serverWindowKey == windowKey,
                hasSuccessInWindow = settled?.result == RESULT_SUCCESS,
                retryCount = retryCount,
                lastAttemptAgeSeconds = lastAttempt?.let { nowSec - it.startedAt }
            )

            var decision = engine.reconcile(nowSec, QuotaResult.Ok(snapshot.toView()), context)

            // 6) 手动强制：仅在用户显式操作时越过截止判断，仍受"每窗口只发一次"约束
            if (force && decision.state == SchedulerState.SKIPPED_CUTOFF) {
                decision = Decision(
                    SchedulerState.READY_TO_TRIGGER, NextActionKind.ACTIVATE, nowSec,
                    "手动强制请求（用户显式确认，独立于自动规则）"
                )
            }

            // 7) 真正发一次最小请求
            if (decision.state == SchedulerState.READY_TO_TRIGGER && allowTrigger) {
                if (db.attemptDao().settledOrInFlightForWindow(windowKey) != null) {
                    decision = Decision(
                        SchedulerState.AWAITING_CONFIRMATION, NextActionKind.CHECK,
                        nowSec + ReconcileEngine.CONFIRMATION_DELAY,
                        "本窗口已有发送记录，只复查不重发"
                    )
                } else {
                    val source = if (reason == "manual" || force) "MANUAL" else "AUTO"
                    decision = trigger(credential, active.id, windowKey, decision, nowSec, settings, source)
                }
            }

            finish(decision, nowSec, settings, retryCount, persist = !queryOnly)
        }

    /** 仅查询额度：前台打开、点刷新、手动"查询"都走这里，绝不发模型消息。 */
    suspend fun refreshQuotaOnly(reason: String): Decision =
        reconcile(reason = reason, allowTrigger = false, queryOnly = true)

    /** 手动强制：用户二次确认后的独立入口。 */
    suspend fun forceTrigger(): Decision = reconcile(reason = "manual_force", allowTrigger = true, force = true)

    private suspend fun trigger(
        credential: Credential,
        credentialId: String,
        windowKey: String,
        decision: Decision,
        nowSec: Long,
        settings: SettingsEntity,
        source: String
    ): Decision {
        val attemptId = UUID.randomUUID().toString()
        val attempt = TriggerAttemptEntity(
            attemptId = attemptId,
            scheduledAt = decision.nextAt ?: nowSec,
            startedAt = nowSec,
            finishedAt = null,
            source = source,
            credentialId = credentialId,
            accountId = credential.accountId,
            serverWindowKey = windowKey,
            result = RESULT_IN_FLIGHT,
            exitStatus = null,
            confirmedResetAt = null,
            errorCode = null,
            retryable = true
        )
        db.attemptDao().insert(attempt)
        AppLog.i("attempt 落盘 id=$attemptId window=$windowKey")

        val model = resolveModel(settings, credential)
        val startedAt = now()
        val report = runCatching { CodexApi.minimalResponses(credential, model) }
        val finishedAt = now()

        report.fold(
            onSuccess = { body ->
                val httpLine = body.lineSequence().firstOrNull() ?: ""
                val ok = httpLine.contains(" 200")
                val confirmed = parseResetAtFromHeaders(body)
                db.attemptDao().finish(
                    attemptId,
                    if (ok) RESULT_SUCCESS else RESULT_HTTP_ERROR,
                    finishedAt,
                    httpLine,
                    confirmed,
                    if (ok) null else body.take(160),
                    retryable = !ok
                )
                AppLog.i("attempt 完成 id=$attemptId ${if (ok) "SUCCESS" else "HTTP_ERROR"} $httpLine")
                if (!ok) AppLog.e("attempt 失败报文: ${body.take(400)}")
                if (ok) {
                    notifySink.notify("已发送一次 Codex 请求", "窗口 $windowKey，等待服务端 resetsAt 更新")
                } else {
                    notifySink.notify("请求被拒绝", httpLine)
                }
            },
            onFailure = { error ->
                db.attemptDao().finish(
                    attemptId, RESULT_NETWORK_ERROR, finishedAt, null, null,
                    error.message?.take(160), retryable = true
                )
                AppLog.e("attempt 网络失败 id=$attemptId: ${error.message}", error)
                notifySink.notify("请求网络失败", "已记录 attempt，不会自动重发同一窗口")
            }
        )

        return Decision(
            SchedulerState.AWAITING_CONFIRMATION,
            NextActionKind.CHECK,
            (startedAt + ReconcileEngine.CONFIRMATION_DELAY).coerceAtLeast(nowSec + 30),
            "已发送一次请求，等下一次复查确认窗口是否更新"
        )
    }

    private suspend fun resolveModel(settings: SettingsEntity, credential: Credential): String {
        if (settings.modelSlug.isNotBlank()) return settings.modelSlug
        val picked = runCatching {
            CodexApi.pickCodexModel(CodexApi.listModels(credential))
        }.getOrNull()
        val model = picked ?: CodexApi.FALLBACK_MODELS.first()
        db.settingsDao().setModelSlug(model)
        AppLog.i("模型选定 $model")
        return model
    }

    private fun parseResetAtFromHeaders(report: String): Long? =
        report.lineSequence()
            .firstOrNull { it.startsWith("x-codex-primary-reset-at:") }
            ?.substringAfter(':')?.trim()?.toLongOrNull()

    private suspend fun finish(
        decision: Decision,
        nowSec: Long,
        settings: SettingsEntity,
        previousRetry: Int,
        persist: Boolean = true
    ): Decision {
        if (!persist) {
            AppLog.i("reconcile(queryOnly) ${decision.state}/${decision.action} reason=${decision.reason}")
            return decision
        }
        val savedSettings = db.settingsDao().get() ?: settings
        val dailyAt = savedSettings.toEngineConfig().nextDailyStartAfter(now())
        val followUpAt = decision.nextAt?.takeIf { dailyAt == null || it < dailyAt }
        val next = if (dailyAt != null && followUpAt == null && decision.nextAt != dailyAt) {
            decision.copy(nextAt = dailyAt, action = NextActionKind.CHECK)
        } else {
            decision
        }
        val retry = if (decision.state == SchedulerState.RETRY_QUERY) previousRetry + 1 else 0
        db.scheduleStateDao().upsert(
            ScheduleStateEntity(
                state = decision.state.name,
                nextCheckAt = next.nextAt ?: 0L,
                nextActionKind = next.action.name,
                reason = decision.reason,
                lastReconcileAt = nowSec,
                scheduleRevision = (db.scheduleStateDao().get()?.scheduleRevision ?: 0) + 1,
                retryCount = retry
            )
        )
        if (followUpAt != null && savedSettings.enabled) {
            scheduleSink.scheduleAt(followUpAt, decision.action)
        } else {
            scheduleSink.cancelFollowUp()
        }
        AppLog.i("reconcile ${next.state}/${next.action} next=${next.nextAt} reason=${next.reason}")
        return next
    }

    private suspend fun loadSettings(): SettingsEntity {
        db.settingsDao().get()?.let { return it }
        val fresh = SettingsEntity(updatedAt = now())
        db.settingsDao().upsert(fresh)
        return fresh
    }

    private fun windowKeyOf(accountId: String?, resetsAt: Long?, nowSec: Long, zone: ZoneId): String {
        val account = accountId ?: "unknown"
        return if (resetsAt != null && resetsAt > 0) {
            "$account:$resetsAt"
        } else {
            val day = Instant.ofEpochSecond(nowSec).atZone(zone).toLocalDate().toString()
            "$account:null:$day"
        }
    }

    private fun RateSnapshot.toView(): QuotaView = QuotaView(
        allowed = allowed,
        limitReached = limitReached,
        primaryUsedPercent = primary?.usedPercent ?: -1,
        primaryResetsAt = primary?.resetsAt?.takeIf { it > 0 },
        secondaryUsedPercent = secondary?.usedPercent ?: -1,
        secondaryResetsAt = secondary?.resetsAt?.takeIf { it > 0 },
        fetchedAt = fetchedAt,
        primaryWindowSeconds = primary?.windowSeconds ?: 0
    )

    companion object {
        const val RESULT_IN_FLIGHT = "IN_FLIGHT"
        const val RESULT_SUCCESS = "SUCCESS"
        const val RESULT_HTTP_ERROR = "HTTP_ERROR"
        const val RESULT_NETWORK_ERROR = "NETWORK_ERROR"

        private val PRE_NETWORK_STATES = setOf(
            SchedulerState.DISABLED,
            SchedulerState.WAITING_START,
            SchedulerState.SKIPPED_CUTOFF,
            SchedulerState.ERROR
        )

        fun parseMinute(hhmm: String, fallback: Int): Int {
            val parts = hhmm.trim().split(":")
            if (parts.size != 2) return fallback
            val h = parts[0].toIntOrNull() ?: return fallback
            val m = parts[1].toIntOrNull() ?: return fallback
            if (h !in 0..23 || m !in 0..59) return fallback
            return h * 60 + m
        }
    }
}
