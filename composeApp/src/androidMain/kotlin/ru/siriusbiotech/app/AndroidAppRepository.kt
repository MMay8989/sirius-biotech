package ru.siriusbiotech.app.data

import android.content.Context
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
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
import java.net.UnknownHostException
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import ru.siriusbiotech.app.NotificationPollWorker

/**
 * Android-first data layer over the local FastAPI demo backend.
 * Uses only platform APIs so the first KMP scaffold builds with the cached toolchain.
 */
class AndroidAppRepository(context: Context) : AppRepository {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val candidates = listOf("http://10.0.2.2:8080", "http://127.0.0.1:8080")
    private var cacheFallbackListener: (() -> Unit)? = null
    private var unauthorizedListener: (() -> Unit)? = null
    @Volatile
    private var foregroundActive = prefs.getBoolean(KEY_APP_FOREGROUND, false)
    @Volatile
    private var activeEventStream: HttpURLConnection? = null
    @Volatile
    private var cacheFallbackUsed = false
    private val cacheDir: File get() = File(appContext.filesDir, "sirius_cache")

    override fun getSuggestedBaseUrls(): List<String> = (listOf(configuredBaseUrl()) + candidates).distinct()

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

    private fun readHttpCache(path: String): String? =
        runCatching { httpCacheFile(path).takeIf { it.isFile }?.readText(Charsets.UTF_8) }.getOrNull()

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

