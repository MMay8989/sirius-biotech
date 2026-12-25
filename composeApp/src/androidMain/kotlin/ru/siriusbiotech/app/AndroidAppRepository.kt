package ru.siriusbiotech.app.data

import android.content.Context
import android.content.pm.ApplicationInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import android.os.Build
import android.os.Looper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.URLEncoder
import java.net.UnknownHostException
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import ru.siriusbiotech.app.ChatCache
import ru.siriusbiotech.app.NotificationPollWorker
import ru.siriusbiotech.app.RemoteImageAuth
import ru.siriusbiotech.app.SecureSessionStore
import ru.siriusbiotech.app.StoredSession
import ru.siriusbiotech.app.clearRemoteBitmapCache

/**
 * Android-first data layer over the Sirius.Biotech FastAPI backend.
 * Uses AndroidKeyStore-backed session storage ([SecureSessionStore]),
 * account-scoped 7-day SQLite offline caching ([ChatCache]), and HTTPS-enforced
 * release transport without external HTTP client dependencies.
 */
class AndroidAppRepository(context: Context) : AppRepository {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val isDebugBuild: Boolean =
        (appContext.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
    private val defaultBaseUrl: String = resolveDefaultBaseUrl()
    private val sessionStore = SecureSessionStore(appContext, defaultBoundBaseUrl = configuredBaseUrl())
    private val chatCache = ChatCache.getInstance(appContext)
    private val logoutScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val candidates: List<String> = if (isDebugBuild) {
        listOf(defaultBaseUrl, DEBUG_EMULATOR_BASE_URL, DEBUG_LOCALHOST_BASE_URL).distinct()
    } else {
        listOf(defaultBaseUrl)
    }
    private var cacheFallbackListener: (() -> Unit)? = null
    private var unauthorizedListener: (() -> Unit)? = null
    @Volatile
    private var foregroundActive = prefs.getBoolean(KEY_APP_FOREGROUND, false)
    @Volatile
    private var activeEventStream: HttpURLConnection? = null
    @Volatile
    private var cacheFallbackUsed = false
    private val cacheDir: File
        get() = File(runCatching { appContext.noBackupFilesDir }.getOrNull() ?: appContext.filesDir, "sirius_cache")
    private val legacyCacheDir: File
        get() = File(appContext.filesDir, "sirius_cache")

    init {
        val activeBaseUrl = configuredBaseUrl()
        // BT-I-007: Purge any legacy backup-eligible sirius_cache in filesDir
        if (legacyCacheDir.absolutePath != cacheDir.absolutePath) {
            runCatching { legacyCacheDir.deleteRecursively() }
        }
        sessionStore.migrateFromLegacyPrefs(
            legacyPrefsName = PREFS,
            legacyTokenKey = KEY_TOKEN,
            defaultBoundBaseUrl = activeBaseUrl,
        )
        // BT-I-006: Enforce strict URL-bound session isolation on startup
        if (sessionStore.clearIfBaseUrlMismatch(activeBaseUrl)) {
            clearLocalSessionState(ChatCache.ANONYMOUS_ACCOUNT_ID)
        }
        chatCache.pruneExpired()
        RemoteImageAuth.configure(
            baseUrlProvider = { configuredBaseUrl() },
            tokenProvider = { token() },
        )
    }

    override fun isDemoBuild(): Boolean = isDebugBuild

    override fun getSuggestedBaseUrls(): List<String> =
        (listOf(configuredBaseUrl()) + candidates).filter(::isAllowedBaseUrl).distinct()

    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    private fun hasNetwork(): Boolean {
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    override fun startNetworkMonitoring(onChange: (Boolean) -> Unit) {
        if (networkCallback != null) return
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { onChange(true) }
            override fun onLost(network: Network) { onChange(false) }
            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                onChange(networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET))
            }
        }
        networkCallback = callback
        try {
            cm.registerDefaultNetworkCallback(callback)
        } catch (_: Exception) {
            networkCallback = null
        }
        onChange(hasNetwork())
    }

    override fun stopNetworkMonitoring() {
        val callback = networkCallback ?: return
        networkCallback = null
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        try { cm?.unregisterNetworkCallback(callback) } catch (_: Exception) {}
    }

    private fun requireNetwork() {
        if (!hasNetwork()) throw ApiException("Нет подключения к интернету. Проверьте соединение и попробуйте снова.", 0)
    }

    override fun setCacheFallbackListener(listener: () -> Unit) {
        cacheFallbackListener = listener
    }

    override fun setUnauthorizedListener(listener: () -> Unit) {
        unauthorizedListener = listener
    }

    override fun consumeCacheFallback(): Boolean {
        val value = cacheFallbackUsed
        cacheFallbackUsed = false
        return value
    }

    override fun isNetworkAvailable(): Boolean = hasNetwork()

    override fun saveLastSyncAt(value: String) {
        prefs.edit().putString(KEY_LAST_SYNC, value).apply()
    }

    override fun getLastSyncAt(): String = prefs.getString(KEY_LAST_SYNC, "").orEmpty()

    private fun cacheKey(path: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(path.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun httpCacheFile(path: String): File =
        File(File(cacheDir, "http").apply { mkdirs() }, cacheKey(path) + ".json")

    private fun fileCacheFile(path: String): File =
        File(File(cacheDir, "files").apply { mkdirs() }, cacheKey(path) + ".bin")

    private fun readHttpCache(path: String): String? {
        if (!cacheableGet(path)) return null
        return runCatching { httpCacheFile(path).takeIf { it.isFile }?.readText(Charsets.UTF_8) }.getOrNull()
    }

    private fun writeAtomic(file: File, bytes: ByteArray) {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(file)) {
            file.delete()
            if (!tmp.renameTo(file)) {
                file.writeBytes(bytes)
                tmp.delete()
            }
        }
    }

    private fun writeHttpCache(path: String, text: String) {
        if (!cacheableGet(path)) return
        runCatching {
            val file = httpCacheFile(path)
            if (file.isFile && file.readText(Charsets.UTF_8) == text) return
            writeAtomic(file, text.toByteArray(Charsets.UTF_8))
        }
    }

    private fun markCacheFallback() {
        cacheFallbackUsed = true
        cacheFallbackListener?.invoke()
    }

    private fun wipeSiriusCache() {
        runCatching { cacheDir.deleteRecursively() }
        if (legacyCacheDir.absolutePath != cacheDir.absolutePath) {
            runCatching { legacyCacheDir.deleteRecursively() }
        }
    }

    override fun clearLocalCache() {
        wipeSiriusCache()
        chatCache.clearAll()
        clearRemoteBitmapCache()
        prefs.edit().remove(KEY_LAST_SYNC).apply()
        cacheFallbackUsed = false
    }

    override suspend fun saveCachedOutbox(items: List<PendingOutgoing>) = withContext(Dispatchers.IO) {
        val dir = File(cacheDir, "outbox").apply { mkdirs() }
        val array = JSONArray()
        items.forEach { item ->
            val atts = JSONArray()
            item.attachments.forEachIndexed { index, attachment ->
                val fileName = item.clientMessageId + "_" + index + ".bin"
                runCatching { writeAtomic(File(dir, fileName), attachment.bytes) }
                atts.put(JSONObject().put("name", attachment.name).put("mime", attachment.mime).put("file", fileName))
            }
            val tempIds = JSONArray()
            item.tempAttachmentIds.forEach { tempIds.put(it) }
            val obj = JSONObject()
                .put("chat_id", item.chatId)
                .put("temp_id", item.tempId)
                .put("client_message_id", item.clientMessageId)
                .put("text", item.text)
                .put("reply_preview", item.replyPreview)
                .put("reply_sender", item.replySender)
                .put("created_at", item.createdAt)
                .put("temp_attachment_ids", tempIds)
                .put("attachments", atts)
            if (item.replyToId != null) obj.put("reply_to_id", item.replyToId)
            array.put(obj)
        }
        writeAtomic(File(cacheDir, "outbox.json"), array.toString().toByteArray(Charsets.UTF_8))
        Unit
    }

    override suspend fun loadCachedOutbox(): List<PendingOutgoing> = withContext(Dispatchers.IO) {
        val file = File(cacheDir, "outbox.json")
        if (!file.isFile) return@withContext emptyList()
        val dir = File(cacheDir, "outbox")
        runCatching {
            val array = JSONArray(file.readText(Charsets.UTF_8))
            array.objects().mapNotNull { obj ->
                val attachments = obj.optJSONArray("attachments")?.objects()?.mapNotNull { att ->
                    val bytes = File(dir, att.str("file")).takeIf { it.isFile }?.readBytes() ?: return@mapNotNull null
                    PendingAttachment(bytes = bytes, name = att.str("name"), mime = att.str("mime"))
                }.orEmpty()
                val expected = obj.optJSONArray("attachments")?.length() ?: 0
                if (expected > 0 && attachments.isEmpty()) return@mapNotNull null
                PendingOutgoing(
                    chatId = obj.str("chat_id"),
                    tempId = obj.optLong("temp_id", 0L),
                    clientMessageId = obj.str("client_message_id"),
                    text = obj.str("text"),
                    replyToId = if (obj.isNull("reply_to_id")) null else obj.optLong("reply_to_id"),
                    attachments = attachments,
                    tempAttachmentIds = obj.strList("temp_attachment_ids"),
                    replyPreview = obj.str("reply_preview"),
                    replySender = obj.str("reply_sender"),
                    createdAt = obj.str("created_at"),
                )
            }
        }.getOrDefault(emptyList())
    }

    override fun getBaseUrl(): String = configuredBaseUrl()

    override fun setBaseUrl(url: String) {
        val normalized = normalizeBaseUrl(url) ?: return
        if (!isAllowedBaseUrl(normalized)) return
        val previousUrl = configuredBaseUrl()
        val previousOrigin = SecureSessionStore.normalizeBaseUrlForBinding(previousUrl)
        val nextOrigin = SecureSessionStore.normalizeBaseUrlForBinding(normalized)
        val urlChanged = previousOrigin != nextOrigin
        val hadSession = sessionStore.hasSession()
        val accountId = currentAccountId()
        val previousBoundUrl = sessionStore.getBoundBaseUrl()
        val previousToken = if (urlChanged && hadSession && !previousBoundUrl.isNullOrBlank() && isAllowedBaseUrl(previousBoundUrl)) {
            sessionStore.getAccessTokenForBaseUrl(previousBoundUrl)
        } else {
            null
        }

        prefs.edit().putString(KEY_BASE_URL, normalized).apply()

        // BT-I-006: Never reuse a Bearer token or cached account data across different servers.
        val mismatchCleared = sessionStore.clearIfBaseUrlMismatch(normalized)
        if (urlChanged || mismatchCleared) {
            stopBackgroundNotifications()
            runCatching { activeEventStream?.disconnect() }
            if (!previousBoundUrl.isNullOrBlank() && !previousToken.isNullOrBlank()) {
                logoutScope.launch {
                    revokeTokenOnServer(previousBoundUrl, previousToken)
                }
            }
            clearLocalSessionState(accountId)
            if (hadSession) {
                unauthorizedListener?.invoke()
            }
        }
    }

    private fun resolveDefaultBaseUrl(): String {
        val metaUrl = runCatching {
            val appInfo = if (Build.VERSION.SDK_INT >= 33) {
                appContext.packageManager.getApplicationInfo(
                    appContext.packageName,
                    PackageManager.ApplicationInfoFlags.of(PackageManager.GET_META_DATA.toLong()),
                )
            } else {
                @Suppress("DEPRECATION")
                appContext.packageManager.getApplicationInfo(appContext.packageName, PackageManager.GET_META_DATA)
            }
            appInfo.metaData?.getString(META_API_BASE_URL)
        }.getOrNull()?.let(::normalizeBaseUrl)
        if (metaUrl != null && isAllowedBaseUrl(metaUrl)) return metaUrl
        return DEFAULT_PRODUCTION_BASE_URL
    }

    private fun normalizeBaseUrl(raw: String): String? {
        val trimmed = raw.trim().trimEnd('/')
        if (trimmed.isEmpty()) return null
        val parsed = runCatching { URL(trimmed) }.getOrNull() ?: return null
        val scheme = parsed.protocol.lowercase()
        if (scheme != "https" && scheme != "http") return null
        if (parsed.host.isNullOrBlank()) return null
        if (!parsed.userInfo.isNullOrBlank()) return null
        if (!parsed.query.isNullOrBlank() || !parsed.ref.isNullOrBlank()) return null
        return trimmed
    }

    private fun isLoopbackDebugHost(host: String): Boolean {
        val normalized = host.trim().lowercase().removePrefix("[").removeSuffix("]")
        return normalized in DEBUG_LOOPBACK_HOSTS
    }

    internal fun isAllowedBaseUrl(url: String): Boolean {
        val parsed = runCatching { URL(url.trim()) }.getOrNull() ?: return false
        val host = parsed.host?.trim().orEmpty()
        if (host.isBlank()) return false
        if (!parsed.userInfo.isNullOrBlank()) return false
        return when (parsed.protocol.lowercase()) {
            "https" -> true
            "http" -> isDebugBuild && isLoopbackDebugHost(host)
            else -> false
        }
    }

    private fun ensureAllowedBaseUrl(base: String) {
        if (!isAllowedBaseUrl(base)) {
            throw ApiException("Требуется защищённое HTTPS-подключение")
        }
    }

    private fun configuredBaseUrl(): String {
        val saved = prefs.getString(KEY_BASE_URL, null)?.let(::normalizeBaseUrl)
        return if (saved != null && isAllowedBaseUrl(saved)) saved else defaultBaseUrl
    }

    private fun candidateBaseUrls(authenticated: Boolean = false): List<String> {
        val current = configuredBaseUrl()
        // BT-I-006: Never silently fall back to an alternate server when carrying a Bearer session.
        if (authenticated) {
            return listOf(current).filter(::isAllowedBaseUrl)
        }
        return (listOf(current) + candidates).filter(::isAllowedBaseUrl).distinct()
    }

    private fun token(baseUrl: String = configuredBaseUrl()): String? {
        if (!isAllowedBaseUrl(baseUrl)) {
            if (sessionStore.hasSession()) {
                clearLocalSessionState(currentAccountId())
            }
            return null
        }
        val hadSession = sessionStore.hasSession()
        val accountId = if (hadSession) currentAccountId() else ChatCache.ANONYMOUS_ACCOUNT_ID
        val boundToken = sessionStore.getAccessTokenForBaseUrl(baseUrl)
        if (hadSession && boundToken == null) {
            clearLocalSessionState(accountId)
        }
        return boundToken
    }

    private fun currentAccountId(): String =
        sessionStore.getUserId()?.takeIf { it.isNotBlank() } ?: ChatCache.ANONYMOUS_ACCOUNT_ID

    private fun persistAuthSession(
        response: JSONObject,
        boundBaseUrl: String = configuredBaseUrl(),
    ): UserProfile {
        ensureAllowedBaseUrl(boundBaseUrl)
        val accessToken = response.str("access_token")
        if (accessToken.isBlank()) throw ApiException("Сервер не вернул токен входа")
        val profileObj = response.obj("profile") ?: throw ApiException("Сервер не вернул профиль")
        val user = parseProfile(profileObj)
        sessionStore.saveSession(
            StoredSession(
                accessToken = accessToken,
                refreshToken = response.str("refresh_token"),
                userId = user.id,
                sessionJson = profileObj.toString(),
                boundBaseUrl = SecureSessionStore.normalizeBaseUrlForBinding(boundBaseUrl),
            ),
        )
        // P1-71: Bump RemoteBitmapCache version after auth token persistence so mounted
        // avatar/media composables immediately refetch protected images with the new Bearer token.
        clearRemoteBitmapCache()
        chatCache.saveSnapshot(user.id, ChatCache.SNAPSHOT_PROFILE, profileObj.toString())
        return user
    }

    private fun isMainThread(): Boolean =
        runCatching { Looper.getMainLooper()?.thread == Thread.currentThread() }.getOrDefault(false)

    private fun captureRevocableSession(): Pair<String?, String?> {
        val boundBase = sessionStore.getBoundBaseUrl()?.takeIf(::isAllowedBaseUrl)
            ?: configuredBaseUrl().takeIf(::isAllowedBaseUrl)
        val activeToken = boundBase?.let { sessionStore.getAccessTokenForBaseUrl(it) }
        return boundBase to activeToken
    }

    private fun revokeTokenOnServer(base: String, authToken: String): Boolean {
        if (!hasNetwork() || !isAllowedBaseUrl(base) || authToken.isBlank()) return false
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(base + "/api/v1/auth/logout").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = LOGOUT_TIMEOUT_MS
                readTimeout = LOGOUT_TIMEOUT_MS
                useCaches = false
                instanceFollowRedirects = false
                doOutput = true
                setRequestProperty("Accept", "application/json")
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Authorization", "Bearer $authToken")
                setRequestProperty("X-Device-Name", deviceLabel())
                setRequestProperty("X-Device-Id", deviceId())
            }
            OutputStreamWriter(connection.outputStream, Charsets.UTF_8).use { it.write("{}") }
            connection.responseCode in 200..299
        } catch (_: Exception) {
            false
        } finally {
            runCatching { connection?.disconnect() }
        }
    }

    private fun clearLocalSessionState(accountId: String) {
        sessionStore.clear()
        prefs.edit()
            .remove(KEY_TOKEN)
            .remove(KEY_LAST_SYNC)
            .apply()
        wipeSiriusCache()
        chatCache.clearForAccount(accountId)
        chatCache.clearAll()
        clearRemoteBitmapCache()
        cacheFallbackUsed = false
    }

    /**
     * Suspends to invoke `POST /api/v1/auth/logout` with the active Bearer token
     * (best-effort with 3s timeout) BEFORE clearing [SecureSessionStore], [ChatCache],
     * and `sirius_cache` (BT-I-011 / BT-I-007).
     */
    override suspend fun logoutRemote(): Boolean = withContext(Dispatchers.IO) {
        val accountId = currentAccountId()
        val (boundBase, activeToken) = captureRevocableSession()
        stopBackgroundNotifications()
        runCatching { activeEventStream?.disconnect() }
        val revoked = if (boundBase != null && activeToken != null) {
            revokeTokenOnServer(boundBase, activeToken)
        } else {
            false
        }
        clearLocalSessionState(accountId)
        revoked
    }

    override fun logout() {
        val accountId = currentAccountId()
        val (boundBase, activeToken) = captureRevocableSession()
        stopBackgroundNotifications()
        runCatching { activeEventStream?.disconnect() }
        if (boundBase != null && activeToken != null) {
            if (isMainThread()) {
                // Dispatch remote revocation on background IO coroutine before wiping local stores
                // so UI callers never hit NetworkOnMainThreadException.
                logoutScope.launch {
                    revokeTokenOnServer(boundBase, activeToken)
                }
            } else {
                revokeTokenOnServer(boundBase, activeToken)
            }
        }
        clearRemoteBitmapCache()
        clearLocalSessionState(accountId)
    }

    fun hasStoredSession(): Boolean = token() != null

    fun setForegroundActive(active: Boolean) {
        foregroundActive = active
        prefs.edit().putBoolean(KEY_APP_FOREGROUND, active).apply()
        if (!active) {
            runCatching { activeEventStream?.disconnect() }
        }
    }

    override fun isForegroundActive(): Boolean = foregroundActive

    private fun isSensitiveCachePath(path: String): Boolean {
        val clean = path.substringBefore('?').trimEnd('/')
        return SENSITIVE_CACHE_PREFIXES.any { prefix ->
            val normalizedPrefix = prefix.trimEnd('/')
            clean == normalizedPrefix || clean.startsWith("$normalizedPrefix/")
        } || Regex("^/api/v1/chats/[^/]+/activity$").matches(clean)
    }

    private fun cacheableGet(path: String): Boolean {
        val clean = path.substringBefore('?').trimEnd('/')
        return clean.startsWith("/api/v1/") && !isSensitiveCachePath(clean)
    }

    fun startBackgroundNotifications() {
        if (token() == null) return
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            return
        }
        try {
            val constraints = androidx.work.Constraints.Builder()
                .setRequiredNetworkType(androidx.work.NetworkType.CONNECTED)
                .build()
            val periodic = androidx.work.PeriodicWorkRequestBuilder<NotificationPollWorker>(
                15, java.util.concurrent.TimeUnit.MINUTES,
            ).setConstraints(constraints).build()
            androidx.work.WorkManager.getInstance(appContext).enqueueUniquePeriodicWork(
                WORK_NAME_PERIODIC, androidx.work.ExistingPeriodicWorkPolicy.KEEP, periodic,
            )
            val immediate = androidx.work.OneTimeWorkRequestBuilder<NotificationPollWorker>()
                .setConstraints(constraints)
                .setExpedited(androidx.work.OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .build()
            androidx.work.WorkManager.getInstance(appContext).enqueueUniqueWork(
                WORK_NAME_IMMEDIATE, androidx.work.ExistingWorkPolicy.REPLACE, immediate,
            )
        } catch (_: Exception) {
        }
    }

    fun stopBackgroundNotifications() {
        try {
            val manager = androidx.work.WorkManager.getInstance(appContext)
            manager.cancelUniqueWork(WORK_NAME_PERIODIC)
            manager.cancelUniqueWork(WORK_NAME_IMMEDIATE)
        } catch (_: Exception) {
        }
    }

    override suspend fun restoreSession(): UserProfile? = withContext(Dispatchers.IO) {
        if (token() == null) return@withContext null
        try {
            getProfile()
        } catch (e: ApiException) {
            if (e.code == 401) {
                logout()
                null
            } else {
                throw e
            }
        }
    }

    override suspend fun loginByCode(code: String): UserProfile = withContext(Dispatchers.IO) {
        val body = JSONObject().put("code", code.trim())
        val (base, raw) = requestWithBase("POST", "/api/v1/auth/login", body = body, token = null)
        persistAuthSession(JSONObject(raw), boundBaseUrl = base)
    }

    override suspend fun searchSurname(surname: String): List<AuthCandidate> = withContext(Dispatchers.IO) {
        val body = JSONObject().put("last_name", surname.trim())
        val root = JSONObject(request("POST", "/api/v1/auth/search", body = body, token = null))
        root.optJSONArray("items")?.objects()?.map {
            AuthCandidate(
                selectionId = it.str("selection_id"),
                name = it.str("name"),
                contact = it.str("contact"),
            )
        }.orEmpty()
    }

    override suspend fun searchEmail(email: String): List<AuthCandidate> = withContext(Dispatchers.IO) {
        val body = JSONObject().put("email", email.trim())
        val root = JSONObject(request("POST", "/api/v1/auth/search-email", body = body, token = null))
        root.optJSONArray("items")?.objects()?.map {
            AuthCandidate(
                selectionId = it.str("selection_id"),
                name = it.str("name"),
                contact = it.str("contact"),
            )
        }.orEmpty()
    }

    override suspend fun sendPin(selectionId: String): PinChallenge = withContext(Dispatchers.IO) {
        val body = JSONObject().put("selection_id", selectionId)
        val root = JSONObject(request("POST", "/api/v1/auth/send-pin", body = body, token = null))
        PinChallenge(
            challengeId = root.str("challenge_id"),
            contact = root.str("contact"),
            demoCode = root.str("demo_code"),
        )
    }

    override suspend fun verifyPin(challengeId: String, code: String): UserProfile = withContext(Dispatchers.IO) {
        val body = JSONObject().put("challenge_id", challengeId).put("code", code.trim())
        val (base, raw) = requestWithBase("POST", "/api/v1/auth/verify-pin", body = body, token = null)
        persistAuthSession(JSONObject(raw), boundBaseUrl = base)
    }

    override suspend fun passwordLogin(email: String, password: String): UserProfile = withContext(Dispatchers.IO) {
        val body = JSONObject().put("email", email.trim()).put("password", password)
        val (base, raw) = requestWithBase("POST", "/api/v1/auth/password-login", body = body, token = null)
        persistAuthSession(JSONObject(raw), boundBaseUrl = base)
    }

    override suspend fun setPassword(password: String): UserProfile = withContext(Dispatchers.IO) {
        val body = JSONObject().put("password", password)
        val raw = request("POST", "/api/v1/auth/password", body = body)
        parseAndCacheProfile(raw)
    }

    override suspend fun submitRecovery(surname: String, contact: String): String = withContext(Dispatchers.IO) {
        val body = JSONObject().put("surname", surname.trim()).put("contact", contact.trim())
        val root = JSONObject(request("POST", "/api/v1/auth/recovery", body = body, token = null))
        localizeServerStatusMessage(
            raw = root.str("message"),
            ru = true,
            fallback = "Запрос отправлен организаторам на проверку",
        )
    }

    override suspend fun requestPasswordReset(email: String): PasswordResetChallenge = withContext(Dispatchers.IO) {
        val body = JSONObject().put("email", email.trim())
        val root = JSONObject(request("POST", "/api/v1/auth/password-reset/request", body = body, token = null))
        PasswordResetChallenge(
            contact = root.str("contact"),
            demoCode = root.str("demo_code"),
        )
    }

    override suspend fun confirmPasswordReset(email: String, code: String, password: String) = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("email", email.trim())
            .put("code", code.trim())
            .put("password", password)
        request("POST", "/api/v1/auth/password-reset/confirm", body = body, token = null)
        Unit
    }

    override suspend fun requestPasswordChangeCode(): PasswordResetChallenge = withContext(Dispatchers.IO) {
        val root = JSONObject(request("POST", "/api/v1/me/password/request-code", body = JSONObject()))
        PasswordResetChallenge(contact = root.str("contact"), demoCode = root.str("demo_code"))
    }

    override suspend fun changePasswordWithCode(code: String, password: String): UserProfile = withContext(Dispatchers.IO) {
        val body = JSONObject().put("code", code.trim()).put("password", password)
        parseAndCacheProfile(request("POST", "/api/v1/me/password/change", body = body))
    }

    override suspend fun getProfile(): UserProfile = withContext(Dispatchers.IO) {
        try {
            parseAndCacheProfile(request("GET", "/api/v1/me/profile"))
        } catch (e: ApiException) {
            if (e.code == 0) {
                val cached = chatCache.loadSnapshot(currentAccountId(), ChatCache.SNAPSHOT_PROFILE)
                    ?: sessionStore.getSessionJson()
                if (!cached.isNullOrBlank()) {
                    markCacheFallback()
                    return@withContext parseProfile(JSONObject(cached))
                }
            }
            throw e
        }
    }

    private fun parseAndCacheProfile(raw: String): UserProfile {
        val obj = JSONObject(raw)
        val user = parseProfile(obj)
        if (user.id.isNotBlank()) {
            sessionStore.saveUserId(user.id)
            sessionStore.saveSessionJson(raw)
            chatCache.saveSnapshot(user.id, ChatCache.SNAPSHOT_PROFILE, raw)
        }
        return user
    }

    override suspend fun patchOwnProfile(patch: OwnProfilePatch): UserProfile = withContext(Dispatchers.IO) {
        val body = JSONObject()
        patch.surname?.let { body.put("surname", it) }
        patch.givenName?.let { body.put("firstName", it) }
        patch.patronymic?.let { body.put("patronymic", it) }
        patch.category?.let { body.put("category", it) }
        patch.company?.let { body.put("company", it) }
        patch.position?.let { body.put("position", it) }
        patch.phone?.let { body.put("phone", it) }
        patch.bio?.let { body.put("bio", it) }
        patch.interests?.let { list ->
            val array = JSONArray()
            list.forEach { array.put(it) }
            body.put("interests", array)
        }
        patch.emailVisibility?.let { body.put("emailVisibility", it) }
        patch.phoneVisibility?.let { body.put("phoneVisibility", it) }
        patch.consent?.let { body.put("consent", it) }
        parseAndCacheProfile(request("PATCH", "/api/v1/me/profile", body = body))
    }

    override suspend fun uploadAvatar(bytes: ByteArray, mimeType: String): UserProfile = withContext(Dispatchers.IO) {
        val bases = candidateBaseUrls(authenticated = true)
        var lastError: Exception? = null
        for (base in bases) {
            try {
                val text = requestMultipart(base, "/api/v1/profile/avatar", bytes, mimeType)
                val updated = parseAndCacheProfile(text)
                clearRemoteBitmapCache()
                return@withContext updated
            } catch (e: ApiException) {
                throw e
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw ApiException("Не удалось загрузить фото: ${localizeUserFacingError(lastError?.message, ru = true, fallback = "ошибка сети")}")
    }

    override suspend fun getBlockedUsers(): List<Person> = withContext(Dispatchers.IO) {
        JSONObject(request("GET", "/api/v1/blocks")).array("items").objects().map(::parsePerson)
    }

    override suspend fun blockPerson(personId: String) = withContext(Dispatchers.IO) {
        request("POST", "/api/v1/blocks/$personId", body = JSONObject())
        Unit
    }

    override suspend fun unblockPerson(personId: String) = withContext(Dispatchers.IO) {
        request("DELETE", "/api/v1/blocks/$personId")
        Unit
    }

    override suspend fun getHiddenRecommendations(): List<Person> = withContext(Dispatchers.IO) {
        JSONObject(request("GET", "/api/v1/me/hidden-recommendations")).array("items").objects().map(::parsePerson)
    }

    override suspend fun hideRecommendation(personId: String) = withContext(Dispatchers.IO) {
        request("POST", "/api/v1/me/hidden-recommendations/$personId", body = JSONObject())
        Unit
    }

    override suspend fun restoreRecommendation(personId: String) = withContext(Dispatchers.IO) {
        request("DELETE", "/api/v1/me/hidden-recommendations/$personId")
        Unit
    }

    override suspend fun sendReport(targetType: String, targetId: String, reason: String, comment: String) = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("target_type", targetType)
            .put("target_id", targetId)
            .put("reason", reason)
            .put("comment", comment.trim())
        request("POST", "/api/v1/reports", body = body)
        Unit
    }

    override suspend fun getSessions(): List<SessionInfo> = withContext(Dispatchers.IO) {
        JSONObject(request("GET", "/api/v1/me/sessions")).array("items").objects().map { obj ->
            SessionInfo(
                id = obj.str("id"),
                device = obj.str("device").ifBlank { "Android" },
                createdAt = obj.str("created_at"),
                current = obj.optBoolean("current", false),
            )
        }
    }

    override suspend fun revokeSession(sessionId: String) = withContext(Dispatchers.IO) {
        request("DELETE", "/api/v1/me/sessions/$sessionId")
        Unit
    }

    override suspend fun revokeOtherSessions() = withContext(Dispatchers.IO) {
        request("POST", "/api/v1/me/sessions/revoke-others", body = JSONObject())
        Unit
    }

    override suspend fun requestAccountDeletion(): DeleteCodeChallenge = withContext(Dispatchers.IO) {
        val root = JSONObject(request("POST", "/api/v1/me/delete-request", body = JSONObject()))
        DeleteCodeChallenge(
            contact = root.str("contact"),
            demoCode = root.str("demo_code"),
        )
    }

    override suspend fun confirmAccountDeletion(code: String) = withContext(Dispatchers.IO) {
        request("POST", "/api/v1/me/delete-confirm", body = JSONObject().put("code", code.trim()))
        Unit
    }

    override fun getNotificationSettings(): NotificationSettings = NotificationSettings(
        meetings = prefs.getBoolean("notif_meetings", true),
        messages = prefs.getBoolean("notif_messages", true),
        program = prefs.getBoolean("notif_program", false),
        news = prefs.getBoolean("notif_news", true),
        reminders = prefs.getBoolean("notif_reminders", true),
    )

    override fun saveNotificationSettings(settings: NotificationSettings) {
        prefs.edit()
            .putBoolean("notif_meetings", settings.meetings)
            .putBoolean("notif_messages", settings.messages)
            .putBoolean("notif_program", settings.program)
            .putBoolean("notif_news", settings.news)
            .putBoolean("notif_reminders", settings.reminders)
            .apply()
    }

    override fun appVersionName(): String = runCatching {
        appContext.packageManager.getPackageInfo(appContext.packageName, 0).versionName ?: "0.1.0"
    }.getOrDefault("0.1.0")

    override fun appVersionCode(): Long = runCatching {
        val info = appContext.packageManager.getPackageInfo(appContext.packageName, 0)
        if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else @Suppress("DEPRECATION") info.versionCode.toLong()
    }.getOrDefault(1L)

    override suspend fun loadBootstrap(): BootstrapData = withContext(Dispatchers.IO) {
        val accountId = currentAccountId()
        try {
            val raw = request("GET", "/api/v1/bootstrap")
            chatCache.saveSnapshot(accountId, ChatCache.SNAPSHOT_BOOTSTRAP, raw)
            parseBootstrap(JSONObject(raw))
        } catch (e: ApiException) {
            if (e.code == 0) {
                val cached = chatCache.loadSnapshot(accountId, ChatCache.SNAPSHOT_BOOTSTRAP)
                if (!cached.isNullOrBlank()) {
                    markCacheFallback()
                    return@withContext parseBootstrap(JSONObject(cached))
                }
            }
            throw e
        }
    }

    override suspend fun loadPublicBootstrap(): BootstrapData = withContext(Dispatchers.IO) {
        try {
            val raw = request("GET", "/api/v1/public/bootstrap", token = null)
            chatCache.saveSnapshot(ChatCache.ANONYMOUS_ACCOUNT_ID, ChatCache.SNAPSHOT_PUBLIC_BOOTSTRAP, raw)
            parseBootstrap(JSONObject(raw))
        } catch (e: ApiException) {
            if (e.code == 0) {
                val cached = chatCache.loadSnapshot(ChatCache.ANONYMOUS_ACCOUNT_ID, ChatCache.SNAPSHOT_PUBLIC_BOOTSTRAP)
                if (!cached.isNullOrBlank()) {
                    markCacheFallback()
                    return@withContext parseBootstrap(JSONObject(cached))
                }
            }
            throw e
        }
    }

    override suspend fun getNews(): List<PostItem> = withContext(Dispatchers.IO) {
        val raw = request("GET", "/api/v1/news", token = token())
        parsePublishedPosts(parseJsonItems(raw))
    }

    private fun parsePublishedPosts(rawPosts: List<JSONObject>): List<PostItem> {
        val visible = rawPosts.filter { obj ->
            val label = obj.str("label").trim().uppercase()
            label.isEmpty() || label in PUBLISHED_POST_LABELS
        }
        return (visible.ifEmpty { rawPosts }).map(::parsePost)
    }

    private fun parseBootstrap(root: JSONObject): BootstrapData {
        // P0-11: Preserve all visible programme labels (PUBLISHED + ADAPTED2027 + ARCHIVE2026)
        // so publishing a single PUBLISHED session never hides the 62 ADAPTED2027 sessions.
        val rawSessions = root.array("sessions").objects()
        val visibleSessions = rawSessions.filter { obj ->
            val label = obj.str("label").trim().uppercase()
            label.isEmpty() || label in PUBLISHED_POST_LABELS
        }
        val sessions = (visibleSessions.ifEmpty { rawSessions }).map(::parseSession)

        val posts = parsePublishedPosts(root.array("posts").objects())

        val people = root.array("people").objects()
            .filter { it.str("role") != "speaker_archive2026" && !it.optBoolean("archive", false) }
            .map(::parsePerson)

        val partners = root.optJSONArray("partners")?.objects()?.map(::parsePartnerBooth).orEmpty()

        return BootstrapData(sessions = sessions, posts = posts, people = people, partners = partners)
    }

    override suspend fun getAppConfig(): AppConfig = withContext(Dispatchers.IO) {
        val root = JSONObject(request("GET", "/api/v1/config", token = null))
        AppConfig(
            forumClosed = root.optBoolean("forum_closed", false),
            maintenance = root.optBoolean("maintenance", false),
        )
    }

    override suspend fun getServerNotifications(): List<ServerNotification> = withContext(Dispatchers.IO) {
        val root = JSONObject(request("GET", "/api/v1/notifications"))
        root.optJSONArray("items")?.objects()?.map { item ->
            ServerNotification(
                id = item.str("id"),
                kind = item.str("kind"),
                title = item.str("title"),
                body = item.str("body"),
                targetType = item.str("target_type"),
                targetId = item.str("target_id"),
                createdAt = item.str("created_at"),
                read = item.optBoolean("read", false),
                actorId = item.str("actor_id"),
            )
        }.orEmpty()
    }

    override suspend fun markServerNotificationsRead(ids: List<String>, all: Boolean) = withContext(Dispatchers.IO) {
        val array = JSONArray()
        ids.forEach { array.put(it) }
        val body = JSONObject().put("ids", array).put("all", all)
        request("POST", "/api/v1/notifications/read", body = body)
        Unit
    }

    override suspend fun deleteServerNotification(id: String) = withContext(Dispatchers.IO) {
        request("DELETE", "/api/v1/notifications/${java.net.URLEncoder.encode(id, "UTF-8")}")
        Unit
    }

    override fun getReadNotificationIds(userId: String): Set<String> =
        prefs.getStringSet(KEY_READ_NOTIFICATIONS_PREFIX + userId, emptySet()).orEmpty().toSet()

    override fun saveReadNotificationIds(userId: String, ids: Set<String>) {
        prefs.edit().putStringSet(KEY_READ_NOTIFICATIONS_PREFIX + userId, ids.toSet()).apply()
    }

    override fun getDismissedNotificationIds(userId: String): Set<String> =
        prefs.getStringSet(KEY_DISMISSED_NOTIFICATIONS_PREFIX + userId, emptySet()).orEmpty().toSet()

    override fun saveDismissedNotificationIds(userId: String, ids: Set<String>) {
        prefs.edit().putStringSet(KEY_DISMISSED_NOTIFICATIONS_PREFIX + userId, ids.toSet()).apply()
    }

    override fun getSeenNotificationIds(userId: String): Set<String> =
        prefs.getStringSet(KEY_SEEN_NOTIFICATIONS_PREFIX + userId, emptySet()).orEmpty().toSet()

    override fun saveSeenNotificationIds(userId: String, ids: Set<String>) {
        prefs.edit().putStringSet(KEY_SEEN_NOTIFICATIONS_PREFIX + userId, ids.toList().takeLast(500).toSet()).apply()
    }

    override fun hasSeenNotificationState(userId: String): Boolean =
        prefs.contains(KEY_SEEN_NOTIFICATIONS_PREFIX + userId)

    override suspend fun heartbeatPresence() = withContext(Dispatchers.IO) {
        if (!foregroundActive) return@withContext
        request("POST", "/api/v1/presence/heartbeat")
        Unit
    }

    override suspend fun getPresence(ids: List<String>): List<PresenceInfo> = withContext(Dispatchers.IO) {
        val clean = ids.filter { it.isNotBlank() }.distinct().take(100)
        if (clean.isEmpty()) return@withContext emptyList()
        val root = JSONObject(request("GET", "/api/v1/presence?ids=" + clean.joinToString(",")))
        root.optJSONArray("items")?.objects()?.map { item ->
            PresenceInfo(
                id = item.str("id"),
                online = item.optBoolean("online", false),
                lastSeen = item.str("last_seen"),
            )
        }.orEmpty()
    }

    override suspend fun getChatActivity(chatId: String): ChatActivity = withContext(Dispatchers.IO) {
        val root = JSONObject(request("GET", "/api/v1/chats/$chatId/activity"))
        val typingUsers = root.optJSONArray("typing_users")?.objects()?.map { item ->
            ChatReader(
                id = item.str("id"),
                name = item.str("name"),
                avatarUrl = absoluteMedia(item.str("avatar_url")),
            )
        }.orEmpty()
        ChatActivity(
            kind = root.str("kind").ifBlank { "direct" },
            online = root.optBoolean("online", false),
            lastSeen = root.str("last_seen"),
            typing = root.optBoolean("typing", false),
            typingUsers = typingUsers,
        )
    }

    override suspend fun sendTyping(chatId: String, typing: Boolean) = withContext(Dispatchers.IO) {
        request("POST", "/api/v1/chats/$chatId/typing", body = JSONObject().put("typing", typing))
        Unit
    }

    override suspend fun streamEvents(onEvent: (RealtimeEvent) -> Unit) = withContext(Dispatchers.IO) {
        if (!foregroundActive) return@withContext
        val base = configuredBaseUrl()
        ensureAllowedBaseUrl(base)
        val authToken = token(base) ?: throw ApiException("Требуется вход", 401)
        val connection = (URL(base + "/api/v1/events").openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 7000
            readTimeout = 0
            useCaches = false
            instanceFollowRedirects = false
            setRequestProperty("Accept", "text/event-stream")
            setRequestProperty("Cache-Control", "no-cache")
            setRequestProperty("Authorization", "Bearer $authToken")
            setRequestProperty("X-Device-Name", deviceLabel())
            setRequestProperty("X-Device-Id", deviceId())
        }
        activeEventStream = connection
        val handle = currentCoroutineContext()[Job]?.invokeOnCompletion { runCatching { connection.disconnect() } }
        try {
            val code = connection.responseCode
            if (code !in 200..299) {
                if (code == 401) unauthorizedListener?.invoke()
                throw apiException(code, "")
            }
            connection.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                var eventType = ""
                val data = StringBuilder()
                while (foregroundActive) {
                    val line = reader.readLine() ?: break
                    when {
                        line.startsWith("event:") -> eventType = line.removePrefix("event:").trim()
                        line.startsWith("data:") -> data.append(line.removePrefix("data:").trim())
                        line.isBlank() -> {
                            if (eventType.isNotBlank()) {
                                val obj = runCatching { JSONObject(data.toString()) }.getOrNull() ?: JSONObject()
                                val event = when (eventType) {
                                    "message" -> RealtimeEvent("message", chatId = obj.str("chat_id"))
                                    "typing" -> RealtimeEvent(
                                        "typing", chatId = obj.str("chat_id"), personId = obj.str("person_id"),
                                        typing = obj.optBoolean("typing", false),
                                    )
                                    "presence" -> RealtimeEvent(
                                        "presence", personId = obj.str("id"), online = obj.optBoolean("online", false),
                                    )
                                    "notification" -> RealtimeEvent("notification")
                                    "ready" -> RealtimeEvent("ready")
                                    "content_updated" -> RealtimeEvent("content_updated")
                                    else -> null
                                }
                                if (event != null) onEvent(event)
                            }
                            eventType = ""
                            data.clear()
                            if (!foregroundActive) break
                        }
                    }
                }
            }
        } finally {
            activeEventStream = null
            handle?.dispose()
            runCatching { connection.disconnect() }
        }
    }

    override suspend fun getMutedPeople(): List<Person> = withContext(Dispatchers.IO) {
        val root = JSONObject(request("GET", "/api/v1/me/muted"))
        root.optJSONArray("items")?.objects()?.map { item ->
            val id = item.str("id")
            val name = item.str("name")
            Person(
                id = id, name = name, role = "attendee", company = "", position = "", bio = "",
                avatarUrl = absoluteMedia(item.str("avatar_url")),
            )
        }.orEmpty()
    }

    override suspend fun mutePerson(personId: String) = withContext(Dispatchers.IO) {
        request("POST", "/api/v1/me/muted/$personId")
        Unit
    }

    override suspend fun unmutePerson(personId: String) = withContext(Dispatchers.IO) {
        request("DELETE", "/api/v1/me/muted/$personId")
        Unit
    }

    override fun claimNotificationDelivery(id: String): Boolean = synchronized(this) {
        val key = "delivered_system_notifications"
        val seen = prefs.getStringSet(key, emptySet()).orEmpty()
        if (id in seen) return@synchronized false
        prefs.edit().putStringSet(key, seen + id).apply()
        true
    }

    override fun showSystemNotification(title: String, body: String) {
        try {
            if (Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(appContext, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                return
            }
            val manager = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val channelId = "sirius_notifications_v2"
            if (Build.VERSION.SDK_INT >= 26) {
                manager.createNotificationChannel(
                    NotificationChannel(channelId, "Уведомления Саммита", NotificationManager.IMPORTANCE_HIGH).apply {
                        description = "Сообщения, встречи и события Саммита"
                        enableVibration(true)
                    }
                )
            }
            val launchIntent = appContext.packageManager.getLaunchIntentForPackage(appContext.packageName)
            val pending = launchIntent?.let {
                android.app.PendingIntent.getActivity(
                    appContext, 0, it,
                    android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE,
                )
            }
            val notification = NotificationCompat.Builder(appContext, channelId)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(title)
                .setContentText(body)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setDefaults(NotificationCompat.DEFAULT_ALL)
                .setAutoCancel(true)
                .apply { if (pending != null) setContentIntent(pending) }
                .build()
            manager.notify((System.currentTimeMillis() % Int.MAX_VALUE).toInt(), notification)
        } catch (_: Exception) {
        }
    }

    override suspend fun getFavorites(): List<FavoriteRef> = withContext(Dispatchers.IO) {
        val root = JSONObject(request("GET", "/api/v1/favorites"))
        root.array("items").objects().map {
            FavoriteRef(kind = it.str("kind"), itemId = it.str("item_id"))
        }
    }

    override suspend fun saveFavorites(items: List<FavoriteRef>) = withContext(Dispatchers.IO) {
        val array = JSONArray()
        items.forEach {
            array.put(JSONObject().put("kind", it.kind).put("item_id", it.itemId))
        }
        request("PUT", "/api/v1/favorites", body = JSONObject().put("items", array))
        Unit
    }

    override suspend fun setSessionScheduled(sessionId: String, included: Boolean): SessionItem = withContext(Dispatchers.IO) {
        parseSession(JSONObject(request("PUT", "/api/v1/schedule/$sessionId", body = JSONObject().put("included", included))))
    }

    override suspend fun getChats(): List<ChatSummary> = withContext(Dispatchers.IO) {
        val accountId = currentAccountId()
        try {
            val raw = request("GET", "/api/v1/chats")
            chatCache.saveChats(accountId, raw)
            JSONArray(raw).objects().map(::parseChat)
        } catch (e: ApiException) {
            if (e.code == 0) {
                val cached = chatCache.loadChatsJson(accountId)
                if (!cached.isNullOrBlank()) {
                    markCacheFallback()
                    return@withContext JSONArray(cached).objects().map(::parseChat)
                }
            }
            throw e
        }
    }

    override suspend fun getMessages(chatId: String): List<ChatMessage> = withContext(Dispatchers.IO) {
        val accountId = currentAccountId()
        try {
            // P0-12: Fetch latest messages via tail pagination (`limit=200`) and walk backwards
            // with `before_id` cursor so messages #101+ are never truncated and `markThreadRead`
            // receives the real latest message ID.
            var pageSize = MESSAGES_PAGE_SIZE
            val firstRaw = try {
                request("GET", "/api/v1/chats/$chatId/messages?limit=$pageSize")
            } catch (e: ApiException) {
                if (e.code == 422 && pageSize > 100) {
                    pageSize = 100
                    request("GET", "/api/v1/chats/$chatId/messages?limit=$pageSize")
                } else {
                    throw e
                }
            }
            val mergedById = LinkedHashMap<Long, JSONObject>()
            val firstPage = JSONArray(firstRaw).objects()
            firstPage.forEach { obj ->
                val id = obj.optLong("id", 0L)
                if (id > 0L) mergedById[id] = obj
            }

            var lastPageSize = firstPage.size
            var pagesLoaded = 1
            while (lastPageSize >= pageSize && pagesLoaded < MESSAGES_MAX_PAGES) {
                val oldestId = mergedById.keys.minOrNull() ?: break
                if (oldestId <= 1L) break
                val olderRaw = try {
                    request("GET", "/api/v1/chats/$chatId/messages?limit=$pageSize&before_id=$oldestId")
                } catch (_: Exception) {
                    break
                }
                val olderPage = JSONArray(olderRaw).objects()
                if (olderPage.isEmpty()) break
                var added = 0
                olderPage.forEach { obj ->
                    val id = obj.optLong("id", 0L)
                    if (id > 0L && !mergedById.containsKey(id)) {
                        mergedById[id] = obj
                        added++
                    }
                }
                if (added == 0) break
                lastPageSize = olderPage.size
                pagesLoaded++
            }

            val orderedObjects = mergedById.entries.sortedBy { it.key }.map { it.value }
            val mergedArray = JSONArray()
            orderedObjects.forEach { mergedArray.put(it) }
            chatCache.saveMessages(accountId, chatId, mergedArray.toString(), replaceExisting = true)
            orderedObjects.map(::parseMessage)
        } catch (e: ApiException) {
            if (e.code == 0) {
                val cached = chatCache.loadMessagesJson(accountId, chatId, limit = MESSAGES_PAGE_SIZE * MESSAGES_MAX_PAGES)
                if (!cached.isNullOrBlank()) {
                    markCacheFallback()
                    return@withContext JSONArray(cached).objects().map(::parseMessage)
                }
            }
            throw e
        }
    }

    override suspend fun sendMessage(chatId: String, text: String, replyToId: Long?, forwardedFrom: String?, clientMessageId: String?): ChatMessage = withContext(Dispatchers.IO) {
        val body = JSONObject().put("text", text.trim())
        if (replyToId != null) body.put("reply_to_id", replyToId)
        if (!forwardedFrom.isNullOrBlank()) body.put("forwarded_from", forwardedFrom.trim())
        if (!clientMessageId.isNullOrBlank()) body.put("client_message_id", clientMessageId)
        val raw = request("POST", "/api/v1/chats/$chatId/messages", body = body)
        val obj = JSONObject(raw)
        val msg = parseMessage(obj)
        chatCache.upsertMessage(currentAccountId(), chatId, msg.id, msg.createdAt, raw)
        msg
    }

    override suspend fun deleteMessage(chatId: String, messageId: Long) = withContext(Dispatchers.IO) {
        request("DELETE", "/api/v1/chats/$chatId/messages/$messageId")
        chatCache.deleteMessage(currentAccountId(), chatId, messageId)
        Unit
    }

    override suspend fun uploadChatAttachment(chatId: String, bytes: ByteArray, name: String, mime: String): ChatAttachment = withContext(Dispatchers.IO) {
        val normalizedMime = mime.substringBefore(';').trim().lowercase().let {
            if (it == "image/jpg") "image/jpeg" else it
        }
        val isSupportedImage = normalizedMime == "image/jpeg" ||
            normalizedMime == "image/png" ||
            normalizedMime == "image/webp"
        val path = if (isSupportedImage) "/api/v1/chats/$chatId/attachments" else "/api/v1/chats/$chatId/files"
        val safeMime = if (isSupportedImage) normalizedMime else normalizedMime.ifBlank { "application/octet-stream" }
        val safeName = when (normalizedMime) {
            "image/jpeg" -> "photo.jpg"
            "image/png" -> "photo.png"
            "image/webp" -> "photo.webp"
            else -> name.ifBlank { "file" }
        }
        val root = multipartJson(path, bytes, safeName, safeMime)
        ChatAttachment(
            id = root.str("attachment_id"),
            name = root.str("name").ifBlank { if (isSupportedImage) "Фото" else name.ifBlank { "Файл" } },
            mime = root.str("mime").ifBlank { safeMime },
            size = root.optLong("size", bytes.size.toLong()),
        )
    }

    override suspend fun sendAttachmentMessage(chatId: String, attachmentIds: List<String>, text: String, replyToId: Long?, forwardedFrom: String?, clientMessageId: String?): ChatMessage = withContext(Dispatchers.IO) {
        val ids = JSONArray()
        attachmentIds.forEach { ids.put(it) }
        val body = JSONObject().put("text", text.trim()).put("attachment_ids", ids)
        if (replyToId != null) body.put("reply_to_id", replyToId)
        if (!forwardedFrom.isNullOrBlank()) body.put("forwarded_from", forwardedFrom.trim())
        if (!clientMessageId.isNullOrBlank()) body.put("client_message_id", clientMessageId)
        val raw = request("POST", "/api/v1/chats/$chatId/messages", body = body)
        val obj = JSONObject(raw)
        val msg = parseMessage(obj)
        chatCache.upsertMessage(currentAccountId(), chatId, msg.id, msg.createdAt, raw)
        msg
    }

    override suspend fun downloadChatAttachment(chatId: String, attachmentId: String, isImage: Boolean): ByteArray = withContext(Dispatchers.IO) {
        val cleanAttachmentId = attachmentId.trim()
        if (cleanAttachmentId.isEmpty()) throw ApiException("Вложение не найдено", 404)
        val primary = if (isImage) {
            "/api/v1/chats/$chatId/attachments/$cleanAttachmentId"
        } else {
            "/api/v1/chats/$chatId/files/$cleanAttachmentId"
        }
        val fallback = if (isImage) {
            "/api/v1/chats/$chatId/files/$cleanAttachmentId"
        } else {
            "/api/v1/chats/$chatId/attachments/$cleanAttachmentId"
        }
        try {
            requestBytes(primary)
        } catch (e: ApiException) {
            if (e.code == 404) {
                requestBytes(fallback)
            } else {
                throw e
            }
        }
    }

    override suspend fun clearChat(chatId: String) = withContext(Dispatchers.IO) {
        request("DELETE", "/api/v1/chats/$chatId/messages")
        chatCache.clearChatMessages(currentAccountId(), chatId)
        Unit
    }

    override suspend fun markChatRead(chatId: String, lastReadId: Long) = withContext(Dispatchers.IO) {
        if (lastReadId <= 0) return@withContext
        request("PUT", "/api/v1/chats/$chatId/state", body = JSONObject().put("last_read", lastReadId))
        Unit
    }

    override suspend fun createChat(personId: String): ChatSummary = withContext(Dispatchers.IO) {
        val body = JSONObject().put("person_id", personId)
        parseChat(JSONObject(request("POST", "/api/v1/chats", body = body)))
    }

    override suspend fun getGroup(groupId: String): GroupInfo = withContext(Dispatchers.IO) {
        parseGroupInfo(JSONObject(request("GET", "/api/v1/groups/$groupId")))
    }

    override suspend fun createGroup(title: String, description: String, memberIds: List<String>): GroupInfo = withContext(Dispatchers.IO) {
        val ids = JSONArray()
        memberIds.forEach { ids.put(it) }
        val body = JSONObject().put("title", title.trim()).put("description", description.trim()).put("member_ids", ids)
        parseGroupInfo(JSONObject(request("POST", "/api/v1/groups", body = body)))
    }

    override suspend fun updateGroup(groupId: String, title: String?, description: String?): GroupInfo = withContext(Dispatchers.IO) {
        val body = JSONObject()
        if (title != null) body.put("title", title.trim())
        if (description != null) body.put("description", description.trim())
        parseGroupInfo(JSONObject(request("PATCH", "/api/v1/groups/$groupId", body = body)))
    }

    override suspend fun updateGroupPermissions(groupId: String, permissions: GroupPermissions): GroupInfo = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("edit_info", permissions.editInfo)
            .put("add_members", permissions.addMembers)
            .put("remove_members", permissions.removeMembers)
            .put("change_roles", permissions.changeRoles)
        parseGroupInfo(JSONObject(request("PATCH", "/api/v1/groups/$groupId/permissions", body = body)))
    }

    override suspend fun uploadGroupAvatar(groupId: String, bytes: ByteArray, mimeType: String): GroupInfo = withContext(Dispatchers.IO) {
        val bases = candidateBaseUrls(authenticated = true)
        var lastError: Exception? = null
        for (base in bases) {
            try {
                val text = requestMultipart(base, "/api/v1/groups/$groupId/avatar", bytes, mimeType)
                val updated = parseGroupInfo(JSONObject(text))
                clearRemoteBitmapCache()
                return@withContext updated
            } catch (e: ApiException) {
                throw e
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw ApiException("Не удалось загрузить фото группы: ${localizeUserFacingError(lastError?.message, ru = true, fallback = "ошибка сети")}")
    }

    override suspend fun addGroupMembers(groupId: String, personIds: List<String>): GroupInfo = withContext(Dispatchers.IO) {
        val ids = JSONArray()
        personIds.forEach { ids.put(it) }
        val body = JSONObject().put("person_ids", ids)
        parseGroupInfo(JSONObject(request("POST", "/api/v1/groups/$groupId/members", body = body)))
    }

    override suspend fun updateGroupMemberRole(groupId: String, personId: String, role: String): GroupInfo = withContext(Dispatchers.IO) {
        val body = JSONObject().put("role", role)
        parseGroupInfo(JSONObject(request("PATCH", "/api/v1/groups/$groupId/members/$personId", body = body)))
    }

    override suspend fun removeGroupMember(groupId: String, personId: String): GroupInfo = withContext(Dispatchers.IO) {
        parseGroupInfo(JSONObject(request("DELETE", "/api/v1/groups/$groupId/members/$personId")))
    }

    override suspend fun leaveGroup(groupId: String) = withContext(Dispatchers.IO) {
        request("POST", "/api/v1/groups/$groupId/leave", body = JSONObject())
        Unit
    }

    override suspend fun deleteGroup(groupId: String) = withContext(Dispatchers.IO) {
        request("DELETE", "/api/v1/groups/$groupId")
        Unit
    }

    override suspend fun getMeetings(): List<Meeting> = withContext(Dispatchers.IO) {
        JSONArray(request("GET", "/api/v1/meetings")).objects().map(::parseMeeting)
    }

    override suspend fun patchMeeting(meetingId: String, status: String, reason: String?): Meeting = withContext(Dispatchers.IO) {
        val body = JSONObject().put("status", status)
        if (!reason.isNullOrBlank()) body.put("reason", reason.trim())
        parseMeeting(JSONObject(request("PATCH", "/api/v1/meetings/$meetingId", body = body)))
    }

    override suspend fun getMeetingOptions(personId: String): MeetingOptions = withContext(Dispatchers.IO) {
        val root = JSONObject(request("GET", "/api/v1/meeting-options?person_id=" + java.net.URLEncoder.encode(personId, "UTF-8")))
        val busy = root.optJSONArray("busy")?.objects()?.mapNotNull { item ->
            val start = item.str("start"); val end = item.str("end")
            if (start.isBlank() || end.isBlank()) null else MeetingBusy(start, end)
        }.orEmpty()
        val available = root.optJSONObject("available")
        fun intervals(key: String): List<MeetingInterval> {
            val array = available?.optJSONArray(key)
                ?: available?.optJSONObject(key)?.optJSONArray("items")
                ?: return emptyList()
            return array.objects().mapNotNull { item ->
                val start = item.str("start"); val end = item.str("end")
                if (start.isBlank() || end.isBlank()) null else MeetingInterval(start, end)
            }
        }
        val unavail = root.optJSONObject("unavailable_all")
        val caps = root.optJSONObject("daily_cap")
        fun capOf(key: String): Int? =
            if (caps != null && caps.has(key) && !caps.isNull(key)) {
                caps.optInt(key, -1).takeIf { it > 0 }
            } else {
                null
            }
        MeetingOptions(
            busy = busy,
            selfAvailability = intervals("self"),
            peerAvailability = intervals("peer"),
            selfUnavailableAll = unavail?.boolOrDefault("self", false) ?: false,
            peerUnavailableAll = unavail?.boolOrDefault("peer", false) ?: false,
            selfDailyCap = capOf("self"),
            peerDailyCap = capOf("peer"),
        )
    }

    override suspend fun getAvailableTables(date: String, time: String): List<MeetingTableSlot> = withContext(Dispatchers.IO) {
        val cleanDate = date.trim()
        val cleanTime = time.trim().take(5)
        if (cleanDate.isEmpty() || cleanTime.isEmpty()) return@withContext emptyList()
        val path = "/api/v1/meetings/tables/available?date=${encodeQuery(cleanDate)}&time=${encodeQuery(cleanTime)}"
        val raw = request("GET", path)
        parseJsonItems(raw).mapNotNull { item ->
            val tableId = item.firstStr("table_id", "tableId", "id")
            if (tableId.isBlank()) null else MeetingTableSlot(
                tableId = tableId,
                label = item.str("label"),
                zone = item.str("zone").ifBlank { "Партнёринг" },
                capacity = item.optInt("capacity", 2),
                available = item.optBoolean("available", true),
            )
        }
    }

    override suspend fun createMeeting(
        personId: String,
        startsAt: String,
        location: String,
        title: String,
        message: String,
        tableId: String,
    ): Meeting = createMeeting(
        personId = personId,
        startsAt = startsAt,
        location = location,
        title = title,
        message = message,
        tableId = tableId,
        customLocation = tableId.trim().equals("custom", ignoreCase = true) ||
            tableId.trim().equals("none", ignoreCase = true),
    )

    override suspend fun createMeeting(
        personId: String,
        startsAt: String,
        location: String,
        title: String,
        message: String,
        tableId: String,
        customLocation: Boolean,
    ): Meeting = withContext(Dispatchers.IO) {
        val cleanTableId = if (customLocation) "custom" else tableId.trim()
        val body = JSONObject()
            .put("person_id", personId)
            .put("starts_at", startsAt)
            .put("location", location)
            .put("title", title)
            .put("message", message)
            .put("custom_location", customLocation)
        if (cleanTableId.isNotBlank()) body.put("table_id", cleanTableId)
        parseMeeting(JSONObject(request("POST", "/api/v1/meetings", body = body)))
    }

    override suspend fun counterMeeting(
        meetingId: String,
        startsAt: String,
        location: String,
        title: String,
        message: String,
        tableId: String,
    ): Meeting = counterMeeting(
        meetingId = meetingId,
        startsAt = startsAt,
        location = location,
        title = title,
        message = message,
        tableId = tableId,
        customLocation = tableId.trim().equals("custom", ignoreCase = true) ||
            tableId.trim().equals("none", ignoreCase = true),
    )

    override suspend fun counterMeeting(
        meetingId: String,
        startsAt: String,
        location: String,
        title: String,
        message: String,
        tableId: String,
        customLocation: Boolean,
    ): Meeting = withContext(Dispatchers.IO) {
        val cleanTableId = if (customLocation) "custom" else tableId.trim()
        val body = JSONObject()
            .put("starts_at", startsAt)
            .put("location", location)
            .put("title", title)
            .put("message", message)
            .put("custom_location", customLocation)
        if (cleanTableId.isNotBlank()) body.put("table_id", cleanTableId)
        parseMeeting(JSONObject(request("POST", "/api/v1/meetings/$meetingId/counter", body = body)))
    }

    // ---------------------------------------------------------------------
    // Recommendations, Interest Profiling & Hybrid Vector Pack
    // ---------------------------------------------------------------------

    override suspend fun getInterestProfile(): InterestProfile = withContext(Dispatchers.IO) {
        val accountId = currentAccountId()
        try {
            val raw = request("GET", "/api/v1/recsys/profile")
            chatCache.saveSnapshot(accountId, ChatCache.SNAPSHOT_INTEREST_PROFILE, raw)
            parseInterestProfile(JSONObject(raw))
        } catch (e: ApiException) {
            if (e.code == 404) {
                val profile = runCatching { getProfile() }.getOrNull()
                return@withContext InterestProfile(
                    personaRole = profile?.category.orEmpty(),
                    interests = profile?.interests.orEmpty(),
                    inferredFromMetadata = true,
                )
            }
            if (e.code == 0) {
                val cached = chatCache.loadSnapshot(accountId, ChatCache.SNAPSHOT_INTEREST_PROFILE)
                if (!cached.isNullOrBlank()) {
                    markCacheFallback()
                    return@withContext parseInterestProfile(JSONObject(cached))
                }
            }
            throw e
        }
    }

    override suspend fun updateInterestProfile(profile: InterestProfile): InterestProfile = withContext(Dispatchers.IO) {
        val body = JSONObject()
        val normalizedPersona = normalizeRecsysPersona(profile.personaRole)
        if (normalizedPersona != null) body.put("persona", normalizedPersona)
        body.put("seeking_intents", JSONArray(profile.seekingIntents.ifEmpty { profile.goals }.take(10)))
        body.put("offering_intents", JSONArray(profile.offeringIntents.take(10)))
        val validStages = profile.stageFocus.mapNotNull(::normalizeRecsysStage).distinct().take(4)
        body.put("dev_stages", JSONArray(validStages))
        body.put("modalities", JSONArray(profile.modalities.ifEmpty { profile.interests }.distinct().take(5)))
        body.put("therapeutic_areas", JSONArray(profile.therapeuticAreas.distinct().take(5)))
        body.put("skip_onboarding", profile.onboardingSkipped)
        val raw = try {
            request("PUT", "/api/v1/recsys/profile", body = body)
        } catch (e: ApiException) {
            if (e.code == 404) {
                if (profile.interests.isNotEmpty()) {
                    runCatching { patchOwnProfile(OwnProfilePatch(interests = profile.interests)) }
                }
                chatCache.saveSnapshot(currentAccountId(), ChatCache.SNAPSHOT_INTEREST_PROFILE, body.toString())
                return@withContext profile
            }
            throw e
        }
        chatCache.saveSnapshot(currentAccountId(), ChatCache.SNAPSHOT_INTEREST_PROFILE, raw)
        parseInterestProfile(JSONObject(raw))
    }

    override suspend fun getRecommendedPeople(limit: Int): RecPeopleResponse = withContext(Dispatchers.IO) {
        val accountId = currentAccountId()
        val safeLimit = limit.coerceIn(1, 5)
        try {
            val raw = request("GET", "/api/v1/recsys/people?limit=$safeLimit")
            chatCache.saveSnapshot(accountId, ChatCache.SNAPSHOT_REC_PEOPLE, raw)
            parseRecPeopleResponse(raw)
        } catch (e: ApiException) {
            if (e.code == 0) {
                val cached = chatCache.loadSnapshot(accountId, ChatCache.SNAPSHOT_REC_PEOPLE)
                if (!cached.isNullOrBlank()) {
                    markCacheFallback()
                    return@withContext parseRecPeopleResponse(cached)
                }
            }
            throw e
        }
    }

    override suspend fun getRecommendedSessions(limit: Int): List<RecSessionCard> = withContext(Dispatchers.IO) {
        val accountId = currentAccountId()
        val safeLimit = limit.coerceIn(1, 50)
        try {
            val raw = request("GET", "/api/v1/recsys/sessions?limit=$safeLimit")
            chatCache.saveSnapshot(accountId, ChatCache.SNAPSHOT_REC_SESSIONS, raw)
            parseJsonItems(raw).map(::parseRecSessionCard)
        } catch (e: ApiException) {
            if (e.code == 0) {
                val cached = chatCache.loadSnapshot(accountId, ChatCache.SNAPSHOT_REC_SESSIONS)
                if (!cached.isNullOrBlank()) {
                    markCacheFallback()
                    return@withContext parseJsonItems(cached).map(::parseRecSessionCard)
                }
            }
            throw e
        }
    }

    override suspend fun getRecommendedPartners(limit: Int): List<RecPartnerCard> = withContext(Dispatchers.IO) {
        val accountId = currentAccountId()
        val safeLimit = limit.coerceIn(1, 30)
        try {
            val raw = request("GET", "/api/v1/recsys/partners?limit=$safeLimit")
            chatCache.saveSnapshot(accountId, ChatCache.SNAPSHOT_REC_PARTNERS, raw)
            parseJsonItems(raw).map(::parseRecPartnerCard)
        } catch (e: ApiException) {
            if (e.code == 0) {
                val cached = chatCache.loadSnapshot(accountId, ChatCache.SNAPSHOT_REC_PARTNERS)
                if (!cached.isNullOrBlank()) {
                    markCacheFallback()
                    return@withContext parseJsonItems(cached).map(::parseRecPartnerCard)
                }
            }
            throw e
        }
    }

    override suspend fun sendRecFeedback(request: RecFeedbackRequest) = withContext(Dispatchers.IO) {
        val normalizedAction = when (request.action.trim().lowercase()) {
            "hide", "save", "like", "view", "skip", "meeting_pulse" -> request.action.trim().lowercase()
            "click", "impression" -> "view"
            "book", "intro" -> "like"
            else -> "hide"
        }
        val normalizedReason = when ((request.hideReason?.code ?: request.reasonCode).trim().lowercase()) {
            "already_know" -> "already_know"
            "wrong_role_stage" -> "wrong_role_stage"
            "no_time_today" -> "no_time_today"
            "not_my_topic", "wrong_topic" -> "not_my_topic"
            else -> ""
        }
        val normalizedKind = when (request.entityKind.trim().lowercase()) {
            "person", "session", "partner", "news" -> request.entityKind.trim().lowercase()
            else -> "person"
        }
        val meta = JSONObject()
        if (request.surface.isNotBlank()) meta.put("surface", request.surface.trim())
        if (request.comment.isNotBlank()) meta.put("comment", request.comment.trim())
        request.score?.let { meta.put("score", it) }

        val body = JSONObject()
            .put("target_id", request.targetId.trim())
            .put("action", normalizedAction)
            .put("reason", normalizedReason)
            .put("target_kind", normalizedKind)
            .put("meta", meta)
        request.dwellMs?.let { body.put("dwell_ms", it.coerceIn(0L, 3_600_000L)) }
        try {
            request("POST", "/api/v1/recsys/feedback", body = body)
        } catch (e: ApiException) {
            if (e.code == 404 && normalizedAction == "hide" && normalizedKind == "person") {
                hideRecommendation(request.targetId)
            } else {
                throw e
            }
        }
        Unit
    }

    override suspend fun getIcebreakers(targetId: String): List<IcebreakerDraft> = withContext(Dispatchers.IO) {
        val raw = request("GET", "/api/v1/recsys/icebreakers/${encodePathSegment(targetId)}")
        parseIcebreakersPayload(raw)
    }

    override suspend fun downloadVectorPack(): ByteArray = withContext(Dispatchers.IO) {
        val accountId = currentAccountId()
        val cached = chatCache.loadVectorPack(accountId)
        if (!hasNetwork()) {
            if (cached != null) {
                markCacheFallback()
                return@withContext cached.bytes
            }
            throw ApiException("Нет подключения к интернету. Проверьте соединение и попробуйте снова.", 0)
        }
        val path = "/api/v1/recsys/vector-pack"
        val bases = candidateBaseUrls(authenticated = true)
        var lastError: Exception? = null
        for (base in bases) {
            var connection: HttpURLConnection? = null
            try {
                ensureAllowedBaseUrl(base)
                val authToken = token(base) ?: throw ApiException("Требуется вход", 401)
                connection = (URL(base + path).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 7000
                    readTimeout = 30000
                    useCaches = false
                    instanceFollowRedirects = false
                    setRequestProperty("Accept", "application/octet-stream")
                    setRequestProperty("Cache-Control", "no-cache")
                    setRequestProperty("Authorization", "Bearer $authToken")
                    setRequestProperty("X-Device-Name", deviceLabel())
                    setRequestProperty("X-Device-Id", deviceId())
                    if (!cached?.etag.isNullOrBlank()) {
                        setRequestProperty("If-None-Match", cached!!.etag)
                    }
                }
                val code = connection.responseCode
                if (code == 304 && cached != null) {
                    return@withContext cached.bytes
                }
                if (code !in 200..299) {
                    val text = connection.errorStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                    if (code == 401) unauthorizedListener?.invoke()
                    throw apiException(code, text)
                }
                val bytes = connection.inputStream.use { it.readBytes() }
                val etag = connection.getHeaderField("ETag").orEmpty()
                val revision = connection.getHeaderField("X-SBSV-Count").orEmpty()
                val modelRevision = connection.getHeaderField("X-SBSV-Dim").orEmpty()
                if (bytes.isNotEmpty()) {
                    chatCache.saveVectorPack(
                        userId = accountId,
                        bytes = bytes,
                        revision = revision,
                        modelRevision = modelRevision,
                        etag = etag,
                    )
                }
                return@withContext bytes
            } catch (e: ApiException) {
                throw e
            } catch (e: Exception) {
                lastError = e
            } finally {
                connection?.disconnect()
            }
        }
        if (cached != null) {
            markCacheFallback()
            return@withContext cached.bytes
        }
        throw ApiException("Не удалось скачать пакет рекомендаций: ${localizeUserFacingError(lastError?.message, ru = true, fallback = "ошибка сети")}")
    }

    // ---------------------------------------------------------------------
    // Polls, Session Q&A & Session Ratings
    // ---------------------------------------------------------------------

    override suspend fun getPolls(): List<PollItem> = withContext(Dispatchers.IO) {
        val accountId = currentAccountId()
        try {
            val raw = request("GET", "/api/v1/polls")
            chatCache.saveSnapshot(accountId, ChatCache.SNAPSHOT_POLLS, raw)
            parseJsonItems(raw).map(::parsePoll)
        } catch (e: ApiException) {
            if (e.code == 0) {
                val cached = chatCache.loadSnapshot(accountId, ChatCache.SNAPSHOT_POLLS)
                if (!cached.isNullOrBlank()) {
                    markCacheFallback()
                    return@withContext parseJsonItems(cached).map(::parsePoll)
                }
            }
            throw e
        }
    }

    override suspend fun votePoll(pollId: String, optionId: String): PollItem = withContext(Dispatchers.IO) {
        val body = JSONObject().put("option_id", optionId.trim())
        val root = JSONObject(request("POST", "/api/v1/polls/${encodePathSegment(pollId)}/vote", body = body))
        parsePoll(root.obj("poll") ?: root)
    }

    override suspend fun getSessionQa(sessionId: String): List<SessionQaItem> = withContext(Dispatchers.IO) {
        val encoded = encodePathSegment(sessionId)
        val raw = try {
            request("GET", "/api/v1/sessions/$encoded/qa")
        } catch (e: ApiException) {
            if (e.code == 404) {
                request("GET", "/api/v1/sessions/$encoded/questions")
            } else {
                throw e
            }
        }
        parseJsonItems(raw).map { parseSessionQa(it, fallbackSessionId = sessionId) }
    }

    override suspend fun postSessionQa(sessionId: String, text: String, anonymous: Boolean): SessionQaItem = withContext(Dispatchers.IO) {
        val encoded = encodePathSegment(sessionId)
        val cleanText = text.trim()
        val body = JSONObject().put("text", cleanText).put("anonymous", anonymous)
        val raw = try {
            request("POST", "/api/v1/sessions/$encoded/qa", body = body)
        } catch (e: ApiException) {
            if (e.code == 404) {
                request("POST", "/api/v1/sessions/$encoded/questions", body = JSONObject().put("text", cleanText))
            } else {
                throw e
            }
        }
        parseSessionQa(JSONObject(raw), fallbackSessionId = sessionId)
    }

    override suspend fun upvoteSessionQa(sessionId: String, qaId: String): SessionQaItem = withContext(Dispatchers.IO) {
        val raw = request(
            "POST",
            "/api/v1/sessions/${encodePathSegment(sessionId)}/qa/${encodePathSegment(qaId)}/upvote",
            body = JSONObject(),
        )
        parseSessionQa(JSONObject(raw), fallbackSessionId = sessionId)
    }

    override suspend fun getSessionRating(sessionId: String): SessionRatingSummary = withContext(Dispatchers.IO) {
        val raw = request("GET", "/api/v1/sessions/${encodePathSegment(sessionId)}/rating")
        parseSessionRating(JSONObject(raw), fallbackSessionId = sessionId)
    }

    override suspend fun rateSession(sessionId: String, stars: Int, comment: String): SessionRatingSummary = withContext(Dispatchers.IO) {
        val path = "/api/v1/sessions/${encodePathSegment(sessionId)}/rating"
        val boundedStars = stars.coerceIn(1, 5)
        val cleanComment = comment.trim()
        val postBody = JSONObject().put("stars", boundedStars).put("comment", cleanComment)
        val raw = try {
            request("POST", path, body = postBody)
        } catch (e: ApiException) {
            if (e.code == 404 || e.code == 405) {
                request("PUT", path, body = JSONObject().put("value", boundedStars))
            } else {
                throw e
            }
        }
        val parsed = parseSessionRating(JSONObject(raw), fallbackSessionId = sessionId)
        if (parsed.myComment.isBlank() && cleanComment.isNotEmpty()) {
            parsed.copy(myComment = cleanComment)
        } else {
            parsed
        }
    }

    // ---------------------------------------------------------------------
    // Partners & Exhibitor Booths
    // ---------------------------------------------------------------------

    override suspend fun getPartners(query: String, category: String): List<PartnerBoothItem> = withContext(Dispatchers.IO) {
        val accountId = currentAccountId()
        val cleanQuery = query.trim()
        val cleanCategory = category.trim()
        val params = mutableListOf<String>()
        if (cleanQuery.isNotEmpty()) params += "q=${encodeQuery(cleanQuery)}"
        if (cleanCategory.isNotEmpty()) params += "category=${encodeQuery(cleanCategory)}"
        val path = if (params.isEmpty()) "/api/v1/partners" else "/api/v1/partners?${params.joinToString("&")}"
        try {
            val raw = request("GET", path)
            if (params.isEmpty()) chatCache.saveSnapshot(accountId, ChatCache.SNAPSHOT_PARTNERS, raw)
            parseJsonItems(raw).map(::parsePartnerBooth)
        } catch (e: ApiException) {
            if (e.code == 404) {
                val fallback = runCatching {
                    if (token() != null) loadBootstrap().partners else loadPublicBootstrap().partners
                }.getOrDefault(emptyList())
                return@withContext filterPartnersLocally(fallback, cleanQuery, cleanCategory)
            }
            if (e.code == 0) {
                val cached = chatCache.loadSnapshot(accountId, ChatCache.SNAPSHOT_PARTNERS)
                if (!cached.isNullOrBlank()) {
                    markCacheFallback()
                    val all = parseJsonItems(cached).map(::parsePartnerBooth)
                    return@withContext filterPartnersLocally(all, cleanQuery, cleanCategory)
                }
            }
            throw e
        }
    }

    private fun filterPartnersLocally(
        items: List<PartnerBoothItem>,
        query: String,
        category: String,
    ): List<PartnerBoothItem> {
        return items.filter { item ->
            val matchesCat = category.isBlank() ||
                item.category.equals(category, ignoreCase = true) ||
                item.orgType.equals(category, ignoreCase = true)
            val matchesQuery = query.isBlank() ||
                item.name.contains(query, ignoreCase = true) ||
                item.description.contains(query, ignoreCase = true) ||
                item.boothNumber.contains(query, ignoreCase = true) ||
                item.tags.any { it.contains(query, ignoreCase = true) }
            matchesCat && matchesQuery
        }
    }

    override suspend fun togglePartnerBookmark(partnerId: String): Boolean = withContext(Dispatchers.IO) {
        try {
            val root = JSONObject(
                request("POST", "/api/v1/partners/${encodePathSegment(partnerId)}/bookmark", body = JSONObject()),
            )
            root.optBoolean("bookmarked", true)
        } catch (e: ApiException) {
            if (e.code == 404) {
                val current = getFavorites()
                val ref = FavoriteRef(kind = "partners", itemId = partnerId)
                val exists = current.any { it.kind == ref.kind && it.itemId == ref.itemId }
                val updated = if (exists) current.filterNot { it.kind == ref.kind && it.itemId == ref.itemId } else current + ref
                saveFavorites(updated)
                return@withContext !exists
            }
            throw e
        }
    }

    private fun splitPartnerTopicAndNotes(rawTopic: String): Pair<String, String> {
        val clean = rawTopic.trim()
        if (clean.isEmpty()) return "BD" to ""
        val prefixMatch = Regex(
            """^(BD|R&D|HR|GMP)\s*[:\-–—]\s*([\s\S]*)$""",
            RegexOption.IGNORE_CASE,
        ).find(clean)
        if (prefixMatch != null) {
            val specialty = prefixMatch.groupValues[1].uppercase()
            val notes = prefixMatch.groupValues[2].trim().take(1000)
            return specialty to notes
        }
        if (clean.equals("BD", ignoreCase = true) ||
            clean.equals("R&D", ignoreCase = true) ||
            clean.equals("HR", ignoreCase = true) ||
            clean.equals("GMP", ignoreCase = true)
        ) {
            return clean.uppercase() to ""
        }
        return if (clean.length <= 120) {
            clean to ""
        } else {
            clean.take(120).trimEnd() to clean.take(1000)
        }
    }

    override suspend fun bookPartnerSlot(
        partnerId: String,
        date: String,
        time: String,
        topic: String,
    ): Meeting = withContext(Dispatchers.IO) {
        val cleanDate = date.trim()
        val cleanTime = time.trim()
        val slotStart = when {
            cleanTime.contains("T") -> cleanTime
            cleanTime.length == 5 -> "${cleanDate}T${cleanTime}:00+03:00"
            cleanTime.length >= 8 -> "${cleanDate}T${cleanTime}+03:00"
            else -> "${cleanDate}T10:00:00+03:00"
        }
        // P1-35: Separate specialty token (`BD`/`R&D`/`HR`/`GMP`) from free-text `notes`
        // so `topic` stays <= 120 chars (avoiding HTTP 422) and HR/R&D routing is never skewed.
        val (resolvedTopic, resolvedNotes) = splitPartnerTopicAndNotes(topic)
        val body = JSONObject()
            .put("slot_start", slotStart)
            .put("topic", resolvedTopic)
            .put("notes", resolvedNotes)
        val root = JSONObject(request("POST", "/api/v1/partners/${encodePathSegment(partnerId)}/book-slot", body = body))
        parsePartnerBookingAsMeeting(root, partnerId)
    }

    // ---------------------------------------------------------------------
    // Digital QR Badge, Scanner & Contacts
    // ---------------------------------------------------------------------

    override suspend fun getQrToken(): QrBadgePayload = getMyQrBadge()

    override suspend fun getMyQrBadge(): QrBadgePayload = withContext(Dispatchers.IO) {
        val accountId = currentAccountId()
        try {
            val raw = request("GET", "/api/v1/qr/my-badge")
            chatCache.saveSnapshot(accountId, ChatCache.SNAPSHOT_QR_BADGE, raw)
            parseQrBadge(JSONObject(raw))
        } catch (e: ApiException) {
            if (e.code == 0) {
                val cached = chatCache.loadSnapshot(accountId, ChatCache.SNAPSHOT_QR_BADGE)
                if (!cached.isNullOrBlank()) {
                    markCacheFallback()
                    return@withContext parseQrBadge(JSONObject(cached))
                }
            }
            throw e
        }
    }

    override suspend fun scanQrToken(token: String, context: String, meetingId: String?): QrScanResult = withContext(Dispatchers.IO) {
        val normalizedContext = when (context.trim().lowercase()) {
            "booth" -> "booth"
            "meeting_checkin", "meeting" -> "meeting_checkin"
            else -> "contact"
        }
        val body = JSONObject()
            .put("token", token.trim())
            .put("context", normalizedContext)
        if (!meetingId.isNullOrBlank()) body.put("meeting_id", meetingId.trim())
        val root = JSONObject(request("POST", "/api/v1/qr/scan", body = body))
        parseQrScanResult(root)
    }

    override suspend fun getQrContacts(): List<QrContactItem> = withContext(Dispatchers.IO) {
        val accountId = currentAccountId()
        try {
            val raw = request("GET", "/api/v1/qr/contacts")
            chatCache.saveSnapshot(accountId, ChatCache.SNAPSHOT_QR_CONTACTS, raw)
            parseJsonItems(raw).map(::parseQrContact)
        } catch (e: ApiException) {
            if (e.code == 0) {
                val cached = chatCache.loadSnapshot(accountId, ChatCache.SNAPSHOT_QR_CONTACTS)
                if (!cached.isNullOrBlank()) {
                    markCacheFallback()
                    return@withContext parseJsonItems(cached).map(::parseQrContact)
                }
            }
            throw e
        }
    }

    // ---------------------------------------------------------------------
    // Meeting Availability & Dynamic Event Components
    // ---------------------------------------------------------------------

    override suspend fun getMyAvailability(): List<AvailabilitySlot> =
        getMyAvailabilitySettings().slots

    override suspend fun updateMyAvailability(slots: List<AvailabilitySlot>): List<AvailabilitySlot> =
        updateMyAvailabilitySettings(slots, null).slots

    override suspend fun getMyAvailabilitySettings(): AvailabilitySettings = withContext(Dispatchers.IO) {
        val accountId = currentAccountId()
        try {
            val raw = request("GET", "/api/v1/meeting-availability")
            chatCache.saveSnapshot(accountId, ChatCache.SNAPSHOT_AVAILABILITY, raw)
            parseAvailabilitySettings(raw)
        } catch (e: ApiException) {
            if (e.code == 0) {
                val cached = chatCache.loadSnapshot(accountId, ChatCache.SNAPSHOT_AVAILABILITY)
                if (!cached.isNullOrBlank()) {
                    markCacheFallback()
                    return@withContext parseAvailabilitySettings(cached)
                }
            }
            throw e
        }
    }

    override suspend fun updateMyAvailabilitySettings(
        slots: List<AvailabilitySlot>,
        dailyCap: Int?,
    ): AvailabilitySettings = withContext(Dispatchers.IO) {
        val items = JSONArray()
        slots.filter { it.available && it.start.isNotBlank() && it.end.isNotBlank() }.forEach { slot ->
            items.put(JSONObject().put("start", slot.start.trim()).put("end", slot.end.trim()))
        }
        val body = JSONObject().put("items", items)
        dailyCap?.coerceIn(1, 50)?.let { body.put("daily_cap", it) }
        val raw = request("PUT", "/api/v1/meeting-availability", body = body)
        chatCache.saveSnapshot(currentAccountId(), ChatCache.SNAPSHOT_AVAILABILITY, raw)
        parseAvailabilitySettings(raw)
    }

    override suspend fun getEventComponents(): List<EventComponentFlag> = withContext(Dispatchers.IO) {
        val accountId = currentAccountId()
        try {
            val raw = request("GET", "/api/v1/config/components", token = null)
            chatCache.saveSnapshot(accountId, ChatCache.SNAPSHOT_COMPONENTS, raw)
            parseJsonItems(raw).map(::parseEventComponent)
        } catch (e: ApiException) {
            if (e.code == 0) {
                val cached = chatCache.loadSnapshot(accountId, ChatCache.SNAPSHOT_COMPONENTS)
                if (!cached.isNullOrBlank()) {
                    markCacheFallback()
                    return@withContext parseJsonItems(cached).map(::parseEventComponent)
                }
            }
            throw e
        }
    }

    // ---------------------------------------------------------------------
    // HTTP
    // ---------------------------------------------------------------------

    private fun request(
        method: String,
        path: String,
        body: JSONObject? = null,
        token: String? = token(),
    ): String = requestWithBase(method, path, body, token).second

    private fun requestWithBase(
        method: String,
        path: String,
        body: JSONObject? = null,
        token: String? = token(),
    ): Pair<String, String> {
        val bases = candidateBaseUrls(authenticated = token != null)
        var lastConnectionError: Exception? = null
        for (base in bases) {
            try {
                val result = requestOnce(base, method, path, body, token)
                if (token == null && base != configuredBaseUrl()) setBaseUrl(base)
                return base to result
            } catch (e: ApiException) {
                if (e.code == 0 && method == "GET" && cacheableGet(path)) {
                    val cached = readHttpCache(path)
                    if (cached != null) {
                        markCacheFallback()
                        return base to cached
                    }
                }
                throw e
            } catch (e: ConnectException) {
                lastConnectionError = e
            } catch (e: SocketTimeoutException) {
                lastConnectionError = e
            } catch (e: UnknownHostException) {
                lastConnectionError = e
            } catch (e: Exception) {
                lastConnectionError = e
            }
        }
        if (method == "GET" && cacheableGet(path)) {
            val cached = readHttpCache(path)
            if (cached != null) {
                markCacheFallback()
                return configuredBaseUrl() to cached
            }
        }
        throw ApiException(
            "Не удалось подключиться к серверу. Проверьте интернет-соединение и попробуйте снова.",
            0,
        )
    }

    private fun requestOnce(
        base: String,
        method: String,
        path: String,
        body: JSONObject?,
        token: String?,
    ): String {
        requireNetwork()
        ensureAllowedBaseUrl(base)
        if (token != null && !sessionStore.isBoundTo(base)) {
            val accountId = currentAccountId()
            clearLocalSessionState(accountId)
            unauthorizedListener?.invoke()
            throw ApiException("Сессия привязана к другому адресу сервера. Выполните вход повторно.", 401)
        }
        val url = URL(base + path)
        val connection = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 7000
            readTimeout = 15000
            useCaches = false
            instanceFollowRedirects = false
            setRequestProperty("Accept", "application/json")
            if (method.equals("GET", ignoreCase = true)) {
                setRequestProperty("Cache-Control", "no-cache")
            }
            setRequestProperty("X-Device-Name", deviceLabel())
            setRequestProperty("X-Device-Id", deviceId())
            if (token != null) setRequestProperty("Authorization", "Bearer $token")
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
        }
        try {
            if (body != null) {
                OutputStreamWriter(connection.outputStream, Charsets.UTF_8).use { it.write(body.toString()) }
            }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.let { input ->
                BufferedReader(InputStreamReader(input, Charsets.UTF_8)).use { it.readText() }
            }.orEmpty()
            if (code !in 200..299) {
                if (code == 401 && token != null && shouldNotifyUnauthorized(path)) {
                    unauthorizedListener?.invoke()
                }
                throw apiException(code, text)
            }
            val result = text.ifBlank { "{}" }
            if (method == "GET" && cacheableGet(path)) writeHttpCache(path, result)
            return result
        } finally {
            connection.disconnect()
        }
    }

    private fun shouldNotifyUnauthorized(path: String): Boolean {
        val clean = path.substringBefore('?').trimEnd('/')
        return clean != "/api/v1/me/password/change" && clean != "/api/v1/me/delete-confirm"
    }

    private fun extractErrorDetail(text: String): String {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return ""
        val parsed = runCatching { JSONObject(trimmed) }.getOrNull() ?: return ""
        return listOf("detail", "message", "error")
            .firstNotNullOfOrNull { key ->
                when (val value = parsed.opt(key)) {
                    is String -> value.trim().takeIf { it.isNotEmpty() }
                    is JSONArray -> (0 until value.length()).firstNotNullOfOrNull { idx ->
                        when (val entry = value.opt(idx)) {
                            is JSONObject -> entry.firstStr("msg", "message", "detail").takeIf { it.isNotBlank() }
                            is String -> entry.trim().takeIf { it.isNotEmpty() }
                            else -> null
                        }
                    }
                    else -> null
                }
            }
            .orEmpty()
    }

    private fun apiException(code: Int, text: String): ApiException {
        val rawDetail = extractErrorDetail(text)
        val detail = localizeUserFacingError(rawDetail, ru = true, fallback = "")
        return ApiException(
            code = code,
            message = when (code) {
                401 -> detail.ifBlank { "Неверный код или сессия истекла" }
                403 -> detail.ifBlank { "Недостаточно прав для этого действия" }
                404 -> detail.ifBlank { "Запись не найдена" }
                409 -> detail.ifBlank { "Действие конфликтует с текущим состоянием" }
                413 -> detail.ifBlank { "Файл слишком большой" }
                422 -> detail.ifBlank { "Проверьте введённые данные" }
                429 -> detail.ifBlank { "Слишком много запросов. Повторите через минуту" }
                else -> detail.ifBlank { "Ошибка сервера ($code)" }
            },
        )
    }

    private fun deviceLabel(): String {
        val model = Build.MODEL?.trim().orEmpty()
        return if (model.isBlank()) "Android" else "Android - $model"
    }

    private fun deviceId(): String {
        val existing = prefs.getString(KEY_DEVICE_ID, null)?.takeIf { it.isNotBlank() }
        if (existing != null) return existing
        val created = UUID.randomUUID().toString()
        prefs.edit().putString(KEY_DEVICE_ID, created).apply()
        return created
    }

    private fun requestMultipart(base: String, path: String, bytes: ByteArray, mimeType: String, fileName: String = "avatar.jpg"): String {
        requireNetwork()
        ensureAllowedBaseUrl(base)
        val token = token(base) ?: throw ApiException("Требуется вход", 401)
        val boundary = "----SbsBoundary" + UUID.randomUUID().toString().replace("-", "")
        val connection = (URL(base + path).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 7000
            readTimeout = 30000
            useCaches = false
            instanceFollowRedirects = false
            doOutput = true
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("X-Device-Name", deviceLabel())
            setRequestProperty("X-Device-Id", deviceId())
            setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
        }
        try {
            connection.outputStream.use { output ->
                val head = ("--$boundary\r\n" +
                    "Content-Disposition: form-data; name=\"file\"; filename=\"${fileName.replace("\"", "")}\"\r\n" +
                    "Content-Type: $mimeType\r\n\r\n").toByteArray(Charsets.UTF_8)
                output.write(head)
                output.write(bytes)
                output.write("\r\n--$boundary--\r\n".toByteArray(Charsets.UTF_8))
                output.flush()
            }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.let { input ->
                BufferedReader(InputStreamReader(input, Charsets.UTF_8)).use { it.readText() }
            }.orEmpty()
            if (code !in 200..299) {
                if (code == 401) unauthorizedListener?.invoke()
                throw apiException(code, text)
            }
            return text.ifBlank { "{}" }
        } finally {
            connection.disconnect()
        }
    }

    private fun multipartJson(path: String, bytes: ByteArray, fileName: String, mimeType: String): JSONObject {
        val bases = candidateBaseUrls(authenticated = true)
        var lastError: Exception? = null
        for (base in bases) {
            try {
                val text = requestMultipart(base, path, bytes, mimeType, fileName)
                return JSONObject(text)
            } catch (e: ApiException) {
                throw e
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw ApiException("Не удалось загрузить файл: ${localizeUserFacingError(lastError?.message, ru = true, fallback = "ошибка сети")}")
    }

    private fun requestBytes(path: String): ByteArray {
        val allowFileCache = !path.contains("/media/") && !isSensitiveCachePath(path)
        if (!hasNetwork()) {
            val cached = if (allowFileCache) {
                runCatching { fileCacheFile(path).takeIf { it.isFile }?.readBytes() }.getOrNull()
            } else {
                null
            }
            if (cached != null) {
                markCacheFallback()
                return cached
            }
            throw ApiException("Нет подключения к интернету. Проверьте соединение и попробуйте снова.", 0)
        }
        val bases = candidateBaseUrls(authenticated = true)
        var lastError: Exception? = null
        for (base in bases) {
            var connection: HttpURLConnection? = null
            try {
                ensureAllowedBaseUrl(base)
                val token = token(base) ?: throw ApiException("Требуется вход", 401)
                connection = (URL(base + path).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 7000
                    readTimeout = 30000
                    useCaches = false
                    instanceFollowRedirects = false
                    setRequestProperty("Cache-Control", "no-cache")
                    setRequestProperty("Authorization", "Bearer $token")
                    setRequestProperty("X-Device-Name", deviceLabel())
                    setRequestProperty("X-Device-Id", deviceId())
                }
                val code = connection.responseCode
                if (code !in 200..299) {
                    val text = connection.errorStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                    if (code == 401) unauthorizedListener?.invoke()
                    throw apiException(code, text)
                }
                val result = connection.inputStream.use { it.readBytes() }
                if (allowFileCache) runCatching { writeAtomic(fileCacheFile(path), result) }
                return result
            } catch (e: ApiException) {
                throw e
            } catch (e: Exception) {
                lastError = e
            } finally {
                connection?.disconnect()
            }
        }
        val cached = if (allowFileCache) {
            runCatching { fileCacheFile(path).takeIf { it.isFile }?.readBytes() }.getOrNull()
        } else {
            null
        }
        if (cached != null) {
            markCacheFallback()
            return cached
        }
        throw ApiException("Не удалось скачать файл: ${localizeUserFacingError(lastError?.message, ru = true, fallback = "ошибка сети")}")
    }

    // ---------------------------------------------------------------------
    // JSON helpers
    // ---------------------------------------------------------------------

    private fun absoluteMedia(path: String): String {
        if (path.isBlank() || path.startsWith("http://") || path.startsWith("https://")) return path
        val base = configuredBaseUrl().trimEnd('/')
        return base + if (path.startsWith("/")) path else "/$path"
    }

    private fun JSONObject.str(key: String): String = if (isNull(key)) "" else optString(key, "")
    private fun JSONObject.obj(key: String): JSONObject? = if (isNull(key)) null else optJSONObject(key)
    private fun JSONObject.array(key: String): JSONArray = optJSONArray(key) ?: JSONArray()
    private fun JSONObject.boolOrDefault(key: String, defaultValue: Boolean): Boolean {
        if (!has(key) || isNull(key)) return defaultValue
        return when (val v = opt(key)) {
            is Boolean -> v
            is Number -> v.toInt() != 0
            is String -> when (v.trim().lowercase()) {
                "true", "1", "yes" -> true
                "false", "0", "no" -> false
                else -> defaultValue
            }
            else -> defaultValue
        }
    }

    private fun JSONArray.objects(): List<JSONObject> =
        (0 until length()).mapNotNull { optJSONObject(it) }

    private fun parseProfile(obj: JSONObject): UserProfile {
        val interests = obj.optJSONArray("interests")?.let { array ->
            (0 until array.length()).mapNotNull { index -> array.optString(index, "").takeIf { it.isNotBlank() } }
        }.orEmpty()
        return UserProfile(
            id = obj.str("id"),
            name = obj.str("name"),
            role = obj.str("role"),
            bio = obj.str("bio"),
            company = obj.str("company"),
            position = obj.str("position"),
            avatarUrl = absoluteMedia(obj.str("avatar_url")),
            surname = obj.str("surname"),
            givenName = obj.str("firstName"),
            patronymic = obj.str("patronymic"),
            email = obj.str("email"),
            phone = obj.str("phone"),
            category = obj.str("category"),
            interests = interests,
            emailVisibility = obj.str("emailVisibility").ifBlank { "after_meeting" },
            phoneVisibility = obj.str("phoneVisibility").ifBlank { "after_meeting" },
            passwordSet = obj.boolOrDefault("passwordSet", false),
            passwordChangedAt = obj.str("passwordChangedAt"),
            emailVerified = if (obj.has("email_verified")) {
                obj.boolOrDefault("email_verified", false)
            } else {
                obj.boolOrDefault("emailVerified", true)
            },
            profileCompleted = if (obj.has("profile_completed")) {
                obj.boolOrDefault("profile_completed", false)
            } else {
                obj.boolOrDefault("profileCompleted", true)
            },
            consentAcceptedAt = obj.firstStr("consent_accepted_at", "consentAcceptedAt"),
        )
    }

    private fun parsePerson(obj: JSONObject): Person {
        val contacts = obj.optJSONObject("contacts")
        val interests = obj.optJSONArray("interests")?.let { array ->
            (0 until array.length()).mapNotNull { index -> array.optString(index, "").takeIf { it.isNotBlank() } }
        }.orEmpty()
        return Person(
            id = obj.str("id"),
            name = obj.str("name"),
            role = obj.str("role"),
            company = obj.str("company"),
            position = obj.str("position"),
            bio = obj.str("bio"),
            avatarUrl = absoluteMedia(obj.str("avatar_url")),
            category = obj.str("category"),
            interests = interests,
            contactEmail = contacts?.str("email").orEmpty(),
            contactPhone = contacts?.str("phone").orEmpty(),
        )
    }

    private fun parseSession(obj: JSONObject): SessionItem {
        val speakersArray = obj.optJSONArray("speakers")
        val speakers = if (speakersArray != null) {
            (0 until speakersArray.length()).mapNotNull { index ->
                when (val item = speakersArray.opt(index)) {
                    is JSONObject -> item.str("name")
                    is String -> item
                    else -> null
                }
            }.filter { it.isNotBlank() }
        } else {
            obj.str("speaker").split(",").map { it.trim() }.filter { it.isNotBlank() }
        }
        val tags = obj.optJSONArray("tags")?.let { array ->
            (0 until array.length()).mapNotNull { index -> array.optString(index, "").takeIf { it.isNotBlank() } }
        }.orEmpty()
        val overrideValue = if (obj.has("schedule_override") && !obj.isNull("schedule_override")) {
            obj.optBoolean("schedule_override", false)
        } else {
            null
        }
        return SessionItem(
            id = obj.str("id"),
            title = obj.str("title"),
            date = obj.str("date"),
            startTime = obj.str("start_time").take(5),
            endTime = obj.str("end_time").take(5),
            room = obj.str("room"),
            category = obj.str("category").ifBlank { obj.str("track_id") },
            kind = obj.str("kind"),
            speakers = speakers,
            description = obj.str("description"),
            tags = tags,
            scheduled = obj.optBoolean("scheduled", false),
            scheduleOverride = overrideValue,
            matchesDirection = obj.optBoolean("schedule_matches_direction", false),
        )
    }

    private fun isLikelyImageUrl(url: String): Boolean {
        val clean = url.substringBefore('?').substringBefore('#').lowercase()
        return clean.endsWith(".jpg") ||
            clean.endsWith(".jpeg") ||
            clean.endsWith(".png") ||
            clean.endsWith(".webp") ||
            clean.endsWith(".gif")
    }

    private fun parsePost(obj: JSONObject): PostItem {
        val rawSummary = obj.str("summary").trim()
        val rawDescription = obj.str("description").trim()
        val rawBody = obj.str("body").trim()
        val sourceText = rawBody.ifBlank { rawDescription }.ifBlank { rawSummary }
        val textParagraphs = sourceText
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .split("\n")
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        // P1-53: Keep `summary` as a single lead paragraph so NewsScreens.parsePostContent()
        // never duplicates multi-paragraph admin news in PostDetailScreen or expanded feed cards.
        val summary = when {
            rawSummary.isNotBlank() && !rawSummary.contains('\n') -> rawSummary
            rawSummary.isNotBlank() && rawBody.isNotBlank() && rawBody != rawSummary ->
                rawSummary.replace(Regex("\\s*\\n+\\s*"), " ").trim()
            rawSummary.isNotBlank() ->
                rawSummary.replace("\r\n", "\n").replace('\r', '\n').split("\n")
                    .map { it.trim() }.firstOrNull { it.isNotEmpty() }.orEmpty()
            else -> textParagraphs.firstOrNull().orEmpty()
        }

        val bodyLines = mutableListOf<String>()
        if (textParagraphs.isNotEmpty()) {
            bodyLines += textParagraphs
        } else if (summary.isNotBlank()) {
            bodyLines += summary
        }

        // P1-52: Preserve backend `image_url` / `url` so NewsScreens renders cover images and link previews.
        val existingText = (listOf(summary) + bodyLines).joinToString("\n")
        val rawImageUrl = obj.firstStr("image_url", "imageURL", "cover_url", "coverUrl").trim()
        val resolvedImageUrl = if (rawImageUrl.isNotEmpty()) absoluteMedia(rawImageUrl).trim() else ""
        val rawLinkUrl = obj.firstStr("url", "source_url", "sourceURL").trim()
        val resolvedLinkUrl = when {
            rawLinkUrl.startsWith("http://") || rawLinkUrl.startsWith("https://") -> rawLinkUrl
            rawLinkUrl.startsWith("/") -> absoluteMedia(rawLinkUrl).trim()
            else -> ""
        }

        val hasHttpImage = resolvedImageUrl.startsWith("http://") || resolvedImageUrl.startsWith("https://")
        val linkIsImage = resolvedLinkUrl.isNotEmpty() && isLikelyImageUrl(resolvedLinkUrl)
        // Emit external webpage link BEFORE Markdown cover image so BareUrlRegex always binds
        // link preview to the article URL even when cover URL lacks a file extension.
        if (resolvedLinkUrl.isNotEmpty() && !linkIsImage &&
            !resolvedLinkUrl.equals(resolvedImageUrl, ignoreCase = true) &&
            resolvedLinkUrl !in existingText
        ) {
            bodyLines += resolvedLinkUrl
        }
        if (hasHttpImage && resolvedImageUrl !in existingText) {
            bodyLines += "![]($resolvedImageUrl)"
        } else if (linkIsImage && resolvedLinkUrl !in existingText) {
            bodyLines += "![]($resolvedLinkUrl)"
        }

        val publishedAt = obj.str("published_at")
        val resolvedDate = obj.str("date").ifBlank {
            if (publishedAt.isNotBlank()) isoMoscowDate(publishedAt) else ""
        }
        return PostItem(
            id = obj.str("id"),
            title = obj.str("title"),
            category = obj.str("category").ifBlank { obj.str("rubric") },
            date = resolvedDate,
            summary = summary,
            body = bodyLines.joinToString("\n"),
            tag = obj.str("tag"),
        )
    }

    private fun parseChat(obj: JSONObject) = ChatSummary(
        id = obj.str("id"),
        personId = obj.str("person_id"),
        title = obj.str("title"),
        lastMessage = obj.str("last_message"),
        updatedAt = obj.str("updated_at"),
        unread = obj.optInt("unread", 0),
        lastMessageId = obj.optLong("last_message_id", 0L),
        avatarUrl = absoluteMedia(obj.str("avatar_url")),
        kind = obj.str("kind").ifBlank { "direct" },
        groupId = obj.str("group_id"),
        memberCount = obj.optInt("member_count", 0),
        lastSenderName = obj.str("last_sender_name"),
        online = obj.optBoolean("online", false),
        readOnly = obj.boolOrDefault("read_only", obj.boolOrDefault("readOnly", false)),
    )

    private fun parseGroupInfo(obj: JSONObject): GroupInfo {
        val members = obj.optJSONArray("members")?.objects()?.map { item ->
            GroupMember(
                id = item.str("id"),
                name = item.str("name"),
                avatarUrl = absoluteMedia(item.str("avatar_url")),
                role = item.str("role").ifBlank { "member" },
                company = item.str("company"),
                position = item.str("position"),
                category = item.str("category"),
            )
        }.orEmpty()
        val permsObj = obj.optJSONObject("permissions")
        val canObj = obj.optJSONObject("can")
        return GroupInfo(
            id = obj.str("id"),
            title = obj.str("title"),
            description = obj.str("description"),
            avatarUrl = absoluteMedia(obj.str("avatar_url")),
            ownerId = obj.str("owner_id"),
            myRole = obj.str("my_role").ifBlank { "member" },
            memberCount = obj.optInt("member_count", members.size),
            members = members,
            permissions = GroupPermissions(
                editInfo = permsObj?.str("edit_info").orEmpty().ifBlank { "admins" },
                addMembers = permsObj?.str("add_members").orEmpty().ifBlank { "all" },
                removeMembers = permsObj?.str("remove_members").orEmpty().ifBlank { "admins" },
                changeRoles = permsObj?.str("change_roles").orEmpty().ifBlank { "owner" },
            ),
            can = GroupCapabilities(
                editInfo = canObj?.optBoolean("edit_info", false) ?: false,
                addMembers = canObj?.optBoolean("add_members", false) ?: false,
                removeMembers = canObj?.optBoolean("remove_members", false) ?: false,
                changeRoles = canObj?.optBoolean("change_roles", false) ?: false,
                editAccess = canObj?.optBoolean("edit_access", false) ?: false,
                delete = canObj?.optBoolean("delete", false) ?: false,
            ),
        )
    }

    private fun parseMessage(obj: JSONObject): ChatMessage {
        val attachments = obj.optJSONArray("attachments")?.objects()?.map { item ->
            ChatAttachment(
                id = item.str("id"),
                name = item.str("name").ifBlank { "Файл" },
                mime = item.str("mime").ifBlank { "application/octet-stream" },
                size = item.optLong("size", 0L),
            )
        }.orEmpty().ifEmpty {
            val legacyId = obj.str("attachment_id")
            if (legacyId.isBlank()) emptyList() else listOf(
                ChatAttachment(
                    id = legacyId,
                    name = obj.str("attachment_name").ifBlank { "Фото" },
                    mime = obj.str("attachment_mime").ifBlank { "image/jpeg" },
                    size = obj.optLong("attachment_size", 0L),
                )
            )
        }
        return ChatMessage(
            id = obj.optLong("id", 0L),
            senderId = obj.str("sender_id"),
            text = obj.str("text"),
            createdAt = obj.str("created_at"),
            attachmentId = obj.str("attachment_id").ifBlank { attachments.firstOrNull()?.id.orEmpty() },
            read = obj.optBoolean("read", false),
            attachmentName = obj.str("attachment_name"),
            attachmentMime = obj.str("attachment_mime"),
            attachmentSize = obj.optLong("attachment_size", 0L),
            attachments = attachments,
            replyToId = if (obj.isNull("reply_to_id")) null else obj.optLong("reply_to_id"),
            replyPreview = obj.str("reply_preview"),
            replySender = obj.str("reply_sender"),
            forwardedFrom = obj.str("forwarded_from"),
            senderName = obj.str("sender_name"),
            senderAvatarUrl = absoluteMedia(obj.str("sender_avatar_url")),
            kind = obj.str("kind").ifBlank { "message" },
            readBy = obj.optJSONArray("read_by")?.objects()?.map { reader ->
                ChatReader(
                    id = reader.str("id"),
                    name = reader.str("name"),
                    avatarUrl = absoluteMedia(reader.str("avatar_url")),
                )
            }.orEmpty(),
        )
    }

    private fun parseMeeting(obj: JSONObject) = Meeting(
        id = obj.str("id"),
        ownerId = obj.str("owner_id"),
        personId = obj.str("person_id"),
        startsAt = obj.str("starts_at"),
        location = obj.str("location"),
        title = obj.str("title"),
        status = obj.str("status"),
        reason = obj.firstStr("reason", "cancel_reason", "cancelReason"),
        message = obj.str("message"),
        tableId = obj.firstStr("table_id", "tableId"),
        cancelReason = obj.firstStr("cancel_reason", "cancelReason", "reason"),
    )

    private fun encodePathSegment(value: String): String =
        URLEncoder.encode(value.trim(), "UTF-8").replace("+", "%20")

    private fun encodeQuery(value: String): String =
        URLEncoder.encode(value.trim(), "UTF-8")

    private fun JSONObject.strList(vararg keys: String): List<String> {
        for (key in keys) {
            val array = optJSONArray(key) ?: continue
            return (0 until array.length())
                .mapNotNull { idx -> array.optString(idx, "").trim().takeIf { it.isNotEmpty() } }
        }
        return emptyList()
    }

    private fun JSONObject.firstStr(vararg keys: String): String {
        for (key in keys) {
            val value = str(key)
            if (value.isNotBlank()) return value
        }
        return ""
    }

    private fun normalizeRecsysPersona(raw: String): String? = when (raw.trim().lowercase()) {
        "pharma_bd", "pharma" -> "pharma_bd"
        "biotech_startup", "startup" -> "biotech_startup"
        "investor_vc", "investor", "vc" -> "investor_vc"
        "academia_talent", "academia_career", "academia", "early_career", "student" -> "academia_talent"
        "cro_cdmo", "cro", "cdmo" -> "cro_cdmo"
        else -> null
    }

    private fun normalizeRecsysStage(raw: String): String? = when (raw.trim().lowercase()) {
        "discovery", "student_phd", "student_phd_cand" -> "discovery"
        "preclinical_ind", "preclinical", "postdoc_junior" -> "preclinical_ind"
        "phase_1_2", "clinical_early", "senior_pi" -> "phase_1_2"
        "phase_3_gmp", "phase_3_commercial", "clinical_late", "commercial", "gmp" -> "phase_3_gmp"
        else -> null
    }

    private fun parseJsonItems(raw: String): List<JSONObject> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return emptyList()
        return if (trimmed.startsWith("[")) {
            JSONArray(trimmed).objects()
        } else {
            val root = JSONObject(trimmed)
            (root.optJSONArray("items")
                ?: root.optJSONArray("posts")
                ?: root.optJSONArray("polls")
                ?: root.optJSONArray("partners")
                ?: root.optJSONArray("contacts")
                ?: root.optJSONArray("components")
                ?: root.optJSONArray("results")
                ?: root.optJSONArray("data")
                ?: JSONArray()).objects()
        }
    }

    private fun parseInterestProfile(obj: JSONObject): InterestProfile = InterestProfile(
        personaRole = obj.firstStr("persona", "persona_role", "personaRole", "inferred_role", "role"),
        goals = obj.strList("goals", "directional_intents"),
        seekingIntents = obj.strList("seeking_intents", "seekingIntents"),
        offeringIntents = obj.strList("offering_intents", "offeringIntents"),
        stageFocus = obj.strList("dev_stages", "stage_focus", "stageFocus"),
        modalities = obj.strList("modalities"),
        therapeuticAreas = obj.strList("therapeutic_areas", "therapeuticAreas"),
        interests = obj.strList("interests").ifEmpty {
            (obj.strList("modalities") + obj.strList("therapeutic_areas")).distinct()
        },
        customTags = obj.strList("custom_tags", "customTags"),
        lookingForText = obj.firstStr("looking_for_text", "lookingForText", "goal_text"),
        onboardingCompleted = obj.optBoolean(
            "onboarding_completed",
            !obj.optBoolean("skip_onboarding", false) && !obj.optBoolean("auto_inferred", true),
        ),
        onboardingSkipped = obj.optBoolean("skip_onboarding", obj.optBoolean("onboarding_skipped", false)),
        completionPercent = obj.optInt("endowed_progress_pct", obj.optInt("completion_percent", 0)),
        inferredFromMetadata = obj.optBoolean("auto_inferred", obj.optBoolean("inferred_from_metadata", false)),
        updatedAt = obj.firstStr("updated_at", "updatedAt"),
    )

    private fun parseIcebreaker(obj: JSONObject): IcebreakerDraft = IcebreakerDraft(
        id = obj.str("id"),
        tone = obj.firstStr("tone", "style").ifBlank { "business" },
        toneLabel = obj.firstStr("tone_label", "toneLabel"),
        text = obj.firstStr("text", "message", "body"),
        groundedFacts = obj.strList("grounded_facts", "groundedFacts", "shared_facts", "facts"),
        nonConfidentialFrame = obj.optBoolean("non_confidential_frame", obj.optBoolean("nonConfidentialFrame", true)),
    )

    private fun parseIcebreakersFromObject(root: JSONObject): List<IcebreakerDraft> {
        val sharedFacts = root.strList("shared_facts", "grounded_facts", "facts")
        val nonConf = root.optBoolean("non_confidential_frame", true)
        val draftsArray = root.optJSONArray("drafts") ?: root.optJSONArray("items")
        if (draftsArray != null) {
            return draftsArray.objects().map(::parseIcebreaker)
        }
        val draftsObj = root.optJSONObject("drafts") ?: return emptyList()
        val toneOrder = listOf(
            "business" to "Деловой",
            "brief" to "Краткий",
            "scientific" to "Научный",
        )
        val result = mutableListOf<IcebreakerDraft>()
        for ((key, label) in toneOrder) {
            val text = draftsObj.str(key)
            if (text.isNotBlank()) {
                result += IcebreakerDraft(
                    id = key,
                    tone = key,
                    toneLabel = label,
                    text = text,
                    groundedFacts = sharedFacts,
                    nonConfidentialFrame = nonConf,
                )
            }
        }
        return result
    }

    private fun parseIcebreakersPayload(raw: String): List<IcebreakerDraft> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return emptyList()
        return if (trimmed.startsWith("[")) {
            JSONArray(trimmed).objects().map(::parseIcebreaker)
        } else {
            parseIcebreakersFromObject(JSONObject(trimmed))
        }
    }

    private fun parseRecMatchCard(obj: JSONObject): RecMatchCard {
        val personObj = obj.obj("person") ?: obj.obj("payload")
        val parsedPerson = personObj?.takeIf { it.firstStr("id", "person_id").isNotBlank() }?.let(::parsePerson)
        val reasonObj = obj.obj("reason")
        val personId = obj.firstStr("person_id", "candidate_id", "id").ifBlank { parsedPerson?.id.orEmpty() }
        val xaiBadges = obj.strList("xai_badges", "reason_bullets", "reasonBullets", "reasons")
        val matchedTags = obj.strList("matched_tags", "matchedTags").ifEmpty {
            (obj.strList("matched_modalities") + obj.strList("matched_tas") + obj.strList("matched_stages")).distinct()
        }
        val icebreakersList = when {
            obj.optJSONArray("icebreakers") != null -> obj.optJSONArray("icebreakers")!!.objects().map(::parseIcebreaker)
            obj.optJSONObject("icebreakers") != null -> parseIcebreakersFromObject(obj.optJSONObject("icebreakers")!!)
            else -> emptyList()
        }
        val scrutableTag = obj.firstStr("scrutability_tag", "scrutabilityTag")
            .ifBlank { obj.strList("scrutable_tags").firstOrNull().orEmpty() }
        return RecMatchCard(
            personId = personId,
            name = obj.str("name").ifBlank { parsedPerson?.name.orEmpty() },
            company = obj.str("company").ifBlank { parsedPerson?.company.orEmpty() },
            position = obj.str("position").ifBlank { parsedPerson?.position.orEmpty() },
            category = obj.firstStr("category", "persona_label").ifBlank { parsedPerson?.category.orEmpty() },
            avatarUrl = absoluteMedia(obj.str("avatar_url")).ifBlank { parsedPerson?.avatarUrl.orEmpty() },
            personaRole = obj.firstStr("persona", "persona_role", "personaRole", "audience_type"),
            score = obj.optDouble("score", 0.0),
            mutualProbability = obj.optDouble(
                "harmonic_score",
                obj.optDouble("mutual_probability", obj.optDouble("mutual_score", obj.optDouble("score", 0.0))),
            ),
            reasonCode = reasonObj?.str("code").orEmpty().ifBlank { obj.firstStr("reason_code", "reasonCode") },
            reasonHeadline = reasonObj?.str("headline").orEmpty()
                .ifBlank { obj.firstStr("reason_headline", "reasonHeadline", "headline") }
                .ifBlank { xaiBadges.firstOrNull().orEmpty() },
            reasonBullets = reasonObj?.strList("bullets").orEmpty().ifEmpty { xaiBadges },
            matchedTags = matchedTags,
            sharedSessionTitles = obj.strList("shared_session_titles", "shared_sessions", "sharedSessionTitles"),
            slotCompatible = obj.optBoolean("slot_compatible", obj.optBoolean("slotCompatible", true)),
            freeSlotsCount = obj.optInt("free_slots_count", obj.optInt("freeSlotsCount", 0)),
            nextCommonSlot = obj.firstStr("next_common_slot", "nextCommonSlot"),
            isExploratory = obj.optBoolean("is_exploratory", obj.optBoolean("exploratory", obj.str("kind") == "explore")),
            scrutabilityTag = scrutableTag,
            icebreakers = icebreakersList,
            person = parsedPerson,
        )
    }

    private fun parseRecPeopleResponse(raw: String): RecPeopleResponse {
        val trimmed = raw.trim()
        if (trimmed.startsWith("[")) {
            return RecPeopleResponse(items = JSONArray(trimmed).objects().map(::parseRecMatchCard))
        }
        val root = JSONObject(trimmed)
        return RecPeopleResponse(
            items = (root.optJSONArray("items") ?: JSONArray()).objects().map(::parseRecMatchCard),
            reserveItems = (root.optJSONArray("reserve_items") ?: root.optJSONArray("reserveItems") ?: JSONArray())
                .objects().map(::parseRecMatchCard),
            revision = root.firstStr("revision"),
            modelRevision = root.firstStr("model_revision", "modelRevision"),
            degraded = root.optBoolean("degraded", false),
            abstained = root.optBoolean("abstained", false),
            abstentionMessage = root.firstStr("abstention_reason", "abstention_message", "abstentionMessage"),
            dailyLimit = root.optInt("limit", root.optInt("daily_limit", root.optInt("dailyLimit", 3))),
            generatedAt = root.firstStr("generated_at", "generatedAt"),
            sourceLabel = root.firstStr("source_label", "sourceLabel"),
        )
    }

    private fun parseRecSessionCard(obj: JSONObject): RecSessionCard {
        val sessionObj = obj.obj("session") ?: obj.obj("payload")
        val parsedSession = sessionObj?.takeIf { it.str("id").isNotBlank() }?.let(::parseSession)
        val reasonObj = obj.obj("reason")
        val bullets = reasonObj?.strList("bullets").orEmpty().ifEmpty { obj.strList("reason_bullets", "reasons") }
        val conflict = obj.optBoolean("has_time_conflict", false) ||
            obj.optBoolean("has_meeting_conflict", false) ||
            obj.optBoolean("has_schedule_conflict", false)
        return RecSessionCard(
            sessionId = obj.firstStr("session_id", "id").ifBlank { parsedSession?.id.orEmpty() },
            title = obj.str("title").ifBlank { parsedSession?.title.orEmpty() },
            date = obj.str("date").ifBlank { parsedSession?.date.orEmpty() },
            startTime = obj.str("start_time").take(5).ifBlank { parsedSession?.startTime.orEmpty() },
            endTime = obj.str("end_time").take(5).ifBlank { parsedSession?.endTime.orEmpty() },
            room = obj.str("room").ifBlank { parsedSession?.room.orEmpty() },
            track = obj.firstStr("track", "track_id", "category").ifBlank { parsedSession?.category.orEmpty() },
            score = obj.optDouble("score", 0.0),
            reasonCode = reasonObj?.str("code").orEmpty().ifBlank { obj.firstStr("reason_code", "reasonCode").ifBlank { "session_match" } },
            reasonHeadline = reasonObj?.str("headline").orEmpty()
                .ifBlank { obj.firstStr("reason_headline", "reasonHeadline") }
                .ifBlank { bullets.firstOrNull().orEmpty() },
            reasonBullets = bullets,
            matchedTags = obj.strList("matched_tags", "matchedTags"),
            hasTimeConflict = conflict,
            conflictTitle = obj.firstStr("conflict_title", "conflictTitle"),
            walkingMinutes = if (obj.has("walking_minutes") && !obj.isNull("walking_minutes")) {
                kotlin.math.round(obj.optDouble("walking_minutes", 0.0)).toInt()
            } else {
                null
            },
            crowdLevel = obj.firstStr("crowd_level", "crowdLevel", "fatigue_level"),
            socialProofCount = obj.optInt("social_proof_count", obj.optInt("socialProofCount", 0)),
            isSerendipity = obj.optBoolean("is_serendipity", obj.optBoolean("isSerendipity", false)),
            session = parsedSession,
        )
    }

    private fun parseRecPartnerCard(obj: JSONObject): RecPartnerCard {
        val partnerObj = obj.obj("partner") ?: obj.obj("payload")
        val parsedPartner = partnerObj?.takeIf { it.str("id").isNotBlank() }?.let(::parsePartnerBooth)
        val reasonObj = obj.obj("reason")
        val bullets = reasonObj?.strList("bullets").orEmpty().ifEmpty { obj.strList("reason_bullets", "reasons") }
        val boothNum = obj.opt("booth_number")?.takeIf { it != JSONObject.NULL }?.toString().orEmpty()
            .ifBlank { obj.str("booth") }
            .ifBlank { parsedPartner?.boothNumber.orEmpty() }
        return RecPartnerCard(
            partnerId = obj.firstStr("partner_id", "id").ifBlank { parsedPartner?.id.orEmpty() },
            name = obj.str("name").ifBlank { parsedPartner?.name.orEmpty() },
            category = obj.str("category").ifBlank { parsedPartner?.category.orEmpty() },
            orgType = obj.firstStr("org_type", "orgType").ifBlank { parsedPartner?.orgType.orEmpty() },
            booth = boothNum,
            mapZoneId = obj.firstStr("map_zone_id", "stand_id", "mapZoneId").ifBlank { parsedPartner?.mapZoneId.orEmpty() },
            logoUrl = absoluteMedia(obj.firstStr("logo_url", "imageURL")).ifBlank { parsedPartner?.logoUrl.orEmpty() },
            score = obj.optDouble("score", 0.0),
            reasonCode = reasonObj?.str("code").orEmpty().ifBlank { obj.firstStr("reason_code", "reasonCode").ifBlank { "partner_match" } },
            reasonHeadline = reasonObj?.str("headline").orEmpty()
                .ifBlank { obj.firstStr("reason_headline", "reasonHeadline") }
                .ifBlank { bullets.firstOrNull().orEmpty() },
            reasonBullets = bullets,
            matchedTags = obj.strList("matched_tags", "matchedTags").ifEmpty {
                (obj.strList("modalities") + obj.strList("therapeutic_areas")).distinct()
            },
            topRepId = obj.firstStr("top_rep_id", "topRepId"),
            topRepName = obj.firstStr("top_rep_name", "topRepName"),
            hasFreeBoothSlot = obj.optBoolean("has_free_booth_slot", obj.optBoolean("hasFreeBoothSlot", false)),
            partner = parsedPartner,
        )
    }

    private fun parsePoll(obj: JSONObject): PollItem {
        val myOptionId = obj.firstStr("user_vote_option_id", "my_option_id", "myOptionId").takeIf { it.isNotBlank() }
        val myOptionIds = obj.strList("my_option_ids", "myOptionIds")
        val options = (obj.optJSONArray("options") ?: JSONArray()).objects().map { opt ->
            val optId = opt.str("id")
            val rawPct = if (opt.has("percentage") && !opt.isNull("percentage")) {
                kotlin.math.round(opt.optDouble("percentage", 0.0)).toInt()
            } else {
                opt.optInt("percent", 0)
            }
            PollOption(
                id = optId,
                text = opt.firstStr("text", "label", "title"),
                imageUrl = absoluteMedia(opt.firstStr("image_url", "imageUrl")),
                votes = opt.optInt("votes", opt.optInt("count", 0)),
                percent = rawPct,
                selected = opt.optBoolean("selected", optId == myOptionId || optId in myOptionIds),
            )
        }
        val rawStatus = obj.str("status")
        val effectiveStatus = when {
            rawStatus == "closed" -> "closed"
            myOptionId != null || myOptionIds.isNotEmpty() -> "completed"
            rawStatus.isNotBlank() -> rawStatus
            else -> "available"
        }
        return PollItem(
            id = obj.str("id"),
            title = obj.firstStr("question", "title"),
            description = obj.str("description"),
            sessionId = obj.firstStr("session_id", "sessionId"),
            status = effectiveStatus,
            kind = obj.str("kind").ifBlank { "single" },
            options = options,
            totalVotes = obj.optInt("total_votes", obj.optInt("totalVotes", options.sumOf { it.votes })),
            myOptionId = myOptionId,
            myOptionIds = myOptionIds,
            allowsMultiple = obj.optBoolean("allows_multiple", obj.optBoolean("allowsMultiple", false)),
            showResults = obj.optBoolean("show_results", obj.optBoolean("showResults", true)),
            expiresAt = obj.firstStr("expires_at", "expiresAt"),
            createdAt = obj.firstStr("created_at", "createdAt"),
        )
    }

    private fun parseSessionQa(obj: JSONObject, fallbackSessionId: String): SessionQaItem = SessionQaItem(
        id = obj.str("id"),
        sessionId = obj.firstStr("session_id", "sessionId").ifBlank { fallbackSessionId },
        personId = obj.firstStr("person_id", "personId"),
        authorName = obj.firstStr("author_name", "authorName", "sender_name"),
        authorAvatarUrl = absoluteMedia(obj.firstStr("author_avatar_url", "authorAvatarUrl")),
        text = obj.str("text"),
        anonymous = obj.optBoolean("anonymous", false),
        upvotes = obj.optInt("upvotes", obj.optInt("likes", 0)),
        upvoted = obj.optBoolean("user_upvoted", obj.optBoolean("upvoted", obj.optBoolean("liked", false))),
        status = obj.str("status").ifBlank { "published" },
        answer = obj.str("answer"),
        answeredBy = obj.firstStr("answered_by", "answeredBy"),
        createdAt = obj.firstStr("created_at", "createdAt"),
        updatedAt = obj.firstStr("updated_at", "updatedAt"),
    )

    private fun parseSessionRating(obj: JSONObject, fallbackSessionId: String): SessionRatingSummary {
        val rawValue = when {
            obj.has("user_rating") && !obj.isNull("user_rating") -> obj.optInt("user_rating")
            obj.has("my_stars") && !obj.isNull("my_stars") -> obj.optInt("my_stars")
            obj.has("stars") && !obj.isNull("stars") -> obj.optInt("stars")
            obj.has("value") && !obj.isNull("value") -> obj.optInt("value")
            else -> null
        }
        return SessionRatingSummary(
            sessionId = obj.firstStr("session_id", "sessionId").ifBlank { fallbackSessionId },
            myStars = rawValue?.takeIf { it in 1..5 },
            myComment = obj.firstStr("user_comment", "my_comment", "comment"),
            averageStars = obj.optDouble("average", obj.optDouble("avg", obj.optDouble("average_stars", rawValue?.toDouble() ?: 0.0))),
            totalRatings = obj.optInt("count", obj.optInt("total_ratings", if (rawValue != null) 1 else 0)),
            updatedAt = obj.firstStr("updated_at", "updatedAt"),
        )
    }

    private fun parsePartnerRep(obj: JSONObject): PartnerRep = PartnerRep(
        personId = obj.firstStr("person_id", "id"),
        name = obj.str("name"),
        position = obj.firstStr("position", "title"),
        avatarUrl = absoluteMedia(obj.firstStr("avatar_url", "avatarUrl")),
        specialty = obj.firstStr("specialty", "role", "track"),
        availableNow = obj.optBoolean("available_now", obj.optBoolean("availableNow", true)),
    )

    private fun parsePartnerBooth(obj: JSONObject): PartnerBoothItem {
        val rawBooth = obj.opt("booth_number")?.takeIf { it != JSONObject.NULL }?.toString().orEmpty()
            .ifBlank { obj.firstStr("boothNumber", "booth") }
        val reps = (obj.optJSONArray("reps") ?: obj.optJSONArray("representatives") ?: JSONArray())
            .objects().map(::parsePartnerRep)
        val tags = obj.strList("tags", "domain_tags").ifEmpty {
            (obj.strList("modalities") + obj.strList("therapeutic_areas")).distinct()
        }
        val rawLabel = obj.str("label").trim().uppercase()
        val partnerKind = obj.firstStr("partner_kind", "partnerKind")
            .ifBlank { if (rawLabel == "ARCHIVE2026") "media_archive" else "" }
        val inferredExhibitor = !partnerKind.equals("media_archive", ignoreCase = true) &&
            rawLabel != "ARCHIVE2026"
        val isExhibitor = when {
            obj.has("is_exhibitor") && !obj.isNull("is_exhibitor") -> obj.boolOrDefault("is_exhibitor", inferredExhibitor)
            obj.has("isExhibitor") && !obj.isNull("isExhibitor") -> obj.boolOrDefault("isExhibitor", inferredExhibitor)
            else -> inferredExhibitor
        }
        return PartnerBoothItem(
            id = obj.str("id"),
            name = obj.firstStr("name", "title", "canonical_name"),
            category = obj.str("category"),
            orgType = obj.firstStr("org_type", "orgType", "tier"),
            description = obj.firstStr("description", "summary"),
            logoUrl = absoluteMedia(obj.firstStr("logo_url", "logoUrl", "imageURL", "image_url")),
            coverUrl = absoluteMedia(obj.firstStr("cover_url", "coverUrl")),
            websiteUrl = obj.firstStr("website", "website_url", "websiteUrl", "websiteURL", "sourceURL"),
            boothNumber = rawBooth,
            mapZoneId = obj.firstStr("map_zone_id", "mapZoneId", "stand_id", "floor2_place_id"),
            tags = tags,
            seekingTags = obj.strList("seeking_tags", "seekingTags"),
            offeringTags = obj.strList("offering_tags", "offeringTags"),
            representatives = reps,
            sessionIds = obj.strList("session_ids", "sessionIds"),
            bookmarked = obj.optBoolean("bookmarked", false),
            bookingEnabled = obj.optBoolean("booking_enabled", obj.optBoolean("bookingEnabled", reps.isNotEmpty())),
            availableSlots = obj.strList("available_slots", "availableSlots"),
            isExhibitor = isExhibitor,
            partnerKind = partnerKind,
        )
    }

    private fun parsePartnerBookingAsMeeting(root: JSONObject, fallbackPartnerId: String): Meeting {
        val direct = root.obj("meeting")
        if (direct != null) return parseMeeting(direct)
        val rep = root.obj("assigned_rep")
        val rawId = root.str("id")
        // P1-35: Booth slot bookings live in `partner_slot_bookings` (`psb_*`), NOT `/api/v1/meetings`.
        // Return an empty `id` so AppState records `bookedPartnerSlots` without injecting a phantom
        // `psb_*` Meeting that 404s on cancel/reschedule and vanishes on refresh.
        val isBoothSlotBooking = rawId.startsWith("psb_", ignoreCase = true) ||
            rep != null ||
            root.str("partner_id").isNotBlank() ||
            root.str("slot_start").isNotBlank()
        val boothNum = root.opt("booth_number")?.takeIf { it != JSONObject.NULL }?.toString().orEmpty()
        val partnerName = root.str("partner_name")
        val location = buildString {
            if (partnerName.isNotBlank()) append(partnerName)
            if (boothNum.isNotBlank()) {
                if (isNotEmpty()) append(", ")
                append("стенд $boothNum")
            }
        }.ifBlank { root.str("location") }
        val repNote = rep?.str("name").orEmpty().takeIf { it.isNotBlank() }?.let { "Представитель: $it" }.orEmpty()
        return Meeting(
            id = if (isBoothSlotBooking) "" else rawId,
            ownerId = root.firstStr("person_id", "owner_id"),
            personId = rep?.str("id").orEmpty().ifBlank { root.firstStr("partner_id").ifBlank { fallbackPartnerId } },
            startsAt = root.firstStr("slot_start", "starts_at"),
            location = location,
            title = root.firstStr("topic", "title"),
            status = when (val st = root.str("status")) {
                "confirmed" -> "accepted"
                "" -> "accepted"
                else -> st
            },
            message = root.str("notes").ifBlank { repNote },
        )
    }

    private fun parseQrBadge(obj: JSONObject): QrBadgePayload {
        val userObj = obj.obj("user")
        return QrBadgePayload(
            token = obj.firstStr("token", "qr_payload", "qr_token", "code"),
            personId = obj.firstStr("person_id", "personId").ifBlank { userObj?.str("id").orEmpty() },
            fullName = obj.firstStr("full_name", "fullName", "name").ifBlank { userObj?.str("name").orEmpty() },
            company = obj.str("company").ifBlank { userObj?.str("company").orEmpty() },
            position = obj.str("position").ifBlank { userObj?.str("position").orEmpty() },
            category = obj.str("category").ifBlank { userObj?.str("role").orEmpty() },
            vcard = obj.firstStr("vcard", "vCard"),
            deepLinkUrl = obj.firstStr("deep_link_url", "deepLinkUrl", "url"),
            expiresAt = obj.firstStr("expires_at", "expiresAt"),
            refreshedAt = obj.firstStr("issued_at", "refreshed_at", "refreshedAt"),
        )
    }

    private fun parseQrScanResult(obj: JSONObject): QrScanResult {
        val contactObj = obj.obj("contact") ?: obj.obj("person")
        val parsedPerson = contactObj?.takeIf { it.str("id").isNotBlank() }?.let(::parsePerson)
        val contextKind = obj.firstStr("context", "kind").ifBlank { "contact" }
        val derivedStatus = obj.str("status").ifBlank {
            when {
                obj.optBoolean("checked_in", false) -> "checked_in"
                obj.optBoolean("mutual", false) -> "contact_saved"
                obj.optBoolean("ok", false) -> "ok"
                else -> "invalid"
            }
        }
        return QrScanResult(
            status = derivedStatus,
            kind = contextKind,
            title = obj.str("title").ifBlank { parsedPerson?.name.orEmpty() },
            message = obj.firstStr("message", "detail"),
            personId = obj.firstStr("checked_in_person_id", "person_id", "personId").ifBlank { parsedPerson?.id.orEmpty() },
            person = parsedPerson,
            meetingId = obj.firstStr("meeting_id", "meetingId"),
            sessionId = obj.firstStr("session_id", "sessionId"),
            partnerId = obj.firstStr("booth_id", "partner_id", "partnerId"),
            scoreDelta = obj.optInt("score_delta", obj.optInt("score", 0)),
            scannedAt = obj.firstStr("exchanged_at", "checked_in_at", "scanned_at", "scannedAt"),
        )
    }

    private fun parseQrContact(obj: JSONObject): QrContactItem = QrContactItem(
        id = obj.str("id").ifBlank { obj.firstStr("person_id", "personId") },
        personId = obj.firstStr("person_id", "personId", "id"),
        name = obj.firstStr("name", "full_name"),
        company = obj.str("company"),
        position = obj.str("position"),
        category = obj.firstStr("category", "role"),
        avatarUrl = absoluteMedia(obj.firstStr("avatar_url", "avatarUrl")),
        email = obj.str("email"),
        phone = obj.str("phone"),
        context = obj.str("context").ifBlank { "contact" },
        note = obj.firstStr("note", "booth_id", "direction"),
        scannedAt = obj.firstStr("exchanged_at", "scanned_at", "scannedAt", "created_at"),
    )

    private fun parseAvailabilitySlot(obj: JSONObject): AvailabilitySlot? {
        val start = obj.str("start")
        val end = obj.str("end")
        if (start.isBlank() || end.isBlank()) return null
        return AvailabilitySlot(
            start = start,
            end = end,
            date = obj.str("date").ifBlank { isoMoscowDate(start) },
            available = obj.optBoolean("available", true),
            label = obj.str("label"),
        )
    }

    private fun parseAvailabilitySettings(raw: String): AvailabilitySettings {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return AvailabilitySettings()
        if (trimmed.startsWith("[")) {
            val slots = parseJsonItems(trimmed).mapNotNull(::parseAvailabilitySlot)
            return AvailabilitySettings(
                slots = slots.filter { it.available },
                dailyCap = null,
                unavailableAll = slots.isNotEmpty() && slots.none { it.available },
            )
        }
        val root = JSONObject(trimmed)
        val slots = parseJsonItems(trimmed).mapNotNull(::parseAvailabilitySlot)
        val dailyCap = when {
            root.has("daily_cap") && !root.isNull("daily_cap") -> root.optInt("daily_cap", -1).takeIf { it in 1..50 }
            root.has("dailyCap") && !root.isNull("dailyCap") -> root.optInt("dailyCap", -1).takeIf { it in 1..50 }
            else -> null
        }
        val explicitUnavailable = root.boolOrDefault(
            "unavailable_all",
            root.boolOrDefault("unavailableAll", false),
        )
        return AvailabilitySettings(
            slots = slots.filter { it.available },
            dailyCap = dailyCap,
            unavailableAll = explicitUnavailable || (slots.isNotEmpty() && slots.none { it.available }),
        )
    }

    private fun parseEventComponent(obj: JSONObject): EventComponentFlag {
        val cfg = obj.obj("config")
        val key = obj.firstStr("key", "id")
        return EventComponentFlag(
            id = key,
            title = obj.firstStr("title", "label", "labelRu")
                .ifBlank { cfg?.firstStr("title", "label", "labelRu").orEmpty() }
                .ifBlank { key },
            subtitle = obj.str("subtitle").ifBlank { cfg?.str("subtitle").orEmpty() },
            icon = obj.firstStr("icon", "drawable").ifBlank { cfg?.firstStr("icon", "drawable").orEmpty() },
            enabled = obj.optBoolean("enabled", true),
            badgeCount = obj.optInt("badge_count", obj.optInt("badgeCount", cfg?.optInt("badge_count", 0) ?: 0)),
            order = obj.optInt("order", obj.optInt("sort_order", cfg?.optInt("order", 0) ?: 0)),
            expiresAt = obj.firstStr("expires_at", "expiresAt").ifBlank { cfg?.firstStr("expires_at", "expiresAt").orEmpty() },
        )
    }

    companion object {
        private const val PREFS = "sirius_demo_session"
        private const val KEY_TOKEN = "api_token"
        private const val KEY_BASE_URL = "base_url"
        private const val KEY_LAST_SYNC = "last_sync_at"
        private const val KEY_DEVICE_ID = "install_device_id"
        private const val KEY_APP_FOREGROUND = "app_foreground_active"
        private const val META_API_BASE_URL = "ru.siriusbiotech.app.API_BASE_URL"
        private const val DEFAULT_PRODUCTION_BASE_URL = "https://158.160.205.107"
        private const val DEBUG_EMULATOR_BASE_URL = "http://10.0.2.2:8080"
        private const val DEBUG_LOCALHOST_BASE_URL = "http://127.0.0.1:8080"
        private const val LOGOUT_TIMEOUT_MS = 3000
        private const val MESSAGES_PAGE_SIZE = 200
        private const val MESSAGES_MAX_PAGES = 5
        private val DEBUG_LOOPBACK_HOSTS = setOf("10.0.2.2", "127.0.0.1", "localhost", "::1")
        private val PUBLISHED_POST_LABELS = setOf("PUBLISHED", "ADAPTED2027", "ARCHIVE2026")
        private val SENSITIVE_CACHE_PREFIXES = listOf(
            "/api/v1/auth/",
            "/api/v1/me/sessions",
            "/api/v1/qr/my-badge",
            "/api/v1/me/profile",
            "/api/v1/me/password",
            "/api/v1/me/delete",
            "/api/v1/me/muted",
            "/api/v1/me/hidden-recommendations",
            "/api/v1/blocks",
            "/api/v1/reports",
            "/api/v1/chats",
            "/api/v1/presence",
            "/api/v1/events",
        )
        private const val WORK_NAME_PERIODIC = "sirius_notification_poll_periodic"
        private const val WORK_NAME_IMMEDIATE = "sirius_notification_poll_immediate"
        private const val KEY_READ_NOTIFICATIONS_PREFIX = "read_notifications_"
        private const val KEY_DISMISSED_NOTIFICATIONS_PREFIX = "dismissed_notifications_"
        private const val KEY_SEEN_NOTIFICATIONS_PREFIX = "seen_server_notifications_"
    }
}
