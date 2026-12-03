package dev.personal.discordwidget

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

internal const val UNKNOWN_CHANNEL = ""
internal const val ALL_CHANNELS = "*"

internal data class IncomingMessage(
    val source: String,
    val channel: String,
    val sender: String,
    val body: String,
    val timestamp: Long
)

internal data class StoredMessage(
    val id: Long,
    val channel: String,
    val sender: String,
    val body: String,
    val timestamp: Long
)

internal class MessageStore private constructor(context: Context) :
    SQLiteOpenHelper(context, "messages.db", null, 1) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE messages (
                id INTEGER PRIMARY KEY,
                source TEXT NOT NULL,
                channel TEXT NOT NULL,
                sender TEXT NOT NULL,
                body TEXT NOT NULL,
                timestamp INTEGER NOT NULL,
                UNIQUE(source, sender, body, timestamp)
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX recent_messages ON messages (timestamp DESC, id DESC)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    fun add(messages: List<IncomingMessage>): Boolean {
        if (messages.isEmpty()) return false
        val db = writableDatabase
        db.beginTransaction()
        return try {
            var changed = false
            for (message in messages) {
                val values = ContentValues().apply {
                    put("source", message.source)
                    put("channel", message.channel)
                    put("sender", message.sender)
                    put("body", message.body)
                    put("timestamp", message.timestamp)
                }
                if (db.insertWithOnConflict("messages", null, values, SQLiteDatabase.CONFLICT_IGNORE) != -1L) {
                    changed = true
                }
            }
            if (changed) {
                db.execSQL(
                    "DELETE FROM messages WHERE id IN " +
                        "(SELECT id FROM messages ORDER BY timestamp DESC, id DESC LIMIT -1 OFFSET 300)"
                )
            }
            db.setTransactionSuccessful()
            changed
        } finally {
            db.endTransaction()
        }
    }

    fun channels(): List<String> =
        readableDatabase.rawQuery("SELECT DISTINCT channel FROM messages ORDER BY channel", null)
            .use { cursor -> buildList { while (cursor.moveToNext()) add(cursor.getString(0)) } }

    fun recent(channel: String, hiddenChannels: Set<String>): List<StoredMessage> {
        val records = readableDatabase.query(
            "messages", arrayOf("id", "channel", "sender", "body", "timestamp"),
            if (channel == ALL_CHANNELS) null else "channel = ?",
            if (channel == ALL_CHANNELS) null else arrayOf(channel),
            null, null, "timestamp DESC, id DESC", null
        )
        return records.use { cursor ->
            buildList {
                while (size < 30 && cursor.moveToNext()) {
                    val messageChannel = cursor.getString(1)
                    if (messageChannel in hiddenChannels) continue
                    add(StoredMessage(
                        cursor.getLong(0), messageChannel, cursor.getString(2),
                        cursor.getString(3), cursor.getLong(4)
                    ))
                }
            }
        }
    }

    fun clear() {
        writableDatabase.delete("messages", null, null)
    }

    companion object {
        @Volatile private var instance: MessageStore? = null

        fun get(context: Context): MessageStore = instance ?: synchronized(this) {
            instance ?: MessageStore(context.applicationContext).also { instance = it }
        }
    }
}
