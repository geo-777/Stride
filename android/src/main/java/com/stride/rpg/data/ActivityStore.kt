package com.stride.rpg.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.location.Location
import java.time.Instant
import android.os.SystemClock
import com.stride.rpg.tracking.GpsQuality

private fun ContentValues.putNullableDouble(key: String, value: Double?) {
    if (value == null) putNull(key) else put(key, value)
}

private fun ContentValues.putNullableInt(key: String, value: Int?) {
    if (value == null) putNull(key) else put(key, value)
}

data class LocalActivity(
    val id: String,
    val ownerUserId: String,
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
    val lastExcludedReason: String?,
)

/** Bounded motion evidence captured alongside a GPS fix. Sensor data is evidence, never proof. */
data class MotionTelemetry(
    val motion: String = "unknown",
    val stepsDelta: Int? = null,
    val speedMps: Double? = null,
    val accelRms: Double? = null,
    val gyroRms: Double? = null,
)

/** Durable activity state, private route history, and an outbox retained until server acknowledgement. */
class ActivityStore(context: Context) : SQLiteOpenHelper(context, "stride_activity.db", null, DATABASE_VERSION) {
    override fun onConfigure(db: SQLiteDatabase) {
        db.setForeignKeyConstraintsEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE sessions (
            activity_id TEXT PRIMARY KEY NOT NULL,
            owner_user_id TEXT,
            mode TEXT NOT NULL,
            status TEXT NOT NULL,
            local_distance_m REAL NOT NULL DEFAULT 0,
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
            last_excluded_reason TEXT,
            last_excluded_sequence INTEGER,
            updated_at INTEGER NOT NULL
        )""".trimIndent())
        db.execSQL("""CREATE TABLE samples (
            activity_id TEXT NOT NULL,
            sequence INTEGER NOT NULL,
            timestamp TEXT NOT NULL,
            latitude REAL NOT NULL,
            longitude REAL NOT NULL,
            accuracy_m REAL NOT NULL,
            motion TEXT,
            steps_delta INTEGER,
            speed_mps REAL,
            accel_rms REAL,
            gyro_rms REAL,
            PRIMARY KEY(activity_id, sequence),
            FOREIGN KEY(activity_id) REFERENCES sessions(activity_id) ON DELETE CASCADE
        )""".trimIndent())
        db.execSQL("CREATE INDEX samples_pending ON samples(activity_id, sequence)")
        createRoutePointsTable(db)
        db.execSQL("CREATE TABLE app_meta (key TEXT PRIMARY KEY NOT NULL, value TEXT NOT NULL)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE sessions ADD COLUMN owner_user_id TEXT")
            db.execSQL("ALTER TABLE sessions ADD COLUMN last_excluded_reason TEXT")
            db.execSQL("ALTER TABLE sessions ADD COLUMN last_excluded_sequence INTEGER")
            db.execSQL("ALTER TABLE samples ADD COLUMN motion TEXT")
            db.execSQL("ALTER TABLE samples ADD COLUMN steps_delta INTEGER")
            db.execSQL("ALTER TABLE samples ADD COLUMN speed_mps REAL")
            db.execSQL("ALTER TABLE samples ADD COLUMN accel_rms REAL")
            db.execSQL("ALTER TABLE samples ADD COLUMN gyro_rms REAL")
            createRoutePointsTable(db)
            db.execSQL("""INSERT INTO route_points(activity_id, sequence, timestamp, latitude, longitude, accuracy_m)
                SELECT activity_id, sequence, timestamp, latitude, longitude, accuracy_m FROM samples""".trimIndent())
            db.execSQL("CREATE TABLE app_meta (key TEXT PRIMARY KEY NOT NULL, value TEXT NOT NULL)")
        }
    }

    private fun createRoutePointsTable(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE route_points (
            activity_id TEXT NOT NULL,
            sequence INTEGER NOT NULL,
            timestamp TEXT NOT NULL,
            latitude REAL NOT NULL,
            longitude REAL NOT NULL,
            accuracy_m REAL NOT NULL,
            motion TEXT,
            steps_delta INTEGER,
            speed_mps REAL,
            accel_rms REAL,
            gyro_rms REAL,
            excluded_reason TEXT,
            PRIMARY KEY(activity_id, sequence),
            FOREIGN KEY(activity_id) REFERENCES sessions(activity_id) ON DELETE CASCADE
        )""".trimIndent())
        db.execSQL("CREATE INDEX route_points_ordered ON route_points(activity_id, sequence)")
    }

    @Synchronized
    fun setActiveAccount(userId: String) {
        require(userId.isNotBlank())
        writableDatabase.insertWithOnConflict(
            "app_meta",
            null,
            ContentValues().apply { put("key", ACTIVE_ACCOUNT_KEY); put("value", userId) },
            SQLiteDatabase.CONFLICT_REPLACE,
        )
    }

    @Synchronized
    fun clearActiveAccount() {
        writableDatabase.delete("app_meta", "key = ?", arrayOf(ACTIVE_ACCOUNT_KEY))
    }

    @Synchronized
    fun activeAccountId(): String? = readableDatabase.rawQuery(
        "SELECT value FROM app_meta WHERE key = ?",
        arrayOf(ACTIVE_ACCOUNT_KEY),
    ).use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }

    @Synchronized
    fun create(record: ActivityRecord, ownerUserId: String) {
        require(ownerUserId.isNotBlank())
        require(activeAccountId() == ownerUserId) { "activity owner must be the active account" }
        writableDatabase.insertOrThrow("sessions", null, ContentValues().apply {
            put("activity_id", record.id); put("mode", record.mode); put("status", "active")
            put("owner_user_id", ownerUserId)
            put("verified_distance_m", record.verifiedDistanceM); put("next_sequence", record.nextSequence)
            put("started_at_ms", System.currentTimeMillis())
            put("updated_at", System.currentTimeMillis())
        })
        pruneHistory(writableDatabase, ownerUserId)
    }

    @Synchronized
    fun create(record: ActivityRecord) {
        create(record, activeAccountId() ?: error("active account is required to save an activity"))
    }

    @Synchronized
    fun get(activityId: String): LocalActivity? {
        val owner = activeAccountId() ?: return null
        return readableDatabase.rawQuery(
            "$SESSION_QUERY WHERE sessions.activity_id = ? AND sessions.owner_user_id = ?",
            arrayOf(activityId, owner),
        ).use { cursor -> if (!cursor.moveToFirst()) null else cursor.toLocalActivity() }
    }

    @Synchronized
    fun latestUnfinished(): LocalActivity? {
        val owner = activeAccountId() ?: return null
        return readableDatabase.rawQuery(
            "$SESSION_QUERY WHERE owner_user_id = ? AND status IN ('active','paused','pausing','resuming','finishing') ORDER BY updated_at DESC LIMIT 1",
            arrayOf(owner),
        ).use { cursor -> if (!cursor.moveToFirst()) null else cursor.toLocalActivity() }
    }

    @Synchronized
    fun latest(): LocalActivity? {
        val owner = activeAccountId() ?: return null
        return readableDatabase.rawQuery("$SESSION_QUERY WHERE owner_user_id = ? ORDER BY updated_at DESC LIMIT 1", arrayOf(owner))
            .use { cursor -> if (!cursor.moveToFirst()) null else cursor.toLocalActivity() }
    }

    /** Returns real GPS points from local route history for map/history rendering. */
    @Synchronized
    fun routePoints(activityId: String, afterSequence: Int = -1, limit: Int = 2_000): List<ActivitySample> {
        val owner = activeAccountId() ?: return emptyList()
        val boundedLimit = limit.coerceIn(1, MAX_ROUTE_POINTS_PER_ACTIVITY)
        return readableDatabase.rawQuery(
            "SELECT sequence, timestamp, latitude, longitude, accuracy_m, motion, steps_delta, speed_mps, accel_rms, gyro_rms " +
                "FROM route_points JOIN sessions USING(activity_id) WHERE route_points.activity_id = ? AND owner_user_id = ? AND route_points.sequence > ? ORDER BY route_points.sequence ASC LIMIT ?",
            arrayOf(activityId, owner, afterSequence.toString(), boundedLimit.toString()),
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) add(cursor.toActivitySample())
            }
        }
    }

    @Synchronized
    fun setStatus(activityId: String, status: String) {
        val owner = activeAccountId() ?: return
        val values = ContentValues().apply {
            put("status", status)
            if (status in setOf("paused", "pausing", "resuming", "finishing")) {
                putNull("last_latitude"); putNull("last_longitude"); putNull("last_timestamp"); putNull("last_accuracy_m")
            }
            put("updated_at", System.currentTimeMillis())
        }
        writableDatabase.update("sessions", values, "activity_id = ? AND owner_user_id = ?", arrayOf(activityId, owner))
    }

    @Synchronized
    fun setError(activityId: String, error: String?) {
        val owner = activeAccountId() ?: return
        writableDatabase.update(
            "sessions",
            ContentValues().apply { put("last_error", error); put("updated_at", System.currentTimeMillis()) },
            "activity_id = ? AND owner_user_id = ?",
            arrayOf(activityId, owner),
        )
    }

    /** Drops the rejected batch and renumbers later queued fixes from the server cursor. */
    @Synchronized
    fun restartSamples(activityId: String, fromSequence: Int, rejectedThroughSequence: Int, nextSequence: Int) {
        val owner = activeAccountId() ?: return
        val db = writableDatabase
        db.beginTransaction()
        try {
            val laterSamples = db.rawQuery(
                "SELECT samples.sequence, timestamp, latitude, longitude, accuracy_m, motion, steps_delta, speed_mps, accel_rms, gyro_rms FROM samples JOIN sessions USING(activity_id) WHERE samples.activity_id = ? AND owner_user_id = ? AND samples.sequence > ? ORDER BY samples.sequence",
                arrayOf(activityId, owner, rejectedThroughSequence.toString()),
            ).use { cursor -> buildList { while (cursor.moveToNext()) add(cursor.toActivitySample()) } }
            val laterRoute = db.rawQuery(
                "SELECT route_points.sequence, timestamp, latitude, longitude, accuracy_m, motion, steps_delta, speed_mps, accel_rms, gyro_rms FROM route_points JOIN sessions USING(activity_id) WHERE route_points.activity_id = ? AND owner_user_id = ? AND route_points.sequence > ? ORDER BY route_points.sequence",
                arrayOf(activityId, owner, rejectedThroughSequence.toString()),
            ).use { cursor -> buildList { while (cursor.moveToNext()) add(cursor.toActivitySample()) } }
            db.delete("samples", "activity_id = ? AND sequence >= ? AND EXISTS (SELECT 1 FROM sessions WHERE sessions.activity_id = samples.activity_id AND owner_user_id = ?)", arrayOf(activityId, fromSequence.toString(), owner))
            db.delete("route_points", "activity_id = ? AND sequence >= ? AND EXISTS (SELECT 1 FROM sessions WHERE sessions.activity_id = route_points.activity_id AND owner_user_id = ?)", arrayOf(activityId, fromSequence.toString(), owner))
            laterSamples.forEach { sample ->
                val sequence = nextSequence + sample.sequence - rejectedThroughSequence - 1
                db.insertOrThrow("samples", null, sample.values(activityId, sequence))
            }
            laterRoute.forEach { sample ->
                val sequence = nextSequence + sample.sequence - rejectedThroughSequence - 1
                db.insertOrThrow("route_points", null, sample.values(activityId, sequence))
            }
            db.update(
                "sessions",
                ContentValues().apply { put("next_sequence", nextSequence + laterSamples.size); put("updated_at", System.currentTimeMillis()) },
                "activity_id = ? AND owner_user_id = ?",
                arrayOf(activityId, owner),
            )
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /** Persists each acceptable GPS fix and assigns its monotonically increasing server sequence. */
    @Synchronized
    fun recordLocation(activityId: String, location: Location, motion: MotionTelemetry = MotionTelemetry()): Boolean {
        val ageMs = if (location.elapsedRealtimeNanos > 0) {
            (SystemClock.elapsedRealtimeNanos() - location.elapsedRealtimeNanos) / 1_000_000L
        } else System.currentTimeMillis() - location.time
        if (!location.hasAccuracy() || !GpsQuality.usableFix(location.latitude, location.longitude, location.accuracy.toDouble(), ageMs)) return false
        val owner = activeAccountId() ?: return false
        val timestamp = Instant.ofEpochMilli(location.time).toString()
        val db = writableDatabase
        db.beginTransaction()
        try {
            val session = db.rawQuery("SELECT next_sequence, local_distance_m, started_at_ms, last_latitude, last_longitude, last_timestamp, last_accuracy_m, (SELECT COUNT(*) FROM samples WHERE samples.activity_id = sessions.activity_id) FROM sessions WHERE activity_id = ? AND owner_user_id = ? AND status = 'active'", arrayOf(activityId, owner)).use { cursor ->
                if (!cursor.moveToFirst()) return false
                SessionFix(
                    sequence = cursor.getInt(0), distanceM = cursor.getDouble(1), startedAtMs = cursor.getLong(2),
                    latitude = if (cursor.isNull(3)) null else cursor.getDouble(3),
                    longitude = if (cursor.isNull(4)) null else cursor.getDouble(4),
                    timestamp = if (cursor.isNull(5)) null else cursor.getString(5),
                    accuracyM = if (cursor.isNull(6)) null else cursor.getDouble(6),
                    pendingCount = cursor.getInt(7),
                )
            }
            if (session.pendingCount >= MAX_PENDING_SAMPLES) return false
            // the API rejects a whole batch for an impossible fix, so drop it before it is queued
            if (location.accuracy.isNaN() || location.accuracy < 0f || location.accuracy > 100f) return false
            if (location.time < session.startedAtMs - 5_000L || location.time > System.currentTimeMillis() + 5_000L) return false
            val sequence = session.sequence
            val previous = if (session.timestamp != null && session.latitude != null && session.longitude != null && session.accuracyM != null) {
                PreviousFix(session.timestamp, session.latitude, session.longitude, session.accuracyM)
            } else null
            val previousTimeMs = previous?.let { Instant.parse(it.timestamp).toEpochMilli() }
            if (previousTimeMs != null && location.time <= previousTimeMs) return false
            var localDistance = session.distanceM
            if (previous != null && previous.accuracyM <= 50 && location.accuracy <= 50) {
                val meters = GpsQuality.distanceMeters(previous.latitude, previous.longitude, location.latitude, location.longitude)
                val seconds = (location.time - requireNotNull(previousTimeMs)) / 1000.0
                if (seconds > 0) {
                    val measuredSpeed = motion.speedMps ?: location.speed.toDouble().takeIf { location.hasSpeed() && it.isFinite() && it >= 0 && (!location.hasSpeedAccuracy() || location.speedAccuracyMetersPerSecond in 0f..1.5f) }
                    localDistance += GpsQuality.creditedMeters(meters, seconds, location.accuracy.toDouble(), previous.accuracyM, measuredSpeed)
                }
            }
            val reportedSpeed = motion.speedMps ?: if (location.hasSpeed() && location.speed.isFinite() && location.speed >= 0f && (!location.hasSpeedAccuracy() || location.speedAccuracyMetersPerSecond in 0f..1.5f)) location.speed.toDouble() else null
            val speed = reportedSpeed?.takeIf { it.isFinite() && it in 0.0..MAX_TELEMETRY_VALUE }
            val steps = motion.stepsDelta?.takeIf { it in 0..MAX_STEPS_PER_FIX }
            val motionKind = motion.motion.takeIf { it in MOTION_KINDS } ?: "unknown"
            val accelRms = motion.accelRms?.takeIf { it.isFinite() && it in 0.0..MAX_TELEMETRY_VALUE }
            val gyroRms = motion.gyroRms?.takeIf { it.isFinite() && it in 0.0..MAX_TELEMETRY_VALUE }
            db.insertOrThrow("samples", null, ContentValues().apply {
                put("activity_id", activityId); put("sequence", sequence); put("timestamp", timestamp)
                put("latitude", location.latitude); put("longitude", location.longitude); put("accuracy_m", location.accuracy.toDouble())
                put("motion", motionKind); putNullableInt("steps_delta", steps); putNullableDouble("speed_mps", speed)
                putNullableDouble("accel_rms", accelRms); putNullableDouble("gyro_rms", gyroRms)
            })
            db.insertOrThrow("route_points", null, ContentValues().apply {
                put("activity_id", activityId); put("sequence", sequence); put("timestamp", timestamp)
                put("latitude", location.latitude); put("longitude", location.longitude); put("accuracy_m", location.accuracy.toDouble())
                put("motion", motionKind); putNullableInt("steps_delta", steps); putNullableDouble("speed_mps", speed)
                putNullableDouble("accel_rms", accelRms); putNullableDouble("gyro_rms", gyroRms)
            })
            db.update("sessions", ContentValues().apply {
                put("next_sequence", sequence + 1); put("local_distance_m", localDistance)
                put("last_latitude", location.latitude); put("last_longitude", location.longitude)
                put("last_timestamp", timestamp); put("last_accuracy_m", location.accuracy.toDouble()); put("updated_at", System.currentTimeMillis())
            }, "activity_id = ?", arrayOf(activityId))
            db.delete(
                "route_points",
                "activity_id = ? AND sequence NOT IN (SELECT sequence FROM route_points WHERE activity_id = ? ORDER BY sequence DESC LIMIT ?)",
                arrayOf(activityId, activityId, MAX_ROUTE_POINTS_PER_ACTIVITY.toString()),
            )
            db.setTransactionSuccessful()
            return true
        } finally {
            db.endTransaction()
        }
    }

    @Synchronized
    fun pending(activityId: String, limit: Int = 100): List<ActivitySample> {
        val owner = activeAccountId() ?: return emptyList()
        return readableDatabase.rawQuery(
            "SELECT sequence, timestamp, latitude, longitude, accuracy_m, motion, steps_delta, speed_mps, accel_rms, gyro_rms " +
                "FROM samples JOIN sessions USING(activity_id) WHERE samples.activity_id = ? AND owner_user_id = ? ORDER BY samples.sequence ASC LIMIT ?",
            arrayOf(activityId, owner, limit.coerceIn(1, MAX_PENDING_SAMPLES).toString()),
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) add(cursor.toActivitySample())
            }
        }
    }

    @Synchronized
    fun pendingLimitReached(activityId: String): Boolean {
        val owner = activeAccountId() ?: return false
        return readableDatabase.rawQuery(
            "SELECT COUNT(*) FROM samples JOIN sessions USING(activity_id) WHERE samples.activity_id = ? AND owner_user_id = ?",
            arrayOf(activityId, owner),
        ).use { cursor -> cursor.moveToFirst() && cursor.getInt(0) >= MAX_PENDING_SAMPLES }
    }

    /** `nextSequence` is the server's first sequence not yet accepted. */
    @Synchronized
    fun acknowledge(
        activityId: String,
        nextSequence: Int,
        verifiedDistanceM: Int,
        excludedSamples: List<ActivityExclusion> = emptyList(),
    ) {
        val owner = activeAccountId() ?: return
        val db = writableDatabase
        db.beginTransaction()
        try {
            excludedSamples.forEach { exclusion ->
                db.update(
                    "route_points",
                    ContentValues().apply { put("excluded_reason", exclusion.reason) },
                    "activity_id = ? AND sequence = ? AND EXISTS (SELECT 1 FROM sessions WHERE sessions.activity_id = route_points.activity_id AND owner_user_id = ?)",
                    arrayOf(activityId, exclusion.sequence.toString(), owner),
                )
            }
            val latestExclusion = excludedSamples.maxByOrNull { it.sequence }
            db.delete("samples", "activity_id = ? AND sequence < ? AND EXISTS (SELECT 1 FROM sessions WHERE sessions.activity_id = samples.activity_id AND owner_user_id = ?)", arrayOf(activityId, nextSequence.toString(), owner))
            db.update("sessions", ContentValues().apply {
                put("verified_distance_m", verifiedDistanceM); putNull("last_error"); put("updated_at", System.currentTimeMillis())
                latestExclusion?.let {
                    put("last_excluded_reason", it.reason)
                    put("last_excluded_sequence", it.sequence)
                }
            }, "activity_id = ? AND owner_user_id = ?", arrayOf(activityId, owner))
            db.execSQL(
                "UPDATE sessions SET next_sequence = MAX(next_sequence, ?) WHERE activity_id = ? AND owner_user_id = ?",
                arrayOf(nextSequence, activityId, owner),
            )
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    @Synchronized
    fun reconcile(activityId: String, serverNextSequence: Int, verifiedDistanceM: Int) =
        acknowledge(activityId, serverNextSequence, verifiedDistanceM)

    @Synchronized
    fun finish(activityId: String, finish: ActivityFinish) {
        val owner = activeAccountId() ?: return
        val db = writableDatabase
        db.update("sessions", ContentValues().apply {
            put("status", "finished"); put("verified_distance_m", finish.activity.verifiedDistanceM)
            put("xp_awarded", finish.xpAwarded); put("user_xp", finish.user.xp); put("user_level", finish.user.level)
            putNull("last_error"); put("updated_at", System.currentTimeMillis())
        }, "activity_id = ? AND owner_user_id = ?", arrayOf(activityId, owner))
        pruneHistory(db, owner)
    }

    private fun pruneHistory(db: SQLiteDatabase, ownerUserId: String) {
        val cutoff = System.currentTimeMillis() - ROUTE_RETENTION_MS
        db.delete("sessions", "owner_user_id = ? AND status = 'finished' AND updated_at < ?", arrayOf(ownerUserId, cutoff.toString()))
        db.delete(
            "sessions",
            "owner_user_id = ? AND status = 'finished' AND activity_id NOT IN (SELECT activity_id FROM sessions WHERE owner_user_id = ? AND status = 'finished' ORDER BY updated_at DESC LIMIT ?)",
            arrayOf(ownerUserId, ownerUserId, MAX_FINISHED_SESSIONS.toString()),
        )
    }

    private fun android.database.Cursor.toLocalActivity(): LocalActivity {
        val userXpIndex = getColumnIndex("user_xp")
        val userLevelIndex = getColumnIndex("user_level")
        val userXp = if (isNull(userXpIndex)) null else getInt(userXpIndex)
        val userLevel = if (isNull(userLevelIndex)) null else getInt(userLevelIndex)
        return LocalActivity(
            id = getString(getColumnIndexOrThrow("activity_id")), mode = getString(getColumnIndexOrThrow("mode")),
            ownerUserId = getString(getColumnIndexOrThrow("owner_user_id")),
            status = getString(getColumnIndexOrThrow("status")), localDistanceM = getInt(getColumnIndexOrThrow("local_distance_m")),
            verifiedDistanceM = getInt(getColumnIndexOrThrow("verified_distance_m")),
            lastLatitude = if (isNull(getColumnIndexOrThrow("last_latitude"))) null else getDouble(getColumnIndexOrThrow("last_latitude")),
            lastLongitude = if (isNull(getColumnIndexOrThrow("last_longitude"))) null else getDouble(getColumnIndexOrThrow("last_longitude")),
            pendingSamples = getInt(getColumnIndexOrThrow("pending_count")), nextSequence = getInt(getColumnIndexOrThrow("next_sequence")),
            lastError = getString(getColumnIndexOrThrow("last_error")), xpAwarded = getInt(getColumnIndexOrThrow("xp_awarded")),
            userXp = userXp, userLevel = userLevel,
            lastExcludedReason = getString(getColumnIndexOrThrow("last_excluded_reason")),
        )
    }

    private fun android.database.Cursor.toActivitySample() = ActivitySample(
        sequence = getInt(0),
        timestamp = getString(1),
        latitude = getDouble(2),
        longitude = getDouble(3),
        accuracyM = getDouble(4),
        motion = getString(5),
        stepsDelta = if (isNull(6)) null else getInt(6),
        speedMps = if (isNull(7)) null else getDouble(7),
        accelRms = if (isNull(8)) null else getDouble(8),
        gyroRms = if (isNull(9)) null else getDouble(9),
    )

    private fun ActivitySample.values(activityId: String, sequence: Int) = ContentValues().apply {
        put("activity_id", activityId); put("sequence", sequence); put("timestamp", timestamp)
        put("latitude", latitude); put("longitude", longitude); put("accuracy_m", accuracyM)
        put("motion", motion); putNullableInt("steps_delta", stepsDelta); putNullableDouble("speed_mps", speedMps)
        putNullableDouble("accel_rms", accelRms); putNullableDouble("gyro_rms", gyroRms)
    }

    private data class PreviousFix(val timestamp: String, val latitude: Double, val longitude: Double, val accuracyM: Double)
    private data class SessionFix(
        val sequence: Int,
        val distanceM: Double,
        val startedAtMs: Long,
        val latitude: Double?,
        val longitude: Double?,
        val timestamp: String?,
        val accuracyM: Double?,
        val pendingCount: Int,
    )

    private companion object {
        const val SESSION_QUERY = """SELECT sessions.activity_id, sessions.owner_user_id, mode, status, local_distance_m, verified_distance_m,
            last_latitude, last_longitude,
            (SELECT COUNT(*) FROM samples WHERE samples.activity_id = sessions.activity_id) AS pending_count,
            next_sequence, last_error, xp_awarded, user_xp, user_level, last_excluded_reason FROM sessions"""
        const val DATABASE_VERSION = 2
        const val ACTIVE_ACCOUNT_KEY = "active_account_id"
        const val MAX_ROUTE_POINTS_PER_ACTIVITY = 20_000
        const val MAX_PENDING_SAMPLES = 20_000
        const val MAX_FINISHED_SESSIONS = 50
        const val MAX_STEPS_PER_FIX = 1_000
        const val MAX_TELEMETRY_VALUE = 100.0
        val MOTION_KINDS = setOf("walking", "running", "cycling", "vehicle", "unknown")
        const val ROUTE_RETENTION_MS = 90L * 24 * 60 * 60 * 1000

    }
}
