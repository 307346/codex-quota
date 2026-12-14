package com.fanmeng.codexquota.data

import android.content.Context
import org.json.JSONObject

/**
 * 凭据仓库：每条来源（auth_json / device_code）一条加密记录。
 * 明文令牌永不写入 SharedPreferences、日志或文件。
 */
class CredentialStore(context: Context) {

    private val prefs = context.getSharedPreferences("codex_quota_creds", Context.MODE_PRIVATE)

    fun save(credential: Credential) {
        val plain = JSONObject().apply {
            put("source", credential.source)
            put("access_token", credential.accessToken)
            put("refresh_token", credential.refreshToken ?: "")
            put("id_token", credential.idToken ?: "")
            put("account_id", credential.accountId ?: "")
            put("plan_type", credential.planType ?: "")
            put("last_refresh", credential.lastRefresh)
        }.toString()
        prefs.edit().putString(keyOf(credential.source), SecureStore.encrypt(plain)).apply()
    }

    fun load(source: String): Credential? {
        val blob = prefs.getString(keyOf(source), null) ?: return null
        val plain = SecureStore.decrypt(blob) ?: return null
        return runCatching {
            val o = JSONObject(plain)
            Credential(
                source = o.optString("source", source),
                accessToken = o.optString("access_token"),
                refreshToken = o.optString("refresh_token").ifBlank { null },
                idToken = o.optString("id_token").ifBlank { null },
                accountId = o.optString("account_id").ifBlank { null },
                planType = o.optString("plan_type").ifBlank { null },
                lastRefresh = o.optLong("last_refresh", 0L)
            )
        }.getOrNull()
    }

    fun loadAll(): List<Credential> =
        listOf(SOURCE_DEVICE_CODE, SOURCE_AUTH_JSON).mapNotNull { load(it) }

    fun active(): Credential? = loadAll().firstOrNull { it.isUsable }

    fun clear(source: String) {
        prefs.edit().remove(keyOf(source)).apply()
    }

    private fun keyOf(source: String) = "cred_$source"

    companion object {
        const val SOURCE_AUTH_JSON = "auth_json"
        const val SOURCE_DEVICE_CODE = "device_code"
    }
}
