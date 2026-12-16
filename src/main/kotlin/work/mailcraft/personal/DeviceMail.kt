// SPDX-FileCopyrightText: MailCraft contributors
// SPDX-License-Identifier: MIT OR Apache-2.0
package work.mailcraft.personal

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONArray

/**
 * The database, journal and temporary tables only receive encrypted mail. A snapshot can expire
 * while a separate saved copy remains available.
 */
internal class DeviceMail(
    context: Context,
    private val clock: () -> Long = System::currentTimeMillis,
) : SQLiteOpenHelper(context.applicationContext, DB, null, 1) {
    companion object {
        @Volatile private var instance: DeviceMail? = null

        fun get(c: Context): DeviceMail =
            instance ?: synchronized(this) { instance ?: DeviceMail(c).also { instance = it } }

        const val DB = "reader-mail.db"
        const val LIST_TTL = 15 * 60 * 1000L
        const val MAIL_TTL = 24 * 60 * 60 * 1000L
        const val PAGE = 30
        private const val ALIAS = "mailcraft_device_mail_v1"
        private const val CHUNK = 256 * 1024
        private const val SAVED = 0L
        private val keyLock = Any()

        fun listKey(view: String, folder: String, unread: Boolean, offset: Int) =
            "list/$view/$unread/$offset/$folder"
    }

    private val key: SecretKey by lazy {
        synchronized(keyLock) {
            val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            (store.getKey(ALIAS, null) as? SecretKey)
                ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
                    .apply {
                        init(
                            KeyGenParameterSpec.Builder(
                                    ALIAS,
                                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                                )
                                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                                .setKeySize(256)
                                .build()
                        )
                    }
                    .generateKey()
        }
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE mail(k TEXT PRIMARY KEY, expires INTEGER NOT NULL, created INTEGER NOT NULL, bytes BLOB NOT NULL)"
        )
        db.execSQL("CREATE INDEX expiry ON mail(expires,created)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) =
        error("Unexpected mail schema")

    private fun hash(name: String) =
        MessageDigest.getInstance("SHA-256")
            .digest((BuildConfig.ORIGIN + "\n" + name).toByteArray())
            .joinToString("") { "%02x".format(it) }

    // Save only an encrypted navigation hint to Android's task state. It has
    // no credentials, and is consumed only after a successful signed resume.
    fun route(state: ReaderState, snapshot: String): ByteArray {
        val plain =
            JSONArray()
                .put(state.screen)
                .put(state.query)
                .put(state.folder)
                .put(state.folderUnreadOnly)
                .put(state.offset)
                .put(snapshot)
                .put(clock())
                .put(
                    JSONArray().apply {
                        for (place in state.trail.takeLast(MAX_TRAIL)) {
                            put(
                                JSONArray()
                                    .put(place.screen)
                                    .put(place.query)
                                    .put(place.folder)
                                    .put(place.unreadOnly)
                                    .put(place.offset)
                            )
                        }
                    }
                )
                .toString()
                .toByteArray()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        cipher.updateAAD(("route/v1/" + BuildConfig.ORIGIN).toByteArray())
        return try {
            cipher.iv + cipher.doFinal(plain)
        } finally {
            plain.fill(0)
        }
    }

    fun restore(sealed: ByteArray): Pair<ReaderState, String>? {
        if (sealed.size !in 28..16384) return null
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, sealed, 0, 12))
        cipher.updateAAD(("route/v1/" + BuildConfig.ORIGIN).toByteArray())
        val plain = cipher.doFinal(sealed, 12, sealed.size - 12)
        val fields =
            try {
                JSONArray(String(plain, Charsets.UTF_8))
            } finally {
                plain.fill(0)
            }
        if (clock() - fields.getLong(6) !in 0L until MAIL_TTL) return null
        return ReaderState(
            screen = fields.getString(0),
            query = fields.getString(1),
            folder = fields.getString(2),
            folderUnreadOnly = fields.getBoolean(3),
            offset = fields.getInt(4),
            trail =
                buildList {
                    // Older sealed task hints have no trail.
                    val history = fields.optJSONArray(7) ?: return@buildList
                    for (i in 0 until minOf(history.length(), MAX_TRAIL)) {
                        val row = history.getJSONArray(i)
                        add(
                            ReaderLocation(
                                row.getString(0),
                                row.getString(1),
                                row.getString(2),
                                row.getBoolean(3),
                                row.getInt(4),
                            )
                        )
                    }
                },
        ) to fields.getString(5)
    }

    private fun write(name: String, page: Page, ttl: Long) {
        val token = hash(name)
        val time = clock()
        val expires = if (ttl == SAVED) SAVED else time + ttl
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        cipher.updateAAD("$token/$expires/$time".toByteArray())
        val bytes = page.encode().toByteArray()
        val sealed =
            try {
                cipher.iv + cipher.doFinal(bytes)
            } finally {
                bytes.fill(0)
            }
        check(sealed.size <= 16 * 1024 * 1024)
        val db = writableDatabase
        db.beginTransaction()
        try {
            prune(db, time)
            db.insertWithOnConflict(
                    "mail",
                    null,
                    ContentValues().apply {
                        put("k", token)
                        put("expires", expires)
                        put("created", time)
                        put("bytes", sealed)
                    },
                    SQLiteDatabase.CONFLICT_REPLACE,
                )
                .also { check(it != -1L) }
            if (ttl != SAVED) {
                db.execSQL(
                    "DELETE FROM mail WHERE k IN (SELECT k FROM (SELECT k,row_number() OVER (ORDER BY created DESC,rowid DESC) n,sum(length(bytes)) OVER (ORDER BY created DESC,rowid DESC) size FROM mail WHERE expires>0) WHERE n>128 OR size>33554432)"
                )
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun prune(db: SQLiteDatabase, time: Long) {
        db.delete(
            "mail",
            "expires>0 AND (expires<=? OR created>?)",
            arrayOf(time.toString(), time.toString()),
        )
    }

    fun clearTemporary() {
        writableDatabase.delete("mail", "expires>0", null)
    }

    private fun read(token: String): Page? {
        val db = writableDatabase
        val now = clock()
        prune(db, now)
        // The rendered HTML may exceed a single Android CursorWindow.
        db.beginTransaction()
        try {
            val (expires, time, length) =
                db.rawQuery(
                        "SELECT expires,created,length(bytes) FROM mail WHERE k=?",
                        arrayOf(token),
                    )
                    .use {
                        if (!it.moveToFirst()) return null
                        Triple(it.getLong(0), it.getLong(1), it.getInt(2))
                    }
            if (length !in 28..16 * 1024 * 1024 || (expires != SAVED && now !in time until expires))
                return null
            val sealed = ByteArray(length)
            for (i in 0 until length step CHUNK) {
                db.rawQuery(
                        "SELECT substr(bytes,?,?) FROM mail WHERE k=?",
                        arrayOf((i + 1).toString(), CHUNK.toString(), token),
                    )
                    .use {
                        check(it.moveToFirst())
                        it.getBlob(0).copyInto(sealed, i)
                    }
            }
            db.setTransactionSuccessful()
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, sealed, 0, 12))
            cipher.updateAAD("$token/$expires/$time".toByteArray())
            val plain = cipher.doFinal(sealed, 12, length - 12)
            return try {
                val fields = JSONArray(String(plain, Charsets.UTF_8))
                decodePage(Array(fields.length()) { fields.getString(it) })
            } finally {
                plain.fill(0)
            }
        } finally {
            db.endTransaction()
        }
    }

    fun putList(name: String, page: Page) = write(name, page, LIST_TTL)

    fun list(name: String) = read(hash(name))

    fun putMessage(page: Page) = write("open/" + page.rows.single().id, page, MAIL_TTL)

    fun message(id: String, snapshot: String) =
        read(hash("open/$id"))
            ?.takeIf { it.snapshot == snapshot }
            ?.rows
            ?.singleOrNull()
            ?.takeIf { it.id == id }

    fun save(row: MailRow) = write("keep/" + row.id, Page("", 0, emptyList(), listOf(row)), SAVED)

    fun saved(id: String) = read(hash("keep/$id"))?.rows?.singleOrNull()?.takeIf { it.id == id }

    fun contains(id: String) =
        readableDatabase
            .rawQuery("SELECT 1 FROM mail WHERE k=? AND expires=0", arrayOf(hash("keep/$id")))
            .use { it.moveToFirst() }

    fun remove(id: String) {
        writableDatabase.delete("mail", "k=? AND expires=0", arrayOf(hash("keep/$id")))
    }

    fun savedPage(offset: Int): Page {
        val ids =
            readableDatabase
                .rawQuery(
                    "SELECT k FROM mail WHERE expires=0 ORDER BY created DESC,rowid DESC LIMIT ? OFFSET ?",
                    arrayOf((PAGE + 1).toString(), offset.toString()),
                )
                .use { buildList { while (it.moveToNext()) add(it.getString(0)) } }
        val rows =
            ids.take(PAGE).map { token ->
                val m = checkNotNull(read(token)).rows.single()
                MailRow(
                    m.id,
                    m.sender,
                    m.email,
                    m.subject,
                    m.preview,
                    "",
                    "",
                    m.folder,
                    m.date,
                    m.important,
                    m.read,
                    m.due,
                    "",
                    m.excluded,
                    m.categories,
                )
            }
        return Page("", if (ids.size > PAGE) offset + PAGE else 0, emptyList(), rows)
    }
}

// Same bounded, rendered fields as the JNI decoder. No passwords, relay
// credentials, raw MIME attachments or downloaded remote images.
private fun Page.encode(): String {
    val fields = JSONArray().put(snapshot).put(next.toString()).put(folders.size.toString())
    for (f in folders) fields
        .put(f.name)
        .put(f.counts?.unread?.toString().orEmpty())
        .put(f.counts?.read?.toString().orEmpty())
    for (m in rows) {
        fields
            .put(m.id)
            .put(m.sender)
            .put(m.email)
            .put(m.subject)
            .put(m.preview)
            .put(m.body)
            .put(m.summary)
            .put(m.folder)
            .put(m.date.toString())
            .put(m.important.toString())
            .put(m.read.toString())
            .put(m.due)
            .put(m.code)
            .put(m.excluded.toString())
            .put(m.categories.joinToString("\n"))
            .put(m.rich)
    }
    return fields.toString()
}
