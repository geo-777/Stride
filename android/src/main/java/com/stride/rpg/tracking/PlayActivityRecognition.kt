package com.stride.rpg.tracking

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import com.google.android.gms.location.ActivityRecognition
import com.google.android.gms.location.ActivityTransition
import com.google.android.gms.location.ActivityTransitionRequest
import com.google.android.gms.location.ActivityTransitionResult
import com.google.android.gms.location.DetectedActivity

/** Optional evidence. No Play services or denied permission must never prevent GPS recording. */
internal class PlayActivityRecognition(private val context: Context) {
    private var pendingIntent: PendingIntent? = null
    private var requestCode = 4318

    @Suppress("MissingPermission")
    fun start() {
        if (pendingIntent != null) return
        val intent = PendingIntent.getBroadcast(context, requestCode++,
            Intent(context, ActivityTransitionReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
        pendingIntent = intent
        ActivityTransitionReceiver.enable()
        val transitions = listOf(DetectedActivity.WALKING, DetectedActivity.RUNNING, DetectedActivity.ON_BICYCLE,
            DetectedActivity.IN_VEHICLE, DetectedActivity.STILL).flatMap { activity ->
            listOf(ActivityTransition.ACTIVITY_TRANSITION_ENTER, ActivityTransition.ACTIVITY_TRANSITION_EXIT).map { transition ->
                ActivityTransition.Builder().setActivityType(activity).setActivityTransition(transition).build()
            }
        }
        runCatching {
            ActivityRecognition.getClient(context).requestActivityTransitionUpdates(ActivityTransitionRequest(transitions), intent)
                .addOnSuccessListener {
                    if (pendingIntent !== intent) {
                        ActivityRecognition.getClient(context).removeActivityTransitionUpdates(intent)
                    }
                }
                .addOnFailureListener { if (pendingIntent === intent) ActivityTransitionReceiver.clear() }
        }.onFailure { ActivityTransitionReceiver.clear() }
    }

    @Suppress("MissingPermission")
    fun stop() {
        pendingIntent?.let { intent ->
            runCatching { ActivityRecognition.getClient(context).removeActivityTransitionUpdates(intent) }
        }
        pendingIntent = null
        ActivityTransitionReceiver.clear()
    }
}

class ActivityTransitionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (!enabled) return
        val result = ActivityTransitionResult.extractResult(intent) ?: return
        result.transitionEvents.forEach { event ->
            if (event.elapsedRealTimeNanos < changedAtNs ||
                event.elapsedRealTimeNanos > SystemClock.elapsedRealtimeNanos()) return@forEach
            changedAtNs = event.elapsedRealTimeNanos
            if (event.transitionType == ActivityTransition.ACTIVITY_TRANSITION_ENTER) {
                currentActivity = event.activityType
            } else if (event.activityType == currentActivity) {
                currentActivity = DetectedActivity.UNKNOWN
            }
        }
    }

    companion object {
        private var enabled = false
        private var currentActivity = DetectedActivity.UNKNOWN
        private var changedAtNs = 0L
        fun clear() { enabled = false; currentActivity = DetectedActivity.UNKNOWN; changedAtNs = SystemClock.elapsedRealtimeNanos() }
        fun enable() { clear(); enabled = true }
        fun motion(capturedAt: Long, now: Long): String? {
            if (!enabled || !MotionEvidence.usableFixTime(capturedAt, now) ||
                capturedAt - changedAtNs !in 0..MAX_TRANSITION_AGE_NS) {
                return null
            }
            return when (currentActivity) {
                DetectedActivity.WALKING -> "walking"
                DetectedActivity.RUNNING -> "running"
                DetectedActivity.ON_BICYCLE -> "cycling"
                DetectedActivity.IN_VEHICLE -> "vehicle"
                else -> null
            }
        }

        private const val MAX_TRANSITION_AGE_NS = 120_000_000_000L
    }
}
