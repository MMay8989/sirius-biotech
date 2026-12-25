@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package ru.siriusbiotech.app

import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import platform.CoreFoundation.CFDictionaryAddValue
import platform.CoreFoundation.CFDictionaryCreateMutable
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.CFTypeRef
import platform.CoreFoundation.CFTypeRefVar
import platform.CoreFoundation.kCFAllocatorDefault
import platform.CoreFoundation.kCFBooleanFalse
import platform.CoreFoundation.kCFBooleanTrue
import platform.CoreFoundation.kCFTypeDictionaryKeyCallBacks
import platform.CoreFoundation.kCFTypeDictionaryValueCallBacks
import platform.Foundation.CFBridgingRelease
import platform.Foundation.CFBridgingRetain
import platform.Foundation.NSData
import platform.Foundation.NSRecursiveLock
import platform.Foundation.NSString
import platform.Foundation.NSURLComponents
import platform.Foundation.create
import platform.Foundation.dataWithBytes
import platform.Security.SecItemAdd
import platform.Security.SecItemCopyMatching
import platform.Security.SecItemDelete
import platform.Security.errSecSuccess
import platform.Security.kSecAttrAccessible
import platform.Security.kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
import platform.Security.kSecAttrAccount
import platform.Security.kSecAttrService
import platform.Security.kSecAttrSynchronizable
import platform.Security.kSecClass
import platform.Security.kSecClassGenericPassword
import platform.Security.kSecMatchLimit
import platform.Security.kSecMatchLimitOne
import platform.Security.kSecReturnData
import platform.Security.kSecValueData
import platform.posix.memcpy

data class IosStoredSession(
    val accessToken: String,
    val refreshToken: String = "",
    val userId: String = "",
    val sessionJson: String = "",
    val boundBaseUrl: String = "",
)

/**
 * Apple Keychain-backed session store for Sirius.Biotech 2027 iOS.
 *
 * Security guarantees:
 * - Stores access token, refresh token, user ID, session JSON, and bound API base URL
 *   exclusively in Apple Keychain using `kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly`
 *   and `kSecAttrSynchronizable = kCFBooleanFalse` — ZERO iCloud Keychain sync and ZERO
 *   iCloud/iTunes backup extraction (BT-I-007).
 * - Enforces strict URL-bound session isolation (BT-I-006 / BT-I-011): if the active server
 *   origin changes or does not match the bound base URL, the stored session is immediately
 *   purged so a Bearer token can never be sent to an alternate host.
 */