    override fun clearLocalCache() {
        runCatching { cacheDir.deleteRecursively() }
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
            val obj = JSONObject()
                .put("chat_id", item.chatId)
                .put("temp_id", item.tempId)
                .put("client_message_id", item.clientMessageId)
                .put("text", item.text)
                .put("reply_preview", item.replyPreview)
                .put("reply_sender", item.replySender)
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
                    replyPreview = obj.str("reply_preview"),
                    replySender = obj.str("reply_sender"),
                )
            }
        }.getOrDefault(emptyList())
    }

    override fun getBaseUrl(): String = configuredBaseUrl()

    override fun getUiScale(): Float = prefs.getFloat(KEY_UI_SCALE, 1f)

    override fun saveUiScale(scale: Float) {
        prefs.edit().putFloat(KEY_UI_SCALE, scale).apply()
    }

    override fun setBaseUrl(url: String) {
        val normalized = url.trim().trimEnd('/')
        if (normalized.isNotEmpty()) prefs.edit().putString(KEY_BASE_URL, normalized).apply()
    }

    private fun configuredBaseUrl(): String = prefs.getString(KEY_BASE_URL, null) ?: candidates.first()

    private fun token(): String? = prefs.getString(KEY_TOKEN, null)?.takeIf { it.isNotBlank() }

    override fun logout() {
        stopBackgroundNotifications()
        prefs.edit().remove(KEY_TOKEN).apply()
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

    private fun cacheableGet(path: String): Boolean =
        path.startsWith("/api/v1/") &&
            !path.startsWith("/api/v1/presence") &&
            !Regex("/api/v1/chats/[^/]+/activity(\\?|$)").containsMatchIn(path)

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
        val response = JSONObject(request("POST", "/api/v1/auth/login", body = body, token = null))
        val accessToken = response.str("access_token")
        if (accessToken.isBlank()) throw ApiException("Сервер не вернул токен входа")
        prefs.edit().putString(KEY_TOKEN, accessToken).apply()
        parseProfile(response.obj("profile") ?: throw ApiException("Сервер не вернул профиль"))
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
        val response = JSONObject(request("POST", "/api/v1/auth/verify-pin", body = body, token = null))
        val accessToken = response.str("access_token")
        if (accessToken.isBlank()) throw ApiException("Сервер не вернул токен входа")
        prefs.edit().putString(KEY_TOKEN, accessToken).apply()
        parseProfile(response.obj("profile") ?: throw ApiException("Сервер не вернул профиль"))
    }

    override suspend fun passwordLogin(email: String, password: String): UserProfile = withContext(Dispatchers.IO) {
        val body = JSONObject().put("email", email.trim()).put("password", password)
        val response = JSONObject(request("POST", "/api/v1/auth/password-login", body = body, token = null))
        val accessToken = response.str("access_token")
        if (accessToken.isBlank()) throw ApiException("Сервер не вернул токен входа")
        prefs.edit().putString(KEY_TOKEN, accessToken).apply()
        parseProfile(response.obj("profile") ?: throw ApiException("Сервер не вернул профиль"))
    }

    override suspend fun setPassword(password: String): UserProfile = withContext(Dispatchers.IO) {
        val body = JSONObject().put("password", password)
        parseProfile(JSONObject(request("POST", "/api/v1/auth/password", body = body)))
    }

    override suspend fun submitRecovery(surname: String, contact: String): String = withContext(Dispatchers.IO) {
        val body = JSONObject().put("surname", surname.trim()).put("contact", contact.trim())
        val root = JSONObject(request("POST", "/api/v1/auth/recovery", body = body, token = null))
        root.str("message").ifBlank { "Заявка отправлена" }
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
        parseProfile(JSONObject(request("POST", "/api/v1/me/password/change", body = body)))
    }

    override suspend fun getProfile(): UserProfile = withContext(Dispatchers.IO) {
        parseProfile(JSONObject(request("GET", "/api/v1/me/profile")))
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
        parseProfile(JSONObject(request("PATCH", "/api/v1/me/profile", body = body)))
    }

    override suspend fun uploadAvatar(bytes: ByteArray, mimeType: String): UserProfile = withContext(Dispatchers.IO) {
        val bases = (listOf(configuredBaseUrl()) + candidates).distinct()
        var lastError: Exception? = null
        for (base in bases) {
            try {
                val text = requestMultipart(base, "/api/v1/profile/avatar", bytes, mimeType)
                if (base != configuredBaseUrl()) prefs.edit().putString(KEY_BASE_URL, base).apply()
                return@withContext parseProfile(JSONObject(text))
            } catch (e: ApiException) {
                throw e
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw ApiException("Не удалось загрузить фото: ${lastError?.message ?: "ошибка сети"}")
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

    override suspend fun getRecSysPeople(limit: Int): RecPeopleResponse = withContext(Dispatchers.IO) {
        val root = JSONObject(request("GET", "/api/v1/recsys/people?limit=$limit"))
        val items = root.array("items").objects().map { obj ->
            val badges = obj.optJSONArray("xai_badges")?.let { arr ->
                (0 until arr.length()).mapNotNull { arr.optString(it, "").takeIf { s -> s.isNotBlank() } }
            }.orEmpty()
            val tags = obj.optJSONArray("scrutable_tags")?.let { arr ->
                (0 until arr.length()).mapNotNull { idx ->
                    arr.optJSONObject(idx)?.optString("label", "")?.takeIf { s -> s.isNotBlank() }
                }
            }.orEmpty()
            val cleanTags = tags.distinct().take(4)
            val bullets = buildList {
                badges.drop(1).take(3).forEach(::add)
                if (isEmpty() && cleanTags.isNotEmpty()) add("Общие интересы: " + cleanTags.joinToString(", "))
            }
            RecMatchCard(
                personId = obj.str("id"),
                name = obj.str("name"),
                company = obj.str("company"),
                position = obj.str("position"),
                bio = obj.str("bio"),
                avatarUrl = absoluteMedia(obj.str("avatar_url")),
                reasonCode = obj.str("reason_code"),
                reasonHeadline = badges.firstOrNull().orEmpty(),
                reasonBullets = bullets,
                matchedTags = cleanTags,
                score = obj.optDouble("score", 0.0),
            )
        }.filter { it.personId.isNotBlank() }
        RecPeopleResponse(
            items = items,
            abstained = root.optBoolean("abstained", false),
            abstentionReason = root.str("abstention_reason"),
        )
    }

    override suspend fun sendRecSysFeedback(targetId: String, action: String, reason: String) = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("target_id", targetId)
            .put("target_kind", "person")
            .put("action", action)
            .put("reason", reason)
        request("POST", "/api/v1/recsys/feedback", body = body)
        Unit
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
        parseBootstrap(JSONObject(request("GET", "/api/v1/bootstrap")))
    }

    override suspend fun loadPublicBootstrap(): BootstrapData = withContext(Dispatchers.IO) {
        parseBootstrap(JSONObject(request("GET", "/api/v1/public/bootstrap", token = null)))
    }

    private fun parseBootstrap(root: JSONObject): BootstrapData {
        val rawSessions = root.array("sessions").objects()
        val publishedSessions = rawSessions.filter { it.str("label") == "PUBLISHED" }
        val sessions = (publishedSessions.ifEmpty { rawSessions }).map(::parseSession)

        val rawPosts = root.array("posts").objects()
        val publishedPosts = rawPosts.filter { it.str("label") == "PUBLISHED" }
        val posts = (publishedPosts.ifEmpty { rawPosts }).map(::parsePost)

        val people = root.array("people").objects()
            .filter { it.str("role") != "speaker_archive2026" && !it.optBoolean("archive", false) }
            .map(::parsePerson)

        return BootstrapData(sessions = sessions, posts = posts, people = people)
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
        val authToken = token() ?: throw ApiException("Требуется вход", 401)
        val connection = (URL(configuredBaseUrl() + "/api/v1/events").openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 7000
            readTimeout = 0
            useCaches = false
            instanceFollowRedirects = false
            setRequestProperty("Accept", "text/event-stream")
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
        JSONArray(request("GET", "/api/v1/chats")).objects().map(::parseChat)
    }

    override suspend fun getMessages(chatId: String): List<ChatMessage> = withContext(Dispatchers.IO) {
        val array = JSONArray(request("GET", "/api/v1/chats/$chatId/messages?limit=100&offset=0"))
        array.objects().map(::parseMessage)
    }

    override suspend fun sendMessage(chatId: String, text: String, replyToId: Long?, forwardedFrom: String?, clientMessageId: String?): ChatMessage = withContext(Dispatchers.IO) {
        val body = JSONObject().put("text", text.trim())
        if (replyToId != null) body.put("reply_to_id", replyToId)
        if (!forwardedFrom.isNullOrBlank()) body.put("forwarded_from", forwardedFrom.trim())
        if (!clientMessageId.isNullOrBlank()) body.put("client_message_id", clientMessageId)
        parseMessage(JSONObject(request("POST", "/api/v1/chats/$chatId/messages", body = body)))
    }

    override suspend fun deleteMessage(chatId: String, messageId: Long) = withContext(Dispatchers.IO) {
        request("DELETE", "/api/v1/chats/$chatId/messages/$messageId")
        Unit
    }

    override suspend fun uploadChatAttachment(chatId: String, bytes: ByteArray, name: String, mime: String): ChatAttachment = withContext(Dispatchers.IO) {
        val isImage = mime.startsWith("image/")
        val path = if (isImage) "/api/v1/chats/$chatId/attachments" else "/api/v1/chats/$chatId/files"
        val safeName = if (isImage) "photo.jpg" else name.ifBlank { "file" }
        val safeMime = if (isImage) "image/jpeg" else mime.ifBlank { "application/octet-stream" }
        val root = multipartJson(path, bytes, safeName, safeMime)
        ChatAttachment(
            id = root.str("attachment_id"),
            name = root.str("name").ifBlank { if (isImage) "Фото" else name.ifBlank { "Файл" } },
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
        parseMessage(JSONObject(request("POST", "/api/v1/chats/$chatId/messages", body = body)))
    }

    override suspend fun downloadChatAttachment(chatId: String, attachmentId: String, isImage: Boolean): ByteArray = withContext(Dispatchers.IO) {
        val path = if (isImage) "/api/v1/chats/$chatId/attachments/$attachmentId" else "/api/v1/chats/$chatId/files/$attachmentId"
        requestBytes(path)
    }

    override suspend fun clearChat(chatId: String) = withContext(Dispatchers.IO) {
        request("DELETE", "/api/v1/chats/$chatId/messages")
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
        val bases = (listOf(configuredBaseUrl()) + candidates).distinct()
        var lastError: Exception? = null
        for (base in bases) {
            try {
                val text = requestMultipart(base, "/api/v1/groups/$groupId/avatar", bytes, mimeType)
                if (base != configuredBaseUrl()) prefs.edit().putString(KEY_BASE_URL, base).apply()
                return@withContext parseGroupInfo(JSONObject(text))
            } catch (e: ApiException) {
                throw e
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw ApiException("Не удалось загрузить фото группы: ${lastError?.message ?: "ошибка сети"}")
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
        fun intervals(obj: JSONObject?): List<MeetingInterval> =
            obj?.optJSONArray("items")?.objects()?.mapNotNull { item ->
                val start = item.str("start"); val end = item.str("end")
                if (start.isBlank() || end.isBlank()) null else MeetingInterval(start, end)
            }.orEmpty()
        MeetingOptions(
            busy = busy,
            selfAvailability = intervals(available?.optJSONObject("self")),
            peerAvailability = intervals(available?.optJSONObject("peer")),
        )
    }

    override suspend fun createMeeting(personId: String, startsAt: String, location: String, title: String, message: String): Meeting = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("person_id", personId)
            .put("starts_at", startsAt)
            .put("location", location)
            .put("title", title)
            .put("message", message)
        parseMeeting(JSONObject(request("POST", "/api/v1/meetings", body = body)))
    }

    override suspend fun counterMeeting(meetingId: String, startsAt: String, location: String, title: String, message: String): Meeting = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("starts_at", startsAt)
            .put("location", location)
            .put("title", title)
            .put("message", message)
        parseMeeting(JSONObject(request("POST", "/api/v1/meetings/$meetingId/counter", body = body)))
    }

    // ---------------------------------------------------------------------
    // HTTP
    // ---------------------------------------------------------------------

    private fun request(
        method: String,
        path: String,
        body: JSONObject? = null,
        token: String? = token(),
    ): String {
        val bases = (listOf(configuredBaseUrl()) + candidates).distinct()
        var lastConnectionError: Exception? = null
        for (base in bases) {
            try {
                val result = requestOnce(base, method, path, body, token)
                if (base != configuredBaseUrl()) prefs.edit().putString(KEY_BASE_URL, base).apply()
                return result
            } catch (e: ApiException) {
                if (e.code == 0 && method == "GET" && cacheableGet(path)) {
                    val cached = readHttpCache(path)
                    if (cached != null) {
                        markCacheFallback()
                        return cached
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
                return cached
            }
        }
        throw ApiException(
            "Не удалось подключиться к серверу. Проверьте, что backend запущен, и адрес: ${configuredBaseUrl()}" +
                (lastConnectionError?.message?.let { " ($it)" } ?: "")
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
        val url = URL(base + path)
        val connection = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 7000
            readTimeout = 15000
            useCaches = false
            instanceFollowRedirects = false
            setRequestProperty("Accept", "application/json")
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
                if (code == 401 && token != null) unauthorizedListener?.invoke()
                throw apiException(code, text)
            }
            val result = text.ifBlank { "{}" }
            if (method == "GET" && cacheableGet(path)) writeHttpCache(path, result)
            return result
        } finally {
            connection.disconnect()
        }
    }

    private fun apiException(code: Int, text: String): ApiException {
        val detail = runCatching { JSONObject(text).optString("detail") }.getOrNull().orEmpty()
        return ApiException(
            code = code,
            message = when (code) {
                401 -> detail.ifBlank { "Неверный код или сессия истекла" }
                403 -> detail.ifBlank { "Недоступно для этого пользователя" }
                404 -> detail.ifBlank { "Не найдено" }
                409 -> detail.ifBlank { "Действие конфликтует с текущим состоянием" }
                413 -> detail.ifBlank { "Файл слишком большой" }
                422 -> detail.ifBlank { "Проверьте введённые данные" }
                429 -> detail.ifBlank { "Слишком много попыток. Попробуйте позже" }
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
        val token = token() ?: throw ApiException("Требуется вход", 401)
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
        val bases = (listOf(configuredBaseUrl()) + candidates).distinct()
        var lastError: Exception? = null
        for (base in bases) {
            try {
                val text = requestMultipart(base, path, bytes, mimeType, fileName)
                if (base != configuredBaseUrl()) prefs.edit().putString(KEY_BASE_URL, base).apply()
                return JSONObject(text)
            } catch (e: ApiException) {
                throw e
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw ApiException("Не удалось загрузить файл: ${lastError?.message ?: "ошибка сети"}")
    }

    private fun requestBytes(path: String): ByteArray {
        if (!hasNetwork()) {
            val cached = runCatching { fileCacheFile(path).takeIf { it.isFile }?.readBytes() }.getOrNull()
            if (cached != null) {
                markCacheFallback()
                return cached
            }
            throw ApiException("Нет подключения к интернету. Проверьте соединение и попробуйте снова.", 0)
        }
        val token = token() ?: throw ApiException("Требуется вход", 401)
        val bases = (listOf(configuredBaseUrl()) + candidates).distinct()
        var lastError: Exception? = null
        for (base in bases) {
            var connection: HttpURLConnection? = null
            try {
                connection = (URL(base + path).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 7000
                    readTimeout = 30000
                    useCaches = false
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
                if (!path.contains("/media/")) runCatching { writeAtomic(fileCacheFile(path), result) }
                if (base != configuredBaseUrl()) prefs.edit().putString(KEY_BASE_URL, base).apply()
                return result
            } catch (e: ApiException) {
                throw e
            } catch (e: Exception) {
                lastError = e
            } finally {
                connection?.disconnect()
            }
        }
        val cached = runCatching { fileCacheFile(path).takeIf { it.isFile }?.readBytes() }.getOrNull()
        if (cached != null) {
            markCacheFallback()
            return cached
        }
        throw ApiException("Не удалось скачать файл: ${lastError?.message ?: "ошибка сети"}")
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
            passwordSet = obj.optBoolean("passwordSet", false),
            passwordChangedAt = obj.str("passwordChangedAt"),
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

    private fun parsePost(obj: JSONObject): PostItem {
        val summary = obj.str("summary").ifBlank { obj.str("description") }
        val body = obj.str("body").ifBlank { summary }
        return PostItem(
            id = obj.str("id"),
            title = obj.str("title"),
            category = obj.str("category").ifBlank { obj.str("rubric") },
            date = obj.str("date").ifBlank { obj.str("published_at").take(10) },
            summary = summary,
            body = body,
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
        reason = obj.str("reason"),
        message = obj.str("message"),
    )

    companion object {
        private const val PREFS = "sirius_demo_session"
        private const val KEY_TOKEN = "api_token"
        private const val KEY_BASE_URL = "base_url"
        private const val KEY_UI_SCALE = "ui_scale"
        private const val KEY_LAST_SYNC = "last_sync_at"
        private const val KEY_DEVICE_ID = "install_device_id"
        private const val KEY_APP_FOREGROUND = "app_foreground_active"
        private const val WORK_NAME_PERIODIC = "sirius_notification_poll_periodic"
        private const val WORK_NAME_IMMEDIATE = "sirius_notification_poll_immediate"
        private const val KEY_READ_NOTIFICATIONS_PREFIX = "read_notifications_"
        private const val KEY_DISMISSED_NOTIFICATIONS_PREFIX = "dismissed_notifications_"
        private const val KEY_SEEN_NOTIFICATIONS_PREFIX = "seen_server_notifications_"
    }
}
