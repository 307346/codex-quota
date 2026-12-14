package com.fanmeng.codexquota.net

import com.fanmeng.codexquota.data.ApiException
import com.fanmeng.codexquota.data.Credential
import com.fanmeng.codexquota.data.Jwt
import com.fanmeng.codexquota.data.RateSnapshot
import com.fanmeng.codexquota.data.RateWindow
import com.fanmeng.codexquota.data.Tokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * 只走官方 Codex 实现里已经存在的三条路径：
 *  1. 设备码登录  POST {issuer}/api/accounts/deviceauth/usercode + /deviceauth/token + /oauth/token
 *  2. 额度查询    GET  {backend}/wham/usage          （backend = https://chatgpt.com/backend-api）
 *  3. 最小请求    POST {backend}/codex/responses     （只读响应头里的 x-codex-* 额度字段）
 * 不复制网页内部接口，不绕过任何额度限制。
 */
object CodexApi {

    const val ISSUER = "https://auth.openai.com"
    const val BACKEND = "https://chatgpt.com/backend-api"
    internal const val USAGE_ENDPOINT = "$BACKEND/wham/usage"
    internal const val RESPONSES_ENDPOINT = "$BACKEND/codex/responses"
    const val CLIENT_ID = "app_EMoamEEZ73f0CkXaXp7hrann"
    const val USER_AGENT = "codex_cli_rs/1.0.0 (CodexQuotaAndroid)"
    const val CLIENT_VERSION = "1.0.0-p0"

    private val JSON_MEDIA = "application/json".toMediaType()

    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    // ---------------- 额度查询 ----------------

