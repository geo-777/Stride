package com.stride.rpg.data

import android.content.Context
import android.content.ContextWrapper
import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteDatabase
import android.location.Location
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.stride.rpg.model.UserProfile
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

/** Exercises real Android SQLite; generated coordinates never enter location services or the API. */
@RunWith(AndroidJUnit4::class)
class ActivityStoreDeviceTest {
    private lateinit var context: IsolatedDatabaseContext
    private lateinit var store: ActivityStore
    private var baseTime = 0L

    @Before fun setup() {
        context = IsolatedDatabaseContext(InstrumentationRegistry.getInstrumentation().targetContext)
        store = ActivityStore(context)
        store.setActiveAccount("owner-a")
        store.create(record("trail-a"), "owner-a")
        baseTime = System.currentTimeMillis() - 3_000L
    }

    @After fun cleanup() {
        store.close()
        context.deleteDatabase("stride_activity.db")
    }

    @Test fun fractionalDistanceSurvivesDatabaseReopen() {
        for (index in 0..6) assertTrue(store.recordLocation("trail-a", fix(index, index * 0.7)))
        // Six 0.7 m segments must total four whole display meters, not six truncated zeros.
        assertEquals(4, store.get("trail-a")!!.localDistanceM)
        store.close()
        store = ActivityStore(context)
        assertEquals(4, store.get("trail-a")!!.localDistanceM)
        assertEquals((0..6).toList(), store.pending("trail-a").map { it.sequence })
    }

    @Test fun accountSwitchCannotReadMutateOrUploadAnotherTrail() {
        assertTrue(store.recordLocation("trail-a", fix(0)))
        store.setActiveAccount("owner-b")
        assertNull(store.get("trail-a"))
        assertNull(store.latestUnfinished())
        assertTrue(store.pending("trail-a").isEmpty())
        assertTrue(store.routePoints("trail-a").isEmpty())
        assertFalse(store.recordLocation("trail-a", fix(1)))
        store.acknowledge("trail-a", 100, 999)
        store.setStatus("trail-a", "finished")
        store.setActiveAccount("owner-a")
        assertEquals("active", store.get("trail-a")!!.status)
        assertEquals(0, store.get("trail-a")!!.verifiedDistanceM)
        assertEquals(1, store.pending("trail-a").size)
        store.clearActiveAccount()
        assertNull(store.latest())
    }

    @Test fun pauseRejectsLateCallbackAndResumeDoesNotBridgeGap() {
        assertTrue(store.recordLocation("trail-a", fix(0, 0.0)))
        assertTrue(store.recordLocation("trail-a", fix(1, 1.6)))
        store.setStatus("trail-a", "pausing")
        assertFalse(store.recordLocation("trail-a", fix(2, 3.0)))
        store.setStatus("trail-a", "paused")
        store.close()
        store = ActivityStore(context)
        assertEquals("paused", store.latestUnfinished()!!.status)
        assertFalse(store.recordLocation("trail-a", fix(3, 4.5)))
        store.setStatus("trail-a", "resuming")
        assertFalse(store.recordLocation("trail-a", fix(4, 6.0)))
        store.setStatus("trail-a", "active")
        assertTrue(store.recordLocation("trail-a", fix(5, 100.0)))
        assertEquals(1, store.get("trail-a")!!.localDistanceM)
        assertTrue(store.recordLocation("trail-a", fix(6, 101.6)))
        assertEquals(3, store.get("trail-a")!!.localDistanceM)
    }

    @Test fun committedUploadReconciliationIsIdempotentAndKeepsRoute() {
        for (index in 0..3) assertTrue(store.recordLocation("trail-a", fix(index)))
        store.close()
        store = ActivityStore(context)
        assertEquals(4, store.pending("trail-a").size)
        store.reconcile("trail-a", 2, 12)
        store.reconcile("trail-a", 2, 12)
        assertEquals(listOf(2, 3), store.pending("trail-a").map { it.sequence })
        assertEquals(4, store.routePoints("trail-a").size)
        assertEquals(12, store.get("trail-a")!!.verifiedDistanceM)
        assertEquals(4, store.get("trail-a")!!.nextSequence)
    }

