package app.outage.here

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import android.database.sqlite.SQLiteOpenHelper

/**
 * What the phone fixed for one sensor event when it was recorded (ADR 0063): the cell where the phone was charging and
 * where that came from, and the two clues of an unplug. The sensor package never sees this; it is keyed by the event's
 * sequence number and read by the upload layer. Never a coordinate.
 *
 * [waiting] holds the parts still being worked out ([FIX], [WIFI], [MOTION]). An event is held back from upload until it
 * is settled: nothing waiting, its [holdUntilMs] passed (at most 15 s after the event), or the phone rebooted.
 */
data class Stamp(
    val seq: Long,
    val cell: String?,
    val source: CellSource?,
    val wifi: WifiClue? = null,
    val motion: MotionClue? = null,
    val waiting: Int = 0,
    val holdUntilMs: Long = 0,
    val boot: Int = 0,
    /** The seq of the event that started the charging session this event belongs to (for a late location fix). */
    val session: Long = 0,
) {
    fun settled(nowMs: Long, currentBoot: Int): Boolean = waiting == 0 || nowMs >= holdUntilMs || boot != currentBoot

    companion object {
        const val FIX = 1
        const val WIFI = 2
        const val MOTION = 4
    }
}

/** The side table and a few state rows. [SqliteHereStore] on the phone, [MemoryHereStore] in tests. */
interface HereStore {
    fun put(stamp: Stamp)
    fun get(seqs: Collection<Long>): Map<Long, Stamp>
    /** Stamps that still wait for something, oldest first. */
    fun waiting(): List<Stamp>
    /** Drops stamps of events the server has (cumulative, like the Outbox ack). */
    fun prune(upToSeq: Long)
    fun getState(key: String): String?
    fun putState(key: String, value: String?)
    /** Delete-my-data. */
    fun clearAll()
}

class MemoryHereStore : HereStore {
    private val stamps = java.util.TreeMap<Long, Stamp>()
    private val state = HashMap<String, String>()
    @Synchronized override fun put(stamp: Stamp) { stamps[stamp.seq] = stamp }
    @Synchronized override fun get(seqs: Collection<Long>) = seqs.mapNotNull { s -> stamps[s]?.let { s to it } }.toMap()
    @Synchronized override fun waiting() = stamps.values.filter { it.waiting != 0 }
    @Synchronized override fun prune(upToSeq: Long) { stamps.headMap(upToSeq, true).clear() }
    @Synchronized override fun getState(key: String) = state[key]
    @Synchronized override fun putState(key: String, value: String?) { if (value == null) state.remove(key) else state[key] = value }
    @Synchronized override fun clearAll() { stamps.clear(); state.clear() }
    @Synchronized fun all(): List<Stamp> = stamps.values.toList()
}

/**
 * `outage_here.db`, platform SQLite only (ADR 0012). Separate from the sensor's Outbox so the sensor stays free of
 * anything about place. A corrupt file is deleted and recreated by the default error handler; losing it only means the
 * waiting events go out with the home spot and no clues.
 */
class SqliteHereStore(context: Context) : HereStore {
    private val helper = object : SQLiteOpenHelper(context.applicationContext, DB_NAME, null, 1) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE stamp (seq INTEGER PRIMARY KEY, cell TEXT, source TEXT, wifi TEXT, motion TEXT, " +
                    "waiting INTEGER NOT NULL DEFAULT 0, hold_until_ms INTEGER NOT NULL DEFAULT 0, boot INTEGER NOT NULL DEFAULT 0, " +
                    "session INTEGER NOT NULL DEFAULT 0)",
            )
            db.execSQL("CREATE TABLE state (key TEXT PRIMARY KEY, value TEXT NOT NULL)")
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}
    }

    private val db: SQLiteDatabase get() = helper.writableDatabase

    @Synchronized
    override fun put(stamp: Stamp) {
        val v = ContentValues().apply {
            put("seq", stamp.seq)
            put("cell", stamp.cell)
            put("source", stamp.source?.name)
            put("wifi", stamp.wifi?.name)
            put("motion", stamp.motion?.name)
            put("waiting", stamp.waiting)
            put("hold_until_ms", stamp.holdUntilMs)
            put("boot", stamp.boot)
            put("session", stamp.session)
        }
        db.insertWithOnConflict("stamp", null, v, SQLiteDatabase.CONFLICT_REPLACE)
    }

    @Synchronized
    override fun get(seqs: Collection<Long>): Map<Long, Stamp> {
        if (seqs.isEmpty()) return emptyMap()
        return query("WHERE seq IN (" + seqs.joinToString(",") + ")").associateBy { it.seq }
    }

    @Synchronized
    override fun waiting(): List<Stamp> = query("WHERE waiting != 0 ORDER BY seq")

    private fun query(tail: String): List<Stamp> = try {
        db.rawQuery("SELECT seq, cell, source, wifi, motion, waiting, hold_until_ms, boot, session FROM stamp $tail", null).use { c ->
            val out = ArrayList<Stamp>(c.count)
            while (c.moveToNext()) {
                out += Stamp(
                    seq = c.getLong(0),
                    cell = if (c.isNull(1)) null else c.getString(1),
                    source = if (c.isNull(2)) null else runCatching { CellSource.valueOf(c.getString(2)) }.getOrNull(),
                    wifi = if (c.isNull(3)) null else runCatching { WifiClue.valueOf(c.getString(3)) }.getOrNull(),
                    motion = if (c.isNull(4)) null else runCatching { MotionClue.valueOf(c.getString(4)) }.getOrNull(),
                    waiting = c.getInt(5),
                    holdUntilMs = c.getLong(6),
                    boot = c.getInt(7),
                    session = c.getLong(8),
                )
            }
            out
        }
    } catch (e: SQLiteException) {
        emptyList()
    }

    @Synchronized
    override fun prune(upToSeq: Long) {
        runCatching { db.execSQL("DELETE FROM stamp WHERE seq <= ?", arrayOf<Any>(upToSeq)) }
    }

    @Synchronized
    override fun getState(key: String): String? = try {
        db.rawQuery("SELECT value FROM state WHERE key = ?", arrayOf(key)).use { c -> if (c.moveToFirst()) c.getString(0) else null }
    } catch (e: SQLiteException) {
        null
    }

    @Synchronized
    override fun putState(key: String, value: String?) {
        if (value == null) db.delete("state", "key = ?", arrayOf(key))
        else db.insertWithOnConflict("state", null, ContentValues().apply { put("key", key); put("value", value) }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    @Synchronized
    override fun clearAll() {
        val d = db
        d.beginTransaction()
        try {
            d.delete("stamp", null, null)
            d.delete("state", null, null)
            d.setTransactionSuccessful()
        } finally {
            d.endTransaction()
        }
    }

    companion object {
        const val DB_NAME = "outage_here.db"
    }
}
