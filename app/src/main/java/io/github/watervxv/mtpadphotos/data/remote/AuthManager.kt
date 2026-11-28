package io.github.watervxv.mtpadphotos.data.remote

import io.github.watervxv.mtpadphotos.data.local.prefs.SecureKeyStore
import io.github.watervxv.mtpadphotos.data.local.prefs.SettingsStore
import io.github.watervxv.mtpadphotos.data.sync.ConnectionMonitor
import io.github.watervxv.mtpadphotos.data.remote.dto.AuthCodeRequest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.net.URLEncoder

class AuthManager(
    private val api: MtPhotoApi,
    private val secureKeyStore: SecureKeyStore,
    private val settingsStore: SettingsStore,
    private val connectionMonitor: ConnectionMonitor
) {
    companion object {
        private const val AUTH_CODE_TTL_MS = 24 * 60 * 60 * 1000L
        private const val REFRESH_THRESHOLD_MS = 60 * 60 * 1000L
    }

    private val _authCode = MutableStateFlow(secureKeyStore.getAuthCode())
    val authCode: StateFlow<String?> = _authCode.asStateFlow()

    private val legacyMigrationMutex = Mutex()
    @Volatile
    private var legacyMigrationCompleted = false

    fun getServerUrl(): String? = secureKeyStore.getServerUrl()
    fun getApiKey(): String? = secureKeyStore.getApiKey()

    suspend fun ensureAuthCode(): Result<String> {
        migrateLegacyAuthCodeIfNeeded()
        val now = System.currentTimeMillis()
        val currentCode = secureKeyStore.getAuthCode()
        val expiresAt = secureKeyStore.getAuthCodeExpiresAt()

        if (!currentCode.isNullOrBlank() && now < (expiresAt - REFRESH_THRESHOLD_MS)) {
            return Result.success(currentCode)
        }

        return refreshAuthCode()
    }

    /**
     * 离线兑底：优先换新码；服务器不可达时回退到本地存储的（可能已过期的）auth_code，
     * 让 URL 仍可构建，命中图片磁盘缓存（缓存 key 已剥离 auth_code）。
     */
    suspend fun usableAuthCode(): String? =
        ensureAuthCode().getOrElse { secureKeyStore.getAuthCode() }

    suspend fun refreshAuthCode(): Result<String> {
        val apiKey = secureKeyStore.getApiKey()
            ?: return Result.failure(IllegalStateException("API Key 未配置"))

        return try {
            val response = api.getAuthCode(AuthCodeRequest(apiKey = apiKey))
            if (response.isSuccessful) {
                val code = response.body()?.authCode
                if (!code.isNullOrBlank()) {
                    val expiresAt = System.currentTimeMillis() + AUTH_CODE_TTL_MS
                    secureKeyStore.saveAuthCode(code, expiresAt)
                    settingsStore.clearAuthCode()
                    _authCode.value = code
                    // 能换到码 = 服务器可达
                    connectionMonitor.onConnected()
                    Result.success(code)
                } else {
                    // 服务器有响应 = 可达（错误原因由调用方展示）
                    connectionMonitor.onConnected()
                    // MT Photo 对无效 Key 也返回 201，真实原因在响应的 msg 字段
                    val serverMsg = response.body()?.msg
                    Result.failure(
                        IllegalStateException(
                            serverMsg?.takeIf { it.isNotBlank() }
                                ?: "服务器未返回 auth_code，请检查 API Key 与服务器版本"
                        )
                    )
                }
            } else {
                // 服务器有 HTTP 响应 = 可达
                connectionMonitor.onConnected()
                Result.failure(ApiException(response.code(), "获取 auth_code 失败: ${response.errorBody()?.string()}"))
            }
        } catch (e: Exception) {
            // 连接类失败（Connect/UnknownHost/Timeout 都是 IOException）= 服务器不可达
            if (e is java.io.IOException) connectionMonitor.onUnreachable()
            Result.failure(e)
        }
    }

    private suspend fun migrateLegacyAuthCodeIfNeeded() {
        if (legacyMigrationCompleted) return
        legacyMigrationMutex.withLock {
            if (legacyMigrationCompleted) return@withLock

            val legacyCode = settingsStore.authCode.first()
            val legacyExpiresAt = settingsStore.authCodeExpiresAt.first()
            if (!legacyCode.isNullOrBlank()) {
                secureKeyStore.saveAuthCode(legacyCode, legacyExpiresAt)
                _authCode.value = legacyCode
            }
            // 无论是否存在有效旧码，都删除旧 DataStore 中的明文副本及过期时间。
            settingsStore.clearAuthCode()
            legacyMigrationCompleted = true
        }
    }

    fun encodeAuthCodeForUrl(code: String): String =
        URLEncoder.encode(code, "UTF-8")

    fun saveCredentials(serverUrl: String, apiKey: String) {
        secureKeyStore.saveServerUrl(serverUrl.trimEnd('/'))
        secureKeyStore.saveApiKey(apiKey)
    }

    fun restoreCredentials(serverUrl: String, apiKey: String, authCode: String?, expiresAt: Long) {
        saveCredentials(serverUrl, apiKey)
        if (authCode.isNullOrBlank()) {
            secureKeyStore.clearAuthCode()
        } else {
            secureKeyStore.saveAuthCode(authCode, expiresAt)
        }
        _authCode.value = authCode
    }

    suspend fun clearCredentials() {
        secureKeyStore.clearApiKey()
        secureKeyStore.clearAuthCode()
        settingsStore.clearAuthCode()
        _authCode.value = null
    }
}

class ApiException(val code: Int, message: String) : Exception(message)