    @Test fun rejectedBatchRecoveryRenumbersFutureSamplesWithoutCollisions() {
        for (index in 0..5) assertTrue(store.recordLocation("trail-a", fix(index)))
        store.acknowledge("trail-a", 1, 0)
        store.restartSamples("trail-a", 1, 3, 1)
        assertEquals(listOf(1, 2), store.pending("trail-a").map { it.sequence })
        assertEquals(listOf(0, 1, 2), store.routePoints("trail-a").map { it.sequence })
        assertEquals(3, store.get("trail-a")!!.nextSequence)
        assertTrue(store.recordLocation("trail-a", fix(6)))
        assertEquals(listOf(1, 2, 3), store.pending("trail-a").map { it.sequence })
    }

    @Test fun staleAndOutOfOrderFixesCannotConsumeSequenceOrInflateDistance() {
        assertTrue(store.recordLocation("trail-a", fix(1)))
        assertFalse(store.recordLocation("trail-a", fix(0)))
        val stale = fix(2).apply { elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos() - 60_000_000_000L }
        assertFalse(store.recordLocation("trail-a", stale))
        assertFalse(store.recordLocation("trail-a", fix(2).apply { accuracy = 90f }))
        assertTrue(store.recordLocation("trail-a", fix(2).apply { speed = 0f }))
        assertEquals(2, store.get("trail-a")!!.nextSequence)
        assertEquals(0, store.get("trail-a")!!.localDistanceM)
    }

    @Test fun missingSensorsStayUnknownRatherThanFabricatingSpeedOrSteps() {
        assertTrue(store.recordLocation("trail-a", fix(0).apply { removeSpeed() }))
        assertTrue(store.recordLocation("trail-a", fix(1).apply { removeSpeed() }))
        val sample = store.pending("trail-a").last()
        assertNull(sample.speedMps)
        assertNull(sample.stepsDelta)
        assertEquals("unknown", sample.motion)
    }

    @Test fun finishedTrailIsNotResumedAndRejectsLateLocation() {
        assertTrue(store.recordLocation("trail-a", fix(0)))
        store.acknowledge("trail-a", 1, 5)
        store.finish("trail-a", ActivityFinish(record("trail-a").copy(status = "finished", verifiedDistanceM = 5), 2,
            UserProfile("owner-a", "test", 2, 0)))
        assertNull(store.latestUnfinished())
        assertFalse(store.recordLocation("trail-a", fix(1)))
        assertEquals(1, store.routePoints("trail-a").size)
        assertEquals(2, store.get("trail-a")!!.xpAwarded)
    }

    private fun record(id: String) = ActivityRecord(id, "walking", "active", 0, 0, 0, 0)

    private fun fix(index: Int, meters: Double = index * 1.5) = Location("stride-test").apply {
        latitude = 0.0
        longitude = Math.toDegrees(meters / 6_371_000.0)
        accuracy = 5f
        speed = 2.8f
        time = baseTime + index * 250L
        elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
    }

    private class IsolatedDatabaseContext(base: Context) : ContextWrapper(base) {
        private val isolatedName = "stride-test-${UUID.randomUUID()}.db"
        override fun getDatabasePath(name: String): File = baseContext.getDatabasePath(isolatedName)
        override fun deleteDatabase(name: String): Boolean = baseContext.deleteDatabase(isolatedName)
        override fun openOrCreateDatabase(name: String, mode: Int, factory: SQLiteDatabase.CursorFactory?): SQLiteDatabase =
            baseContext.openOrCreateDatabase(isolatedName, mode, factory)
        override fun openOrCreateDatabase(name: String, mode: Int, factory: SQLiteDatabase.CursorFactory?, errorHandler: DatabaseErrorHandler?): SQLiteDatabase =
            baseContext.openOrCreateDatabase(isolatedName, mode, factory, errorHandler)
    }
}
