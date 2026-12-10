package com.stride.rpg.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.location.Location
import java.time.Instant
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

data class LocalActivity(
    val id: String,
    val mode: String,
    val status: String,
    val localDistanceM: Int,
    val verifiedDistanceM: Int,
    val lastLatitude: Double?,
    val lastLongitude: Double?,
    val pendingSamples: Int,
    val nextSequence: Int,
    val lastError: String?,
    val xpAwarded: Int,
    val userXp: Int?,
    val userLevel: Int?,
)

/** Durable activity state and telemetry outbox. Sample rows remain until server acknowledgement. */
class ActivityStore(context: Context) : SQLiteOpenHelper(context, "stride_activity.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE sessions (
            activity_id TEXT PRIMARY KEY NOT NULL,
            mode TEXT NOT NULL,
            status TEXT NOT NULL,
            local_distance_m INTEGER NOT NULL DEFAULT 0,
            verified_distance_m INTEGER NOT NULL DEFAULT 0,
            last_latitude REAL,
            last_longitude REAL,
            next_sequence INTEGER NOT NULL DEFAULT 0,
            started_at_ms INTEGER NOT NULL,
            last_timestamp TEXT,
            last_error TEXT,
            xp_awarded INTEGER NOT NULL DEFAULT 0,
            user_xp INTEGER,
            user_level INTEGER,
            last_accuracy_m REAL,
            updated_at INTEGER NOT NULL
        )""".trimIndent())
        db.execSQL("""CREATE TABLE samples (
            activity_id TEXT NOT NULL,
            sequence INTEGER NOT NULL,
            timestamp TEXT NOT NULL,
            latitude REAL NOT NULL,
            longitude REAL NOT NULL,
            accuracy_m REAL NOT NULL,
            PRIMARY KEY(activity_id, sequence),
            FOREIGN KEY(activity_id) REFERENCES sessions(activity_id) ON DELETE CASCADE
        )""".trimIndent())
        db.execSQL("CREATE INDEX samples_pending ON samples(activity_id, sequence)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    @Synchronized
    fun create(record: ActivityRecord) {
        writableDatabase.insertOrThrow("sessions", null, ContentValues().apply {
            put("activity_id", record.id); put("mode", record.mode); put("status", "active")
            put("verified_distance_m", record.verifiedDistanceM); put("next_sequence", record.nextSequence)
            put("started_at_ms", System.currentTimeMillis())
            put("updated_at", System.currentTimeMillis())
        })
    }

    @Synchronized
    fun get(activityId: String): LocalActivity? = readableDatabase.rawQuery("$SESSION_QUERY WHERE sessions.activity_id = ?", arrayOf(activityId)).use { cursor ->
        if (!cursor.moveToFirst()) null else cursor.toLocalActivity()
    }

    @Synchronized
    fun latestUnfinished(): LocalActivity? = readableDatabase.rawQuery(
        "$SESSION_QUERY WHERE status IN ('active','paused','pausing','resuming','finishing') ORDER BY updated_at DESC LIMIT 1",
        emptyArray(),
    ).use { cursor -> if (!cursor.moveToFirst()) null else cursor.toLocalActivity() }

    @Synchronized
    fun latest(): LocalActivity? = readableDatabase.rawQuery("$SESSION_QUERY ORDER BY updated_at DESC LIMIT 1", emptyArray())
        .use { cursor -> if (!cursor.moveToFirst()) null else cursor.toLocalActivity() }

    @Synchronized
    fun setStatus(activityId: String, status: String) {
        val values = ContentValues().apply {
            put("status", status)
            if (status == "paused") {
                putNull("last_latitude"); putNull("last_longitude"); putNull("last_timestamp"); putNull("last_accuracy_m")
            }
            put("updated_at", System.currentTimeMillis())
        }
        writableDatabase.update("sessions", values, "activity_id = ?", arrayOf(activityId))
    }

    @Synchronized
    fun setError(activityId: String, error: String?) {
        writableDatabase.update("sessions", ContentValues().apply { put("last_error", error); put("updated_at", System.currentTimeMillis()) }, "activity_id = ?", arrayOf(activityId))
    }

    /** Persists each acceptable GPS fix and assigns its monotonically increasing server sequence. */
    @Synchronized
    fun recordLocation(activityId: String, location: Location): Boolean {
        if (!location.hasAccuracy() || location.accuracy !in 0f..100f || !location.latitude.isFinite() || !location.longitude.isFinite()) return false
        val timestamp = Instant.ofEpochMilli(location.time).toString()
        val db = writableDatabase
        db.beginTransaction()
        try {
            val session = db.rawQuery("SELECT next_sequence, local_distance_m, started_at_ms, last_latitude, last_longitude, last_timestamp, last_accuracy_m FROM sessions WHERE activity_id = ?", arrayOf(activityId)).use { cursor ->
                if (!cursor.moveToFirst()) return false
                SessionFix(
                    sequence = cursor.getInt(0), distanceM = cursor.getInt(1), startedAtMs = cursor.getLong(2),
                    latitude = if (cursor.isNull(3)) null else cursor.getDouble(3),
                    longitude = if (cursor.isNull(4)) null else cursor.getDouble(4),
                    timestamp = if (cursor.isNull(5)) null else cursor.getString(5),
                    accuracyM = if (cursor.isNull(6)) null else cursor.getDouble(6),
                )
            }
            if (location.time < session.startedAtMs - 5_000L || location.time > System.currentTimeMillis() + 5_000L) return false
            val sequence = session.sequence
            val previous = if (session.timestamp != null && session.latitude != null && session.longitude != null && session.accuracyM != null) {
                PreviousFix(session.timestamp, session.latitude, session.longitude, session.accuracyM)
            } else null
            val previousTimeMs = previous?.let { Instant.parse(it.timestamp).toEpochMilli() }
            if (previousTimeMs != null && location.time <= previousTimeMs) return false
            var localDistance = session.distanceM
            if (previous != null && previous.accuracyM <= 50 && location.accuracy <= 50) {
                val meters = haversine(previous.latitude, previous.longitude, location.latitude, location.longitude)
                val seconds = (location.time - requireNotNull(previousTimeMs)) / 1000.0
                if (seconds > 0 && meters / seconds <= 12.0) localDistance += meters.toInt()
            }
            db.insertOrThrow("samples", null, ContentValues().apply {
                put("activity_id", activityId); put("sequence", sequence); put("timestamp", timestamp)
                put("latitude", location.latitude); put("longitude", location.longitude); put("accuracy_m", location.accuracy.toDouble())
            })
            db.update("sessions", ContentValues().apply {
                put("next_sequence", sequence + 1); put("local_distance_m", localDistance)
                put("last_latitude", location.latitude); put("last_longitude", location.longitude)
                put("last_timestamp", timestamp); put("last_accuracy_m", location.accuracy.toDouble()); put("updated_at", System.currentTimeMillis())
            }, "activity_id = ?", arrayOf(activityId))
            db.setTransactionSuccessful()
            return true
        } finally {
            db.endTransaction()
        }
    }

    @Synchronized
    fun pending(activityId: String, limit: Int = 100): List<ActivitySample> = readableDatabase.rawQuery(
        "SELECT sequence, timestamp, latitude, longitude, accuracy_m FROM samples WHERE activity_id = ? ORDER BY sequence ASC LIMIT ?",
        arrayOf(activityId, limit.toString()),
    ).use { cursor ->
        buildList {
            while (cursor.moveToNext()) add(ActivitySample(cursor.getInt(0), cursor.getString(1), cursor.getDouble(2), cursor.getDouble(3), cursor.getDouble(4)))
        }
    }

    /** `nextSequence` is the server's first sequence not yet accepted. */
    @Synchronized
    fun acknowledge(activityId: String, nextSequence: Int, verifiedDistanceM: Int) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("samples", "activity_id = ? AND sequence < ?", arrayOf(activityId, nextSequence.toString()))
            db.update("sessions", ContentValues().apply {
                put("next_sequence", nextSequence); put("verified_distance_m", verifiedDistanceM); put("last_error", null); put("updated_at", System.currentTimeMillis())
            }, "activity_id = ?", arrayOf(activityId))
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    @Synchronized
    fun reconcile(activityId: String, serverNextSequence: Int, verifiedDistanceM: Int) = acknowledge(activityId, serverNextSequence, verifiedDistanceM)

    @Synchronized
    fun finish(activityId: String, finish: ActivityFinish) {
        writableDatabase.update("sessions", ContentValues().apply {
            put("status", "finished"); put("verified_distance_m", finish.activity.verifiedDistanceM)
            put("xp_awarded", finish.xpAwarded); put("user_xp", finish.user.xp); put("user_level", finish.user.level)
            put("last_error", null); put("updated_at", System.currentTimeMillis())
        }, "activity_id = ?", arrayOf(activityId))
    }

    private fun android.database.Cursor.toLocalActivity(): LocalActivity {
        val userXpIndex = getColumnIndex("user_xp")
        val userLevelIndex = getColumnIndex("user_level")
        val userXp = if (isNull(userXpIndex)) null else getInt(userXpIndex)
        val userLevel = if (isNull(userLevelIndex)) null else getInt(userLevelIndex)
        return LocalActivity(
            id = getString(getColumnIndexOrThrow("activity_id")), mode = getString(getColumnIndexOrThrow("mode")),
            status = getString(getColumnIndexOrThrow("status")), localDistanceM = getInt(getColumnIndexOrThrow("local_distance_m")),
            verifiedDistanceM = getInt(getColumnIndexOrThrow("verified_distance_m")),
            lastLatitude = if (isNull(getColumnIndexOrThrow("last_latitude"))) null else getDouble(getColumnIndexOrThrow("last_latitude")),
            lastLongitude = if (isNull(getColumnIndexOrThrow("last_longitude"))) null else getDouble(getColumnIndexOrThrow("last_longitude")),
            pendingSamples = getInt(getColumnIndexOrThrow("pending_count")), nextSequence = getInt(getColumnIndexOrThrow("next_sequence")),
            lastError = getString(getColumnIndexOrThrow("last_error")), xpAwarded = getInt(getColumnIndexOrThrow("xp_awarded")),
            userXp = userXp, userLevel = userLevel,
        )
    }

    private data class PreviousFix(val timestamp: String, val latitude: Double, val longitude: Double, val accuracyM: Double)
    private data class SessionFix(
        val sequence: Int,
        val distanceM: Int,
        val startedAtMs: Long,
        val latitude: Double?,
        val longitude: Double?,
        val timestamp: String?,
        val accuracyM: Double?,
    )

    private companion object {
        const val SESSION_QUERY = """SELECT sessions.activity_id, mode, status, local_distance_m, verified_distance_m,
            last_latitude, last_longitude,
            (SELECT COUNT(*) FROM samples WHERE samples.activity_id = sessions.activity_id) AS pending_count,
            next_sequence, last_error, xp_awarded, user_xp, user_level FROM sessions"""

        fun haversine(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
            val r = 6_371_000.0
            val dLat = Math.toRadians(lat2 - lat1)
            val dLon = Math.toRadians(lon2 - lon1)
            val a = sin(dLat / 2) * sin(dLat / 2) + cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2) * sin(dLon / 2)
            return 2 * r * atan2(sqrt(a), sqrt(1 - a))
        }
    }
}