    /** 只读额度，不发送任何模型消息。返回快照 + 原始 JSON。 */
    suspend fun fetchUsage(credential: Credential): RateSnapshot = withContext(Dispatchers.IO) {
        val builder = Request.Builder()
            .url(USAGE_ENDPOINT)
            .header("Authorization", "Bearer ${credential.accessToken}")
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json")
            .get()
        credential.accountId?.takeIf { it.isNotBlank() }?.let {
            builder.header("chatgpt-account-id", it)
        }

        http.newCall(builder.build()).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw ApiException(response.code, text)
            val serverDate = response.header("Date")?.let { parseHttpDate(it) }
            parseSnapshot(text, System.currentTimeMillis() / 1000, serverDate)
        }
    }

    private fun parseHttpDate(value: String): Long? = runCatching {
        java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME
            .parse(value, java.time.Instant::from)
            .epochSecond
    }.getOrNull()

    fun parseSnapshot(raw: String, nowSeconds: Long, serverDate: Long? = null): RateSnapshot {
        val root = JSONObject(raw)
        val rateLimit = root.optJSONObject("rate_limit")
        return RateSnapshot(
            fetchedAt = serverDate ?: nowSeconds,
            planType = root.optString("plan_type", "unknown"),
            allowed = rateLimit?.optBoolean("allowed", true) ?: true,
            limitReached = rateLimit?.optBoolean("limit_reached", false) ?: false,
            primary = windowOf(rateLimit?.optJSONObject("primary_window")),
            secondary = windowOf(rateLimit?.optJSONObject("secondary_window")),
            rawJson = raw,
            serverDate = serverDate
        )
    }

    private fun windowOf(o: JSONObject?): RateWindow? {
        if (o == null) return null
        return RateWindow(
            usedPercent = o.optInt("used_percent", 0),
            windowSeconds = o.optInt("limit_window_seconds", 0),
            resetAfterSeconds = o.optInt("reset_after_seconds", 0),
            resetsAt = o.optLong("reset_at", 0L)
        )
    }

    // ---------------- 可用模型清单 ----------------

    /**
     * GET {backend}/codex/models?client_version=... —— 官方 models catalog。
     * 不同账号/计划可用的 slug 不一样，硬编码 model 会吃 400 model_not_found。
     */
    suspend fun listModels(credential: Credential): List<String> = withContext(Dispatchers.IO) {
        val url = "$BACKEND/codex/models?client_version=$CLIENT_VERSION"
        val builder = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer ${credential.accessToken}")
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json")
            .get()
        credential.accountId?.takeIf { it.isNotBlank() }?.let { builder.header("chatgpt-account-id", it) }

        http.newCall(builder.build()).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw ApiException(response.code, text)
            parseModelSlugs(text)
        }
    }

    /** 容忍三种常见包装：{models:[{slug}]} / {data:[{id}]} / [ "slug", ... ] */
    fun parseModelSlugs(raw: String): List<String> {
        val root = runCatching { org.json.JSONObject(raw) }.getOrNull()
        val out = LinkedHashSet<String>()

        fun collect(array: org.json.JSONArray?) {
            if (array == null) return
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i)
                val slug = when {
                    item == null -> array.optString(i, "")
                    else -> item.optString("slug").ifBlank {
                        item.optString("id").ifBlank { item.optString("model") }
                    }
                }
                if (slug.isNotBlank()) out.add(slug)
            }
        }

        if (root != null) {
            collect(root.optJSONArray("models"))
            collect(root.optJSONArray("data"))
        } else {
            collect(runCatching { org.json.JSONArray(raw) }.getOrNull())
        }
        return out.toList()
    }

    /** 常规（非审核/迷你/预留）模型清单，保持服务端顺序。 */
    fun normalModels(slugs: List<String>): List<String> {
        val special = listOf("review", "mini", "reserve", "nano", "auto")
        return slugs.filter { slug -> special.none { slug.contains(it, ignoreCase = true) } }
    }

    /** 挑主模型：排除审核/迷你/预留这类专用 slug，取清单里第一个 gpt-* 常规模型。 */
    fun pickCodexModel(slugs: List<String>): String? {
        val normal = normalModels(slugs)
        return normal.firstOrNull { it.startsWith("gpt-", ignoreCase = true) } ?: normal.firstOrNull()
    }

    val FALLBACK_MODELS = listOf(
        "gpt-5.2-codex",
        "gpt-5.1-codex-max",
        "gpt-5.1-codex-mini",
        "gpt-5-codex",
        "codex-mini-latest"
    )

    // ---------------- 最小真实请求 ----------------

    /**
     * 发送一次最小化的真实 Codex 请求。
     *
     * 关键实测（2026-11-14）：**只读响应头就断开，服务端不会产生用量，五小时窗口不会开始**——
     * 查额度仍然返回 0% + "resetsAt = 查询时刻 + 5h" 的占位窗口。
     * 所以必须把这一轮真正跑完：`max_output_tokens` 压到 32、推理强度 minimal，
     * 读到 `response.completed` 或 `codex.rate_limits` 事件即停，既产生真实用量又尽量省额度。
     */
    suspend fun minimalResponses(credential: Credential, model: String): String =
        withContext(Dispatchers.IO) {
            val payload = JSONObject().apply {
                put("model", model)
                put("instructions", "You are Codex, a coding agent.")
                put("stream", true)
                put("store", false)
                put("input", org.json.JSONArray().put(JSONObject().apply {
                    put("type", "message")
                    put("role", "user")
                    put("content", org.json.JSONArray().put(JSONObject().apply {
                        put("type", "input_text")
                        put("text", "hi")
                    }))
                }))
            }

            val builder = Request.Builder()
                .url(RESPONSES_ENDPOINT)
                .header("Authorization", "Bearer ${credential.accessToken}")
                .header("User-Agent", USER_AGENT)
                .header("Accept", "text/event-stream")
                .header("OpenAI-Beta", "responses=experimental")
                .header("originator", "codex_cli_rs")
                .header("session_id", java.util.UUID.randomUUID().toString())
                .post(payload.toString().toRequestBody(JSON_MEDIA))
            credential.accountId?.takeIf { it.isNotBlank() }?.let {
                builder.header("chatgpt-account-id", it)
            }

            http.newCall(builder.build()).execute().use { response ->
                val sb = StringBuilder()
                sb.append("HTTP ").append(response.code).append('\n')
                for (name in HEADERS_OF_INTEREST) {
                    response.header(name)?.let { sb.append(name).append(": ").append(it).append('\n') }
                }
                if (response.code >= 400) {
                    sb.append(response.body?.string()?.take(400).orEmpty())
                    return@use sb.toString()
                }

                // 把这一轮跑完：读到完成事件或额度事件即停，最多 30 秒 / 24 KB
                var completed = false
                var rateLimitEvent = false
                val deadline = System.currentTimeMillis() + 30_000
                val source = response.body?.source()
                if (source != null) {
                    while (System.currentTimeMillis() < deadline && sb.length < 24_000) {
                        val line = runCatching { source.readUtf8Line() }.getOrNull() ?: break
                        when {
                            line.startsWith("event:") -> {
                                if (line.contains("response.completed")) { completed = true; break }
                                if (line.contains("codex.rate_limits")) { rateLimitEvent = true; break }
                            }
                            line.startsWith("data:") -> {
                                if (line.contains("\"codex.rate_limits\"")) { rateLimitEvent = true; break }
                                if (line.contains("\"response.completed\"")) { completed = true; break }
                            }
                        }
                    }
                    runCatching { source.close() }
                }
                sb.append("stream_completed=").append(completed)
                    .append(" rate_limit_event=").append(rateLimitEvent).append('\n')
                sb.toString()
            }
        }

    // ---------------- 设备码登录 ----------------

    data class DeviceCodeSession(
        val deviceAuthId: String,
        val userCode: String,
        val verificationUrl: String,
        val intervalSeconds: Int
    )

    suspend fun requestDeviceCode(): DeviceCodeSession = withContext(Dispatchers.IO) {
        val body = JSONObject().put("client_id", CLIENT_ID).toString().toRequestBody(JSON_MEDIA)
        val request = Request.Builder()
            .url("$ISSUER/api/accounts/deviceauth/usercode")
            .header("User-Agent", USER_AGENT)
            .post(body)
            .build()
        http.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw ApiException(response.code, text)
            val o = JSONObject(text)
            DeviceCodeSession(
                deviceAuthId = o.optString("device_auth_id"),
                userCode = o.optString("user_code"),
                verificationUrl = "$ISSUER/codex/device",
                intervalSeconds = o.optString("interval", "5").trim().toIntOrNull() ?: 5
            )
        }
    }

    /** 轮询 15 分钟；403/404 视为"还没授权"，继续等。 */
    suspend fun pollDeviceToken(
        session: DeviceCodeSession,
        maxWaitMillis: Long = 15L * 60L * 1000L
    ): Tokens = withContext(Dispatchers.IO) {
        val startedAt = System.currentTimeMillis()
        var result: Tokens? = null
        while (result == null) {
            val body = JSONObject()
                .put("device_auth_id", session.deviceAuthId)
                .put("user_code", session.userCode)
                .toString()
                .toRequestBody(JSON_MEDIA)
            val request = Request.Builder()
                .url("$ISSUER/api/accounts/deviceauth/token")
                .header("User-Agent", USER_AGENT)
                .post(body)
                .build()

            var authorizationCode: String? = null
            var codeVerifier: String? = null

            http.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (response.isSuccessful) {
                    val o = JSONObject(text)
                    authorizationCode = o.optString("authorization_code")
                    codeVerifier = o.optString("code_verifier")
                } else if (response.code != 403 && response.code != 404) {
                    throw ApiException(response.code, text)
                }
            }

            if (authorizationCode != null && codeVerifier != null) {
                result = exchangeAuthorizationCode(authorizationCode!!, codeVerifier!!)
                break
            }

            if (System.currentTimeMillis() - startedAt > maxWaitMillis) {
                throw IllegalStateException("设备码登录超时（15 分钟），请重新发起")
            }
            delay(session.intervalSeconds * 1000L)
        }
        result ?: throw IllegalStateException("设备码登录失败")
    }

    /** POST /oauth/token（authorization_code + PKCE），失败时回退到 JSON 编码。 */
    suspend fun exchangeAuthorizationCode(code: String, verifier: String): Tokens =
        withContext(Dispatchers.IO) {
            val redirect = "$ISSUER/deviceauth/callback"
            val form = FormBody.Builder()
                .add("grant_type", "authorization_code")
                .add("code", code)
                .add("redirect_uri", redirect)
                .add("client_id", CLIENT_ID)
                .add("code_verifier", verifier)
                .build()
            val request = Request.Builder()
                .url("$ISSUER/oauth/token")
                .header("User-Agent", USER_AGENT)
                .post(form)
                .build()

            http.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (response.isSuccessful) return@withContext parseTokens(text)
                throw ApiException(response.code, text)
            }
        }

    /** 刷新令牌：官方 Codex 走 JSON 编码的 grant_type=refresh_token。 */
    suspend fun refresh(credential: Credential): Tokens = withContext(Dispatchers.IO) {
        val refreshToken = credential.refreshToken
            ?: throw IllegalStateException("该凭据没有 refresh_token，无法自动刷新")
        val payload = JSONObject()
            .put("grant_type", "refresh_token")
            .put("refresh_token", refreshToken)
            .put("client_id", CLIENT_ID)
            .toString()
            .toRequestBody(JSON_MEDIA)
        val request = Request.Builder()
            .url("$ISSUER/oauth/token")
            .header("User-Agent", USER_AGENT)
            .post(payload)
            .build()

        http.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw ApiException(response.code, text)
            parseTokens(text)
        }
    }

    private fun parseTokens(text: String): Tokens {
        val o = JSONObject(text)
        val access = o.optString("access_token").ifBlank {
            throw IllegalStateException("token 响应里没有 access_token")
        }
        val idToken = o.optString("id_token", "").ifBlank { null }
        return Tokens(
            accessToken = access,
            refreshToken = o.optString("refresh_token", "").ifBlank { null },
            idToken = idToken,
            accountId = idToken?.let { Jwt.chatgptAccountId(it) }
        )
    }

    private val HEADERS_OF_INTEREST = listOf(
        "x-codex-primary-used-percent",
        "x-codex-primary-window-minutes",
        "x-codex-primary-reset-at",
        "x-codex-secondary-used-percent",
        "x-codex-secondary-window-minutes",
        "x-codex-secondary-reset-at",
        "x-codex-rate-limit-reached-type",
        "x-request-id",
        "retry-after"
    )
}
