@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package ru.siriusbiotech.app

import kotlinx.cinterop.ObjCSignatureOverride
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import platform.CoreCrypto.CC_SHA256
import platform.CoreCrypto.CC_SHA256_DIGEST_LENGTH
import platform.Foundation.NSBundle
import platform.Foundation.NSCachesDirectory
import platform.Foundation.NSData
import platform.Foundation.NSError
import platform.Foundation.NSFileManager
import platform.Foundation.NSHTTPURLResponse
import platform.Foundation.NSMutableURLRequest
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSNumber
import platform.Foundation.NSRecursiveLock
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSURL
import platform.Foundation.NSURLComponents
import platform.Foundation.NSURLIsExcludedFromBackupKey
import platform.Foundation.NSURLRequest
import platform.Foundation.NSURLRequestReloadIgnoringLocalCacheData
import platform.Foundation.NSURLResponse
import platform.Foundation.NSURLSession
import platform.Foundation.NSURLSessionConfiguration
import platform.Foundation.NSURLSessionDataDelegateProtocol
import platform.Foundation.NSURLSessionDataTask
import platform.Foundation.NSURLSessionResponseAllow
import platform.Foundation.NSURLSessionResponseCancel
import platform.Foundation.NSURLSessionResponseDisposition
import platform.Foundation.NSURLSessionTask
import platform.Foundation.NSURLSessionTaskDelegateProtocol
import platform.Foundation.NSUUID
import platform.Foundation.NSUserDefaults
import platform.Foundation.NSUserDomainMask
import platform.Foundation.dataTaskWithRequest
import platform.Foundation.dataWithBytes
import platform.Foundation.dataWithContentsOfFile
import platform.Foundation.setHTTPBody
import platform.Foundation.setHTTPMethod
import platform.Foundation.setValue
import platform.Foundation.writeToURL
import platform.Network.nw_path_get_status
import platform.Network.nw_path_monitor_cancel
import platform.Network.nw_path_monitor_create
import platform.Network.nw_path_monitor_set_queue
import platform.Network.nw_path_monitor_set_update_handler
import platform.Network.nw_path_monitor_start
import platform.Network.nw_path_monitor_t
import platform.Network.nw_path_status_satisfied
import platform.UIKit.UIApplicationDidBecomeActiveNotification
import platform.UIKit.UIApplicationDidEnterBackgroundNotification
import platform.UIKit.UIDevice
import platform.UserNotifications.UNMutableNotificationContent
import platform.UserNotifications.UNNotificationRequest
import platform.UserNotifications.UNNotificationSound
import platform.UserNotifications.UNUserNotificationCenter
import platform.darwin.NSObject
import platform.darwin.dispatch_queue_create
import platform.posix.memcpy
import ru.siriusbiotech.app.data.ApiException
import ru.siriusbiotech.app.data.AppConfig
import ru.siriusbiotech.app.data.AppRepository
import ru.siriusbiotech.app.data.AuthCandidate
import ru.siriusbiotech.app.data.AvailabilitySettings
import ru.siriusbiotech.app.data.AvailabilitySlot
import ru.siriusbiotech.app.data.BootstrapData
import ru.siriusbiotech.app.data.ChatActivity
import ru.siriusbiotech.app.data.ChatAttachment
import ru.siriusbiotech.app.data.ChatMessage
import ru.siriusbiotech.app.data.ChatReader
import ru.siriusbiotech.app.data.ChatSummary
import ru.siriusbiotech.app.data.DeleteCodeChallenge
import ru.siriusbiotech.app.data.EventComponentFlag
import ru.siriusbiotech.app.data.FavoriteRef
import ru.siriusbiotech.app.data.GroupCapabilities
import ru.siriusbiotech.app.data.GroupInfo
import ru.siriusbiotech.app.data.GroupMember
import ru.siriusbiotech.app.data.GroupPermissions
import ru.siriusbiotech.app.data.IcebreakerDraft
import ru.siriusbiotech.app.data.InterestProfile
import ru.siriusbiotech.app.data.LocalRecSysEngine
import ru.siriusbiotech.app.data.Meeting
import ru.siriusbiotech.app.data.MeetingBusy
import ru.siriusbiotech.app.data.MeetingInterval
import ru.siriusbiotech.app.data.MeetingOptions
import ru.siriusbiotech.app.data.MeetingTableSlot
import ru.siriusbiotech.app.data.NotificationSettings
import ru.siriusbiotech.app.data.OwnProfilePatch
import ru.siriusbiotech.app.data.PartnerBoothItem
import ru.siriusbiotech.app.data.PartnerRep
import ru.siriusbiotech.app.data.PasswordResetChallenge
import ru.siriusbiotech.app.data.PendingAttachment
import ru.siriusbiotech.app.data.PendingOutgoing
import ru.siriusbiotech.app.data.Person
import ru.siriusbiotech.app.data.PinChallenge
import ru.siriusbiotech.app.data.PollItem
import ru.siriusbiotech.app.data.PollOption
import ru.siriusbiotech.app.data.PostItem
import ru.siriusbiotech.app.data.PresenceInfo
import ru.siriusbiotech.app.data.QrBadgePayload
import ru.siriusbiotech.app.data.QrContactItem
import ru.siriusbiotech.app.data.QrScanResult
import ru.siriusbiotech.app.data.RealtimeEvent
import ru.siriusbiotech.app.data.RecFeedbackRequest
import ru.siriusbiotech.app.data.RecMatchCard
import ru.siriusbiotech.app.data.RecPartnerCard
import ru.siriusbiotech.app.data.RecPeopleResponse
import ru.siriusbiotech.app.data.RecSessionCard
import ru.siriusbiotech.app.data.ServerNotification
import ru.siriusbiotech.app.data.SessionInfo
import ru.siriusbiotech.app.data.SessionItem
import ru.siriusbiotech.app.data.SessionQaItem
import ru.siriusbiotech.app.data.SessionRatingSummary
import ru.siriusbiotech.app.data.UserProfile
import ru.siriusbiotech.app.data.isoMoscowDate
import ru.siriusbiotech.app.data.localizeServerStatusMessage
import ru.siriusbiotech.app.data.localizeUserFacingError
import kotlin.concurrent.Volatile
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.min
import kotlin.math.round

// =========================================================================
// Read-only Map Config Sync Models (`GET /api/v1/map/config`)
// =========================================================================

data class IosMapClosure(
    val id: String,
    val title: String,
    val reason: String,
    val floor: Int,
    val kind: String,
    val x: Double?,
    val y: Double?,
    val radiusM: Double,
    val polygon: List<Pair<Double, Double>>,
    val active: Boolean,
    val updatedAt: String = "",
)

data class IosMapPoiOverride(
    val id: String,
    val poiId: String,
    val name: String,
    val shortName: String,
    val category: String,
    val hallNum: Int?,
    val floor: Int,
    val x: Double,
    val y: Double,
    val description: String,
    val partnerId: String,
    val hidden: Boolean,
    val updatedAt: String = "",
)

data class IosMapMaskedZone(
    val id: String,
    val label: String,
    val floor: Int,
    val polygon: List<Pair<Double, Double>>,
    val active: Boolean,
    val updatedAt: String = "",
)

data class IosMapConfig(
    val revision: String,
    val floor: Int,
    val centerX: Double?,
    val centerY: Double?,
    val closures: List<IosMapClosure>,
    val poisOverride: List<IosMapPoiOverride>,
    val maskedZones: List<IosMapMaskedZone>,
    val basePlacesCount: Int = 0,
    val rawJson: String = "",
)

// =========================================================================
// IosAppRepository — Full Native iOS Data Layer over NSURLSession + Keychain
// =========================================================================