class IosSecureSessionStore(
    private val service: String = KEYCHAIN_SERVICE,
) {
    private val lock = NSRecursiveLock()

    fun hasSession(): Boolean = !getAccessToken().isNullOrBlank()

    fun hasSessionFor(baseUrl: String): Boolean = !getAccessTokenForBaseUrl(baseUrl).isNullOrBlank()

    fun saveAccessToken(token: String, boundBaseUrl: String? = null) = withLock {
        val clean = token.trim()
        if (clean.isEmpty()) {
            deleteKeychainItem(KEY_ACCESS_TOKEN)
            deleteKeychainItem(KEY_BOUND_BASE_URL)
        } else {
            writeKeychainString(KEY_ACCESS_TOKEN, clean)
            if (boundBaseUrl != null) {
                val normalized = normalizeBaseUrlForBinding(boundBaseUrl)
                if (normalized.isEmpty()) {
                    deleteKeychainItem(KEY_BOUND_BASE_URL)
                } else {
                    writeKeychainString(KEY_BOUND_BASE_URL, normalized)
                }
            }
        }
    }

    fun getAccessToken(): String? = withLock {
        readKeychainString(KEY_ACCESS_TOKEN)?.takeIf { it.isNotBlank() }
    }

    fun saveBoundBaseUrl(baseUrl: String?) = withLock {
        val normalized = normalizeBaseUrlForBinding(baseUrl)
        if (normalized.isEmpty()) {
            deleteKeychainItem(KEY_BOUND_BASE_URL)
        } else {
            writeKeychainString(KEY_BOUND_BASE_URL, normalized)
        }
    }

    fun getBoundBaseUrl(): String? = withLock {
        readKeychainString(KEY_BOUND_BASE_URL)
            ?.let(::normalizeBaseUrlForBinding)
            ?.takeIf { it.isNotBlank() }
    }

    fun isBoundTo(baseUrl: String): Boolean = withLock {
        val expected = normalizeBaseUrlForBinding(baseUrl)
        if (expected.isEmpty()) return@withLock false
        val bound = normalizeBaseUrlForBinding(readKeychainString(KEY_BOUND_BASE_URL))
        bound.isNotEmpty() && bound == expected
    }

    /**
     * Returns the stored Bearer access token ONLY when explicitly bound to [baseUrl].
     * If a token exists with a missing or mismatched bound URL, wipes the entire Keychain
     * session immediately (BT-I-006 / BT-I-011).
     */
    fun getAccessTokenForBaseUrl(baseUrl: String): String? = withLock {
        val token = readKeychainString(KEY_ACCESS_TOKEN)?.takeIf { it.isNotBlank() }
            ?: return@withLock null
        val expected = normalizeBaseUrlForBinding(baseUrl)
        val bound = normalizeBaseUrlForBinding(readKeychainString(KEY_BOUND_BASE_URL))
        if (expected.isEmpty() || bound.isEmpty() || bound != expected) {
            clearLocked()
            return@withLock null
        }
        token
    }

    /**
     * Clears any stored session whose bound origin is missing or differs from [baseUrl].
     * @return true if a mismatched/unbound session was cleared.
     */
    fun clearIfBaseUrlMismatch(baseUrl: String): Boolean = withLock {
        val hasToken = !readKeychainString(KEY_ACCESS_TOKEN).isNullOrBlank()
        val hasBound = !readKeychainString(KEY_BOUND_BASE_URL).isNullOrBlank()
        if (!hasToken && !hasBound) return@withLock false
        val expected = normalizeBaseUrlForBinding(baseUrl)
        val bound = normalizeBaseUrlForBinding(readKeychainString(KEY_BOUND_BASE_URL))
        if (expected.isEmpty() || bound.isEmpty() || bound != expected) {
            clearLocked()
            return@withLock true
        }
        false
    }

    fun saveRefreshToken(refreshToken: String?) = withLock {
        val clean = refreshToken?.trim().orEmpty()
        if (clean.isEmpty()) deleteKeychainItem(KEY_REFRESH_TOKEN)
        else writeKeychainString(KEY_REFRESH_TOKEN, clean)
    }

    fun getRefreshToken(): String? = withLock {
        readKeychainString(KEY_REFRESH_TOKEN)?.takeIf { it.isNotBlank() }
    }

    fun saveUserId(userId: String?) = withLock {
        val clean = userId?.trim().orEmpty()
        if (clean.isEmpty()) deleteKeychainItem(KEY_USER_ID)
        else writeKeychainString(KEY_USER_ID, clean)
    }

    fun getUserId(): String? = withLock {
        readKeychainString(KEY_USER_ID)?.takeIf { it.isNotBlank() }
    }

    fun saveSessionJson(sessionJson: String?) = withLock {
        val clean = sessionJson?.trim().orEmpty()
        if (clean.isEmpty()) deleteKeychainItem(KEY_SESSION_JSON)
        else writeKeychainString(KEY_SESSION_JSON, clean)
    }

    fun getSessionJson(): String? = withLock {
        readKeychainString(KEY_SESSION_JSON)?.takeIf { it.isNotBlank() }
    }

    fun saveSession(session: IosStoredSession) = withLock {
        val token = session.accessToken.trim()
        if (token.isEmpty()) deleteKeychainItem(KEY_ACCESS_TOKEN)
        else writeKeychainString(KEY_ACCESS_TOKEN, token)

        val refresh = session.refreshToken.trim()
        if (refresh.isEmpty()) deleteKeychainItem(KEY_REFRESH_TOKEN)
        else writeKeychainString(KEY_REFRESH_TOKEN, refresh)

        val userId = session.userId.trim()
        if (userId.isEmpty()) deleteKeychainItem(KEY_USER_ID)
        else writeKeychainString(KEY_USER_ID, userId)

        val json = session.sessionJson.trim()
        if (json.isEmpty()) deleteKeychainItem(KEY_SESSION_JSON)
        else writeKeychainString(KEY_SESSION_JSON, json)

        val boundUrl = normalizeBaseUrlForBinding(session.boundBaseUrl)
        if (boundUrl.isEmpty() || token.isEmpty()) deleteKeychainItem(KEY_BOUND_BASE_URL)
        else writeKeychainString(KEY_BOUND_BASE_URL, boundUrl)
    }

    fun readSession(): IosStoredSession? = withLock {
        val token = readKeychainString(KEY_ACCESS_TOKEN)?.takeIf { it.isNotBlank() }
            ?: return@withLock null
        IosStoredSession(
            accessToken = token,
            refreshToken = readKeychainString(KEY_REFRESH_TOKEN).orEmpty(),
            userId = readKeychainString(KEY_USER_ID).orEmpty(),
            sessionJson = readKeychainString(KEY_SESSION_JSON).orEmpty(),
            boundBaseUrl = normalizeBaseUrlForBinding(readKeychainString(KEY_BOUND_BASE_URL)),
        )
    }

    fun readSessionForBaseUrl(baseUrl: String): IosStoredSession? = withLock {
        val token = getAccessTokenForBaseUrl(baseUrl) ?: return@withLock null
        IosStoredSession(
            accessToken = token,
            refreshToken = readKeychainString(KEY_REFRESH_TOKEN).orEmpty(),
            userId = readKeychainString(KEY_USER_ID).orEmpty(),
            sessionJson = readKeychainString(KEY_SESSION_JSON).orEmpty(),
            boundBaseUrl = normalizeBaseUrlForBinding(readKeychainString(KEY_BOUND_BASE_URL)),
        )
    }

    /**
     * Returns the Bearer token for a protected media URL ONLY if the URL's origin matches
     * the session's bound base URL (prevents token leakage to third-party origins).
     */
    fun bearerTokenForMediaUrl(rawUrl: String): String? = withLock {
        val targetOrigin = extractOriginForBinding(rawUrl)
        if (targetOrigin.isEmpty()) return@withLock null
        val boundOrigin = extractOriginForBinding(readKeychainString(KEY_BOUND_BASE_URL))
        if (boundOrigin.isEmpty() || boundOrigin != targetOrigin) return@withLock null
        readKeychainString(KEY_ACCESS_TOKEN)?.takeIf { it.isNotBlank() }
    }

    fun clear() = withLock {
        clearLocked()
    }

    private fun clearLocked() {
        ALL_KEYS.forEach(::deleteKeychainItem)
    }

    // ---------------------------------------------------------------------
    // Apple Security.framework Keychain Primitives
    // ---------------------------------------------------------------------

    private fun writeKeychainString(account: String, value: String): Boolean {
        deleteKeychainItem(account)
        val data = value.encodeToByteArray().toKeychainNSData()
        val retained = ArrayList<CFTypeRef>(3)
        val query = CFDictionaryCreateMutable(
            kCFAllocatorDefault,
            7,
            kCFTypeDictionaryKeyCallBacks.ptr,
            kCFTypeDictionaryValueCallBacks.ptr,
        ) ?: return false
        try {
            val serviceRef = retainCfString(service, retained)
            val accountRef = retainCfString(account, retained)
            val dataRef = CFBridgingRetain(data)?.also { retained.add(it) } ?: return false

            CFDictionaryAddValue(query, kSecClass, kSecClassGenericPassword)
            CFDictionaryAddValue(query, kSecAttrService, serviceRef)
            CFDictionaryAddValue(query, kSecAttrAccount, accountRef)
            CFDictionaryAddValue(query, kSecAttrAccessible, kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly)
            CFDictionaryAddValue(query, kSecAttrSynchronizable, kCFBooleanFalse)
            CFDictionaryAddValue(query, kSecValueData, dataRef)

            val status = SecItemAdd(query, null)
            return status == errSecSuccess
        } finally {
            CFRelease(query)
            retained.forEach { CFRelease(it) }
        }
    }

    private fun readKeychainString(account: String): String? {
        val retained = ArrayList<CFTypeRef>(2)
        val query = CFDictionaryCreateMutable(
            kCFAllocatorDefault,
            6,
            kCFTypeDictionaryKeyCallBacks.ptr,
            kCFTypeDictionaryValueCallBacks.ptr,
        ) ?: return null
        try {
            val serviceRef = retainCfString(service, retained)
            val accountRef = retainCfString(account, retained)

            CFDictionaryAddValue(query, kSecClass, kSecClassGenericPassword)
            CFDictionaryAddValue(query, kSecAttrService, serviceRef)
            CFDictionaryAddValue(query, kSecAttrAccount, accountRef)
            CFDictionaryAddValue(query, kSecAttrSynchronizable, kCFBooleanFalse)
            CFDictionaryAddValue(query, kSecReturnData, kCFBooleanTrue)
            CFDictionaryAddValue(query, kSecMatchLimit, kSecMatchLimitOne)

            return memScoped {
                val result = alloc<CFTypeRefVar>()
                val status = SecItemCopyMatching(query, result.ptr)
                if (status != errSecSuccess) {
                    null
                } else {
                    val data = CFBridgingRelease(result.value) as? NSData ?: return@memScoped null
                    data.toKeychainByteArray().decodeToString()
                }
            }
        } finally {
            CFRelease(query)
            retained.forEach { CFRelease(it) }
        }
    }

    private fun deleteKeychainItem(account: String) {
        val retained = ArrayList<CFTypeRef>(2)
        val query = CFDictionaryCreateMutable(
            kCFAllocatorDefault,
            4,
            kCFTypeDictionaryKeyCallBacks.ptr,
            kCFTypeDictionaryValueCallBacks.ptr,
        ) ?: return
        try {
            val serviceRef = retainCfString(service, retained)
            val accountRef = retainCfString(account, retained)

            CFDictionaryAddValue(query, kSecClass, kSecClassGenericPassword)
            CFDictionaryAddValue(query, kSecAttrService, serviceRef)
            CFDictionaryAddValue(query, kSecAttrAccount, accountRef)
            CFDictionaryAddValue(query, kSecAttrSynchronizable, kCFBooleanFalse)

            SecItemDelete(query)
        } finally {
            CFRelease(query)
            retained.forEach { CFRelease(it) }
        }
    }

    private fun retainCfString(value: String, bucket: MutableList<CFTypeRef>): CFTypeRef? {
        val ns = NSString.create(string = value)
        return CFBridgingRetain(ns)?.also { bucket.add(it) }
    }

    private inline fun <T> withLock(block: () -> T): T {
        lock.lock()
        return try {
            block()
        } finally {
            lock.unlock()
        }
    }

    companion object {
        const val KEYCHAIN_SERVICE = "ru.siriusbiotech.app.secure_session.v1"

        private const val KEY_ACCESS_TOKEN = "access_token"
        private const val KEY_REFRESH_TOKEN = "refresh_token"
        private const val KEY_USER_ID = "user_id"
        private const val KEY_SESSION_JSON = "session_json"
        private const val KEY_BOUND_BASE_URL = "bound_base_url"

        private val ALL_KEYS = listOf(
            KEY_ACCESS_TOKEN,
            KEY_REFRESH_TOKEN,
            KEY_USER_ID,
            KEY_SESSION_JSON,
            KEY_BOUND_BASE_URL,
        )

        val shared: IosSecureSessionStore by lazy { IosSecureSessionStore() }

        fun normalizeBaseUrlForBinding(raw: String?): String {
            val trimmed = raw?.trim()?.trimEnd('/').orEmpty()
            if (trimmed.isEmpty()) return ""
            val components = NSURLComponents(string = trimmed)
            val scheme = components.scheme?.lowercase().orEmpty()
            val host = components.host?.trim()?.lowercase().orEmpty()
            if ((scheme != "https" && scheme != "http") || host.isEmpty()) return ""
            val port = components.port?.intValue ?: -1
            val portPart = when {
                port <= 0 -> ""
                scheme == "https" && port == 443 -> ""
                scheme == "http" && port == 80 -> ""
                else -> ":$port"
            }
            val pathPart = components.path?.trimEnd('/').orEmpty()
            return "$scheme://$host$portPart$pathPart"
        }

        fun extractOriginForBinding(raw: String?): String {
            val trimmed = raw?.trim().orEmpty()
            if (trimmed.isEmpty()) return ""
            val components = NSURLComponents(string = trimmed)
            val scheme = components.scheme?.lowercase().orEmpty()
            val host = components.host?.trim()?.lowercase().orEmpty()
            if ((scheme != "https" && scheme != "http") || host.isEmpty()) return ""
            val port = components.port?.intValue ?: -1
            val portPart = when {
                port <= 0 -> ""
                scheme == "https" && port == 443 -> ""
                scheme == "http" && port == 80 -> ""
                else -> ":$port"
            }
            return "$scheme://$host$portPart"
        }
    }
}

private fun ByteArray.toKeychainNSData(): NSData {
    if (isEmpty()) return NSData()
    return usePinned { pinned ->
        NSData.dataWithBytes(pinned.addressOf(0), size.convert())
    }
}

private fun NSData.toKeychainByteArray(): ByteArray {
    val len = length.toInt()
    if (len <= 0) return ByteArray(0)
    val bytesPtr = bytes ?: return ByteArray(0)
    val out = ByteArray(len)
    out.usePinned { pinned ->
        memcpy(pinned.addressOf(0), bytesPtr, length)
    }
    return out
}
