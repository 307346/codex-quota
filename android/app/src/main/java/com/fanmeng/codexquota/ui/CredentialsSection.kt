package com.fanmeng.codexquota.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.fanmeng.codexquota.ServiceLocator
import com.fanmeng.codexquota.data.AuthJson
import com.fanmeng.codexquota.data.Credential
import com.fanmeng.codexquota.data.CredentialStore
import com.fanmeng.codexquota.net.CodexApi
import com.fanmeng.codexquota.work.ReconcileWorker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun CredentialsSection(activeCredentialId: String?) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val db = remember(context) { ServiceLocator.database(context) }
    val repository = remember(context) { ServiceLocator.credentialRepository(context) }
    val records by db.credentialDao().observeAll().collectAsState(emptyList())
    val scope = rememberCoroutineScope()
    var session by remember { mutableStateOf<CodexApi.DeviceCodeSession?>(null) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }

    suspend fun saveCredential(credential: Credential) {
        val record = repository.saveCredential(credential, System.currentTimeMillis() / 1000)
        if (db.settingsDao().get()?.activeCredentialId == null) {
            db.settingsDao().setActiveCredential(record.id)
        }
    }

    fun perform(errorText: String, action: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                message = errorText
            } finally {
                busy = false
            }
        }
    }

    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        perform("导入失败，请检查 auth.json 后重试") {
            val text = withContext(Dispatchers.IO) {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                    ?: error("无法读取所选文件")
            }
            saveCredential(AuthJson.parse(text))
            message = "auth.json 已导入"
        }
    }

    Column {
        GroupedRows {
            CardHeading("登录凭据", Icons.Outlined.Lock)
            if (records.isEmpty()) DetailRow("尚未配置凭据")
            records.forEachIndexed { index, record ->
                if (index > 0) RowDivider()
                val active = record.id == activeCredentialId
                val isDeviceCode = record.sourceType == CredentialStore.SOURCE_DEVICE_CODE
                val name = if (isDeviceCode) "设备码凭据" else "auth.json 凭据"
                val role = if (active) "主用" else "备用"
                val status = when (record.state) {
                    "INVALID" -> "已失效"
                    "NEEDS_REFRESH" -> "待刷新"
                    "DISABLED" -> "已停用"
                    "SAVED_UNVERIFIED" -> "未验证"
                    else -> null
                }
                DetailRow(
                    title = name,
                    supporting = status ?: role.takeUnless { active },
                    leading = {
                        Icon(
                            if (isDeviceCode) Icons.Outlined.AccountCircle else Icons.AutoMirrored.Outlined.List,
                            contentDescription = null,
                            tint = if (isDeviceCode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary
                        )
                    }
                ) {
                    if (active) {
                        StatusPill(
                            role,
                            MaterialTheme.colorScheme.primaryContainer,
                            MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    } else {
                        TextButton(
                            enabled = !busy,
                            onClick = {
                                perform("切换失败，请重试") {
                                    repository.setPrimary(record.id)
                                    db.settingsDao().setActiveCredential(record.id)
                                    ReconcileWorker.enqueue(context, reason = "credential_switched")
                                    message = "已将${name}设为主用"
                                }
                            }
                        ) { Text("设为主用") }
                    }
                }
            }
            RowDivider()
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    modifier = Modifier.weight(1f),
                    shape = MaterialTheme.shapes.small,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
                    enabled = !busy,
                    onClick = { importer.launch(arrayOf("application/json", "text/plain", "*/*")) }
                ) { Text("导入 auth.json") }
                OutlinedButton(
                    modifier = Modifier.weight(1f),
                    shape = MaterialTheme.shapes.small,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
                    enabled = !busy,
                    onClick = {
                        perform("设备码申请失败，请重试") {
                            session = CodexApi.requestDeviceCode()
                            message = ""
                        }
                    }
                ) { Text("设备码登录") }
            }

            session?.let { current ->
                RowDivider()
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("在浏览器输入设备码", style = MaterialTheme.typography.bodyMedium)
                    SelectionContainer {
                        Text(current.userCode, style = MaterialTheme.typography.headlineSmall, fontFamily = FontFamily.Monospace)
                    }
                    TextButton(onClick = {
                        runCatching { uriHandler.openUri(current.verificationUrl) }
                            .onFailure { message = "请手动打开 ${current.verificationUrl}" }
                    }) { Text("打开验证网页") }
                    Button(
                        enabled = !busy,
                        onClick = {
                            perform("设备码登录失败，请重试") {
                                val tokens = CodexApi.pollDeviceToken(current)
                                saveCredential(
                                    Credential(
                                        source = CredentialStore.SOURCE_DEVICE_CODE,
                                        accessToken = tokens.accessToken,
                                        refreshToken = tokens.refreshToken,
                                        idToken = tokens.idToken,
                                        accountId = tokens.accountId,
                                        planType = null,
                                        lastRefresh = System.currentTimeMillis() / 1000
                                    )
                                )
                                session = null
                                message = "设备码登录成功"
                            }
                        }
                    ) { Text(if (busy) "正在验证" else "我已在浏览器授权") }
                }
            }
        }
        if (message.isNotBlank()) {
            Column(Modifier.padding(top = 8.dp)) { InlineMessage(message) }
        }
    }
}
