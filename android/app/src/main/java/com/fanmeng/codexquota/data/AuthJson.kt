package com.fanmeng.codexquota.data

import android.util.Base64
import org.json.JSONObject

/**
 * auth.json 解析：结构与官方 Codex CLI 一致（tokens.id_token / access_token / refresh_token / account_id）。
 * 解析失败必须给明确原因，不做"能读就算过"的宽松兜底。
 */
object AuthJson {

    fun parse(text: String, nowSeconds: Long = System.currentTimeMillis() / 1000): Credential {
        val root = runCatching { JSONObject(text) }
            .getOrElse { throw IllegalArgumentException("不是合法 JSON：${it.message}") }

        val tokens = root.optJSONObject("tokens")
            ?: throw IllegalArgumentException("缺少 tokens 对象（不是 Codex auth.json）")

        val access = tokens.optString("access_token", "").ifBlank {
            throw IllegalArgumentException("tokens.access_token 为空")
        }
        val idToken = tokens.optString("id_token", "").ifBlank { null }
        val refresh = tokens.optString("refresh_token", "").ifBlank { null }
        val accountId = tokens.optString("account_id", "").ifBlank {
            idToken?.let { Jwt.chatgptAccountId(it) }
        }
        val plan = idToken?.let { Jwt.chatgptPlanType(it) }

        return Credential(
            source = CredentialStore.SOURCE_AUTH_JSON,
            accessToken = access,
            refreshToken = refresh,
            idToken = idToken,
            accountId = accountId,
            planType = plan,
            lastRefresh = nowSeconds
        )
    }
}

/** 只读 JWT 载荷，不做签名校验（签名校验由服务端负责）；用于取 account_id 与 plan_type 摘要。 */
object Jwt {

    fun payload(token: String): JSONObject? = runCatching {
        val parts = token.split(".")
        if (parts.size < 2) return null
        var b64 = parts[1].replace('-', '+').replace('_', '/')
        while (b64.length % 4 != 0) b64 += "="
        val bytes = Base64.decode(b64, Base64.DEFAULT)
        JSONObject(String(bytes, Charsets.UTF_8))
    }.getOrNull()

    fun chatgptAccountId(token: String): String? {
        val auth = payload(token)?.optJSONObject("https://api.openai.com/auth") ?: return null
        return auth.optString("chatgpt_account_id", "").ifBlank { null }
    }

    fun chatgptPlanType(token: String): String? {
        val auth = payload(token)?.optJSONObject("https://api.openai.com/auth") ?: return null
        return auth.optString("chatgpt_plan_type", "").ifBlank { null }
    }

    /** access_token 的 exp（Unix 秒），用于判断是否需要刷新。 */
    fun expiry(token: String): Long? {
        val exp = payload(token)?.optLong("exp", 0L) ?: 0L
        return if (exp > 0) exp else null
    }
}