class IosAppRepository(
    private val sessionStore: IosSecureSessionStore = IosSecureSessionStore.shared,
) : AppRepository {

    private val defaults = NSUserDefaults.standardUserDefaults
    private val fileManager = NSFileManager.defaultManager
    private val lock = NSRecursiveLock()
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val localRecSys = LocalRecSysEngine()

    private val isDebugBuild: Boolean = resolveDebugFlag()
    private val defaultBaseUrl: String = resolveDefaultBaseUrl()
    private val candidates: List<String> = if (isDebugBuild) {
        listOf(defaultBaseUrl, DEBUG_LOCALHOST_BASE_URL).distinct()
    } else {
        listOf(defaultBaseUrl)
    }

    private var cacheFallbackListener: (() -> Unit)? = null
    private var unauthorizedListener: (() -> Unit)? = null

    @Volatile
    private var foregroundActive: Boolean = true

    @Volatile
    private var networkAvailable: Boolean = true

    @Volatile
    private var cacheFallbackUsed: Boolean = false

    @Volatile
    private var activeSseTask: NSURLSessionDataTask? = null

    private var pathMonitor: nw_path_monitor_t? = null
    private val monitorQueue = dispatch_queue_create("ru.siriusbiotech.app.network", null)

    private val noRedirectDelegate = NoRedirectSessionDelegate()

    // Ephemeral session prevents iOS NSURLCache / cookies from writing sensitive API traffic to disk (BT-I-007).
    private val apiSession: NSURLSession by lazy {
        val cfg = NSURLSessionConfiguration.ephemeralSessionConfiguration().apply {
            timeoutIntervalForRequest = 15.0
            timeoutIntervalForResource = 30.0
            URLCache = null
            HTTPCookieStorage = null
            HTTPShouldSetCookies = false
        }
        NSURLSession.sessionWithConfiguration(cfg, delegate = noRedirectDelegate, delegateQueue = null)
    }

    private val cacheRootPath: String by lazy {
        val base = (NSSearchPathForDirectoriesInDomains(
            NSCachesDirectory,
            NSUserDomainMask,
            true,
        ).firstOrNull() as? String)?.trimEnd('/') ?: "/tmp"
        "$base/sirius_cache"
    }

    init {
        ensureCacheDirExcludedFromBackup(cacheRootPath)
        val activeBaseUrl = configuredBaseUrl()
        // BT-I-006 / BT-I-011: Enforce strict URL-bound session isolation on startup.
        if (sessionStore.clearIfBaseUrlMismatch(activeBaseUrl)) {
            clearLocalSessionState()
        }
        observeAppLifecycle()
    }

    private fun observeAppLifecycle() {
        val center = NSNotificationCenter.defaultCenter
        center.addObserverForName(
            name = UIApplicationDidBecomeActiveNotification,
            `object` = null,
            queue = null,
        ) { _ ->
            setForegroundActive(true)
        }
        center.addObserverForName(
            name = UIApplicationDidEnterBackgroundNotification,
            `object` = null,
            queue = null,
        ) { _ ->
            setForegroundActive(false)
        }
    }

    fun setForegroundActive(active: Boolean) {
        foregroundActive = active
        if (!active) {
            runCatching { activeSseTask?.cancel() }
        }
    }

    override fun isForegroundActive(): Boolean = foregroundActive

    override fun isDemoBuild(): Boolean = isDebugBuild

    override fun getSuggestedBaseUrls(): List<String> =
        (listOf(configuredBaseUrl()) + candidates).filter(::isAllowedBaseUrl).distinct()

    override fun startNetworkMonitoring(onChange: (Boolean) -> Unit) {
        lock.withLock {
            if (pathMonitor != null) return
            val monitor = nw_path_monitor_create()
            pathMonitor = monitor
            nw_path_monitor_set_update_handler(monitor) { path ->
                val online = nw_path_get_status(path) == nw_path_status_satisfied
                networkAvailable = online
                onChange(online)
            }
            nw_path_monitor_set_queue(monitor, monitorQueue)
            nw_path_monitor_start(monitor)
        }
        onChange(networkAvailable)
    }

    override fun stopNetworkMonitoring() {
        lock.withLock {
            val monitor = pathMonitor ?: return
            pathMonitor = null
            nw_path_monitor_cancel(monitor)
        }
    }

    override fun isNetworkAvailable(): Boolean = networkAvailable

    private fun requireNetwork() {
        if (!networkAvailable) {
            throw ApiException("Нет подключения к интернету. Проверьте соединение и попробуйте снова.", 0)
        }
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

    private fun markCacheFallback() {
        cacheFallbackUsed = true
        cacheFallbackListener?.invoke()
    }

    override fun saveLastSyncAt(value: String) {
        defaults.setObject(value, forKey = KEY_LAST_SYNC)
    }

    override fun getLastSyncAt(): String = defaults.stringForKey(KEY_LAST_SYNC).orEmpty()

    override fun clearLocalCache() {
        wipeSiriusCache()
        defaults.removeObjectForKey(KEY_LAST_SYNC)
        IosRemoteBitmapCache.clear()
        cacheFallbackUsed = false
    }

    // ---------------------------------------------------------------------
    // Disk Cache Helpers (Library/Caches/sirius_cache, excluded from iCloud backup)
    // ---------------------------------------------------------------------

    private fun ensureCacheDirExcludedFromBackup(path: String) {
        fileManager.createDirectoryAtPath(
            path,
            withIntermediateDirectories = true,
            attributes = null,
            error = null,
        )
        NSURL.fileURLWithPath(path).setResourceValue(
            NSNumber(bool = true),
            forKey = NSURLIsExcludedFromBackupKey,
            error = null,
        )
    }

    private fun wipeSiriusCache() {
        runCatching {
            fileManager.removeItemAtPath(cacheRootPath, error = null)
        }
        // P1-38: Always purge NSUserDefaults ETag/URL metadata alongside map_config.json so a
        // subsequent fetch after logout/clearLocalCache never triggers 304 Not Modified without cache.
        runCatching {
            IosMapConfigFetcher.clearCachedMetadata()
        }
    }

    private fun sha256Hex(value: String): String {
        val input = value.encodeToByteArray()
        val digest = UByteArray(CC_SHA256_DIGEST_LENGTH)
        input.usePinned { inPinned ->
            digest.usePinned { outPinned ->
                CC_SHA256(
                    if (input.isEmpty()) null else inPinned.addressOf(0),
                    input.size.convert(),
                    outPinned.addressOf(0).reinterpret(),
                )
            }
        }
        val hexChars = "0123456789abcdef"
        val sb = StringBuilder(digest.size * 2)
        for (b in digest) {
            val v = b.toInt() and 0xFF
            sb.append(hexChars[v ushr 4])
            sb.append(hexChars[v and 0x0F])
        }
        return sb.toString()
    }

    private fun writeFileAtomic(path: String, bytes: ByteArray) {
        val parent = path.substringBeforeLast('/', "")
        if (parent.isNotEmpty()) ensureCacheDirExcludedFromBackup(parent)
        val url = NSURL.fileURLWithPath(path)
        bytes.toRepoNSData().writeToURL(url, atomically = true)
        url.setResourceValue(NSNumber(bool = true), forKey = NSURLIsExcludedFromBackupKey, error = null)
    }

    private fun readFileBytes(path: String): ByteArray? {
        if (!fileManager.fileExistsAtPath(path)) return null
        val data = NSData.dataWithContentsOfFile(path) ?: return null
        return data.toRepoByteArray()
    }

    private fun readFileText(path: String): String? =
        readFileBytes(path)?.decodeToString()

    private fun snapshotPath(accountId: String, name: String): String =
        "$cacheRootPath/snapshots/${sha256Hex("$accountId::$name")}.json"

    private fun saveSnapshot(accountId: String, name: String, raw: String) {
        runCatching { writeFileAtomic(snapshotPath(accountId, name), raw.encodeToByteArray()) }
    }

    private fun loadSnapshot(accountId: String, name: String): String? =
        runCatching { readFileText(snapshotPath(accountId, name)) }.getOrNull()

    private fun httpCachePath(path: String): String =
        "$cacheRootPath/http/${sha256Hex(path)}.json"

    private fun fileCachePath(path: String): String =
        "$cacheRootPath/files/${sha256Hex(path)}.bin"

    private fun vectorPackBytesPath(accountId: String): String =
        "$cacheRootPath/recsys/${sha256Hex(accountId)}_pack.sbsv"

    private fun vectorPackEtagPath(accountId: String): String =
        "$cacheRootPath/recsys/${sha256Hex(accountId)}_etag.txt"

    private fun isSensitiveCachePath(path: String): Boolean {
        val clean = path.substringBefore('?').trimEnd('/')
        if (SENSITIVE_CACHE_PREFIXES.any { prefix ->
                val norm = prefix.trimEnd('/')
                clean == norm || clean.startsWith("$norm/")
            }
        ) return true
        return Regex("^/api/v1/chats/[^/]+/activity$").matches(clean)
    }

    private fun cacheableGet(path: String): Boolean {
        val clean = path.substringBefore('?').trimEnd('/')
        return clean.startsWith("/api/v1/") && !isSensitiveCachePath(clean)
    }

    private fun readHttpCache(path: String): String? {
        if (!cacheableGet(path)) return null
        return runCatching { readFileText(httpCachePath(path)) }.getOrNull()
    }

    private fun writeHttpCache(path: String, text: String) {
        if (!cacheableGet(path)) return
        runCatching {
            val target = httpCachePath(path)
            if (readFileText(target) == text) return
            writeFileAtomic(target, text.encodeToByteArray())
        }
    }

    override suspend fun saveCachedOutbox(items: List<PendingOutgoing>) = withContext(Dispatchers.IO) {
        val dir = "$cacheRootPath/outbox"
        ensureCacheDirExcludedFromBackup(dir)
        val arr = JsonArr()
        items.forEach { item ->
            val atts = JsonArr()
            item.attachments.forEachIndexed { index, attachment ->
                val fileName = "${item.clientMessageId}_$index.bin"
                runCatching { writeFileAtomic("$dir/$fileName", attachment.bytes) }
                atts.add(
                    JsonObj()
                        .put("name", attachment.name)
                        .put("mime", attachment.mime)
                        .put("file", fileName),
                )
            }
            val obj = JsonObj()
                .put("chat_id", item.chatId)
                .put("temp_id", item.tempId)
                .put("client_message_id", item.clientMessageId)
                .put("text", item.text)
                .put("reply_preview", item.replyPreview)
                .put("reply_sender", item.replySender)
                .put("created_at", item.createdAt)
                .put("temp_attachment_ids", JsonArr.fromStrings(item.tempAttachmentIds))
                .put("attachments", atts)
            if (item.replyToId != null) obj.put("reply_to_id", item.replyToId)
            arr.add(obj)
        }
        writeFileAtomic("$cacheRootPath/outbox.json", arr.toJsonString().encodeToByteArray())
    }

    override suspend fun loadCachedOutbox(): List<PendingOutgoing> = withContext(Dispatchers.IO) {
        val raw = readFileText("$cacheRootPath/outbox.json") ?: return@withContext emptyList()
        val dir = "$cacheRootPath/outbox"
        runCatching {
            val arr = parseJsonArray(raw)
            arr.objects().mapNotNull { obj ->
                val attObjs = obj.optArray("attachments")?.objects().orEmpty()
                val attachments = attObjs.mapNotNull { att ->
                    val bytes = readFileBytes("$dir/${att.str("file")}") ?: return@mapNotNull null
                    PendingAttachment(bytes = bytes, name = att.str("name"), mime = att.str("mime"))
                }
                if (attObjs.isNotEmpty() && attachments.isEmpty()) return@mapNotNull null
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

    // ---------------------------------------------------------------------
    // Base URL Validation & URL-Bound Session Security (BT-I-006 / BT-I-011)
    // ---------------------------------------------------------------------

    override fun getBaseUrl(): String = configuredBaseUrl()

    override fun setBaseUrl(url: String) {
        val normalized = normalizeBaseUrl(url) ?: return
        if (!isAllowedBaseUrl(normalized)) return
        val previousUrl = configuredBaseUrl()
        val previousOrigin = IosSecureSessionStore.normalizeBaseUrlForBinding(previousUrl)
        val nextOrigin = IosSecureSessionStore.normalizeBaseUrlForBinding(normalized)
        val urlChanged = previousOrigin != nextOrigin
        val hadSession = sessionStore.hasSession()
        val previousBoundUrl = sessionStore.getBoundBaseUrl()
        val previousToken = if (
            urlChanged && hadSession && !previousBoundUrl.isNullOrBlank() && isAllowedBaseUrl(previousBoundUrl)
        ) {
            sessionStore.getAccessTokenForBaseUrl(previousBoundUrl)
        } else {
            null
        }

        defaults.setObject(normalized, forKey = KEY_BASE_URL)

        val mismatchCleared = sessionStore.clearIfBaseUrlMismatch(normalized)
        if (urlChanged || mismatchCleared) {
            runCatching { activeSseTask?.cancel() }
            if (!previousBoundUrl.isNullOrBlank() && !previousToken.isNullOrBlank()) {
                ioScope.launch {
                    revokeTokenOnServer(previousBoundUrl, previousToken)
                }
            }
            clearLocalSessionState()
            if (hadSession) {
                unauthorizedListener?.invoke()
            }
        }
    }

    private fun resolveDebugFlag(): Boolean {
        val plistVal = NSBundle.mainBundle.objectForInfoDictionaryKey("SBS_DEBUG_BUILD")
        return when (plistVal) {
            is Boolean -> plistVal
            is NSNumber -> plistVal.boolValue
            is String -> plistVal.equals("true", ignoreCase = true) || plistVal == "1"
            else -> false
        }
    }

    private fun resolveDefaultBaseUrl(): String {
        val plistUrl = (NSBundle.mainBundle.objectForInfoDictionaryKey(INFO_PLIST_API_BASE_URL) as? String)
            ?.let(::normalizeBaseUrl)
        if (plistUrl != null && isAllowedBaseUrl(plistUrl)) return plistUrl
        return DEFAULT_PRODUCTION_BASE_URL
    }

    private fun normalizeBaseUrl(raw: String): String? {
        val trimmed = raw.trim().trimEnd('/')
        if (trimmed.isEmpty()) return null
        val c = NSURLComponents(string = trimmed)
        val scheme = c.scheme?.lowercase().orEmpty()
        if (scheme != "https" && scheme != "http") return null
        if (c.host.isNullOrBlank()) return null
        if (!c.user.isNullOrBlank() || !c.password.isNullOrBlank()) return null
        if (!c.query.isNullOrBlank() || !c.fragment.isNullOrBlank()) return null
        return trimmed
    }

    private fun isLoopbackDebugHost(host: String): Boolean {
        val normalized = host.trim().lowercase().removePrefix("[").removeSuffix("]")
        return normalized in DEBUG_LOOPBACK_HOSTS
    }

    internal fun isAllowedBaseUrl(url: String): Boolean {
        val c = NSURLComponents(string = url.trim())
        val host = c.host?.trim().orEmpty()
        if (host.isBlank()) return false
        if (!c.user.isNullOrBlank() || !c.password.isNullOrBlank()) return false
        return when (c.scheme?.lowercase()) {
            "https" -> true
            "http" -> isDebugBuild && isLoopbackDebugHost(host)
            else -> false
        }
    }

    private fun ensureAllowedBaseUrl(base: String) {
        if (!isAllowedBaseUrl(base)) {
            val msg = if (isDebugBuild) {
                "Недопустимый адрес сервера: требуется HTTPS (HTTP разрешён только для localhost в debug-сборке)"
            } else {
                "Для защищённой сборки требуется HTTPS-адрес сервера"
            }
            throw ApiException(msg)
        }
    }

    private fun configuredBaseUrl(): String {
        val saved = defaults.stringForKey(KEY_BASE_URL)?.let(::normalizeBaseUrl)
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
            if (sessionStore.hasSession()) clearLocalSessionState()
            return null
        }
        val hadSession = sessionStore.hasSession()
        val boundToken = sessionStore.getAccessTokenForBaseUrl(baseUrl)
        if (hadSession && boundToken == null) {
            clearLocalSessionState()
        }
        return boundToken
    }

    private fun currentAccountId(): String =
        sessionStore.getUserId()?.takeIf { it.isNotBlank() } ?: ANONYMOUS_ACCOUNT_ID

    private fun persistAuthSession(
        response: JsonObj,
        boundBaseUrl: String = configuredBaseUrl(),
    ): UserProfile {
        ensureAllowedBaseUrl(boundBaseUrl)
        val accessToken = response.str("access_token")
        if (accessToken.isBlank()) throw ApiException("Сервер не вернул токен входа")
        val profileObj = response.obj("profile") ?: throw ApiException("Сервер не вернул профиль")
        val user = parseProfile(profileObj)
        val profileRaw = profileObj.toJsonString()
        sessionStore.saveSession(
            IosStoredSession(
                accessToken = accessToken,
                refreshToken = response.str("refresh_token"),
                userId = user.id,
                sessionJson = profileRaw,
                boundBaseUrl = IosSecureSessionStore.normalizeBaseUrlForBinding(boundBaseUrl),
            ),
        )
        // P1-71: Invalidate image cache & auth token cache after login so mounted widgets reload avatars.
        IosRemoteBitmapCache.clear()
        saveSnapshot(user.id, SNAPSHOT_PROFILE, profileRaw)
        return user
    }

    private fun captureRevocableSession(): Pair<String?, String?> {
        val boundBase = sessionStore.getBoundBaseUrl()?.takeIf(::isAllowedBaseUrl)
            ?: configuredBaseUrl().takeIf(::isAllowedBaseUrl)
        val activeToken = boundBase?.let { sessionStore.getAccessTokenForBaseUrl(it) }
        return boundBase to activeToken
    }

    private suspend fun revokeTokenOnServer(base: String, authToken: String): Boolean {
        if (!networkAvailable || !isAllowedBaseUrl(base) || authToken.isBlank()) return false
        return runCatching {
            val resp = executeHttp(
                url = "$base/api/v1/auth/logout",
                method = "POST",
                headers = mapOf(
                    "Accept" to "application/json",
                    "Content-Type" to "application/json; charset=utf-8",
                    "Authorization" to "Bearer $authToken",
                    "X-Device-Name" to deviceLabel(),
                    "X-Device-Id" to deviceId(),
                ),
                body = "{}".encodeToByteArray(),
                timeoutSeconds = LOGOUT_TIMEOUT_SECONDS,
            )
            resp.statusCode in 200..299
        }.getOrDefault(false)
    }

    private fun clearLocalSessionState() {
        sessionStore.clear()
        defaults.removeObjectForKey(KEY_LAST_SYNC)
        wipeSiriusCache()
        IosRemoteBitmapCache.clear()
        localRecSys.reset()
        cacheFallbackUsed = false
    }

    /**
     * Suspends to invoke `POST /api/v1/auth/logout` with the active Bearer token
     * BEFORE wiping Apple Keychain, local caches, and image bitmaps (BT-I-011 / BT-I-007).
     */
    override suspend fun logoutRemote(): Boolean = withContext(Dispatchers.IO) {
        val (boundBase, activeToken) = captureRevocableSession()
        runCatching { activeSseTask?.cancel() }
        val revoked = if (boundBase != null && activeToken != null) {
            revokeTokenOnServer(boundBase, activeToken)
        } else {
            false
        }
        clearLocalSessionState()
        revoked
    }

    override fun logout() {
        val (boundBase, activeToken) = captureRevocableSession()
        runCatching { activeSseTask?.cancel() }
        clearLocalSessionState()
        if (boundBase != null && activeToken != null) {
            ioScope.launch {
                revokeTokenOnServer(boundBase, activeToken)
            }
        }
    }

    fun hasStoredSession(): Boolean = token() != null

    // ---------------------------------------------------------------------
    // Authentication Endpoints
    // ---------------------------------------------------------------------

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
        val body = JsonObj().put("code", code.trim())
        val (base, raw) = requestWithBase("POST", "/api/v1/auth/login", body = body, authToken = null)
        persistAuthSession(parseJsonObject(raw), boundBaseUrl = base)
    }

    override suspend fun searchSurname(surname: String): List<AuthCandidate> = withContext(Dispatchers.IO) {
        val body = JsonObj().put("last_name", surname.trim())
        val root = parseJsonObject(request("POST", "/api/v1/auth/search", body = body, authToken = null))
        root.array("items").objects().map {
            AuthCandidate(
                selectionId = it.str("selection_id"),
                name = it.str("name"),
                contact = it.str("contact"),
            )
        }
    }

    override suspend fun searchEmail(email: String): List<AuthCandidate> = withContext(Dispatchers.IO) {
        val body = JsonObj().put("email", email.trim())
        val root = parseJsonObject(request("POST", "/api/v1/auth/search-email", body = body, authToken = null))
        root.array("items").objects().map {
            AuthCandidate(
                selectionId = it.str("selection_id"),
                name = it.str("name"),
                contact = it.str("contact"),
            )
        }
    }

    override suspend fun sendPin(selectionId: String): PinChallenge = withContext(Dispatchers.IO) {
        val body = JsonObj().put("selection_id", selectionId)
        val root = parseJsonObject(request("POST", "/api/v1/auth/send-pin", body = body, authToken = null))
        PinChallenge(
            challengeId = root.str("challenge_id"),
            contact = root.str("contact"),
            demoCode = root.str("demo_code"),
        )
    }

    override suspend fun verifyPin(challengeId: String, code: String): UserProfile = withContext(Dispatchers.IO) {
        val body = JsonObj().put("challenge_id", challengeId).put("code", code.trim())
        val (base, raw) = requestWithBase("POST", "/api/v1/auth/verify-pin", body = body, authToken = null)
        persistAuthSession(parseJsonObject(raw), boundBaseUrl = base)
    }

    override suspend fun passwordLogin(email: String, password: String): UserProfile = withContext(Dispatchers.IO) {
        val body = JsonObj().put("email", email.trim()).put("password", password)
        val (base, raw) = requestWithBase("POST", "/api/v1/auth/password-login", body = body, authToken = null)
        persistAuthSession(parseJsonObject(raw), boundBaseUrl = base)
    }

    override suspend fun setPassword(password: String): UserProfile = withContext(Dispatchers.IO) {
        val body = JsonObj().put("password", password)
        val raw = request("POST", "/api/v1/auth/password", body = body)
        parseAndCacheProfile(raw)
    }

    override suspend fun submitRecovery(surname: String, contact: String): String = withContext(Dispatchers.IO) {
        val body = JsonObj().put("surname", surname.trim()).put("contact", contact.trim())
        val root = parseJsonObject(request("POST", "/api/v1/auth/recovery", body = body, authToken = null))
        localizeServerStatusMessage(
            raw = root.str("message"),
            ru = true,
            fallback = "Запрос отправлен организаторам на проверку",
        )
    }

    override suspend fun requestPasswordReset(email: String): PasswordResetChallenge = withContext(Dispatchers.IO) {
        val body = JsonObj().put("email", email.trim())
        val root = parseJsonObject(request("POST", "/api/v1/auth/password-reset/request", body = body, authToken = null))
        PasswordResetChallenge(
            contact = root.str("contact"),
            demoCode = root.str("demo_code"),
        )
    }

    override suspend fun confirmPasswordReset(email: String, code: String, password: String) = withContext(Dispatchers.IO) {
        val body = JsonObj()
            .put("email", email.trim())
            .put("code", code.trim())
            .put("password", password)
        request("POST", "/api/v1/auth/password-reset/confirm", body = body, authToken = null)
        Unit
    }

    override suspend fun requestPasswordChangeCode(): PasswordResetChallenge = withContext(Dispatchers.IO) {
        val root = parseJsonObject(request("POST", "/api/v1/me/password/request-code", body = JsonObj()))
        PasswordResetChallenge(contact = root.str("contact"), demoCode = root.str("demo_code"))
    }

    override suspend fun changePasswordWithCode(code: String, password: String): UserProfile = withContext(Dispatchers.IO) {
        val body = JsonObj().put("code", code.trim()).put("password", password)
        parseAndCacheProfile(request("POST", "/api/v1/me/password/change", body = body))
    }

    // ---------------------------------------------------------------------
    // Profile, Bootstrap & System Config
    // ---------------------------------------------------------------------

    override suspend fun getProfile(): UserProfile = withContext(Dispatchers.IO) {
        try {
            parseAndCacheProfile(request("GET", "/api/v1/me/profile"))
        } catch (e: ApiException) {
            if (e.code == 0) {
                val cached = loadSnapshot(currentAccountId(), SNAPSHOT_PROFILE)
                    ?: sessionStore.getSessionJson()
                if (!cached.isNullOrBlank()) {
                    markCacheFallback()
                    return@withContext parseProfile(parseJsonObject(cached))
                }
            }
            throw e
        }
    }

    private fun parseAndCacheProfile(raw: String): UserProfile {
        val obj = parseJsonObject(raw)
        val user = parseProfile(obj)
        if (user.id.isNotBlank()) {
            sessionStore.saveUserId(user.id)
            sessionStore.saveSessionJson(raw)
            saveSnapshot(user.id, SNAPSHOT_PROFILE, raw)
        }
        return user
    }

    override suspend fun patchOwnProfile(patch: OwnProfilePatch): UserProfile = withContext(Dispatchers.IO) {
        val body = JsonObj()
        patch.surname?.let { body.put("surname", it) }
        patch.givenName?.let { body.put("firstName", it) }
        patch.patronymic?.let { body.put("patronymic", it) }
        patch.category?.let { body.put("category", it) }
        patch.company?.let { body.put("company", it) }
        patch.position?.let { body.put("position", it) }
        patch.phone?.let { body.put("phone", it) }
        patch.bio?.let { body.put("bio", it) }
        patch.interests?.let { list -> body.put("interests", JsonArr.fromStrings(list)) }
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
                val text = requestMultipart(base, "/api/v1/profile/avatar", bytes, mimeType, "avatar.jpg")
                val updated = parseAndCacheProfile(text)
                IosRemoteBitmapCache.clear()
                return@withContext updated
            } catch (e: ApiException) {
                throw e
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw ApiException("Не удалось загрузить фото: ${localizeUserFacingError(lastError?.message, ru = true, fallback = "ошибка сети")}")
    }

    override suspend fun loadBootstrap(): BootstrapData = withContext(Dispatchers.IO) {
        val accountId = currentAccountId()
        try {
            val raw = request("GET", "/api/v1/bootstrap")
            saveSnapshot(accountId, SNAPSHOT_BOOTSTRAP, raw)
            parseBootstrap(parseJsonObject(raw))
        } catch (e: ApiException) {
            if (e.code == 0) {
                val cached = loadSnapshot(accountId, SNAPSHOT_BOOTSTRAP)
                if (!cached.isNullOrBlank()) {
                    markCacheFallback()
                    return@withContext parseBootstrap(parseJsonObject(cached))
                }
            }
            throw e
        }
    }

    override suspend fun loadPublicBootstrap(): BootstrapData = withContext(Dispatchers.IO) {
        try {
            val raw = request("GET", "/api/v1/public/bootstrap", authToken = null)
            saveSnapshot(ANONYMOUS_ACCOUNT_ID, SNAPSHOT_PUBLIC_BOOTSTRAP, raw)
            parseBootstrap(parseJsonObject(raw))
        } catch (e: ApiException) {
            if (e.code == 0) {
                val cached = loadSnapshot(ANONYMOUS_ACCOUNT_ID, SNAPSHOT_PUBLIC_BOOTSTRAP)
                if (!cached.isNullOrBlank()) {
                    markCacheFallback()
                    return@withContext parseBootstrap(parseJsonObject(cached))
                }
            }
            throw e
        }
    }

    override suspend fun getNews(): List<PostItem> = withContext(Dispatchers.IO) {
        val accountId = currentAccountId()
        try {
            val raw = request("GET", "/api/v1/news", authToken = token())
            saveSnapshot(accountId, SNAPSHOT_NEWS, raw)
            parsePublishedPosts(parseJsonItems(raw))
        } catch (e: ApiException) {
            if (e.code == 0) {
                val cached = loadSnapshot(accountId, SNAPSHOT_NEWS)
                if (!cached.isNullOrBlank()) {
                    markCacheFallback()
                    return@withContext parsePublishedPosts(parseJsonItems(cached))
                }
            }
            throw e
        }
    }

    private fun parsePublishedPosts(rawPosts: List<JsonObj>): List<PostItem> {
        val visible = rawPosts.filter { obj ->
            val lbl = obj.str("label").trim().uppercase()
            lbl.isEmpty() || lbl in VISIBLE_CONTENT_LABELS
        }
        return (visible.ifEmpty { rawPosts }).map(::parsePost)
    }

    private fun parseBootstrap(root: JsonObj): BootstrapData {
        // P0-11: Preserve all visible programme labels (PUBLISHED + ADAPTED2027 + ARCHIVE2026)
        // so publishing a single PUBLISHED session never hides the 62 ADAPTED2027 sessions.
        val rawSessions = root.array("sessions").objects()
        val visibleSessions = rawSessions.filter { obj ->
            val lbl = obj.str("label").trim().uppercase()
            lbl.isEmpty() || lbl in VISIBLE_CONTENT_LABELS
        }
        val sessions = (visibleSessions.ifEmpty { rawSessions }).map(::parseSession)

        // Preserve exact backend chronological posts order (PUBLISHED + ARCHIVE2026 + ADAPTED2027)
        val posts = parsePublishedPosts(root.array("posts").objects())

        val people = root.array("people").objects()
            .filter { it.str("role") != "speaker_archive2026" && !it.optBoolean("archive", false) }
            .map(::parsePerson)

        val partners = root.optArray("partners")?.objects()?.map(::parsePartnerBooth).orEmpty()

        return BootstrapData(sessions = sessions, posts = posts, people = people, partners = partners)
    }

    override suspend fun getAppConfig(): AppConfig = withContext(Dispatchers.IO) {
        val root = parseJsonObject(request("GET", "/api/v1/config", authToken = null))
        AppConfig(
            forumClosed = root.optBoolean("forum_closed", false),
            maintenance = root.optBoolean("maintenance", false),
        )
    }

    // ---------------------------------------------------------------------
    // Read-Only Map Config Sync (`GET /api/v1/map/config`)
    // ---------------------------------------------------------------------

    /**
     * Fetches the read-only admin-managed Floor-2 map configuration (`closures`,
     * `pois_override`, `masked_zones`, `meta`, `revision`) from `GET /api/v1/map/config`.
     * Attendee clients consume this strictly read-only (no closure editing controls).
     */
    suspend fun fetchMapConfig(floor: Int? = 2): IosMapConfig = withContext(Dispatchers.IO) {
        val base = configuredBaseUrl()
        ensureAllowedBaseUrl(base)
        val targetFloor = floor ?: 2
        val cached = loadCachedMapConfig()
        if (!networkAvailable) {
            if (cached != null) {
                markCacheFallback()
                return@withContext cached
            }
            throw ApiException("Нет подключения к интернету. Проверьте соединение и попробуйте снова.", 0)
        }
        // P1-38: If no local map cache file exists, clear any lingering ETag metadata first
        // so the server never responds 304 Not Modified without a local payload.
        if (cached == null) {
            IosMapConfigFetcher.clearCachedMetadata()
        }
        var result = IosMapConfigFetcher.fetchMapConfig(
            baseUrl = base,
            floor = targetFloor,
            cachedRevision = cached?.revision,
        )
        if (result.notModified) {
            val usableCache = cached ?: loadCachedMapConfig()
            if (usableCache != null) {
                return@withContext usableCache
            }
            // Recover unconditionally if cache vanished between check and 304 response.
            IosMapConfigFetcher.clearCachedMetadata()
            result = IosMapConfigFetcher.fetchMapConfig(
                baseUrl = base,
                floor = targetFloor,
                cachedRevision = null,
            )
            if (result.notModified) {
                loadCachedMapConfig()?.let { return@withContext it }
            }
        }
        result.config?.let { return@withContext it }
        if (result.statusCode == 0 && cached != null) {
            markCacheFallback()
            return@withContext cached
        }
        if (result.statusCode !in 200..299 && result.statusCode != 0) {
            throw apiException(result.statusCode, result.errorMessage)
        }
        throw ApiException(
            "Не удалось загрузить конфигурацию карты: ${localizeUserFacingError(result.errorMessage, ru = true, fallback = "ошибка сети")}",
            result.statusCode,
        )
    }

    fun loadCachedMapConfig(): IosMapConfig? =
        IosMapConfigFetcher.loadCached(configuredBaseUrl())

    // ---------------------------------------------------------------------
    // Notifications, Presence & Real-Time SSE Stream
    // ---------------------------------------------------------------------

    override suspend fun getServerNotifications(): List<ServerNotification> = withContext(Dispatchers.IO) {
        val root = parseJsonObject(request("GET", "/api/v1/notifications"))
        root.array("items").objects().map { item ->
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
        }
    }

    override suspend fun markServerNotificationsRead(ids: List<String>, all: Boolean) = withContext(Dispatchers.IO) {
        val body = JsonObj()
            .put("ids", JsonArr.fromStrings(ids))
            .put("all", all)
        request("POST", "/api/v1/notifications/read", body = body)
        Unit
    }

    override suspend fun deleteServerNotification(id: String) = withContext(Dispatchers.IO) {
        request("DELETE", "/api/v1/notifications/${percentEncode(id)}")
        Unit
    }

    override fun getReadNotificationIds(userId: String): Set<String> =
        readStringSet(KEY_READ_NOTIFICATIONS_PREFIX + userId)

    override fun saveReadNotificationIds(userId: String, ids: Set<String>) {
        writeStringSet(KEY_READ_NOTIFICATIONS_PREFIX + userId, ids)
    }

    override fun getDismissedNotificationIds(userId: String): Set<String> =
        readStringSet(KEY_DISMISSED_NOTIFICATIONS_PREFIX + userId)

    override fun saveDismissedNotificationIds(userId: String, ids: Set<String>) {
        writeStringSet(KEY_DISMISSED_NOTIFICATIONS_PREFIX + userId, ids)
    }

    override fun getSeenNotificationIds(userId: String): Set<String> =
        readStringSet(KEY_SEEN_NOTIFICATIONS_PREFIX + userId)

    override fun saveSeenNotificationIds(userId: String, ids: Set<String>) {
        writeStringSet(KEY_SEEN_NOTIFICATIONS_PREFIX + userId, ids.toList().takeLast(500).toSet())
    }

    override fun hasSeenNotificationState(userId: String): Boolean =
        defaults.objectForKey(KEY_SEEN_NOTIFICATIONS_PREFIX + userId) != null

    override fun claimNotificationDelivery(id: String): Boolean = lock.withLock {
        val seen = readStringSet(KEY_DELIVERED_SYSTEM_NOTIFICATIONS)
        if (id in seen) return@withLock false
        writeStringSet(KEY_DELIVERED_SYSTEM_NOTIFICATIONS, (seen + id).toList().takeLast(500).toSet())
        true
    }

    override fun showSystemNotification(title: String, body: String) {
        runCatching {
            val content = UNMutableNotificationContent().apply {
                setTitle(title)
                setBody(body)
                setSound(UNNotificationSound.defaultSound())
            }
            val request = UNNotificationRequest.requestWithIdentifier(
                identifier = "sbs_${NSUUID().UUIDString()}",
                content = content,
                trigger = null,
            )
            UNUserNotificationCenter.currentNotificationCenter().addNotificationRequest(
                request,
                withCompletionHandler = null,
            )
        }
    }

    override suspend fun heartbeatPresence() = withContext(Dispatchers.IO) {
        if (!foregroundActive) return@withContext
        request("POST", "/api/v1/presence/heartbeat")
        Unit
    }

    override suspend fun getPresence(ids: List<String>): List<PresenceInfo> = withContext(Dispatchers.IO) {
        val clean = ids.filter { it.isNotBlank() }.distinct().take(100)
        if (clean.isEmpty()) return@withContext emptyList()
        val root = parseJsonObject(request("GET", "/api/v1/presence?ids=${clean.joinToString(",")}"))
        root.array("items").objects().map { item ->
            PresenceInfo(
                id = item.str("id"),
                online = item.optBoolean("online", false),
                lastSeen = item.str("last_seen"),
            )
        }
    }

    override suspend fun getChatActivity(chatId: String): ChatActivity = withContext(Dispatchers.IO) {
        val root = parseJsonObject(request("GET", "/api/v1/chats/$chatId/activity"))
        val typingUsers = root.array("typing_users").objects().map { item ->
            ChatReader(
                id = item.str("id"),
                name = item.str("name"),
                avatarUrl = absoluteMedia(item.str("avatar_url")),
            )
        }
        ChatActivity(
            kind = root.str("kind").ifBlank { "direct" },
            online = root.optBoolean("online", false),
            lastSeen = root.str("last_seen"),
            typing = root.optBoolean("typing", false),
            typingUsers = typingUsers,
        )
    }

    override suspend fun sendTyping(chatId: String, typing: Boolean) = withContext(Dispatchers.IO) {
        request("POST", "/api/v1/chats/$chatId/typing", body = JsonObj().put("typing", typing))
        Unit
    }

    override suspend fun streamEvents(onEvent: (RealtimeEvent) -> Unit) = withContext(Dispatchers.IO) {
        if (!foregroundActive) return@withContext
        requireNetwork()
        val base = configuredBaseUrl()
        ensureAllowedBaseUrl(base)
        val authToken = token(base) ?: throw ApiException("Требуется вход", 401)
        val url = NSURL(string = "$base/api/v1/events")
            ?: throw ApiException("Некорректный адрес сервера")

        val req = NSMutableURLRequest.requestWithURL(url).apply {
            setHTTPMethod("GET")
            setCachePolicy(NSURLRequestReloadIgnoringLocalCacheData)
            setTimeoutInterval(3600.0)
            setValue("text/event-stream", forHTTPHeaderField = "Accept")
            setValue("no-cache", forHTTPHeaderField = "Cache-Control")
            setValue("Bearer $authToken", forHTTPHeaderField = "Authorization")
            setValue(deviceLabel(), forHTTPHeaderField = "X-Device-Name")
            setValue(deviceId(), forHTTPHeaderField = "X-Device-Id")
        }

        suspendCancellableCoroutine<Unit> { cont ->
            var sseSession: NSURLSession? = null
            val delegate = SseStreamDelegate(
                isActive = { foregroundActive && cont.isActive },
                onEvent = onEvent,
                onUnauthorized = { unauthorizedListener?.invoke() },
                onComplete = { error ->
                    activeSseTask = null
                    sseSession?.finishTasksAndInvalidate()
                    if (cont.isActive) {
                        if (error != null) cont.resumeWithException(error)
                        else cont.resume(Unit)
                    }
                },
            )
            val cfg = NSURLSessionConfiguration.ephemeralSessionConfiguration().apply {
                timeoutIntervalForRequest = 3600.0
                timeoutIntervalForResource = 0.0
                URLCache = null
                HTTPCookieStorage = null
                HTTPShouldSetCookies = false
            }
            val session = NSURLSession.sessionWithConfiguration(cfg, delegate = delegate, delegateQueue = null)
            sseSession = session
            val task = session.dataTaskWithRequest(req)
            activeSseTask = task
            cont.invokeOnCancellation {
                activeSseTask = null
                task.cancel()
                session.invalidateAndCancel()
            }
            task.resume()
        }
    }

    // ---------------------------------------------------------------------
    // Moderation, Blocks, Sessions & Account Settings
    // ---------------------------------------------------------------------

    override suspend fun getMutedPeople(): List<Person> = withContext(Dispatchers.IO) {
        val root = parseJsonObject(request("GET", "/api/v1/me/muted"))
        root.array("items").objects().map { item ->
            Person(
                id = item.str("id"),
                name = item.str("name"),
                role = "attendee",
                company = "",
                position = "",
                bio = "",
                avatarUrl = absoluteMedia(item.str("avatar_url")),
            )
        }
    }

    override suspend fun mutePerson(personId: String) = withContext(Dispatchers.IO) {
        request("POST", "/api/v1/me/muted/$personId")
        Unit
    }

    override suspend fun unmutePerson(personId: String) = withContext(Dispatchers.IO) {
        request("DELETE", "/api/v1/me/muted/$personId")
        Unit
    }

    override suspend fun getBlockedUsers(): List<Person> = withContext(Dispatchers.IO) {
        parseJsonObject(request("GET", "/api/v1/blocks")).array("items").objects().map(::parsePerson)
    }

    override suspend fun blockPerson(personId: String) = withContext(Dispatchers.IO) {
        request("POST", "/api/v1/blocks/$personId", body = JsonObj())
        Unit
    }

    override suspend fun unblockPerson(personId: String) = withContext(Dispatchers.IO) {
        request("DELETE", "/api/v1/blocks/$personId")
        Unit
    }

    override suspend fun getHiddenRecommendations(): List<Person> = withContext(Dispatchers.IO) {
        parseJsonObject(request("GET", "/api/v1/me/hidden-recommendations"))
            .array("items").objects().map(::parsePerson)
    }

    override suspend fun hideRecommendation(personId: String) = withContext(Dispatchers.IO) {
        request("POST", "/api/v1/me/hidden-recommendations/$personId", body = JsonObj())
        Unit
    }

    override suspend fun restoreRecommendation(personId: String) = withContext(Dispatchers.IO) {
        request("DELETE", "/api/v1/me/hidden-recommendations/$personId")
        localRecSys.clearHideEvent(personId)
        Unit
    }

    override suspend fun sendReport(targetType: String, targetId: String, reason: String, comment: String) =
        withContext(Dispatchers.IO) {
            val body = JsonObj()
                .put("target_type", targetType)
                .put("target_id", targetId)
                .put("reason", reason)
                .put("comment", comment.trim())
            request("POST", "/api/v1/reports", body = body)
            Unit
        }

    override suspend fun getSessions(): List<SessionInfo> = withContext(Dispatchers.IO) {
        parseJsonObject(request("GET", "/api/v1/me/sessions")).array("items").objects().map { obj ->
            SessionInfo(
                id = obj.str("id"),
                device = obj.str("device").ifBlank { "iOS" },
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
        request("POST", "/api/v1/me/sessions/revoke-others", body = JsonObj())
        Unit
    }

    override suspend fun requestAccountDeletion(): DeleteCodeChallenge = withContext(Dispatchers.IO) {
        val root = parseJsonObject(request("POST", "/api/v1/me/delete-request", body = JsonObj()))
        DeleteCodeChallenge(
            contact = root.str("contact"),
            demoCode = root.str("demo_code"),
        )
    }

    override suspend fun confirmAccountDeletion(code: String) = withContext(Dispatchers.IO) {
        request("POST", "/api/v1/me/delete-confirm", body = JsonObj().put("code", code.trim()))
        Unit
    }

    override fun getNotificationSettings(): NotificationSettings = NotificationSettings(
        meetings = readBoolPref("notif_meetings", true),
        messages = readBoolPref("notif_messages", true),
        program = readBoolPref("notif_program", false),
        news = readBoolPref("notif_news", true),
        reminders = readBoolPref("notif_reminders", true),
    )

    override fun saveNotificationSettings(settings: NotificationSettings) {
        defaults.setBool(settings.meetings, forKey = "notif_meetings")
        defaults.setBool(settings.messages, forKey = "notif_messages")
        defaults.setBool(settings.program, forKey = "notif_program")
        defaults.setBool(settings.news, forKey = "notif_news")
        defaults.setBool(settings.reminders, forKey = "notif_reminders")
    }

    override fun appVersionName(): String =
        (NSBundle.mainBundle.objectForInfoDictionaryKey("CFBundleShortVersionString") as? String)
            ?.takeIf { it.isNotBlank() } ?: "2.0.0"

    override fun appVersionCode(): Long =
        (NSBundle.mainBundle.objectForInfoDictionaryKey("CFBundleVersion") as? String)
            ?.toLongOrNull() ?: 2L

    // ---------------------------------------------------------------------
    // Favorites & Schedule
    // ---------------------------------------------------------------------

    override suspend fun getFavorites(): List<FavoriteRef> = withContext(Dispatchers.IO) {
        val root = parseJsonObject(request("GET", "/api/v1/favorites"))
        root.array("items").objects().map {
            FavoriteRef(kind = it.str("kind"), itemId = it.str("item_id"))
        }
    }

    override suspend fun saveFavorites(items: List<FavoriteRef>) = withContext(Dispatchers.IO) {
        val array = JsonArr()
        items.forEach {
            array.add(JsonObj().put("kind", it.kind).put("item_id", it.itemId))
        }
        request("PUT", "/api/v1/favorites", body = JsonObj().put("items", array))
        Unit
    }

    override suspend fun setSessionScheduled(sessionId: String, included: Boolean): SessionItem =
        withContext(Dispatchers.IO) {
            parseSession(
                parseJsonObject(
                    request("PUT", "/api/v1/schedule/$sessionId", body = JsonObj().put("included", included)),
                ),
            )
        }

    // ---------------------------------------------------------------------
    // Chats, Attachments & Groups
    // ---------------------------------------------------------------------

    override suspend fun getChats(): List<ChatSummary> = withContext(Dispatchers.IO) {
        val accountId = currentAccountId()
        try {
            val raw = request("GET", "/api/v1/chats")
            saveSnapshot(accountId, SNAPSHOT_CHATS, raw)
            parseJsonArray(raw).objects().map(::parseChat)
        } catch (e: ApiException) {
            if (e.code == 0) {
                val cached = loadSnapshot(accountId, SNAPSHOT_CHATS)
                if (!cached.isNullOrBlank()) {
                    markCacheFallback()
                    return@withContext parseJsonArray(cached).objects().map(::parseChat)
                }
            }
            throw e
        }
    }

    override suspend fun getMessages(chatId: String): List<ChatMessage> = withContext(Dispatchers.IO) {
        val accountId = currentAccountId()
        val key = "${SNAPSHOT_MESSAGES_PREFIX}$chatId"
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
            val mergedById = LinkedHashMap<Long, JsonObj>()
            val firstPage = parseJsonArray(firstRaw).objects()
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
                val olderPage = parseJsonArray(olderRaw).objects()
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
            val mergedArr = JsonArr()
            orderedObjects.forEach { mergedArr.add(it) }
            saveSnapshot(accountId, key, mergedArr.toJsonString())
            orderedObjects.map(::parseMessage)
        } catch (e: ApiException) {
            if (e.code == 0) {
                val cached = loadSnapshot(accountId, key)
                if (!cached.isNullOrBlank()) {
                    markCacheFallback()
                    return@withContext parseJsonArray(cached).objects().map(::parseMessage)
                }
            }
            throw e
        }
    }

    override suspend fun sendMessage(
        chatId: String,
        text: String,
        replyToId: Long?,
        forwardedFrom: String?,
        clientMessageId: String?,
    ): ChatMessage = withContext(Dispatchers.IO) {
        val body = JsonObj().put("text", text.trim())
        if (replyToId != null) body.put("reply_to_id", replyToId)
        if (!forwardedFrom.isNullOrBlank()) body.put("forwarded_from", forwardedFrom.trim())
        if (!clientMessageId.isNullOrBlank()) body.put("client_message_id", clientMessageId)
        val raw = request("POST", "/api/v1/chats/$chatId/messages", body = body)
        parseMessage(parseJsonObject(raw))
    }

    override suspend fun deleteMessage(chatId: String, messageId: Long) = withContext(Dispatchers.IO) {
        request("DELETE", "/api/v1/chats/$chatId/messages/$messageId")
        Unit
    }

    private fun detectSupportedImageMime(bytes: ByteArray): String? {
        if (bytes.size >= 3 &&
            (bytes[0].toInt() and 0xFF) == 0xFF &&
            (bytes[1].toInt() and 0xFF) == 0xD8 &&
            (bytes[2].toInt() and 0xFF) == 0xFF
        ) {
            return "image/jpeg"
        }
        if (bytes.size >= 8 &&
            (bytes[0].toInt() and 0xFF) == 0x89 &&
            bytes[1].toInt() == 0x50 &&
            bytes[2].toInt() == 0x4E &&
            bytes[3].toInt() == 0x47 &&
            bytes[4].toInt() == 0x0D &&
            bytes[5].toInt() == 0x0A &&
            bytes[6].toInt() == 0x1A &&
            bytes[7].toInt() == 0x0A
        ) {
            return "image/png"
        }
        if (bytes.size >= 12 &&
            bytes[0].toInt() == 'R'.code &&
            bytes[1].toInt() == 'I'.code &&
            bytes[2].toInt() == 'F'.code &&
            bytes[3].toInt() == 'F'.code &&
            bytes[8].toInt() == 'W'.code &&
            bytes[9].toInt() == 'E'.code &&
            bytes[10].toInt() == 'B'.code &&
            bytes[11].toInt() == 'P'.code
        ) {
            return "image/webp"
        }
        return null
    }

    override suspend fun uploadChatAttachment(
        chatId: String,
        bytes: ByteArray,
        name: String,
        mime: String,
    ): ChatAttachment = withContext(Dispatchers.IO) {
        val rawMime = mime.trim().lowercase().substringBefore(';').trim()
        val normalizedMime = if (rawMime == "image/jpg") "image/jpeg" else rawMime
        val detectedImageMime = detectSupportedImageMime(bytes)
        val resolvedImageMime = when {
            normalizedMime.startsWith("image/") && detectedImageMime != null -> detectedImageMime
            normalizedMime in SUPPORTED_CHAT_IMAGE_MIMES -> normalizedMime
            else -> null
        }
        val isChatImage = resolvedImageMime != null
        val path = if (isChatImage) "/api/v1/chats/$chatId/attachments" else "/api/v1/chats/$chatId/files"
        val safeMime = resolvedImageMime ?: normalizedMime.ifBlank { "application/octet-stream" }
        val safeName = if (isChatImage) {
            val ext = when (resolvedImageMime) {
                "image/png" -> "png"
                "image/webp" -> "webp"
                else -> "jpg"
            }
            val cleanName = name.trim()
            if (cleanName.isNotBlank() && cleanName.lowercase().endsWith(".$ext")) {
                cleanName
            } else {
                "photo.$ext"
            }
        } else {
            name.ifBlank { "file" }
        }
        val root = multipartJson(path, bytes, safeName, safeMime)
        ChatAttachment(
            id = root.str("attachment_id"),
            name = root.str("name").ifBlank { if (isChatImage) "Фото" else name.ifBlank { "Файл" } },
            mime = root.str("mime").ifBlank { safeMime },
            size = root.optLong("size", bytes.size.toLong()),
        )
    }

    override suspend fun sendAttachmentMessage(
        chatId: String,
        attachmentIds: List<String>,
        text: String,
        replyToId: Long?,
        forwardedFrom: String?,
        clientMessageId: String?,
    ): ChatMessage = withContext(Dispatchers.IO) {
        val body = JsonObj()
            .put("text", text.trim())
            .put("attachment_ids", JsonArr.fromStrings(attachmentIds))
        if (replyToId != null) body.put("reply_to_id", replyToId)
        if (!forwardedFrom.isNullOrBlank()) body.put("forwarded_from", forwardedFrom.trim())
        if (!clientMessageId.isNullOrBlank()) body.put("client_message_id", clientMessageId)
        val raw = request("POST", "/api/v1/chats/$chatId/messages", body = body)
        parseMessage(parseJsonObject(raw))
    }

    override suspend fun downloadChatAttachment(
        chatId: String,
        attachmentId: String,
        isImage: Boolean,
    ): ByteArray = withContext(Dispatchers.IO) {
        val cleanAttachmentId = attachmentId.trim()
        if (cleanAttachmentId.isEmpty()) throw ApiException("Вложение не найдено", 404)
        // P1-39: Fall back on HTTP 404 between `/attachments/` and `/files/` so GIF/HEIC images
        // (uploaded via `/files`) and legacy attachments always download cleanly on iOS.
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
        runCatching {
            fileManager.removeItemAtPath(
                snapshotPath(currentAccountId(), "${SNAPSHOT_MESSAGES_PREFIX}$chatId"),
                error = null,
            )
        }
        Unit
    }

    override suspend fun markChatRead(chatId: String, lastReadId: Long) = withContext(Dispatchers.IO) {
        if (lastReadId <= 0L) return@withContext
        request("PUT", "/api/v1/chats/$chatId/state", body = JsonObj().put("last_read", lastReadId))
        Unit
    }

    override suspend fun createChat(personId: String): ChatSummary = withContext(Dispatchers.IO) {
        val body = JsonObj().put("person_id", personId)
        parseChat(parseJsonObject(request("POST", "/api/v1/chats", body = body)))
    }

    override suspend fun getGroup(groupId: String): GroupInfo = withContext(Dispatchers.IO) {
        parseGroupInfo(parseJsonObject(request("GET", "/api/v1/groups/$groupId")))
    }

    override suspend fun createGroup(
        title: String,
        description: String,
        memberIds: List<String>,
    ): GroupInfo = withContext(Dispatchers.IO) {
        val body = JsonObj()
            .put("title", title.trim())
            .put("description", description.trim())
            .put("member_ids", JsonArr.fromStrings(memberIds))
        parseGroupInfo(parseJsonObject(request("POST", "/api/v1/groups", body = body)))
    }

    override suspend fun updateGroup(groupId: String, title: String?, description: String?): GroupInfo =
        withContext(Dispatchers.IO) {
            val body = JsonObj()
            if (title != null) body.put("title", title.trim())
            if (description != null) body.put("description", description.trim())
            parseGroupInfo(parseJsonObject(request("PATCH", "/api/v1/groups/$groupId", body = body)))
        }

    override suspend fun updateGroupPermissions(groupId: String, permissions: GroupPermissions): GroupInfo =
        withContext(Dispatchers.IO) {
            val body = JsonObj()
                .put("edit_info", permissions.editInfo)
                .put("add_members", permissions.addMembers)
                .put("remove_members", permissions.removeMembers)
                .put("change_roles", permissions.changeRoles)
            parseGroupInfo(parseJsonObject(request("PATCH", "/api/v1/groups/$groupId/permissions", body = body)))
        }

    override suspend fun uploadGroupAvatar(groupId: String, bytes: ByteArray, mimeType: String): GroupInfo =
        withContext(Dispatchers.IO) {
            val bases = candidateBaseUrls(authenticated = true)
            var lastError: Exception? = null
            for (base in bases) {
                try {
                    val text = requestMultipart(base, "/api/v1/groups/$groupId/avatar", bytes, mimeType, "avatar.jpg")
                    val updated = parseGroupInfo(parseJsonObject(text))
                    IosRemoteBitmapCache.clear()
                    return@withContext updated
                } catch (e: ApiException) {
                    throw e
                } catch (e: Exception) {
                    lastError = e
                }
            }
            throw ApiException("Не удалось загрузить фото группы: ${localizeUserFacingError(lastError?.message, ru = true, fallback = "ошибка сети")}")
        }

    override suspend fun addGroupMembers(groupId: String, personIds: List<String>): GroupInfo =
        withContext(Dispatchers.IO) {
            val body = JsonObj().put("person_ids", JsonArr.fromStrings(personIds))
            parseGroupInfo(parseJsonObject(request("POST", "/api/v1/groups/$groupId/members", body = body)))
        }

    override suspend fun updateGroupMemberRole(groupId: String, personId: String, role: String): GroupInfo =
        withContext(Dispatchers.IO) {
            val body = JsonObj().put("role", role)
            parseGroupInfo(parseJsonObject(request("PATCH", "/api/v1/groups/$groupId/members/$personId", body = body)))
        }

    override suspend fun removeGroupMember(groupId: String, personId: String): GroupInfo =
        withContext(Dispatchers.IO) {
            parseGroupInfo(parseJsonObject(request("DELETE", "/api/v1/groups/$groupId/members/$personId")))
        }

    override suspend fun leaveGroup(groupId: String) = withContext(Dispatchers.IO) {
        request("POST", "/api/v1/groups/$groupId/leave", body = JsonObj())
        Unit
    }

    override suspend fun deleteGroup(groupId: String) = withContext(Dispatchers.IO) {
        request("DELETE", "/api/v1/groups/$groupId")
        Unit
    }

    // ---------------------------------------------------------------------
    // Meetings
    // ---------------------------------------------------------------------

    override suspend fun getMeetings(): List<Meeting> = withContext(Dispatchers.IO) {
        parseJsonArray(request("GET", "/api/v1/meetings")).objects().map(::parseMeeting)
    }

    override suspend fun patchMeeting(meetingId: String, status: String, reason: String?): Meeting =
        withContext(Dispatchers.IO) {
            val body = JsonObj().put("status", status)
            if (!reason.isNullOrBlank()) body.put("reason", reason.trim())
            parseMeeting(parseJsonObject(request("PATCH", "/api/v1/meetings/$meetingId", body = body)))
        }

    override suspend fun getMeetingOptions(personId: String): MeetingOptions = withContext(Dispatchers.IO) {
        val root = parseJsonObject(request("GET", "/api/v1/meeting-options?person_id=${percentEncode(personId)}"))
        val busy = root.array("busy").objects().mapNotNull { item ->
            val start = item.str("start")
            val end = item.str("end")
            if (start.isBlank() || end.isBlank()) null else MeetingBusy(start, end)
        }
        val available = root.obj("available")
        fun intervals(key: String): List<MeetingInterval> {
            val arr = available?.optArray(key)
                ?: available?.obj(key)?.optArray("items")
                ?: return emptyList()
            return arr.objects().mapNotNull { item ->
                val start = item.str("start")
                val end = item.str("end")
                if (start.isBlank() || end.isBlank()) null else MeetingInterval(start, end)
            }
        }
        val unavail = root.obj("unavailable_all")
        val caps = root.obj("daily_cap")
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
            selfUnavailableAll = unavail?.optBoolean("self", false) ?: false,
            peerUnavailableAll = unavail?.optBoolean("peer", false) ?: false,
            selfDailyCap = capOf("self"),
            peerDailyCap = capOf("peer"),
        )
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
        val body = JsonObj()
            .put("person_id", personId)
            .put("starts_at", startsAt)
            .put("location", location)
            .put("title", title)
            .put("message", message)
            .put("custom_location", customLocation)
        if (cleanTableId.isNotBlank()) body.put("table_id", cleanTableId)
        parseMeeting(parseJsonObject(request("POST", "/api/v1/meetings", body = body)))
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
        val body = JsonObj()
            .put("starts_at", startsAt)
            .put("location", location)
            .put("title", title)
            .put("message", message)
            .put("custom_location", customLocation)
        if (cleanTableId.isNotBlank()) body.put("table_id", cleanTableId)
        parseMeeting(parseJsonObject(request("POST", "/api/v1/meetings/$meetingId/counter", body = body)))
    }

    override suspend fun getAvailableTables(date: String, time: String): List<MeetingTableSlot> =
        withContext(Dispatchers.IO) {
            val cleanDate = date.trim()
            val cleanTime = time.trim().take(5)
            if (cleanDate.isEmpty() || cleanTime.isEmpty()) return@withContext emptyList()
            val path = "/api/v1/meetings/tables/available?date=${percentEncode(cleanDate)}&time=${percentEncode(cleanTime)}"
            val raw = request("GET", path)
            parseJsonItems(raw).mapNotNull { item ->
                val tableId = item.firstStr("table_id", "tableId", "id")
                if (tableId.isBlank()) return@mapNotNull null
                MeetingTableSlot(
                    tableId = tableId,
                    label = item.str("label").ifBlank { tableId },
                    zone = item.str("zone").ifBlank { "Партнёринг" },
                    capacity = item.optInt("capacity", 2),
                    available = item.optBoolean("available", true),
                )
            }
        }

    // ---------------------------------------------------------------------
    // Recommendations, Interest Profiling & On-Device LocalRecSysEngine
    // ---------------------------------------------------------------------

    override suspend fun getInterestProfile(): InterestProfile = withContext(Dispatchers.IO) {
        val accountId = currentAccountId()
        try {
            val raw = request("GET", "/api/v1/recsys/profile")
            saveSnapshot(accountId, SNAPSHOT_INTEREST_PROFILE, raw)
            parseInterestProfile(parseJsonObject(raw))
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
                val cached = loadSnapshot(accountId, SNAPSHOT_INTEREST_PROFILE)
                if (!cached.isNullOrBlank()) {
                    markCacheFallback()
                    return@withContext parseInterestProfile(parseJsonObject(cached))
                }
            }
            throw e
        }
    }

    override suspend fun updateInterestProfile(profile: InterestProfile): InterestProfile =
        withContext(Dispatchers.IO) {
            val body = JsonObj()
            val normalizedPersona = normalizeRecsysPersona(profile.personaRole)
            if (normalizedPersona != null) body.put("persona", normalizedPersona)
            body.put("seeking_intents", JsonArr.fromStrings(profile.seekingIntents.ifEmpty { profile.goals }.take(10)))
            body.put("offering_intents", JsonArr.fromStrings(profile.offeringIntents.take(10)))
            val validStages = profile.stageFocus.mapNotNull(::normalizeRecsysStage).distinct().take(4)
            body.put("dev_stages", JsonArr.fromStrings(validStages))
            body.put("modalities", JsonArr.fromStrings(profile.modalities.ifEmpty { profile.interests }.distinct().take(5)))
            body.put("therapeutic_areas", JsonArr.fromStrings(profile.therapeuticAreas.distinct().take(5)))
            body.put("skip_onboarding", profile.onboardingSkipped)
            val raw = try {
                request("PUT", "/api/v1/recsys/profile", body = body)
            } catch (e: ApiException) {
                if (e.code == 404) {
                    if (profile.interests.isNotEmpty()) {
                        runCatching { patchOwnProfile(OwnProfilePatch(interests = profile.interests)) }
                    }
                    saveSnapshot(currentAccountId(), SNAPSHOT_INTEREST_PROFILE, body.toJsonString())
                    return@withContext profile
                }
                throw e
            }
            saveSnapshot(currentAccountId(), SNAPSHOT_INTEREST_PROFILE, raw)
            parseInterestProfile(parseJsonObject(raw))
        }

    override suspend fun getRecommendedPeople(limit: Int): RecPeopleResponse = withContext(Dispatchers.IO) {
        val accountId = currentAccountId()
        val safeLimit = limit.coerceIn(1, 5)
        try {
            val raw = request("GET", "/api/v1/recsys/people?limit=$safeLimit")
            saveSnapshot(accountId, SNAPSHOT_REC_PEOPLE, raw)
            parseRecPeopleResponse(raw)
        } catch (e: ApiException) {
            if (e.code == 0) {
                val cached = loadSnapshot(accountId, SNAPSHOT_REC_PEOPLE)
                if (!cached.isNullOrBlank()) {
                    markCacheFallback()
                    return@withContext parseRecPeopleResponse(cached)
                }
                // On-device LocalRecSysEngine offline fallback when cached server slate is absent.
                val cachedBoot = loadSnapshot(accountId, SNAPSHOT_BOOTSTRAP)
                    ?.let { runCatching { parseBootstrap(parseJsonObject(it)) }.getOrNull() }
                if (cachedBoot != null && cachedBoot.people.isNotEmpty()) {
                    val me = (loadSnapshot(accountId, SNAPSHOT_PROFILE) ?: sessionStore.getSessionJson())
                        ?.let { runCatching { parseProfile(parseJsonObject(it)) }.getOrNull() }
                    val ip = loadSnapshot(accountId, SNAPSHOT_INTEREST_PROFILE)
                        ?.let { runCatching { parseInterestProfile(parseJsonObject(it)) }.getOrNull() }
                        ?: InterestProfile()
                    readFileBytes(vectorPackBytesPath(accountId))?.let { localRecSys.ingestVectorPack(it) }
                    markCacheFallback()
                    return@withContext localRecSys.rankPeopleOffline(
                        me = me,
                        interestProfile = ip,
                        people = cachedBoot.people,
                        hiddenIds = emptySet(),
                        limit = safeLimit,
                        nowMs = currentMoscowMillis(),
                    )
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
            saveSnapshot(accountId, SNAPSHOT_REC_SESSIONS, raw)
            parseJsonItems(raw).map(::parseRecSessionCard)
        } catch (e: ApiException) {
            if (e.code == 0) {
                val cached = loadSnapshot(accountId, SNAPSHOT_REC_SESSIONS)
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
            saveSnapshot(accountId, SNAPSHOT_REC_PARTNERS, raw)
            parseJsonItems(raw).map(::parseRecPartnerCard)
        } catch (e: ApiException) {
            if (e.code == 0) {
                val cached = loadSnapshot(accountId, SNAPSHOT_REC_PARTNERS)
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
        localRecSys.recordFeedback(
            targetId = request.targetId.trim(),
            action = normalizedAction,
            reason = normalizedReason,
            nowMs = currentMoscowMillis(),
        )
        val meta = JsonObj()
        if (request.surface.isNotBlank()) meta.put("surface", request.surface.trim())
        if (request.comment.isNotBlank()) meta.put("comment", request.comment.trim())
        request.score?.let { meta.put("score", it) }

        val body = JsonObj()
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
        val raw = request("GET", "/api/v1/recsys/icebreakers/${percentEncode(targetId)}")
        parseIcebreakersPayload(raw)
    }

    override suspend fun downloadVectorPack(): ByteArray = withContext(Dispatchers.IO) {
        val accountId = currentAccountId()
        val cachedBytes = readFileBytes(vectorPackBytesPath(accountId))
        val cachedEtag = readFileText(vectorPackEtagPath(accountId))?.trim().orEmpty()
        if (!networkAvailable) {
            if (cachedBytes != null) {
                localRecSys.ingestVectorPack(cachedBytes)
                markCacheFallback()
                return@withContext cachedBytes
            }
            throw ApiException("Нет подключения к интернету. Проверьте соединение и попробуйте снова.", 0)
        }
        val path = "/api/v1/recsys/vector-pack"
        val bases = candidateBaseUrls(authenticated = true)
        var lastError: Exception? = null
        for (base in bases) {
            try {
                ensureAllowedBaseUrl(base)
                val authToken = token(base) ?: throw ApiException("Требуется вход", 401)
                val headers = LinkedHashMap<String, String>().apply {
                    put("Accept", "application/octet-stream")
                    put("Authorization", "Bearer $authToken")
                    put("X-Device-Name", deviceLabel())
                    put("X-Device-Id", deviceId())
                    if (cachedEtag.isNotBlank()) put("If-None-Match", cachedEtag)
                }
                val resp = executeHttp(
                    url = base + path,
                    method = "GET",
                    headers = headers,
                    body = null,
                    timeoutSeconds = 30.0,
                )
                if (resp.statusCode == 304 && cachedBytes != null) {
                    localRecSys.ingestVectorPack(cachedBytes)
                    return@withContext cachedBytes
                }
                if (resp.statusCode !in 200..299) {
                    if (resp.statusCode == 401) unauthorizedListener?.invoke()
                    throw apiException(resp.statusCode, resp.body.decodeToString())
                }
                if (resp.body.isNotEmpty()) {
                    writeFileAtomic(vectorPackBytesPath(accountId), resp.body)
                    resp.header("ETag")?.let { etag ->
                        writeFileAtomic(vectorPackEtagPath(accountId), etag.encodeToByteArray())
                    }
                    localRecSys.ingestVectorPack(resp.body)
                }
                return@withContext resp.body
            } catch (e: ApiException) {
                throw e
            } catch (e: Exception) {
                lastError = e
            }
        }
        if (cachedBytes != null) {
            localRecSys.ingestVectorPack(cachedBytes)
            markCacheFallback()
            return@withContext cachedBytes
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
            saveSnapshot(accountId, SNAPSHOT_POLLS, raw)
            parseJsonItems(raw).map(::parsePoll)
        } catch (e: ApiException) {
            if (e.code == 0) {
                val cached = loadSnapshot(accountId, SNAPSHOT_POLLS)
                if (!cached.isNullOrBlank()) {
                    markCacheFallback()
                    return@withContext parseJsonItems(cached).map(::parsePoll)
                }
            }
            throw e
        }
    }

    override suspend fun votePoll(pollId: String, optionId: String): PollItem = withContext(Dispatchers.IO) {
        val body = JsonObj().put("option_id", optionId.trim())
        val root = parseJsonObject(request("POST", "/api/v1/polls/${percentEncode(pollId)}/vote", body = body))
        parsePoll(root.obj("poll") ?: root)
    }

    override suspend fun getSessionQa(sessionId: String): List<SessionQaItem> = withContext(Dispatchers.IO) {
        val encoded = percentEncode(sessionId)
        val raw = try {
            request("GET", "/api/v1/sessions/$encoded/qa")
        } catch (e: ApiException) {
            if (e.code == 404) request("GET", "/api/v1/sessions/$encoded/questions") else throw e
        }
        parseJsonItems(raw).map { parseSessionQa(it, fallbackSessionId = sessionId) }
    }

    override suspend fun postSessionQa(sessionId: String, text: String, anonymous: Boolean): SessionQaItem =
        withContext(Dispatchers.IO) {
            val encoded = percentEncode(sessionId)
            val cleanText = text.trim()
            val body = JsonObj().put("text", cleanText).put("anonymous", anonymous)
            val raw = try {
                request("POST", "/api/v1/sessions/$encoded/qa", body = body)
            } catch (e: ApiException) {
                if (e.code == 404) {
                    request("POST", "/api/v1/sessions/$encoded/questions", body = JsonObj().put("text", cleanText))
                } else {
                    throw e
                }
            }
            parseSessionQa(parseJsonObject(raw), fallbackSessionId = sessionId)
        }

    override suspend fun upvoteSessionQa(sessionId: String, qaId: String): SessionQaItem =
        withContext(Dispatchers.IO) {
            val raw = request(
                "POST",
                "/api/v1/sessions/${percentEncode(sessionId)}/qa/${percentEncode(qaId)}/upvote",
                body = JsonObj(),
            )
            parseSessionQa(parseJsonObject(raw), fallbackSessionId = sessionId)
        }

    override suspend fun getSessionRating(sessionId: String): SessionRatingSummary = withContext(Dispatchers.IO) {
        val raw = request("GET", "/api/v1/sessions/${percentEncode(sessionId)}/rating")
        parseSessionRating(parseJsonObject(raw), fallbackSessionId = sessionId)
    }

    override suspend fun rateSession(sessionId: String, stars: Int, comment: String): SessionRatingSummary =
        withContext(Dispatchers.IO) {
            val path = "/api/v1/sessions/${percentEncode(sessionId)}/rating"
            val boundedStars = stars.coerceIn(1, 5)
            val cleanComment = comment.trim()
            val postBody = JsonObj().put("stars", boundedStars).put("comment", cleanComment)
            val raw = try {
                request("POST", path, body = postBody)
            } catch (e: ApiException) {
                if (e.code == 404 || e.code == 405) {
                    request("PUT", path, body = JsonObj().put("value", boundedStars))
                } else {
                    throw e
                }
            }
            val parsed = parseSessionRating(parseJsonObject(raw), fallbackSessionId = sessionId)
            if (parsed.myComment.isBlank() && cleanComment.isNotEmpty()) {
                parsed.copy(myComment = cleanComment)
            } else {
                parsed
            }
        }

    // ---------------------------------------------------------------------
    // Partners & Exhibitor Booths
    // ---------------------------------------------------------------------

    override suspend fun getPartners(query: String, category: String): List<PartnerBoothItem> =
        withContext(Dispatchers.IO) {
            val accountId = currentAccountId()
            val cleanQuery = query.trim()
            val cleanCategory = category.trim()
            val params = mutableListOf<String>()
            if (cleanQuery.isNotEmpty()) params += "q=${percentEncode(cleanQuery)}"
            if (cleanCategory.isNotEmpty()) params += "category=${percentEncode(cleanCategory)}"
            val path = if (params.isEmpty()) "/api/v1/partners" else "/api/v1/partners?${params.joinToString("&")}"
            try {
                val raw = request("GET", path)
                if (params.isEmpty()) saveSnapshot(accountId, SNAPSHOT_PARTNERS, raw)
                parseJsonItems(raw).map(::parsePartnerBooth)
            } catch (e: ApiException) {
                if (e.code == 404) {
                    val fallback = runCatching {
                        if (token() != null) loadBootstrap().partners else loadPublicBootstrap().partners
                    }.getOrDefault(emptyList())
                    return@withContext filterPartnersLocally(fallback, cleanQuery, cleanCategory)
                }
                if (e.code == 0) {
                    val cached = loadSnapshot(accountId, SNAPSHOT_PARTNERS)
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
    ): List<PartnerBoothItem> = items.filter { item ->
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

    override suspend fun togglePartnerBookmark(partnerId: String): Boolean = withContext(Dispatchers.IO) {
        try {
            val root = parseJsonObject(
                request("POST", "/api/v1/partners/${percentEncode(partnerId)}/bookmark", body = JsonObj()),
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
        val body = JsonObj()
            .put("slot_start", slotStart)
            .put("topic", resolvedTopic)
            .put("notes", resolvedNotes)
        val root = parseJsonObject(
            request("POST", "/api/v1/partners/${percentEncode(partnerId)}/book-slot", body = body),
        )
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
            saveSnapshot(accountId, SNAPSHOT_QR_BADGE, raw)
            parseQrBadge(parseJsonObject(raw))
        } catch (e: ApiException) {
            if (e.code == 0) {
                val cached = loadSnapshot(accountId, SNAPSHOT_QR_BADGE)
                if (!cached.isNullOrBlank()) {
                    markCacheFallback()
                    return@withContext parseQrBadge(parseJsonObject(cached))
                }
            }
            throw e
        }
    }

    override suspend fun scanQrToken(token: String, context: String, meetingId: String?): QrScanResult =
        withContext(Dispatchers.IO) {
            val normalizedContext = when (context.trim().lowercase()) {
                "booth" -> "booth"
                "meeting_checkin", "meeting" -> "meeting_checkin"
                else -> "contact"
            }
            val body = JsonObj()
                .put("token", token.trim())
                .put("context", normalizedContext)
            if (!meetingId.isNullOrBlank()) body.put("meeting_id", meetingId.trim())
            parseQrScanResult(parseJsonObject(request("POST", "/api/v1/qr/scan", body = body)))
        }

    override suspend fun getQrContacts(): List<QrContactItem> = withContext(Dispatchers.IO) {
        val accountId = currentAccountId()
        try {
            val raw = request("GET", "/api/v1/qr/contacts")
            saveSnapshot(accountId, SNAPSHOT_QR_CONTACTS, raw)
            parseJsonItems(raw).map(::parseQrContact)
        } catch (e: ApiException) {
            if (e.code == 0) {
                val cached = loadSnapshot(accountId, SNAPSHOT_QR_CONTACTS)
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
            saveSnapshot(accountId, SNAPSHOT_AVAILABILITY, raw)
            parseAvailabilitySettings(raw)
        } catch (e: ApiException) {
            if (e.code == 0) {
                val cached = loadSnapshot(accountId, SNAPSHOT_AVAILABILITY)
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
        val items = JsonArr()
        slots.filter { it.available && it.start.isNotBlank() && it.end.isNotBlank() }.forEach { slot ->
            items.add(JsonObj().put("start", slot.start.trim()).put("end", slot.end.trim()))
        }
        val body = JsonObj().put("items", items)
        dailyCap?.coerceIn(1, 50)?.let { body.put("daily_cap", it) }
        val raw = request("PUT", "/api/v1/meeting-availability", body = body)
        saveSnapshot(currentAccountId(), SNAPSHOT_AVAILABILITY, raw)
        parseAvailabilitySettings(raw)
    }

    override suspend fun getEventComponents(): List<EventComponentFlag> = withContext(Dispatchers.IO) {
        val accountId = currentAccountId()
        try {
            val raw = request("GET", "/api/v1/config/components", authToken = null)
            saveSnapshot(accountId, SNAPSHOT_COMPONENTS, raw)
            parseJsonItems(raw).map(::parseEventComponent)
        } catch (e: ApiException) {
            if (e.code == 0) {
                val cached = loadSnapshot(accountId, SNAPSHOT_COMPONENTS)
                if (!cached.isNullOrBlank()) {
                    markCacheFallback()
                    return@withContext parseJsonItems(cached).map(::parseEventComponent)
                }
            }
            throw e
        }
    }

    // ---------------------------------------------------------------------
    // NSURLSession HTTP Transport
    // ---------------------------------------------------------------------

    private data class HttpResponse(
        val statusCode: Int,
        val body: ByteArray,
        val headers: Map<String, String>,
    ) {
        fun header(name: String): String? =
            headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value
    }

    private suspend fun executeHttp(
        url: String,
        method: String,
        headers: Map<String, String>,
        body: ByteArray?,
        timeoutSeconds: Double = 15.0,
    ): HttpResponse {
        val nsUrl = NSURL(string = url) ?: throw ApiException("Некорректный адрес сервера")
        val req = NSMutableURLRequest.requestWithURL(nsUrl).apply {
            setHTTPMethod(method)
            setCachePolicy(NSURLRequestReloadIgnoringLocalCacheData)
            setTimeoutInterval(timeoutSeconds)
            if (method.equals("GET", ignoreCase = true) && headers.keys.none { it.equals("Cache-Control", ignoreCase = true) }) {
                setValue("no-cache", forHTTPHeaderField = "Cache-Control")
            }
            headers.forEach { (k, v) -> setValue(v, forHTTPHeaderField = k) }
            if (body != null) {
                setHTTPBody(body.toRepoNSData())
            }
        }
        return suspendCancellableCoroutine { cont ->
            val task = apiSession.dataTaskWithRequest(req) { data: NSData?, response: NSURLResponse?, error: NSError? ->
                if (!cont.isActive) return@dataTaskWithRequest
                if (error != null) {
                    cont.resumeWithException(Exception(error.localizedDescription))
                    return@dataTaskWithRequest
                }
                val http = response as? NSHTTPURLResponse
                val status = http?.statusCode?.toInt() ?: 0
                val bytes = data?.toRepoByteArray() ?: ByteArray(0)
                val hdrs = LinkedHashMap<String, String>()
                http?.allHeaderFields?.forEach { (k, v) ->
                    val key = k?.toString()
                    val value = v?.toString()
                    if (key != null && value != null) hdrs[key] = value
                }
                cont.resume(HttpResponse(status, bytes, hdrs))
            }
            cont.invokeOnCancellation { task.cancel() }
            task.resume()
        }
    }

    private suspend fun request(
        method: String,
        path: String,
        body: JsonObj? = null,
        authToken: String? = token(),
    ): String = requestWithBase(method, path, body, authToken).second

    private suspend fun requestWithBase(
        method: String,
        path: String,
        body: JsonObj? = null,
        authToken: String? = token(),
    ): Pair<String, String> {
        val bases = candidateBaseUrls(authenticated = authToken != null)
        var lastConnectionError: Exception? = null
        for (base in bases) {
            try {
                val result = requestOnce(base, method, path, body, authToken)
                if (authToken == null && base != configuredBaseUrl()) setBaseUrl(base)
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
        val connectionHint = localizeUserFacingError(lastConnectionError?.message, ru = true, fallback = "")
        throw ApiException(
            connectionHint.ifBlank {
                "Не удалось подключиться к серверу. Проверьте интернет-соединение и попробуйте снова."
            },
            0,
        )
    }

    private fun isNonSessionUnauthorizedPath(path: String): Boolean {
        val clean = path.substringBefore('?').trimEnd('/')
        return clean == "/api/v1/me/password/change" || clean == "/api/v1/me/delete-confirm"
    }

    private suspend fun requestOnce(
        base: String,
        method: String,
        path: String,
        body: JsonObj?,
        authToken: String?,
    ): String {
        requireNetwork()
        ensureAllowedBaseUrl(base)
        if (authToken != null && !sessionStore.isBoundTo(base)) {
            clearLocalSessionState()
            unauthorizedListener?.invoke()
            throw ApiException("Сессия привязана к другому адресу сервера. Выполните вход повторно.", 401)
        }
        val headers = LinkedHashMap<String, String>().apply {
            put("Accept", "application/json")
            put("X-Device-Name", deviceLabel())
            put("X-Device-Id", deviceId())
            if (method.equals("GET", ignoreCase = true)) put("Cache-Control", "no-cache")
            if (authToken != null) put("Authorization", "Bearer $authToken")
            if (body != null) put("Content-Type", "application/json; charset=utf-8")
        }
        val payload = body?.toJsonString()?.encodeToByteArray()
        val resp = executeHttp(
            url = base + path,
            method = method,
            headers = headers,
            body = payload,
            timeoutSeconds = 15.0,
        )
        val text = resp.body.decodeToString()
        if (resp.statusCode !in 200..299) {
            if (resp.statusCode == 401 && authToken != null && !isNonSessionUnauthorizedPath(path)) {
                clearLocalSessionState()
                unauthorizedListener?.invoke()
            }
            throw apiException(resp.statusCode, text)
        }
        val result = text.ifBlank { "{}" }
        if (method == "GET" && cacheableGet(path)) writeHttpCache(path, result)
        return result
    }

    private suspend fun requestMultipart(
        base: String,
        path: String,
        bytes: ByteArray,
        mimeType: String,
        fileName: String,
    ): String {
        requireNetwork()
        ensureAllowedBaseUrl(base)
        val authToken = token(base) ?: throw ApiException("Требуется вход", 401)
        val boundary = "----SbsBoundary" + NSUUID().UUIDString().replace("-", "")
        val head = (
            "--$boundary\r\n" +
                "Content-Disposition: form-data; name=\"file\"; filename=\"${fileName.replace("\"", "")}\"\r\n" +
                "Content-Type: $mimeType\r\n\r\n"
            ).encodeToByteArray()
        val tail = "\r\n--$boundary--\r\n".encodeToByteArray()
        val body = ByteArray(head.size + bytes.size + tail.size)
        head.copyInto(body, destinationOffset = 0)
        bytes.copyInto(body, destinationOffset = head.size)
        tail.copyInto(body, destinationOffset = head.size + bytes.size)

        val headers = mapOf(
            "Accept" to "application/json",
            "Authorization" to "Bearer $authToken",
            "X-Device-Name" to deviceLabel(),
            "X-Device-Id" to deviceId(),
            "Content-Type" to "multipart/form-data; boundary=$boundary",
        )
        val resp = executeHttp(
            url = base + path,
            method = "POST",
            headers = headers,
            body = body,
            timeoutSeconds = 30.0,
        )
        val text = resp.body.decodeToString()
        if (resp.statusCode !in 200..299) {
            if (resp.statusCode == 401) {
                clearLocalSessionState()
                unauthorizedListener?.invoke()
            }
            throw apiException(resp.statusCode, text)
        }
        return text.ifBlank { "{}" }
    }

    private suspend fun multipartJson(
        path: String,
        bytes: ByteArray,
        fileName: String,
        mimeType: String,
    ): JsonObj {
        val bases = candidateBaseUrls(authenticated = true)
        var lastError: Exception? = null
        for (base in bases) {
            try {
                val text = requestMultipart(base, path, bytes, mimeType, fileName)
                return parseJsonObject(text)
            } catch (e: ApiException) {
                throw e
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw ApiException("Не удалось загрузить файл: ${localizeUserFacingError(lastError?.message, ru = true, fallback = "ошибка сети")}")
    }

    private suspend fun requestBytes(path: String): ByteArray {
        val allowFileCache = !path.contains("/media/") && !isSensitiveCachePath(path)
        if (!networkAvailable) {
            val cached = if (allowFileCache) readFileBytes(fileCachePath(path)) else null
            if (cached != null) {
                markCacheFallback()
                return cached
            }
            throw ApiException("Нет подключения к интернету. Проверьте соединение и попробуйте снова.", 0)
        }
        val bases = candidateBaseUrls(authenticated = true)
        var lastError: Exception? = null
        for (base in bases) {
            try {
                ensureAllowedBaseUrl(base)
                val authToken = token(base) ?: throw ApiException("Требуется вход", 401)
                val resp = executeHttp(
                    url = base + path,
                    method = "GET",
                    headers = mapOf(
                        "Authorization" to "Bearer $authToken",
                        "X-Device-Name" to deviceLabel(),
                        "X-Device-Id" to deviceId(),
                    ),
                    body = null,
                    timeoutSeconds = 30.0,
                )
                if (resp.statusCode !in 200..299) {
                    if (resp.statusCode == 401) {
                        clearLocalSessionState()
                        unauthorizedListener?.invoke()
                    }
                    throw apiException(resp.statusCode, resp.body.decodeToString())
                }
                if (allowFileCache) runCatching { writeFileAtomic(fileCachePath(path), resp.body) }
                return resp.body
            } catch (e: ApiException) {
                throw e
            } catch (e: Exception) {
                lastError = e
            }
        }
        val cached = if (allowFileCache) readFileBytes(fileCachePath(path)) else null
        if (cached != null) {
            markCacheFallback()
            return cached
        }
        throw ApiException("Не удалось скачать файл: ${localizeUserFacingError(lastError?.message, ru = true, fallback = "ошибка сети")}")
    }

    private fun extractErrorDetail(text: String): String {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return ""
        val parsed = runCatching { parseJsonObject(trimmed) }.getOrNull() ?: return ""
        val direct = parsed.firstStr("detail", "message", "error")
        if (direct.isNotBlank()) return direct
        for (key in listOf("detail", "message", "error")) {
            val arr = parsed.optArray(key) ?: continue
            for (entry in arr.values) {
                when (entry) {
                    is JsonObj -> {
                        val msg = entry.firstStr("msg", "message", "detail")
                        if (msg.isNotBlank()) return msg
                    }
                    is String -> if (entry.isNotBlank()) return entry.trim()
                }
            }
        }
        return ""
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
        val model = UIDevice.currentDevice.model.trim()
        return if (model.isBlank()) "iOS" else "iOS - $model"
    }

    private fun deviceId(): String = lock.withLock {
        val existing = defaults.stringForKey(KEY_DEVICE_ID)?.takeIf { it.isNotBlank() }
        if (existing != null) return@withLock existing
        val created = NSUUID().UUIDString()
        defaults.setObject(created, forKey = KEY_DEVICE_ID)
        created
    }

    private fun readBoolPref(key: String, defaultValue: Boolean): Boolean =
        if (defaults.objectForKey(key) == null) defaultValue else defaults.boolForKey(key)

    private fun readStringSet(key: String): Set<String> {
        val arr = defaults.stringArrayForKey(key) ?: return emptySet()
        return arr.mapNotNull { it as? String }.toSet()
    }

    private fun writeStringSet(key: String, ids: Set<String>) {
        defaults.setObject(ids.toList(), forKey = key)
    }

    private fun absoluteMedia(path: String): String {
        if (path.isBlank() || path.startsWith("http://") || path.startsWith("https://")) return path
        val base = configuredBaseUrl().trimEnd('/')
        return base + if (path.startsWith("/")) path else "/$path"
    }

    // ---------------------------------------------------------------------
    // Domain JSON Parsers (100% Parity with AndroidAppRepository)
    // ---------------------------------------------------------------------

    private fun parseProfile(obj: JsonObj): UserProfile = UserProfile(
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
        interests = obj.strList("interests"),
        emailVisibility = obj.str("emailVisibility").ifBlank { "after_meeting" },
        phoneVisibility = obj.str("phoneVisibility").ifBlank { "after_meeting" },
        passwordSet = obj.optBoolean("passwordSet", false),
        passwordChangedAt = obj.str("passwordChangedAt"),
        emailVerified = if (obj.has("email_verified")) {
            obj.optBoolean("email_verified", false)
        } else {
            obj.optBoolean("emailVerified", true)
        },
        profileCompleted = if (obj.has("profile_completed")) {
            obj.optBoolean("profile_completed", false)
        } else {
            obj.optBoolean("profileCompleted", true)
        },
        consentAcceptedAt = obj.firstStr("consent_accepted_at", "consentAcceptedAt"),
    )

    private fun parsePerson(obj: JsonObj): Person {
        val contacts = obj.obj("contacts")
        return Person(
            id = obj.str("id"),
            name = obj.str("name"),
            role = obj.str("role"),
            company = obj.str("company"),
            position = obj.str("position"),
            bio = obj.str("bio"),
            avatarUrl = absoluteMedia(obj.str("avatar_url")),
            category = obj.str("category"),
            interests = obj.strList("interests"),
            contactEmail = contacts?.str("email").orEmpty(),
            contactPhone = contacts?.str("phone").orEmpty(),
        )
    }

    private fun parseSession(obj: JsonObj): SessionItem {
        val speakersArr = obj.optArray("speakers")
        val speakers = if (speakersArr != null) {
            speakersArr.values.mapNotNull { item ->
                when (item) {
                    is JsonObj -> item.str("name")
                    is String -> item
                    else -> null
                }
            }.filter { it.isNotBlank() }
        } else {
            obj.str("speaker").split(",").map { it.trim() }.filter { it.isNotBlank() }
        }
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
            tags = obj.strList("tags"),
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

    private fun parsePost(obj: JsonObj): PostItem {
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

    private fun parseChat(obj: JsonObj) = ChatSummary(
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
        readOnly = obj.optBoolean("read_only", obj.optBoolean("readOnly", false)),
    )

    private fun parseGroupInfo(obj: JsonObj): GroupInfo {
        val members = obj.array("members").objects().map { item ->
            GroupMember(
                id = item.str("id"),
                name = item.str("name"),
                avatarUrl = absoluteMedia(item.str("avatar_url")),
                role = item.str("role").ifBlank { "member" },
                company = item.str("company"),
                position = item.str("position"),
                category = item.str("category"),
            )
        }
        val permsObj = obj.obj("permissions")
        val canObj = obj.obj("can")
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

    private fun parseMessage(obj: JsonObj): ChatMessage {
        val attachments = obj.array("attachments").objects().map { item ->
            ChatAttachment(
                id = item.str("id"),
                name = item.str("name").ifBlank { "Файл" },
                mime = item.str("mime").ifBlank { "application/octet-stream" },
                size = item.optLong("size", 0L),
            )
        }.ifEmpty {
            val legacyId = obj.str("attachment_id")
            if (legacyId.isBlank()) emptyList() else listOf(
                ChatAttachment(
                    id = legacyId,
                    name = obj.str("attachment_name").ifBlank { "Фото" },
                    mime = obj.str("attachment_mime").ifBlank { "image/jpeg" },
                    size = obj.optLong("attachment_size", 0L),
                ),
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
            readBy = obj.array("read_by").objects().map { reader ->
                ChatReader(
                    id = reader.str("id"),
                    name = reader.str("name"),
                    avatarUrl = absoluteMedia(reader.str("avatar_url")),
                )
            },
        )
    }

    private fun parseMeeting(obj: JsonObj) = Meeting(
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

    private fun parseJsonItems(raw: String): List<JsonObj> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return emptyList()
        return if (trimmed.startsWith("[")) {
            parseJsonArray(trimmed).objects()
        } else {
            val root = parseJsonObject(trimmed)
            (root.optArray("items")
                ?: root.optArray("posts")
                ?: root.optArray("polls")
                ?: root.optArray("partners")
                ?: root.optArray("contacts")
                ?: root.optArray("components")
                ?: root.optArray("results")
                ?: root.optArray("data")
                ?: JsonArr()).objects()
        }
    }

    private fun parseInterestProfile(obj: JsonObj): InterestProfile = InterestProfile(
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

    private fun parseIcebreaker(obj: JsonObj): IcebreakerDraft = IcebreakerDraft(
        id = obj.str("id"),
        tone = obj.firstStr("tone", "style").ifBlank { "business" },
        toneLabel = obj.firstStr("tone_label", "toneLabel"),
        text = obj.firstStr("text", "message", "body"),
        groundedFacts = obj.strList("grounded_facts", "groundedFacts", "shared_facts", "facts"),
        nonConfidentialFrame = obj.optBoolean("non_confidential_frame", obj.optBoolean("nonConfidentialFrame", true)),
    )

    private fun parseIcebreakersFromObject(root: JsonObj): List<IcebreakerDraft> {
        val sharedFacts = root.strList("shared_facts", "grounded_facts", "facts")
        val nonConf = root.optBoolean("non_confidential_frame", true)
        val draftsArray = root.optArray("drafts") ?: root.optArray("items")
        if (draftsArray != null) {
            return draftsArray.objects().map(::parseIcebreaker)
        }
        val draftsObj = root.obj("drafts") ?: return emptyList()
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
            parseJsonArray(trimmed).objects().map(::parseIcebreaker)
        } else {
            parseIcebreakersFromObject(parseJsonObject(trimmed))
        }
    }

    private fun parseRecMatchCard(obj: JsonObj): RecMatchCard {
        val personObj = obj.obj("person") ?: obj.obj("payload")
        val parsedPerson = personObj?.takeIf { it.firstStr("id", "person_id").isNotBlank() }?.let(::parsePerson)
        val reasonObj = obj.obj("reason")
        val personId = obj.firstStr("person_id", "candidate_id", "id").ifBlank { parsedPerson?.id.orEmpty() }
        val xaiBadges = obj.strList("xai_badges", "reason_bullets", "reasonBullets", "reasons")
        val matchedTags = obj.strList("matched_tags", "matchedTags").ifEmpty {
            (obj.strList("matched_modalities") + obj.strList("matched_tas") + obj.strList("matched_stages")).distinct()
        }
        val icebreakersList = when {
            obj.optArray("icebreakers") != null -> obj.optArray("icebreakers")!!.objects().map(::parseIcebreaker)
            obj.obj("icebreakers") != null -> parseIcebreakersFromObject(obj.obj("icebreakers")!!)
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
            return RecPeopleResponse(items = parseJsonArray(trimmed).objects().map(::parseRecMatchCard))
        }
        val root = parseJsonObject(trimmed)
        return RecPeopleResponse(
            items = root.array("items").objects().map(::parseRecMatchCard),
            reserveItems = (root.optArray("reserve_items") ?: root.optArray("reserveItems") ?: JsonArr())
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

    private fun parseRecSessionCard(obj: JsonObj): RecSessionCard {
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
            reasonCode = reasonObj?.str("code").orEmpty()
                .ifBlank { obj.firstStr("reason_code", "reasonCode").ifBlank { "session_match" } },
            reasonHeadline = reasonObj?.str("headline").orEmpty()
                .ifBlank { obj.firstStr("reason_headline", "reasonHeadline") }
                .ifBlank { bullets.firstOrNull().orEmpty() },
            reasonBullets = bullets,
            matchedTags = obj.strList("matched_tags", "matchedTags"),
            hasTimeConflict = conflict,
            conflictTitle = obj.firstStr("conflict_title", "conflictTitle"),
            walkingMinutes = if (obj.has("walking_minutes") && !obj.isNull("walking_minutes")) {
                round(obj.optDouble("walking_minutes", 0.0)).toInt()
            } else {
                null
            },
            crowdLevel = obj.firstStr("crowd_level", "crowdLevel", "fatigue_level"),
            socialProofCount = obj.optInt("social_proof_count", obj.optInt("socialProofCount", 0)),
            isSerendipity = obj.optBoolean("is_serendipity", obj.optBoolean("isSerendipity", false)),
            session = parsedSession,
        )
    }

    private fun parseRecPartnerCard(obj: JsonObj): RecPartnerCard {
        val partnerObj = obj.obj("partner") ?: obj.obj("payload")
        val parsedPartner = partnerObj?.takeIf { it.str("id").isNotBlank() }?.let(::parsePartnerBooth)
        val reasonObj = obj.obj("reason")
        val bullets = reasonObj?.strList("bullets").orEmpty().ifEmpty { obj.strList("reason_bullets", "reasons") }
        val boothNum = obj.scalarStr("booth_number")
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
            reasonCode = reasonObj?.str("code").orEmpty()
                .ifBlank { obj.firstStr("reason_code", "reasonCode").ifBlank { "partner_match" } },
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

    private fun parsePoll(obj: JsonObj): PollItem {
        val myOptionId = obj.firstStr("user_vote_option_id", "my_option_id", "myOptionId").takeIf { it.isNotBlank() }
        val myOptionIds = obj.strList("my_option_ids", "myOptionIds")
        val options = obj.array("options").objects().map { opt ->
            val optId = opt.str("id")
            val rawPct = if (opt.has("percentage") && !opt.isNull("percentage")) {
                round(opt.optDouble("percentage", 0.0)).toInt()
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

    private fun parseSessionQa(obj: JsonObj, fallbackSessionId: String): SessionQaItem = SessionQaItem(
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

    private fun parseSessionRating(obj: JsonObj, fallbackSessionId: String): SessionRatingSummary {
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
            averageStars = obj.optDouble(
                "average",
                obj.optDouble("avg", obj.optDouble("average_stars", rawValue?.toDouble() ?: 0.0)),
            ),
            totalRatings = obj.optInt("count", obj.optInt("total_ratings", if (rawValue != null) 1 else 0)),
            updatedAt = obj.firstStr("updated_at", "updatedAt"),
        )
    }

    private fun parsePartnerRep(obj: JsonObj): PartnerRep = PartnerRep(
        personId = obj.firstStr("person_id", "id"),
        name = obj.str("name"),
        position = obj.firstStr("position", "title"),
        avatarUrl = absoluteMedia(obj.firstStr("avatar_url", "avatarUrl")),
        specialty = obj.firstStr("specialty", "role", "track"),
        availableNow = obj.optBoolean("available_now", obj.optBoolean("availableNow", true)),
    )

    private fun parsePartnerBooth(obj: JsonObj): PartnerBoothItem {
        val rawBooth = obj.scalarStr("booth_number").ifBlank { obj.firstStr("boothNumber", "booth") }
        val reps = (obj.optArray("reps") ?: obj.optArray("representatives") ?: JsonArr())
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
            obj.has("is_exhibitor") && !obj.isNull("is_exhibitor") -> obj.optBoolean("is_exhibitor", inferredExhibitor)
            obj.has("isExhibitor") && !obj.isNull("isExhibitor") -> obj.optBoolean("isExhibitor", inferredExhibitor)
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

    private fun parsePartnerBookingAsMeeting(root: JsonObj, fallbackPartnerId: String): Meeting {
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
        val boothNum = root.scalarStr("booth_number")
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
                "confirmed", "" -> "accepted"
                else -> st
            },
            message = root.str("notes").ifBlank { repNote },
        )
    }

    private fun parseQrBadge(obj: JsonObj): QrBadgePayload {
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

    private fun parseQrScanResult(obj: JsonObj): QrScanResult {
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

    private fun parseQrContact(obj: JsonObj): QrContactItem = QrContactItem(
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

    private fun parseAvailabilitySlot(obj: JsonObj): AvailabilitySlot? {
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
        val root = parseJsonObject(trimmed)
        val slots = parseJsonItems(trimmed).mapNotNull(::parseAvailabilitySlot)
        val dailyCap = when {
            root.has("daily_cap") && !root.isNull("daily_cap") -> root.optInt("daily_cap", -1).takeIf { it in 1..50 }
            root.has("dailyCap") && !root.isNull("dailyCap") -> root.optInt("dailyCap", -1).takeIf { it in 1..50 }
            else -> null
        }
        val explicitUnavailable = root.optBoolean(
            "unavailable_all",
            root.optBoolean("unavailableAll", false),
        )
        return AvailabilitySettings(
            slots = slots.filter { it.available },
            dailyCap = dailyCap,
            unavailableAll = explicitUnavailable || (slots.isNotEmpty() && slots.none { it.available }),
        )
    }

    private fun parseEventComponent(obj: JsonObj): EventComponentFlag {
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
        const val DEFAULT_PRODUCTION_BASE_URL = "https://158.160.205.107"
        private const val DEBUG_LOCALHOST_BASE_URL = "http://127.0.0.1:8080"
        private const val INFO_PLIST_API_BASE_URL = "SBS_API_BASE_URL"
        private const val LOGOUT_TIMEOUT_SECONDS = 3.0
        private const val ANONYMOUS_ACCOUNT_ID = "_anonymous_"
        private const val MESSAGES_PAGE_SIZE = 200
        private const val MESSAGES_MAX_PAGES = 5

        private const val KEY_BASE_URL = "sbs_base_url"
        private const val KEY_LAST_SYNC = "sbs_last_sync_at"
        private const val KEY_DEVICE_ID = "sbs_install_device_id"
        private const val KEY_READ_NOTIFICATIONS_PREFIX = "sbs_read_notifications_"
        private const val KEY_DISMISSED_NOTIFICATIONS_PREFIX = "sbs_dismissed_notifications_"
        private const val KEY_SEEN_NOTIFICATIONS_PREFIX = "sbs_seen_server_notifications_"
        private const val KEY_DELIVERED_SYSTEM_NOTIFICATIONS = "sbs_delivered_system_notifications"

        private const val SNAPSHOT_PROFILE = "profile"
        private const val SNAPSHOT_BOOTSTRAP = "bootstrap"
        private const val SNAPSHOT_PUBLIC_BOOTSTRAP = "public_bootstrap"
        private const val SNAPSHOT_NEWS = "news"
        private const val SNAPSHOT_CHATS = "chats"
        private const val SNAPSHOT_MESSAGES_PREFIX = "messages_"
        private const val SNAPSHOT_INTEREST_PROFILE = "interest_profile"
        private const val SNAPSHOT_REC_PEOPLE = "rec_people"
        private const val SNAPSHOT_REC_SESSIONS = "rec_sessions"
        private const val SNAPSHOT_REC_PARTNERS = "rec_partners"
        private const val SNAPSHOT_POLLS = "polls"
        private const val SNAPSHOT_PARTNERS = "partners"
        private const val SNAPSHOT_QR_BADGE = "qr_badge"
        private const val SNAPSHOT_QR_CONTACTS = "qr_contacts"
        private const val SNAPSHOT_AVAILABILITY = "availability"
        private const val SNAPSHOT_COMPONENTS = "components"

        private val DEBUG_LOOPBACK_HOSTS = setOf("10.0.2.2", "127.0.0.1", "localhost", "::1")
        private val SUPPORTED_CHAT_IMAGE_MIMES = setOf("image/jpeg", "image/png", "image/webp")
        private val VISIBLE_CONTENT_LABELS = setOf("PUBLISHED", "ARCHIVE2026", "ADAPTED2027")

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

        fun parseMapConfig(raw: String): IosMapConfig? = runCatching {
            val root = parseJsonObject(raw)
            val revision = root.str("revision")
            val floor = root.optInt("floor", 2)
            val centerArr = root.obj("meta")?.optArray("center")
            val centerX = centerArr?.optDouble(0)?.takeIf { it.isFinite() }
            val centerY = centerArr?.optDouble(1)?.takeIf { it.isFinite() }
            val basePlacesCount = root.optInt("base_places_count", 0)

            val closures = root.array("closures").objects().map { o ->
                val poly = parsePolygonPairs(o.optArray("polygon"), o.str("polygon_json"))
                val x = if (o.isNull("x")) null else o.optDouble("x", Double.NaN).takeIf { it.isFinite() }
                val y = if (o.isNull("y")) null else o.optDouble("y", Double.NaN).takeIf { it.isFinite() }
                val radiusM = o.optDouble("radius_m", 4.0)
                    .takeIf { it.isFinite() && it > 0.0 }?.coerceIn(0.5, 60.0) ?: 4.0
                IosMapClosure(
                    id = o.str("id").trim(),
                    title = o.str("title").trim(),
                    reason = o.str("reason").trim(),
                    floor = o.optInt("floor", 2),
                    kind = o.str("kind").trim().lowercase().ifBlank { "circle" },
                    x = x,
                    y = y,
                    radiusM = radiusM,
                    polygon = poly,
                    active = o.optBoolean("active", true),
                    updatedAt = o.str("updated_at"),
                )
            }

            val poisOverride = root.array("pois_override").objects().mapNotNull { o ->
                val poiId = o.str("poi_id").trim()
                val x = o.optDouble("x", Double.NaN)
                val y = o.optDouble("y", Double.NaN)
                if (poiId.isEmpty() || !x.isFinite() || !y.isFinite()) return@mapNotNull null
                val hallNum = if (o.isNull("hall_num")) null else o.optInt("hall_num", -1).takeIf { it >= 0 }
                IosMapPoiOverride(
                    id = o.str("id").trim().ifBlank { poiId },
                    poiId = poiId,
                    name = o.str("name").trim().ifBlank { poiId },
                    shortName = o.str("short_name").trim(),
                    category = o.str("category").trim().lowercase().ifBlank { "hall" },
                    hallNum = hallNum,
                    floor = o.optInt("floor", 2),
                    x = x,
                    y = y,
                    description = o.str("description").trim(),
                    partnerId = o.str("partner_id").trim(),
                    hidden = o.optBoolean("hidden", false),
                    updatedAt = o.str("updated_at"),
                )
            }

            val maskedZones = root.array("masked_zones").objects().mapNotNull { o ->
                val poly = parsePolygonPairs(o.optArray("polygon"), o.str("polygon_json"))
                if (poly.size < 3) return@mapNotNull null
                IosMapMaskedZone(
                    id = o.str("id").trim(),
                    label = o.str("label").trim(),
                    floor = o.optInt("floor", 2),
                    polygon = poly,
                    active = o.optBoolean("active", true),
                    updatedAt = o.str("updated_at"),
                )
            }

            IosMapConfig(
                revision = revision,
                floor = floor,
                centerX = centerX,
                centerY = centerY,
                closures = closures,
                poisOverride = poisOverride,
                maskedZones = maskedZones,
                basePlacesCount = basePlacesCount,
                rawJson = raw,
            )
        }.getOrNull()

        private fun parsePolygonPairs(arr: JsonArr?, fallbackJson: String): List<Pair<Double, Double>> {
            val source = arr ?: fallbackJson.takeIf { it.isNotBlank() }?.let {
                runCatching { parseJsonArray(it) }.getOrNull()
            } ?: return emptyList()
            val out = ArrayList<Pair<Double, Double>>(min(source.size, 256))
            for (i in 0 until min(source.size, 256)) {
                val pt = source.values[i] as? JsonArr ?: continue
                if (pt.size < 2) continue
                val x = pt.optDouble(0) ?: continue
                val y = pt.optDouble(1) ?: continue
                if (x.isFinite() && y.isFinite()) out.add(x to y)
            }
            return out
        }
    }
}

// =========================================================================
// NSURLSession Delegates (No-Redirect + True Incremental SSE Streaming)
// =========================================================================

private class NoRedirectSessionDelegate : NSObject(), NSURLSessionTaskDelegateProtocol {
    override fun URLSession(
        session: NSURLSession,
        task: NSURLSessionTask,
        willPerformHTTPRedirection: NSHTTPURLResponse,
        newRequest: NSURLRequest,
        completionHandler: (NSURLRequest?) -> Unit,
    ) {
        // Matches Android `instanceFollowRedirects = false`: never forward Bearer tokens across redirects.
        completionHandler(null)
    }
}

private class SseStreamDelegate(
    private val isActive: () -> Boolean,
    private val onEvent: (RealtimeEvent) -> Unit,
    private val onUnauthorized: () -> Unit,
    private val onComplete: (Throwable?) -> Unit,
) : NSObject(), NSURLSessionDataDelegateProtocol {

    private val lineBuffer = StringBuilder()
    private var eventType = ""
    private val dataBuffer = StringBuilder()
    private var statusCode = 0
    private var finished = false

    @ObjCSignatureOverride
    override fun URLSession(
        session: NSURLSession,
        task: NSURLSessionTask,
        willPerformHTTPRedirection: NSHTTPURLResponse,
        newRequest: NSURLRequest,
        completionHandler: (NSURLRequest?) -> Unit,
    ) {
        completionHandler(null)
    }

    @ObjCSignatureOverride
    override fun URLSession(
        session: NSURLSession,
        dataTask: NSURLSessionDataTask,
        didReceiveResponse: NSURLResponse,
        completionHandler: (NSURLSessionResponseDisposition) -> Unit,
    ) {
        val http = didReceiveResponse as? NSHTTPURLResponse
        statusCode = http?.statusCode?.toInt() ?: 0
        if (statusCode !in 200..299) {
            if (statusCode == 401) onUnauthorized()
            completionHandler(NSURLSessionResponseCancel)
            completeOnce(
                ApiException(
                    code = statusCode,
                    message = if (statusCode == 401) "Сессия истекла" else "Ошибка SSE ($statusCode)",
                ),
            )
            return
        }
        completionHandler(NSURLSessionResponseAllow)
    }

    @ObjCSignatureOverride
    override fun URLSession(
        session: NSURLSession,
        dataTask: NSURLSessionDataTask,
        didReceiveData: NSData,
    ) {
        if (!isActive()) {
            dataTask.cancel()
            completeOnce(null)
            return
        }
        val chunk = didReceiveData.toRepoByteArray().decodeToString()
        lineBuffer.append(chunk)
        while (true) {
            val nlIdx = lineBuffer.indexOf('\n')
            if (nlIdx < 0) break
            var line = lineBuffer.substring(0, nlIdx)
            lineBuffer.deleteRange(0, nlIdx + 1)
            if (line.endsWith('\r')) line = line.dropLast(1)
            processSseLine(line)
            if (!isActive()) {
                dataTask.cancel()
                completeOnce(null)
                return
            }
        }
    }

    @ObjCSignatureOverride
    override fun URLSession(
        session: NSURLSession,
        task: NSURLSessionTask,
        didCompleteWithError: NSError?,
    ) {
        if (didCompleteWithError != null && isActive()) {
            completeOnce(
                ApiException(
                    localizeUserFacingError(
                        didCompleteWithError.localizedDescription,
                        ru = true,
                        fallback = "Нет соединения с сервером",
                    ),
                    0,
                ),
            )
        } else {
            completeOnce(null)
        }
    }

    private fun processSseLine(line: String) {
        when {
            line.startsWith("event:") -> eventType = line.removePrefix("event:").trim()
            line.startsWith("data:") -> {
                if (dataBuffer.isNotEmpty()) dataBuffer.append('\n')
                dataBuffer.append(line.removePrefix("data:").trim())
            }
            line.isBlank() -> {
                if (eventType.isNotBlank()) {
                    val obj = runCatching { parseJsonObject(dataBuffer.toString()) }.getOrNull() ?: JsonObj()
                    val event = when (eventType) {
                        "message" -> RealtimeEvent("message", chatId = obj.str("chat_id"))
                        "typing" -> RealtimeEvent(
                            "typing",
                            chatId = obj.str("chat_id"),
                            personId = obj.str("person_id"),
                            typing = obj.optBoolean("typing", false),
                        )
                        "presence" -> RealtimeEvent(
                            "presence",
                            personId = obj.str("id"),
                            online = obj.optBoolean("online", false),
                        )
                        "notification" -> RealtimeEvent("notification")
                        "ready" -> RealtimeEvent("ready")
                        "content_updated" -> RealtimeEvent("content_updated")
                        else -> null
                    }
                    if (event != null) runCatching { onEvent(event) }
                }
                eventType = ""
                dataBuffer.clear()
            }
        }
    }

    private fun completeOnce(error: Throwable?) {
        if (finished) return
        finished = true
        onComplete(error)
    }
}

// =========================================================================
// Low-Level Utility Helpers (Pure Kotlin + Apple Foundation)
// =========================================================================

private inline fun <T> NSRecursiveLock.withLock(block: () -> T): T {
    lock()
    return try {
        block()
    } finally {
        unlock()
    }
}

private fun ByteArray.toRepoNSData(): NSData {
    if (isEmpty()) return NSData()
    return usePinned { pinned ->
        NSData.dataWithBytes(pinned.addressOf(0), size.convert())
    }
}

private fun NSData.toRepoByteArray(): ByteArray {
    val len = length.toInt()
    if (len <= 0) return ByteArray(0)
    val ptr = bytes ?: return ByteArray(0)
    val out = ByteArray(len)
    out.usePinned { pinned ->
        memcpy(pinned.addressOf(0), ptr, length)
    }
    return out
}

private fun percentEncode(raw: String): String {
    val hex = "0123456789ABCDEF"
    val bytes = raw.trim().encodeToByteArray()
    val sb = StringBuilder(bytes.size * 2)
    for (b in bytes) {
        val c = b.toInt() and 0xFF
        val unreserved = (c in 'A'.code..'Z'.code) ||
            (c in 'a'.code..'z'.code) ||
            (c in '0'.code..'9'.code) ||
            c == '-'.code || c == '_'.code || c == '.'.code || c == '~'.code
        if (unreserved) {
            sb.append(c.toChar())
        } else {
            sb.append('%')
            sb.append(hex[c ushr 4])
            sb.append(hex[c and 0x0F])
        }
    }
    return sb.toString()
}

// =========================================================================
// Pure Kotlin RFC 8259 JSON Parser & Writer (Zero JVM / org.json Dependencies)
// =========================================================================

private class JsonObj(
    private val map: LinkedHashMap<String, Any?> = LinkedHashMap(),
) {
    fun put(key: String, value: Any?): JsonObj {
        map[key] = value
        return this
    }

    fun has(key: String): Boolean = map.containsKey(key)

    fun isNull(key: String): Boolean = !map.containsKey(key) || map[key] == null

    fun str(key: String): String {
        val v = map[key] ?: return ""
        return when (v) {
            is String -> v
            is Boolean -> v.toString()
            is Long -> v.toString()
            is Int -> v.toString()
            is Double -> formatJsonNumber(v)
            else -> ""
        }
    }

    fun scalarStr(key: String): String {
        val v = map[key] ?: return ""
        return when (v) {
            is String -> v
            is Long -> v.toString()
            is Int -> v.toString()
            is Double -> if (v % 1.0 == 0.0) v.toLong().toString() else v.toString()
            is Boolean -> v.toString()
            else -> ""
        }
    }

    fun firstStr(vararg keys: String): String {
        for (k in keys) {
            val v = str(k)
            if (v.isNotBlank()) return v
        }
        return ""
    }

    fun optBoolean(key: String, defaultValue: Boolean = false): Boolean = when (val v = map[key]) {
        is Boolean -> v
        is Number -> v.toInt() != 0
        is String -> when (v.trim().lowercase()) {
            "true", "1", "yes" -> true
            "false", "0", "no" -> false
            else -> defaultValue
        }
        else -> defaultValue
    }

    fun optInt(key: String, defaultValue: Int = 0): Int = when (val v = map[key]) {
        is Int -> v
        is Long -> v.toInt()
        is Double -> v.toInt()
        is String -> v.trim().toIntOrNull() ?: v.trim().toDoubleOrNull()?.toInt() ?: defaultValue
        else -> defaultValue
    }

    fun optLong(key: String, defaultValue: Long = 0L): Long = when (val v = map[key]) {
        is Long -> v
        is Int -> v.toLong()
        is Double -> v.toLong()
        is String -> v.trim().toLongOrNull() ?: v.trim().toDoubleOrNull()?.toLong() ?: defaultValue
        else -> defaultValue
    }

    fun optDouble(key: String, defaultValue: Double = 0.0): Double = when (val v = map[key]) {
        is Double -> v
        is Long -> v.toDouble()
        is Int -> v.toDouble()
        is String -> v.trim().toDoubleOrNull() ?: defaultValue
        else -> defaultValue
    }

    fun obj(key: String): JsonObj? = map[key] as? JsonObj

    fun optArray(key: String): JsonArr? = map[key] as? JsonArr

    fun array(key: String): JsonArr = (map[key] as? JsonArr) ?: JsonArr()

    fun strList(vararg keys: String): List<String> {
        for (k in keys) {
            val arr = optArray(k) ?: continue
            return arr.values.mapNotNull { item ->
                when (item) {
                    is String -> item.trim().takeIf { it.isNotEmpty() }
                    is Number -> item.toString()
                    else -> null
                }
            }
        }
        return emptyList()
    }

    fun toJsonString(): String = buildString { appendJsonValue(this, this@JsonObj) }

    internal fun entries(): Set<Map.Entry<String, Any?>> = map.entries
}

private class JsonArr(
    val values: MutableList<Any?> = ArrayList(),
) {
    val size: Int get() = values.size

    fun add(value: Any?): JsonArr {
        values.add(value)
        return this
    }

    fun objects(): List<JsonObj> = values.mapNotNull { it as? JsonObj }

    fun optDouble(index: Int): Double? {
        val v = values.getOrNull(index) ?: return null
        return when (v) {
            is Double -> v
            is Long -> v.toDouble()
            is Int -> v.toDouble()
            is String -> v.trim().toDoubleOrNull()
            else -> null
        }
    }

    fun toJsonString(): String = buildString { appendJsonValue(this, this@JsonArr) }

    companion object {
        fun fromStrings(items: Collection<String>): JsonArr {
            val arr = JsonArr()
            items.forEach { arr.add(it) }
            return arr
        }
    }
}

private fun formatJsonNumber(d: Double): String =
    if (!d.isFinite()) "null" else if (d % 1.0 == 0.0 && d in Long.MIN_VALUE.toDouble()..Long.MAX_VALUE.toDouble()) {
        d.toLong().toString()
    } else {
        d.toString()
    }

private fun appendJsonString(sb: StringBuilder, value: String) {
    sb.append('"')
    for (ch in value) {
        when (ch) {
            '"' -> sb.append("\\\"")
            '\\' -> sb.append("\\\\")
            '\b' -> sb.append("\\b")
            '\u000C' -> sb.append("\\f")
            '\n' -> sb.append("\\n")
            '\r' -> sb.append("\\r")
            '\t' -> sb.append("\\t")
            else -> if (ch.code < 0x20) {
                sb.append("\\u")
                sb.append(ch.code.toString(16).padStart(4, '0'))
            } else {
                sb.append(ch)
            }
        }
    }
    sb.append('"')
}

private fun appendJsonValue(sb: StringBuilder, value: Any?) {
    when (value) {
        null -> sb.append("null")
        is String -> appendJsonString(sb, value)
        is Boolean -> sb.append(if (value) "true" else "false")
        is Int -> sb.append(value)
        is Long -> sb.append(value)
        is Float -> sb.append(if (value.isFinite()) value.toString() else "null")
        is Double -> sb.append(if (value.isFinite()) value.toString() else "null")
        is JsonObj -> {
            sb.append('{')
            var first = true
            for ((k, v) in value.entries()) {
                if (!first) sb.append(',')
                first = false
                appendJsonString(sb, k)
                sb.append(':')
                appendJsonValue(sb, v)
            }
            sb.append('}')
        }
        is JsonArr -> {
            sb.append('[')
            for (i in value.values.indices) {
                if (i > 0) sb.append(',')
                appendJsonValue(sb, value.values[i])
            }
            sb.append(']')
        }
        else -> appendJsonString(sb, value.toString())
    }
}

private class PureJsonParser(private val src: String) {
    private var pos = 0
    private val len = src.length

    fun parseRoot(): Any? {
        skipWs()
        if (pos >= len) return null
        val v = parseValue(0)
        skipWs()
        return v
    }

    private fun parseValue(depth: Int): Any? {
        if (depth > 64) error("JSON nesting too deep")
        skipWs()
        if (pos >= len) error("Unexpected end of JSON")
        return when (src[pos]) {
            '{' -> parseObject(depth + 1)
            '[' -> parseArray(depth + 1)
            '"' -> parseString()
            't' -> parseLiteral("true", true)
            'f' -> parseLiteral("false", false)
            'n' -> parseLiteral("null", null)
            '-', in '0'..'9' -> parseNumber()
            else -> error("Unexpected JSON char '${src[pos]}' at $pos")
        }
    }

    private fun parseObject(depth: Int): JsonObj {
        pos++ // '{'
        val map = LinkedHashMap<String, Any?>()
        skipWs()
        if (pos < len && src[pos] == '}') {
            pos++
            return JsonObj(map)
        }
        while (pos < len) {
            skipWs()
            if (pos >= len || src[pos] != '"') error("Expected JSON key string at $pos")
            val key = parseString()
            skipWs()
            if (pos >= len || src[pos] != ':') error("Expected ':' at $pos")
            pos++
            val value = parseValue(depth)
            map[key] = value
            skipWs()
            if (pos < len && src[pos] == ',') {
                pos++
                continue
            }
            if (pos < len && src[pos] == '}') {
                pos++
                return JsonObj(map)
            }
            error("Expected ',' or '}' at $pos")
        }
        error("Unterminated JSON object")
    }

    private fun parseArray(depth: Int): JsonArr {
        pos++ // '['
        val list = ArrayList<Any?>()
        skipWs()
        if (pos < len && src[pos] == ']') {
            pos++
            return JsonArr(list)
        }
        while (pos < len) {
            list.add(parseValue(depth))
            skipWs()
            if (pos < len && src[pos] == ',') {
                pos++
                continue
            }
            if (pos < len && src[pos] == ']') {
                pos++
                return JsonArr(list)
            }
            error("Expected ',' or ']' at $pos")
        }
        error("Unterminated JSON array")
    }

    private fun parseString(): String {
        pos++ // '"'
        val sb = StringBuilder()
        while (pos < len) {
            val ch = src[pos++]
            when (ch) {
                '"' -> return sb.toString()
                '\\' -> {
                    if (pos >= len) error("Unterminated escape in JSON string")
                    when (val esc = src[pos++]) {
                        '"' -> sb.append('"')
                        '\\' -> sb.append('\\')
                        '/' -> sb.append('/')
                        'b' -> sb.append('\b')
                        'f' -> sb.append('\u000C')
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'u' -> {
                            if (pos + 4 > len) error("Invalid unicode escape")
                            val code = src.substring(pos, pos + 4).toInt(16)
                            pos += 4
                            sb.append(code.toChar())
                        }
                        else -> sb.append(esc)
                    }
                }
                else -> sb.append(ch)
            }
        }
        error("Unterminated JSON string")
    }

    private fun parseNumber(): Number {
        val start = pos
        var isFloat = false
        if (pos < len && src[pos] == '-') pos++
        while (pos < len && src[pos] in '0'..'9') pos++
        if (pos < len && src[pos] == '.') {
            isFloat = true
            pos++
            while (pos < len && src[pos] in '0'..'9') pos++
        }
        if (pos < len && (src[pos] == 'e' || src[pos] == 'E')) {
            isFloat = true
            pos++
            if (pos < len && (src[pos] == '+' || src[pos] == '-')) pos++
            while (pos < len && src[pos] in '0'..'9') pos++
        }
        val token = src.substring(start, pos)
        return if (isFloat) {
            token.toDouble()
        } else {
            token.toLongOrNull() ?: token.toDouble()
        }
    }

    private fun parseLiteral(literal: String, result: Any?): Any? {
        if (!src.startsWith(literal, startIndex = pos)) error("Expected '$literal' at $pos")
        pos += literal.length
        return result
    }

    private fun skipWs() {
        while (pos < len && (src[pos] == ' ' || src[pos] == '\n' || src[pos] == '\r' || src[pos] == '\t')) {
            pos++
        }
    }
}

private fun parseJsonObject(raw: String): JsonObj {
    val parsed = PureJsonParser(raw).parseRoot()
    return parsed as? JsonObj ?: JsonObj()
}

private fun parseJsonArray(raw: String): JsonArr {
    val parsed = PureJsonParser(raw).parseRoot()
    return parsed as? JsonArr ?: JsonArr()
}
