package ru.siriusbiotech.app

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.net.URL
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class StoredSession(
    val accessToken: String,
    val refreshToken: String = "",
    val userId: String = "",
    val sessionJson: String = "",
    val boundBaseUrl: String = "",
)

/**
 * Hardware-backed session store using AndroidKeyStore AES-256-GCM.
 *
 * Features:
 * - Encrypts auth token, refresh token, user ID, session snapshot JSON, and bound API base URL
 *   in [PREFS_NAME] (BT-I-006 / BT-I-007).
 * - Enforces URL-bound session isolation: if the configured server base URL changes or does not
 *   match [KEY_BOUND_BASE_URL], the stored session is immediately cleared so a Bearer token can
 *   never be sent to a different server.
 * - Transparently migrates legacy plaintext SharedPreferences credentials on first access
 *   and removes the plaintext copy once encrypted storage succeeds.
 * - Gracefully falls back on broken/unavailable OEM KeyStore implementations without crashing.
 */
class SecureSessionStore @JvmOverloads constructor(
    context: Context,
    defaultBoundBaseUrl: String? = null,
) {
    private val appContext = context.applicationContext
    private val prefs: SharedPreferences =
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val lock = Any()
    private val secureRandom = SecureRandom()

    @Volatile
    private var keystoreAvailable: Boolean = true

    init {
        migrateFromLegacyPrefs(defaultBoundBaseUrl = defaultBoundBaseUrl)
    }

    fun isHardwareKeystoreActive(): Boolean = keystoreAvailable

    fun hasSession(): Boolean = !getAccessToken().isNullOrBlank()

    fun hasSessionFor(baseUrl: String): Boolean = !getAccessTokenForBaseUrl(baseUrl).isNullOrBlank()

    @JvmOverloads
    fun saveAccessToken(token: String, boundBaseUrl: String? = null) {
        synchronized(lock) {
            val clean = token.trim()
            val editor = prefs.edit()
            if (clean.isEmpty()) {
                editor.remove(KEY_ACCESS_TOKEN)
                editor.remove(KEY_BOUND_BASE_URL)
            } else {
                editor.putString(KEY_ACCESS_TOKEN, encryptValue(clean))
                if (boundBaseUrl != null) {
                    val normalizedUrl = normalizeBaseUrlForBinding(boundBaseUrl)
                    if (normalizedUrl.isEmpty()) {
                        editor.remove(KEY_BOUND_BASE_URL)
                    } else {
                        editor.putString(KEY_BOUND_BASE_URL, encryptValue(normalizedUrl))
                    }
                }
            }
            editor.apply()
        }
    }

    fun getAccessToken(): String? = synchronized(lock) {
        readDecrypted(KEY_ACCESS_TOKEN)?.takeIf { it.isNotBlank() }
    }

    fun saveBoundBaseUrl(baseUrl: String?) {
        synchronized(lock) {
            val normalized = normalizeBaseUrlForBinding(baseUrl)
            if (normalized.isEmpty()) {
                prefs.edit().remove(KEY_BOUND_BASE_URL).apply()
            } else {
                prefs.edit().putString(KEY_BOUND_BASE_URL, encryptValue(normalized)).apply()
            }
        }
    }

    fun getBoundBaseUrl(): String? = synchronized(lock) {
        readDecrypted(KEY_BOUND_BASE_URL)?.let(::normalizeBaseUrlForBinding)?.takeIf { it.isNotBlank() }
    }

    fun isBoundTo(baseUrl: String): Boolean = synchronized(lock) {
        val expected = normalizeBaseUrlForBinding(baseUrl)
        if (expected.isEmpty()) return@synchronized false
        val bound = normalizeBaseUrlForBinding(readDecrypted(KEY_BOUND_BASE_URL))
        bound.isNotEmpty() && bound == expected
    }

    /**
     * Returns the stored access token ONLY when it is explicitly bound to [baseUrl].
     * If a token exists with a missing or mismatched bound URL, clears the entire stored
     * session immediately so a Bearer token can never be sent to another server (BT-I-006).
     */
    fun getAccessTokenForBaseUrl(baseUrl: String): String? = synchronized(lock) {
        val token = readDecrypted(KEY_ACCESS_TOKEN)?.takeIf { it.isNotBlank() } ?: return@synchronized null
        val expected = normalizeBaseUrlForBinding(baseUrl)
        val bound = normalizeBaseUrlForBinding(readDecrypted(KEY_BOUND_BASE_URL))
        if (expected.isEmpty() || bound.isEmpty() || bound != expected) {
            clearLocked()
            return@synchronized null
        }
        token
    }

    /**
     * Checks whether any stored session matches [baseUrl]. If a session exists and its
     * bound URL is missing or differs from [baseUrl], clears the session immediately.
     *
     * @return true if a mismatched/unbound session was cleared.
     */
    fun clearIfBaseUrlMismatch(baseUrl: String): Boolean = synchronized(lock) {
        val hasToken = !readDecrypted(KEY_ACCESS_TOKEN).isNullOrBlank()
        val hasBound = !readDecrypted(KEY_BOUND_BASE_URL).isNullOrBlank()
        if (!hasToken && !hasBound) return@synchronized false
        val expected = normalizeBaseUrlForBinding(baseUrl)
        val bound = normalizeBaseUrlForBinding(readDecrypted(KEY_BOUND_BASE_URL))
        if (expected.isEmpty() || bound.isEmpty() || bound != expected) {
            clearLocked()
            return@synchronized true
        }
        false
    }

    fun saveRefreshToken(refreshToken: String?) {
        synchronized(lock) {
            val clean = refreshToken?.trim().orEmpty()
            if (clean.isEmpty()) {
                prefs.edit().remove(KEY_REFRESH_TOKEN).apply()
            } else {
                prefs.edit().putString(KEY_REFRESH_TOKEN, encryptValue(clean)).apply()
            }
        }
    }

    fun getRefreshToken(): String? = synchronized(lock) {
        readDecrypted(KEY_REFRESH_TOKEN)?.takeIf { it.isNotBlank() }
    }

    fun saveUserId(userId: String?) {
        synchronized(lock) {
            val clean = userId?.trim().orEmpty()
            if (clean.isEmpty()) {
                prefs.edit().remove(KEY_USER_ID).apply()
            } else {
                prefs.edit().putString(KEY_USER_ID, encryptValue(clean)).apply()
            }
        }
    }

    fun getUserId(): String? = synchronized(lock) {
        readDecrypted(KEY_USER_ID)?.takeIf { it.isNotBlank() }
    }

    fun saveSessionJson(sessionJson: String?) {
        synchronized(lock) {
            val clean = sessionJson?.trim().orEmpty()
            if (clean.isEmpty()) {
                prefs.edit().remove(KEY_SESSION_JSON).apply()
            } else {
                prefs.edit().putString(KEY_SESSION_JSON, encryptValue(clean)).apply()
            }
        }
    }

    fun getSessionJson(): String? = synchronized(lock) {
        readDecrypted(KEY_SESSION_JSON)?.takeIf { it.isNotBlank() }
    }

    fun saveSession(session: StoredSession) {
        synchronized(lock) {
            val editor = prefs.edit()
            val token = session.accessToken.trim()
            if (token.isEmpty()) {
                editor.remove(KEY_ACCESS_TOKEN)
            } else {
                editor.putString(KEY_ACCESS_TOKEN, encryptValue(token))
            }
            val refresh = session.refreshToken.trim()
            if (refresh.isEmpty()) {
                editor.remove(KEY_REFRESH_TOKEN)
            } else {
                editor.putString(KEY_REFRESH_TOKEN, encryptValue(refresh))
            }
            val userId = session.userId.trim()
            if (userId.isEmpty()) {
                editor.remove(KEY_USER_ID)
            } else {
                editor.putString(KEY_USER_ID, encryptValue(userId))
            }
            val json = session.sessionJson.trim()
            if (json.isEmpty()) {
                editor.remove(KEY_SESSION_JSON)
            } else {
                editor.putString(KEY_SESSION_JSON, encryptValue(json))
            }
            val boundUrl = normalizeBaseUrlForBinding(session.boundBaseUrl)
            if (boundUrl.isEmpty() || token.isEmpty()) {
                editor.remove(KEY_BOUND_BASE_URL)
            } else {
                editor.putString(KEY_BOUND_BASE_URL, encryptValue(boundUrl))
            }
            editor.apply()
        }
    }

    fun readSession(): StoredSession? = synchronized(lock) {
        val token = readDecrypted(KEY_ACCESS_TOKEN)?.takeIf { it.isNotBlank() } ?: return@synchronized null
        StoredSession(
            accessToken = token,
            refreshToken = readDecrypted(KEY_REFRESH_TOKEN).orEmpty(),
            userId = readDecrypted(KEY_USER_ID).orEmpty(),
            sessionJson = readDecrypted(KEY_SESSION_JSON).orEmpty(),
            boundBaseUrl = normalizeBaseUrlForBinding(readDecrypted(KEY_BOUND_BASE_URL)),
        )
    }

    fun readSessionForBaseUrl(baseUrl: String): StoredSession? = synchronized(lock) {
        val token = getAccessTokenForBaseUrl(baseUrl) ?: return@synchronized null
        StoredSession(
            accessToken = token,
            refreshToken = readDecrypted(KEY_REFRESH_TOKEN).orEmpty(),
            userId = readDecrypted(KEY_USER_ID).orEmpty(),
            sessionJson = readDecrypted(KEY_SESSION_JSON).orEmpty(),
            boundBaseUrl = normalizeBaseUrlForBinding(readDecrypted(KEY_BOUND_BASE_URL)),
        )
    }

    /**
     * Transparently migrates plaintext credentials from legacy SharedPreferences into
     * encrypted [PREFS_NAME] and scrubs the plaintext keys afterwards.
     *
     * @return true if a legacy credential was migrated.
     */
    @JvmOverloads
    fun migrateFromLegacyPrefs(
        legacyPrefsName: String = LEGACY_PREFS_NAME,
        legacyTokenKey: String = LEGACY_TOKEN_KEY,
        legacyRefreshKey: String? = null,
        legacySessionJsonKey: String? = null,
        defaultBoundBaseUrl: String? = null,
    ): Boolean = synchronized(lock) {
        runCatching {
            val legacyPrefs = appContext.getSharedPreferences(legacyPrefsName, Context.MODE_PRIVATE)
            val legacyToken = legacyPrefs.getString(legacyTokenKey, null)?.trim().orEmpty()
            val legacyRefresh = legacyRefreshKey?.let { legacyPrefs.getString(it, null)?.trim().orEmpty() }.orEmpty()
            val legacySessionJson = legacySessionJsonKey?.let { legacyPrefs.getString(it, null)?.trim().orEmpty() }.orEmpty()

            if (legacyToken.isEmpty() && legacyRefresh.isEmpty() && legacySessionJson.isEmpty()) {
                return@runCatching false
            }

            val existingToken = readDecrypted(KEY_ACCESS_TOKEN)?.takeIf { it.isNotBlank() }
            var migrated = false
            if (existingToken == null && legacyToken.isNotEmpty()) {
                val editor = prefs.edit()
                    .putString(KEY_ACCESS_TOKEN, encryptValue(legacyToken))
                if (legacyRefresh.isNotEmpty()) {
                    editor.putString(KEY_REFRESH_TOKEN, encryptValue(legacyRefresh))
                }
                if (legacySessionJson.isNotEmpty()) {
                    editor.putString(KEY_SESSION_JSON, encryptValue(legacySessionJson))
                }
                val normalizedBound = normalizeBaseUrlForBinding(defaultBoundBaseUrl)
                if (normalizedBound.isNotEmpty()) {
                    editor.putString(KEY_BOUND_BASE_URL, encryptValue(normalizedBound))
                }
                if (editor.commit()) {
                    migrated = true
                }
            }

            // Always remove legacy plaintext credentials once secure storage holds a token.
            if (existingToken != null || migrated) {
                val cleanup = legacyPrefs.edit().remove(legacyTokenKey)
                if (legacyRefreshKey != null) cleanup.remove(legacyRefreshKey)
                if (legacySessionJsonKey != null) cleanup.remove(legacySessionJsonKey)
                cleanup.apply()
            }
            migrated
        }.getOrDefault(false)
    }

    fun clear() {
        synchronized(lock) {
            clearLocked()
        }
    }

    private fun clearLocked() {
        runCatching {
            prefs.edit()
                .remove(KEY_ACCESS_TOKEN)
                .remove(KEY_REFRESH_TOKEN)
                .remove(KEY_USER_ID)
                .remove(KEY_SESSION_JSON)
                .remove(KEY_BOUND_BASE_URL)
                .apply()
        }
        // Ensure no stale plaintext token remains in legacy prefs either.
        runCatching {
            appContext.getSharedPreferences(LEGACY_PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .remove(LEGACY_TOKEN_KEY)
                .apply()
        }
    }

    // ---------------------------------------------------------------------
    // AndroidKeyStore AES-256-GCM + Graceful Fallback
    // ---------------------------------------------------------------------

    private fun getOrCreateKey(forceRecreate: Boolean = false): SecretKey? {
        return runCatching {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            if (forceRecreate && keyStore.containsAlias(KEY_ALIAS)) {
                runCatching { keyStore.deleteEntry(KEY_ALIAS) }
            }
            val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
            if (existing != null) {
                keystoreAvailable = true
                return@runCatching existing
            }
            val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
            val spec = KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(KEY_SIZE_BITS)
                .setRandomizedEncryptionRequired(true)
                .build()
            generator.init(spec)
            generator.generateKey().also { keystoreAvailable = true }
        }.getOrNull().also { key ->
            if (key == null) keystoreAvailable = false
        }
    }

    private fun encryptValue(plaintext: String): String {
        val rawBytes = plaintext.toByteArray(Charsets.UTF_8)

        // First attempt: AndroidKeyStore AES-256-GCM.
        val gcmEnvelope = encryptWithKeystore(rawBytes, forceRecreate = false)
            ?: encryptWithKeystore(rawBytes, forceRecreate = true)
        if (gcmEnvelope != null) {
            return Base64.encodeToString(gcmEnvelope, Base64.NO_WRAP)
        }

        // Graceful fallback on broken/unavailable KeyStore devices.
        keystoreAvailable = false
        return Base64.encodeToString(encryptFallback(rawBytes), Base64.NO_WRAP)
    }

    private fun encryptWithKeystore(rawBytes: ByteArray, forceRecreate: Boolean): ByteArray? {
        val key = getOrCreateKey(forceRecreate) ?: return null
        return runCatching {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key)
            val iv = cipher.iv
            if (iv == null || iv.size != GCM_IV_LENGTH_BYTES) return@runCatching null
            val cipherText = cipher.doFinal(rawBytes)
            ByteArray(1 + iv.size + cipherText.size).apply {
                this[0] = ENVELOPE_VERSION_AES_GCM
                System.arraycopy(iv, 0, this, 1, iv.size)
                System.arraycopy(cipherText, 0, this, 1 + iv.size, cipherText.size)
            }
        }.getOrNull()
    }

    private fun readDecrypted(prefKey: String): String? {
        val encoded = prefs.getString(prefKey, null) ?: return null
        val decoded = runCatching { Base64.decode(encoded, Base64.NO_WRAP) }.getOrNull()
        if (decoded == null || decoded.size < 2) {
            prefs.edit().remove(prefKey).apply()
            return null
        }

        val plainBytes = when (decoded[0]) {
            ENVELOPE_VERSION_AES_GCM -> decryptWithKeystore(decoded)
            ENVELOPE_VERSION_FALLBACK -> decryptFallback(decoded)
            else -> null
        }
        if (plainBytes == null) {
            // Corrupted/invalidated keystore entry — scrub cleanly instead of crashing.
            prefs.edit().remove(prefKey).apply()
            return null
        }
        return runCatching { String(plainBytes, Charsets.UTF_8) }.getOrNull()
    }

    private fun decryptWithKeystore(envelope: ByteArray): ByteArray? {
        if (envelope.size <= 1 + GCM_IV_LENGTH_BYTES) return null
        val key = getOrCreateKey(forceRecreate = false) ?: return null
        val iv = envelope.copyOfRange(1, 1 + GCM_IV_LENGTH_BYTES)
        val cipherText = envelope.copyOfRange(1 + GCM_IV_LENGTH_BYTES, envelope.size)
        return runCatching {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
            cipher.doFinal(cipherText)
        }.getOrNull()
    }

    private fun fallbackSalt(): ByteArray {
        val existing = prefs.getString(KEY_FALLBACK_SALT, null)
        if (!existing.isNullOrBlank()) {
            val decoded = runCatching { Base64.decode(existing, Base64.NO_WRAP) }.getOrNull()
            if (decoded != null && decoded.size >= FALLBACK_NONCE_BYTES) return decoded
        }
        val salt = ByteArray(32).also { secureRandom.nextBytes(it) }
        prefs.edit().putString(KEY_FALLBACK_SALT, Base64.encodeToString(salt, Base64.NO_WRAP)).apply()
        return salt
    }

    private fun fallbackKeystream(nonce: ByteArray, length: Int): ByteArray {
        val seed = MessageDigest.getInstance("SHA-256").apply {
            update(appContext.packageName.toByteArray(Charsets.UTF_8))
            update(fallbackSalt())
            update(nonce)
        }.digest()
        val out = ByteArray(length)
        var offset = 0
        var counter = 0
        while (offset < length) {
            val block = MessageDigest.getInstance("SHA-256").apply {
                update(seed)
                update(byteArrayOf(
                    (counter ushr 24).toByte(),
                    (counter ushr 16).toByte(),
                    (counter ushr 8).toByte(),
                    counter.toByte(),
                ))
            }.digest()
            val copyLen = minOf(block.size, length - offset)
            System.arraycopy(block, 0, out, offset, copyLen)
            offset += copyLen
            counter++
        }
        return out
    }

    private fun encryptFallback(rawBytes: ByteArray): ByteArray {
        val nonce = ByteArray(FALLBACK_NONCE_BYTES).also { secureRandom.nextBytes(it) }
        val stream = fallbackKeystream(nonce, rawBytes.size)
        val masked = ByteArray(rawBytes.size) { index -> (rawBytes[index].toInt() xor stream[index].toInt()).toByte() }
        val mac = fallbackMac(nonce, masked)
        return ByteArray(1 + nonce.size + mac.size + masked.size).apply {
            this[0] = ENVELOPE_VERSION_FALLBACK
            System.arraycopy(nonce, 0, this, 1, nonce.size)
            System.arraycopy(mac, 0, this, 1 + nonce.size, mac.size)
            System.arraycopy(masked, 0, this, 1 + nonce.size + mac.size, masked.size)
        }
    }

    private fun decryptFallback(envelope: ByteArray): ByteArray? {
        val headerSize = 1 + FALLBACK_NONCE_BYTES + FALLBACK_MAC_BYTES
        if (envelope.size < headerSize) return null
        val nonce = envelope.copyOfRange(1, 1 + FALLBACK_NONCE_BYTES)
        val storedMac = envelope.copyOfRange(1 + FALLBACK_NONCE_BYTES, headerSize)
        val masked = envelope.copyOfRange(headerSize, envelope.size)
        val expectedMac = fallbackMac(nonce, masked)
        if (!MessageDigest.isEqual(storedMac, expectedMac)) return null
        val stream = fallbackKeystream(nonce, masked.size)
        return ByteArray(masked.size) { index -> (masked[index].toInt() xor stream[index].toInt()).toByte() }
    }

    private fun fallbackMac(nonce: ByteArray, data: ByteArray): ByteArray {
        return MessageDigest.getInstance("SHA-256").apply {
            update(fallbackSalt())
            update(nonce)
            update(data)
        }.digest().copyOf(FALLBACK_MAC_BYTES)
    }

    companion object {
        const val KEY_ALIAS = "sbs_session_aes_gcm_v1"
        const val PREFS_NAME = "sbs_secure_session"
        const val LEGACY_PREFS_NAME = "sirius_demo_session"
        const val LEGACY_TOKEN_KEY = "api_token"

        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_IV_LENGTH_BYTES = 12
        private const val GCM_TAG_LENGTH_BITS = 128
        private const val KEY_SIZE_BITS = 256

        private const val ENVELOPE_VERSION_AES_GCM: Byte = 1
        private const val ENVELOPE_VERSION_FALLBACK: Byte = 2
        private const val FALLBACK_NONCE_BYTES = 16
        private const val FALLBACK_MAC_BYTES = 16

        private const val KEY_ACCESS_TOKEN = "enc_access_token"
        private const val KEY_REFRESH_TOKEN = "enc_refresh_token"
        private const val KEY_USER_ID = "enc_user_id"
        private const val KEY_SESSION_JSON = "enc_session_json"
        private const val KEY_BOUND_BASE_URL = "enc_bound_base_url"
        private const val KEY_FALLBACK_SALT = "fb_install_salt"

        fun normalizeBaseUrlForBinding(raw: String?): String {
            val trimmed = raw?.trim()?.trimEnd('/').orEmpty()
            if (trimmed.isEmpty()) return ""
            val parsed = runCatching { URL(trimmed) }.getOrNull() ?: return ""
            val scheme = parsed.protocol?.lowercase().orEmpty()
            val host = parsed.host?.trim()?.lowercase().orEmpty()
            if ((scheme != "https" && scheme != "http") || host.isEmpty()) return ""
            val portPart = when {
                parsed.port == -1 -> ""
                scheme == "https" && parsed.port == 443 -> ""
                scheme == "http" && parsed.port == 80 -> ""
                else -> ":${parsed.port}"
            }
            val pathPart = parsed.path?.trimEnd('/').orEmpty()
            return "$scheme://$host$portPart$pathPart"
        }
    }
}
