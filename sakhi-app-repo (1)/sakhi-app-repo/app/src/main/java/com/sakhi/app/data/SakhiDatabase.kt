package com.sakhi.app.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * Local-only storage. There is no server and no sync in V1.
 *
 * All methods perform blocking disk I/O; call them from a background dispatcher.
 */
class SakhiDatabase(context: Context) :
    SQLiteOpenHelper(context.applicationContext, DATABASE_NAME, null, DATABASE_VERSION) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(SQL_CREATE_CONTACTS)
        db.execSQL(SQL_CREATE_EVENTS)
        db.execSQL(SQL_CREATE_EVENT_SEQUENCE_INDEX)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // V1 has a single schema version. A future version must add explicit migrations
        // rather than dropping user safety history.
    }

    // ---------------------------------------------------------------- contacts

    fun readContacts(): List<Contact> {
        val list = ArrayList<Contact>()
        readableDatabase.query(
            TABLE_CONTACTS,
            CONTACT_COLUMNS,
            null,
            null,
            null,
            null,
            "$COL_CREATED_AT ASC, $COL_ID ASC",
        ).use { cursor ->
            while (cursor.moveToNext()) {
                list.add(cursor.toContact())
            }
        }
        return list
    }

    fun countContacts(): Int {
        readableDatabase.rawQuery("SELECT COUNT(*) FROM $TABLE_CONTACTS", null).use { cursor ->
            return if (cursor.moveToFirst()) cursor.getInt(0) else 0
        }
    }

    fun insertContact(contact: Contact): Long {
        val values = ContentValues().apply {
            put(COL_NAME, contact.name)
            put(COL_PHONE, contact.phone)
            put(COL_RELATIONSHIP, contact.relationship)
            put(COL_RECEIVES_SOS, if (contact.receivesSos) 1 else 0)
            put(COL_CREATED_AT, System.currentTimeMillis())
        }
        return writableDatabase.insert(TABLE_CONTACTS, null, values)
    }

    fun updateContact(contact: Contact): Boolean {
        val values = ContentValues().apply {
            put(COL_NAME, contact.name)
            put(COL_PHONE, contact.phone)
            put(COL_RELATIONSHIP, contact.relationship)
            put(COL_RECEIVES_SOS, if (contact.receivesSos) 1 else 0)
        }
        val rows = writableDatabase.update(
            TABLE_CONTACTS,
            values,
            "$COL_ID = ?",
            arrayOf(contact.id.toString()),
        )
        return rows > 0
    }

    fun deleteContact(id: Long): Boolean {
        val rows = writableDatabase.delete(TABLE_CONTACTS, "$COL_ID = ?", arrayOf(id.toString()))
        return rows > 0
    }

    // ------------------------------------------------------------------ events

    fun readEvents(): List<SosRecord> {
        val list = ArrayList<SosRecord>()
        readableDatabase.query(
            TABLE_EVENTS,
            EVENT_COLUMNS,
            null,
            null,
            null,
            null,
            "$COL_ARRIVAL_TIME DESC, $COL_ID DESC",
        ).use { cursor ->
            while (cursor.moveToNext()) {
                list.add(cursor.toSosRecord())
            }
        }
        return list
    }

    fun findBySequence(sequence: Long): SosRecord? {
        readableDatabase.query(
            TABLE_EVENTS,
            EVENT_COLUMNS,
            "$COL_SEQUENCE = ?",
            arrayOf(sequence.toString()),
            null,
            null,
            null,
            "1",
        ).use { cursor ->
            return if (cursor.moveToFirst()) cursor.toSosRecord() else null
        }
    }

    fun insertEvent(record: SosRecord): InsertOutcome {
        val values = ContentValues().apply {
            put(COL_SEQUENCE, record.sequence)
            put(COL_ARRIVAL_TIME, record.arrivalTime)
            put(COL_RING_UPTIME_MS, record.ringUptimeMs)
            put(COL_BATTERY_PERCENT, record.batteryPercent)
            put(COL_PROTOCOL_VERSION, record.protocolVersion)
            put(COL_USER_STATE, record.userState.name)
            put(COL_RING_ACK_SENT, if (record.ringAckSent) 1 else 0)
            put(COL_SIMULATED, if (record.isSimulated) 1 else 0)
        }
        val id = writableDatabase.insertWithOnConflict(
            TABLE_EVENTS,
            null,
            values,
            SQLiteDatabase.CONFLICT_IGNORE,
        )
        if (id == -1L) {
            // Sequence numbers are UNIQUE: the ring re-sent an event we already stored.
            val existing = findBySequence(record.sequence) ?: return InsertOutcome(record, false)
            return InsertOutcome(existing, false)
        }
        return InsertOutcome(record.copy(id = id), true)
    }

    fun markRingAckSent(id: Long) {
        val values = ContentValues().apply { put(COL_RING_ACK_SENT, 1) }
        writableDatabase.update(TABLE_EVENTS, values, "$COL_ID = ?", arrayOf(id.toString()))
    }

    fun updateUserState(id: Long, state: SosUserState) {
        val values = ContentValues().apply { put(COL_USER_STATE, state.name) }
        writableDatabase.update(TABLE_EVENTS, values, "$COL_ID = ?", arrayOf(id.toString()))
    }

    fun savePreparedMessage(id: Long, message: PreparedMessage) {
        val values = ContentValues().apply {
            put(COL_MESSAGE_TEXT, message.text)
            put(COL_MESSAGE_RECIPIENTS, message.recipients.joinToString("\n"))
            put(COL_MESSAGE_PREPARED_AT, message.preparedAt)
            put(COL_MESSAGE_LOCATION_OLDER, if (message.locationOlder) 1 else 0)
            put(COL_MESSAGE_FIX_TIME, message.fixTime)
        }
        writableDatabase.update(TABLE_EVENTS, values, "$COL_ID = ?", arrayOf(id.toString()))
    }

    fun maxSequence(): Long {
        readableDatabase.rawQuery("SELECT MAX($COL_SEQUENCE) FROM $TABLE_EVENTS", null).use { cursor ->
            return if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else 0L
        }
    }

    fun clearHistory() {
        writableDatabase.delete(TABLE_EVENTS, null, null)
    }

    fun deleteAllData() {
        writableDatabase.delete(TABLE_EVENTS, null, null)
        writableDatabase.delete(TABLE_CONTACTS, null, null)
    }

    // ----------------------------------------------------------------- helpers

    private fun Cursor.toContact(): Contact = Contact(
        id = getLong(getColumnIndexOrThrow(COL_ID)),
        name = getString(getColumnIndexOrThrow(COL_NAME)) ?: "",
        phone = getString(getColumnIndexOrThrow(COL_PHONE)) ?: "",
        relationship = getString(getColumnIndexOrThrow(COL_RELATIONSHIP)),
        receivesSos = getInt(getColumnIndexOrThrow(COL_RECEIVES_SOS)) != 0,
    )

    private fun Cursor.toSosRecord(): SosRecord {
        val preparedText = getString(getColumnIndexOrThrow(COL_MESSAGE_TEXT))
        val prepared = if (preparedText.isNullOrEmpty()) {
            null
        } else {
            val recipientsRaw = getString(getColumnIndexOrThrow(COL_MESSAGE_RECIPIENTS)).orEmpty()
            PreparedMessage(
                text = preparedText,
                recipients = if (recipientsRaw.isEmpty()) emptyList() else recipientsRaw.split("\n"),
                preparedAt = getLong(getColumnIndexOrThrow(COL_MESSAGE_PREPARED_AT)),
                locationOlder = getInt(getColumnIndexOrThrow(COL_MESSAGE_LOCATION_OLDER)) != 0,
                fixTime = if (isNull(getColumnIndexOrThrow(COL_MESSAGE_FIX_TIME))) {
                    null
                } else {
                    getLong(getColumnIndexOrThrow(COL_MESSAGE_FIX_TIME))
                },
            )
        }
        val battery = if (isNull(getColumnIndexOrThrow(COL_BATTERY_PERCENT))) {
            null
        } else {
            getInt(getColumnIndexOrThrow(COL_BATTERY_PERCENT))
        }
        return SosRecord(
            id = getLong(getColumnIndexOrThrow(COL_ID)),
            sequence = getLong(getColumnIndexOrThrow(COL_SEQUENCE)),
            arrivalTime = getLong(getColumnIndexOrThrow(COL_ARRIVAL_TIME)),
            ringUptimeMs = getLong(getColumnIndexOrThrow(COL_RING_UPTIME_MS)),
            batteryPercent = battery,
            protocolVersion = getInt(getColumnIndexOrThrow(COL_PROTOCOL_VERSION)),
            userState = SosUserState.fromRaw(getString(getColumnIndexOrThrow(COL_USER_STATE))),
            ringAckSent = getInt(getColumnIndexOrThrow(COL_RING_ACK_SENT)) != 0,
            isSimulated = getInt(getColumnIndexOrThrow(COL_SIMULATED)) != 0,
            preparedMessage = prepared,
        )
    }

    companion object {
        private const val DATABASE_NAME = "sakhi.db"
        private const val DATABASE_VERSION = 1

        const val TABLE_CONTACTS = "contacts"
        const val TABLE_EVENTS = "sos_events"

        private const val COL_ID = "_id"
        private const val COL_NAME = "name"
        private const val COL_PHONE = "phone"
        private const val COL_RELATIONSHIP = "relationship"
        private const val COL_RECEIVES_SOS = "receives_sos"
        private const val COL_CREATED_AT = "created_at"

        private const val COL_SEQUENCE = "sequence"
        private const val COL_ARRIVAL_TIME = "arrival_time"
        private const val COL_RING_UPTIME_MS = "ring_uptime_ms"
        private const val COL_BATTERY_PERCENT = "battery_percent"
        private const val COL_PROTOCOL_VERSION = "protocol_version"
        private const val COL_USER_STATE = "user_state"
        private const val COL_RING_ACK_SENT = "ring_ack_sent"
        private const val COL_SIMULATED = "simulated"
        private const val COL_MESSAGE_TEXT = "message_text"
        private const val COL_MESSAGE_RECIPIENTS = "message_recipients"
        private const val COL_MESSAGE_PREPARED_AT = "message_prepared_at"
        private const val COL_MESSAGE_LOCATION_OLDER = "message_location_older"
        private const val COL_MESSAGE_FIX_TIME = "message_fix_time"

        private val CONTACT_COLUMNS = arrayOf(
            COL_ID, COL_NAME, COL_PHONE, COL_RELATIONSHIP, COL_RECEIVES_SOS, COL_CREATED_AT,
        )

        private val EVENT_COLUMNS = arrayOf(
            COL_ID, COL_SEQUENCE, COL_ARRIVAL_TIME, COL_RING_UPTIME_MS, COL_BATTERY_PERCENT,
            COL_PROTOCOL_VERSION, COL_USER_STATE, COL_RING_ACK_SENT, COL_SIMULATED, COL_MESSAGE_TEXT,
            COL_MESSAGE_RECIPIENTS, COL_MESSAGE_PREPARED_AT, COL_MESSAGE_LOCATION_OLDER,
            COL_MESSAGE_FIX_TIME,
        )

        private const val SQL_CREATE_CONTACTS = """
            CREATE TABLE $TABLE_CONTACTS (
                $COL_ID INTEGER PRIMARY KEY AUTOINCREMENT,
                $COL_NAME TEXT NOT NULL,
                $COL_PHONE TEXT NOT NULL,
                $COL_RELATIONSHIP TEXT,
                $COL_RECEIVES_SOS INTEGER NOT NULL DEFAULT 0,
                $COL_CREATED_AT INTEGER NOT NULL
            )
        """

        private const val SQL_CREATE_EVENTS = """
            CREATE TABLE $TABLE_EVENTS (
                $COL_ID INTEGER PRIMARY KEY AUTOINCREMENT,
                $COL_SEQUENCE INTEGER NOT NULL,
                $COL_ARRIVAL_TIME INTEGER NOT NULL,
                $COL_RING_UPTIME_MS INTEGER NOT NULL,
                $COL_BATTERY_PERCENT INTEGER,
                $COL_PROTOCOL_VERSION INTEGER NOT NULL,
                $COL_USER_STATE TEXT NOT NULL,
                $COL_RING_ACK_SENT INTEGER NOT NULL DEFAULT 0,
                $COL_SIMULATED INTEGER NOT NULL DEFAULT 0,
                $COL_MESSAGE_TEXT TEXT,
                $COL_MESSAGE_RECIPIENTS TEXT,
                $COL_MESSAGE_PREPARED_AT INTEGER,
                $COL_MESSAGE_LOCATION_OLDER INTEGER,
                $COL_MESSAGE_FIX_TIME INTEGER
            )
        """

        private const val SQL_CREATE_EVENT_SEQUENCE_INDEX =
            "CREATE UNIQUE INDEX index_sos_events_sequence ON $TABLE_EVENTS ($COL_SEQUENCE)"
    }
}
