package ru.siriusbiotech.app

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class CachedVectorPack(
    val bytes: ByteArray,
    val revision: String = "",
    val modelRevision: String = "",
    val etag: String = "",
    val cachedAtMillis: Long = 0L,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is CachedVectorPack) return false
        return bytes.contentEquals(other.bytes) &&
            revision == other.revision &&
            modelRevision == other.modelRevision &&
            etag == other.etag &&
            cachedAtMillis == other.cachedAtMillis
    }

    override fun hashCode(): Int {
        var result = bytes.contentHashCode()
        result = 31 * result + revision.hashCode()
        result = 31 * result + modelRevision.hashCode()
        result = 31 * result + etag.hashCode()
        result = 31 * result + cachedAtMillis.hashCode()
        return result
    }
}

/**
 * Lightweight account-scoped 7-day SQLite offline cache stored in [Context.getNoBackupFilesDir].
 *
 * Persists:
 * - Chat summaries (`cached_chats`)
 * - Chat messages (`cached_messages`)
 * - Binary recommendation vector packs (`cached_vector_packs`)
 * - Offline profile, schedule, bootstrap, partners, polls, availability, and QR badge snapshots (`cached_snapshots`)
 * - Incremental sync cursors (`sync_cursors`)
 */
class ChatCache(context: Context) : SQLiteOpenHelper(
    context.applicationContext,
    databasePath(context.applicationContext),
    null,
    DATABASE_VERSION,
) {
    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        runCatching { db.enableWriteAheadLogging() }
        runCatching { db.setForeignKeyConstraintsEnabled(true) }
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_CHATS (
                account_id TEXT NOT NULL,
                chat_id TEXT NOT NULL,
                updated_at TEXT NOT NULL DEFAULT '',
                last_message_id INTEGER NOT NULL DEFAULT 0,
                payload_json TEXT NOT NULL,
                cached_at INTEGER NOT NULL,
                PRIMARY KEY (account_id, chat_id)
            )
            """.trimIndent(),
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_cached_chats_order ON $TABLE_CHATS(account_id, updated_at DESC)",
        )

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_MESSAGES (
                account_id TEXT NOT NULL,
                chat_id TEXT NOT NULL,
                message_id INTEGER NOT NULL,
                created_at TEXT NOT NULL DEFAULT '',
                payload_json TEXT NOT NULL,
                cached_at INTEGER NOT NULL,
                PRIMARY KEY (account_id, chat_id, message_id)
            )
            """.trimIndent(),
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_cached_messages_chat ON $TABLE_MESSAGES(account_id, chat_id, message_id ASC)",
        )

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_VECTOR_PACKS (
                account_id TEXT NOT NULL,
                pack_key TEXT NOT NULL DEFAULT '$DEFAULT_VECTOR_PACK_KEY',
                revision TEXT NOT NULL DEFAULT '',
                model_revision TEXT NOT NULL DEFAULT '',
                etag TEXT NOT NULL DEFAULT '',
                payload_bytes BLOB NOT NULL,
                cached_at INTEGER NOT NULL,
                PRIMARY KEY (account_id, pack_key)
            )
            """.trimIndent(),
        )

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_SNAPSHOTS (
                account_id TEXT NOT NULL,
                snapshot_key TEXT NOT NULL,
                payload_json TEXT NOT NULL,
                cached_at INTEGER NOT NULL,
                PRIMARY KEY (account_id, snapshot_key)
            )
            """.trimIndent(),
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_cached_snapshots_expiry ON $TABLE_SNAPSHOTS(cached_at)",
        )

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_SYNC_CURSORS (
                account_id TEXT NOT NULL,
                scope TEXT NOT NULL,
                last_id INTEGER NOT NULL DEFAULT 0,
                updated_at INTEGER NOT NULL,
                PRIMARY KEY (account_id, scope)
            )
            """.trimIndent(),
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < DATABASE_VERSION) {
            onCreate(db)
        }
    }

    private fun normalizeAccount(userId: String): String =
        userId.trim().ifEmpty { ANONYMOUS_ACCOUNT_ID }

    private fun cutoffMillis(nowMillis: Long = System.currentTimeMillis()): Long =
        nowMillis - TTL_MILLIS

    // ---------------------------------------------------------------------
    // Chats
    // ---------------------------------------------------------------------

    fun saveChats(userId: String, rawJsonArray: String, nowMillis: Long = System.currentTimeMillis()) {
        val accountId = normalizeAccount(userId)
        val array = runCatching { JSONArray(rawJsonArray) }.getOrNull() ?: return
        runCatching {
            val db = writableDatabase
            db.beginTransaction()
            try {
                db.delete(TABLE_CHATS, "account_id = ?", arrayOf(accountId))
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val chatId = obj.optString("id", "").trim()
                    if (chatId.isEmpty()) continue
                    val values = ContentValues().apply {
                        put("account_id", accountId)
                        put("chat_id", chatId)
                        put("updated_at", obj.optString("updated_at", ""))
                        put("last_message_id", obj.optLong("last_message_id", 0L))
                        put("payload_json", obj.toString())
                        put("cached_at", nowMillis)
                    }
                    db.insertWithOnConflict(TABLE_CHATS, null, values, SQLiteDatabase.CONFLICT_REPLACE)
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        }
    }

    fun loadChatsJson(userId: String, nowMillis: Long = System.currentTimeMillis()): String? {
        val accountId = normalizeAccount(userId)
        val cutoff = cutoffMillis(nowMillis)
        return runCatching {
            val db = readableDatabase
            val result = JSONArray()
            db.rawQuery(
                "SELECT payload_json FROM $TABLE_CHATS WHERE account_id = ? AND cached_at >= ? ORDER BY updated_at DESC, last_message_id DESC",
                arrayOf(accountId, cutoff.toString()),
            ).use { cursor ->
                val col = cursor.getColumnIndexOrThrow("payload_json")
                while (cursor.moveToNext()) {
                    runCatching { JSONObject(cursor.getString(col)) }.getOrNull()?.let { result.put(it) }
                }
            }
            if (result.length() == 0) null else result.toString()
        }.getOrNull()
    }

    // ---------------------------------------------------------------------
    // Messages
    // ---------------------------------------------------------------------

    fun saveMessages(
        userId: String,
        chatId: String,
        rawJsonArray: String,
        replaceExisting: Boolean = false,
        nowMillis: Long = System.currentTimeMillis(),
    ) {
        val accountId = normalizeAccount(userId)
        val cleanChatId = chatId.trim()
        if (cleanChatId.isEmpty()) return
        val array = runCatching { JSONArray(rawJsonArray) }.getOrNull() ?: return
        runCatching {
            val db = writableDatabase
            db.beginTransaction()
            try {
                if (replaceExisting) {
                    db.delete(
                        TABLE_MESSAGES,
                        "account_id = ? AND chat_id = ?",
                        arrayOf(accountId, cleanChatId),
                    )
                }
                var maxId = 0L
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val messageId = obj.optLong("id", 0L)
                    if (messageId <= 0L) continue
                    if (messageId > maxId) maxId = messageId
                    val values = ContentValues().apply {
                        put("account_id", accountId)
                        put("chat_id", cleanChatId)
                        put("message_id", messageId)
                        put("created_at", obj.optString("created_at", ""))
                        put("payload_json", obj.toString())
                        put("cached_at", nowMillis)
                    }
                    db.insertWithOnConflict(TABLE_MESSAGES, null, values, SQLiteDatabase.CONFLICT_REPLACE)
                }
                if (maxId > 0L) {
                    val cursorValues = ContentValues().apply {
                        put("account_id", accountId)
                        put("scope", "chat:$cleanChatId")
                        put("last_id", maxId)
                        put("updated_at", nowMillis)
                    }
                    db.insertWithOnConflict(TABLE_SYNC_CURSORS, null, cursorValues, SQLiteDatabase.CONFLICT_REPLACE)
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        }
    }

    fun upsertMessage(
        userId: String,
        chatId: String,
        messageId: Long,
        createdAt: String,
        rawJsonObject: String,
        nowMillis: Long = System.currentTimeMillis(),
    ) {
        if (messageId <= 0L || chatId.isBlank()) return
        val accountId = normalizeAccount(userId)
        runCatching {
            val values = ContentValues().apply {
                put("account_id", accountId)
                put("chat_id", chatId.trim())
                put("message_id", messageId)
                put("created_at", createdAt)
                put("payload_json", rawJsonObject)
                put("cached_at", nowMillis)
            }
            writableDatabase.insertWithOnConflict(
                TABLE_MESSAGES,
                null,
                values,
                SQLiteDatabase.CONFLICT_REPLACE,
            )
        }
    }

    fun deleteMessage(userId: String, chatId: String, messageId: Long) {
        if (chatId.isBlank() || messageId <= 0L) return
        val accountId = normalizeAccount(userId)
        runCatching {
            writableDatabase.delete(
                TABLE_MESSAGES,
                "account_id = ? AND chat_id = ? AND message_id = ?",
                arrayOf(accountId, chatId.trim(), messageId.toString()),
            )
        }
    }

    fun clearChatMessages(userId: String, chatId: String) {
        if (chatId.isBlank()) return
        val accountId = normalizeAccount(userId)
        runCatching {
            writableDatabase.delete(
                TABLE_MESSAGES,
                "account_id = ? AND chat_id = ?",
                arrayOf(accountId, chatId.trim()),
            )
        }
    }

    fun loadMessagesJson(
        userId: String,
        chatId: String,
        limit: Int = 200,
        nowMillis: Long = System.currentTimeMillis(),
    ): String? {
        if (chatId.isBlank()) return null
        val accountId = normalizeAccount(userId)
        val cutoff = cutoffMillis(nowMillis)
        val safeLimit = limit.coerceIn(1, 2000)
        return runCatching {
            val db = readableDatabase
            val rows = mutableListOf<JSONObject>()
            db.rawQuery(
                """
                SELECT payload_json FROM (
                    SELECT message_id, payload_json FROM $TABLE_MESSAGES
                    WHERE account_id = ? AND chat_id = ? AND cached_at >= ?
                    ORDER BY message_id DESC LIMIT ?
                ) ORDER BY message_id ASC
                """.trimIndent(),
                arrayOf(accountId, chatId.trim(), cutoff.toString(), safeLimit.toString()),
            ).use { cursor ->
                val col = cursor.getColumnIndexOrThrow("payload_json")
                while (cursor.moveToNext()) {
                    runCatching { JSONObject(cursor.getString(col)) }.getOrNull()?.let { rows.add(it) }
                }
            }
            if (rows.isEmpty()) null else JSONArray(rows).toString()
        }.getOrNull()
    }

    // ---------------------------------------------------------------------
    // Recommendations Vector Pack (SBSV binary bytes)
    // ---------------------------------------------------------------------

    fun saveVectorPack(
        userId: String,
        bytes: ByteArray,
        revision: String = "",
        modelRevision: String = "",
        etag: String = "",
        packKey: String = DEFAULT_VECTOR_PACK_KEY,
        nowMillis: Long = System.currentTimeMillis(),
    ) {
        val accountId = normalizeAccount(userId)
        runCatching {
            val values = ContentValues().apply {
                put("account_id", accountId)
                put("pack_key", packKey)
                put("revision", revision)
                put("model_revision", modelRevision)
                put("etag", etag)
                put("payload_bytes", bytes)
                put("cached_at", nowMillis)
            }
            writableDatabase.insertWithOnConflict(
                TABLE_VECTOR_PACKS,
                null,
                values,
                SQLiteDatabase.CONFLICT_REPLACE,
            )
        }
    }

    fun loadVectorPack(
        userId: String,
        packKey: String = DEFAULT_VECTOR_PACK_KEY,
        nowMillis: Long = System.currentTimeMillis(),
    ): CachedVectorPack? {
        val accountId = normalizeAccount(userId)
        val cutoff = cutoffMillis(nowMillis)
        return runCatching {
            readableDatabase.rawQuery(
                """
                SELECT payload_bytes, revision, model_revision, etag, cached_at
                FROM $TABLE_VECTOR_PACKS
                WHERE account_id = ? AND pack_key = ? AND cached_at >= ?
                """.trimIndent(),
                arrayOf(accountId, packKey, cutoff.toString()),
            ).use { cursor ->
                if (!cursor.moveToFirst()) return@use null
                val bytes = cursor.getBlob(0) ?: return@use null
                CachedVectorPack(
                    bytes = bytes,
                    revision = cursor.getString(1).orEmpty(),
                    modelRevision = cursor.getString(2).orEmpty(),
                    etag = cursor.getString(3).orEmpty(),
                    cachedAtMillis = cursor.getLong(4),
                )
            }
        }.getOrNull()
    }

    // ---------------------------------------------------------------------
    // Offline Profile / Schedule / Feature Snapshots
    // ---------------------------------------------------------------------

    fun saveSnapshot(
        userId: String,
        key: String,
        payloadJson: String,
        nowMillis: Long = System.currentTimeMillis(),
    ) {
        val cleanKey = key.trim()
        if (cleanKey.isEmpty()) return
        val accountId = normalizeAccount(userId)
        runCatching {
            val values = ContentValues().apply {
                put("account_id", accountId)
                put("snapshot_key", cleanKey)
                put("payload_json", payloadJson)
                put("cached_at", nowMillis)
            }
            writableDatabase.insertWithOnConflict(
                TABLE_SNAPSHOTS,
                null,
                values,
                SQLiteDatabase.CONFLICT_REPLACE,
            )
        }
    }

    fun loadSnapshot(
        userId: String,
        key: String,
        nowMillis: Long = System.currentTimeMillis(),
    ): String? {
        val cleanKey = key.trim()
        if (cleanKey.isEmpty()) return null
        val accountId = normalizeAccount(userId)
        val cutoff = cutoffMillis(nowMillis)
        return runCatching {
            readableDatabase.rawQuery(
                """
                SELECT payload_json FROM $TABLE_SNAPSHOTS
                WHERE account_id = ? AND snapshot_key = ? AND cached_at >= ?
                """.trimIndent(),
                arrayOf(accountId, cleanKey, cutoff.toString()),
            ).use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull()
    }

    fun deleteSnapshot(userId: String, key: String) {
        val cleanKey = key.trim()
        if (cleanKey.isEmpty()) return
        val accountId = normalizeAccount(userId)
        runCatching {
            writableDatabase.delete(
                TABLE_SNAPSHOTS,
                "account_id = ? AND snapshot_key = ?",
                arrayOf(accountId, cleanKey),
            )
        }
    }

    fun saveSyncCursor(
        userId: String,
        scope: String,
        lastId: Long,
        nowMillis: Long = System.currentTimeMillis(),
    ) {
        val accountId = normalizeAccount(userId)
        runCatching {
            val values = ContentValues().apply {
                put("account_id", accountId)
                put("scope", scope)
                put("last_id", lastId)
                put("updated_at", nowMillis)
            }
            writableDatabase.insertWithOnConflict(
                TABLE_SYNC_CURSORS,
                null,
                values,
                SQLiteDatabase.CONFLICT_REPLACE,
            )
        }
    }

    fun loadSyncCursor(userId: String, scope: String): Long {
        val accountId = normalizeAccount(userId)
        return runCatching {
            readableDatabase.rawQuery(
                "SELECT last_id FROM $TABLE_SYNC_CURSORS WHERE account_id = ? AND scope = ?",
                arrayOf(accountId, scope),
            ).use { cursor ->
                if (cursor.moveToFirst()) cursor.getLong(0) else 0L
            }
        }.getOrDefault(0L)
    }

    // ---------------------------------------------------------------------
    // TTL Maintenance & Logout Hygiene
    // ---------------------------------------------------------------------

    fun pruneExpired(nowMillis: Long = System.currentTimeMillis()): Int {
        val cutoff = cutoffMillis(nowMillis).toString()
        return runCatching {
            val db = writableDatabase
            var removed = 0
            db.beginTransaction()
            try {
                removed += db.delete(TABLE_CHATS, "cached_at < ?", arrayOf(cutoff))
                removed += db.delete(TABLE_MESSAGES, "cached_at < ?", arrayOf(cutoff))
                removed += db.delete(TABLE_VECTOR_PACKS, "cached_at < ?", arrayOf(cutoff))
                removed += db.delete(TABLE_SNAPSHOTS, "cached_at < ?", arrayOf(cutoff))
                removed += db.delete(TABLE_SYNC_CURSORS, "updated_at < ?", arrayOf(cutoff))
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
            removed
        }.getOrDefault(0)
    }

    fun clearForAccount(userId: String) {
        val accountId = normalizeAccount(userId)
        runCatching {
            val db = writableDatabase
            db.beginTransaction()
            try {
                db.delete(TABLE_CHATS, "account_id = ?", arrayOf(accountId))
                db.delete(TABLE_MESSAGES, "account_id = ?", arrayOf(accountId))
                db.delete(TABLE_VECTOR_PACKS, "account_id = ?", arrayOf(accountId))
                db.delete(TABLE_SNAPSHOTS, "account_id = ?", arrayOf(accountId))
                db.delete(TABLE_SYNC_CURSORS, "account_id = ?", arrayOf(accountId))
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        }
    }

    fun clearAll() {
        runCatching {
            val db = writableDatabase
            db.beginTransaction()
            try {
                db.delete(TABLE_CHATS, null, null)
                db.delete(TABLE_MESSAGES, null, null)
                db.delete(TABLE_VECTOR_PACKS, null, null)
                db.delete(TABLE_SNAPSHOTS, null, null)
                db.delete(TABLE_SYNC_CURSORS, null, null)
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        }
    }

    companion object {
        const val DATABASE_NAME = "sbs_chat_cache_v1.sqlite"
        const val DATABASE_VERSION = 1
        const val TTL_DAYS = 7L
        const val TTL_MILLIS = TTL_DAYS * 24L * 60L * 60L * 1000L
        const val DEFAULT_VECTOR_PACK_KEY = "recommendations_sbsv"
        const val ANONYMOUS_ACCOUNT_ID = "__anonymous__"

        const val SNAPSHOT_PROFILE = "profile"
        const val SNAPSHOT_BOOTSTRAP = "bootstrap"
        const val SNAPSHOT_PUBLIC_BOOTSTRAP = "public_bootstrap"
        const val SNAPSHOT_INTEREST_PROFILE = "interest_profile"
        const val SNAPSHOT_REC_PEOPLE = "rec_people"
        const val SNAPSHOT_REC_SESSIONS = "rec_sessions"
        const val SNAPSHOT_REC_PARTNERS = "rec_partners"
        const val SNAPSHOT_POLLS = "polls"
        const val SNAPSHOT_PARTNERS = "partners"
        const val SNAPSHOT_QR_BADGE = "qr_badge"
        const val SNAPSHOT_QR_CONTACTS = "qr_contacts"
        const val SNAPSHOT_AVAILABILITY = "availability"
        const val SNAPSHOT_COMPONENTS = "event_components"

        private const val TABLE_CHATS = "cached_chats"
        private const val TABLE_MESSAGES = "cached_messages"
        private const val TABLE_VECTOR_PACKS = "cached_vector_packs"
        private const val TABLE_SNAPSHOTS = "cached_snapshots"
        private const val TABLE_SYNC_CURSORS = "sync_cursors"

        @Volatile
        private var instance: ChatCache? = null

        fun getInstance(context: Context): ChatCache =
            instance ?: synchronized(this) {
                instance ?: ChatCache(context.applicationContext).also { instance = it }
            }

        private fun databasePath(context: Context): String {
            val dir = runCatching { context.noBackupFilesDir }.getOrNull() ?: context.filesDir
            dir.mkdirs()
            return File(dir, DATABASE_NAME).absolutePath
        }
    }
}
