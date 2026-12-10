package com.stride.rpg.tracking

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.util.Base64
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.Priority
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import com.stride.rpg.BuildConfig
import com.stride.rpg.MainActivity
import com.stride.rpg.R
import com.stride.rpg.data.ActivityStore
import com.stride.rpg.data.ApiException
import com.stride.rpg.data.HttpStrideRepository
import com.stride.rpg.data.SecureTokenStore
import org.json.JSONObject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Foreground GPS recorder. Samples are stored before upload and retained until the API acknowledges them. */
class ActivityTrackingService : Service() {
    private lateinit var store: ActivityStore
    private lateinit var repository: HttpStrideRepository
    private lateinit var tokenStore: SecureTokenStore
    private lateinit var locationManager: LocationManager
    private lateinit var motionSignals: MotionSignalCollector
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var loopJob: Job? = null
    private var locationListener: LocationListener? = null
    private var activityId: String? = null
    private val recordingMutex = Mutex()
    private var fusedCallback: LocationCallback? = null
    private var playRecognition: PlayActivityRecognition? = null

    override fun onCreate() {
        super.onCreate()
        store = ActivityStore(applicationContext)
        tokenStore = SecureTokenStore(applicationContext)
        repository = HttpStrideRepository(BuildConfig.API_BASE_URL, tokenStore)
        locationManager = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        motionSignals = MotionSignalCollector(getSystemService(Context.SENSOR_SERVICE) as SensorManager)
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            startForeground(NOTIFICATION_ID, notification("Restoring your activity…"))
        } catch (_: SecurityException) {
            // API 34 rejects a location foreground service without location permission.
            // Keep the local trail and let the UI ask for permission again.
            val blockedId = intent?.getStringExtra(EXTRA_ACTIVITY_ID) ?: store.latestUnfinished()?.id
            if (blockedId != null) {
                store.setError(blockedId, "Location permission was removed. Grant it again to resume this activity.")
                store.setStatus(blockedId, "paused")
            }
            stopSelf(startId)
            return START_NOT_STICKY
        }
        val requestedId = intent?.getStringExtra(EXTRA_ACTIVITY_ID)
        activityId = requestedId ?: store.latestUnfinished()?.id
        val id = activityId
        if (id == null) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf(startId)
            return START_NOT_STICKY
        }
        val current = store.get(id)
        if (current == null) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf(startId)
            return START_NOT_STICKY
        }
        if (current.status == "finished") {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf(startId)
            return START_NOT_STICKY
        }

        when (intent?.action) {
            ACTION_PAUSE -> pauseCapture(id)
            ACTION_RESUME -> resumeCapture(id)
            ACTION_FINISH -> finishCapture(id)
            ACTION_START -> {
                if (current.status == "paused") resumeCapture(id) else beginLocationUpdates(id)
            }
            else -> {
                if (current.status == "active") beginLocationUpdates(id)
            }
        }
        if (loopJob?.isActive != true) loopJob = serviceScope.launch { syncLoop(id) }
        return START_STICKY
    }

    private fun pauseCapture(id: String) {
        stopLocationUpdates()
        stopMotionSensors()
        store.setStatus(id, "pausing")
        updateNotification("Saving the last points before pausing")
    }

    private fun resumeCapture(id: String) {
        stopLocationUpdates()
        stopMotionSensors()
        store.setStatus(id, "resuming")
        updateNotification("Resuming your trail…")
    }

    private fun finishCapture(id: String) {
        stopLocationUpdates()
        stopMotionSensors()
        store.setStatus(id, "finishing")
        updateNotification("Sending your saved trail points…")
    }

    @Suppress("MissingPermission")
    private fun beginLocationUpdates(id: String) {
        if (!hasLocationPermission()) {
            stopMotionSensors()
            serviceScope.launch(Dispatchers.IO) {
                store.setError(id, "Location permission was removed. Grant it again to resume this activity.")
                store.setStatus(id, "pausing")
            }
            updateNotification("Location permission needed to continue")
            return
        }
        startMotionSensors()
        if (locationListener != null) return
        val listener = LocationListener { location ->
            val now = SystemClock.elapsedRealtimeNanos()
            val capturedAt = location.elapsedRealtimeNanos
            val ageMs = if (capturedAt > 0) {
                (now - capturedAt) / 1_000_000L
            } else System.currentTimeMillis() - location.time
            if (!location.hasAccuracy() || !GpsQuality.usableFix(location.latitude, location.longitude, location.accuracy.toDouble(), ageMs)) {
                return@LocationListener
            }
            val telemetry = motionSignals.snapshot(location, now).let { sensor ->
                val recognized = ActivityTransitionReceiver.motion(capturedAt, now)
                sensor.copy(motion = MotionEvidence.addTransition(sensor.motion, recognized, sensor.speedMps, sensor.stepsDelta))
            }
            // Enter the mutex on the main dispatcher in callback order. Otherwise
            // concurrent IO jobs can save a newer fix first and discard earlier points.
            serviceScope.launch {
                recordingMutex.withLock {
                    withContext(Dispatchers.IO) {
                        runCatching { store.recordLocation(id, location, telemetry) }
                            .onFailure { store.setError(id, "Could not save a location sample. Recording will retry.") }
                            .onSuccess { recorded ->
                                if (!recorded && store.pendingLimitReached(id)) {
                                    store.setError(id, "Offline route storage is full. Connect to sync saved points before recording more.")
                                }
                            }
                    }
                }
            }
        }
        locationListener = listener
        try {
            if (!LocationManagerCompat.isLocationEnabled(locationManager)) {
                serviceScope.launch(Dispatchers.IO) {
                    store.setError(id, "Location is turned off. Enable it to record this activity.")
                    store.setStatus(id, "pausing")
                }
                stopMotionSensors()
                locationListener = null
                return
            }
            val hasFine = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
            val provider = when {
                hasFine && locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER) -> LocationManager.GPS_PROVIDER
                locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER) -> LocationManager.NETWORK_PROVIDER
                else -> LocationManager.PASSIVE_PROVIDER
            }
            if (GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(this) == ConnectionResult.SUCCESS) {
                val callback = object : LocationCallback() {
                    override fun onLocationResult(result: LocationResult) {
                        if (locationListener !== listener) return
                        result.locations.sortedBy { it.elapsedRealtimeNanos }.forEach(listener::onLocationChanged)
                    }
                }
                fusedCallback = callback
                val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, LOCATION_INTERVAL_MS)
                    .setMinUpdateIntervalMillis(1_000L)
                    .setMaxUpdateAgeMillis(0L)
                    .build()
                LocationServices.getFusedLocationProviderClient(this)
                    .requestLocationUpdates(request, callback, Looper.getMainLooper())
                    .addOnFailureListener {
                        if (locationListener === listener) {
                            runCatching { locationManager.requestLocationUpdates(provider, LOCATION_INTERVAL_MS, 0f, listener, Looper.getMainLooper()) }
                                .onFailure { store.setError(id, "Location unavailable. Check permission and location settings.") }
                        }
                    }
            } else {
                locationManager.requestLocationUpdates(provider, LOCATION_INTERVAL_MS, 0f, listener, Looper.getMainLooper())
            }
            serviceScope.launch(Dispatchers.IO) { store.setError(id, null) }
        } catch (_: SecurityException) {
            serviceScope.launch(Dispatchers.IO) {
                store.setError(id, "Location permission is required to record this activity.")
                store.setStatus(id, "pausing")
            }
            locationListener = null
            stopMotionSensors()
        }
    }

    private fun startMotionSensors() {
        val stepPermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED
        motionSignals.start(allowStepSensor = stepPermission)
        if (stepPermission && GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(this) == ConnectionResult.SUCCESS) {
            if (playRecognition == null) playRecognition = PlayActivityRecognition(this)
            playRecognition?.start()
        }
    }

    private fun stopMotionSensors() {
        if (::motionSignals.isInitialized) motionSignals.stop()
        playRecognition?.stop()
    }

    private fun hasLocationPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun stopLocationUpdates() {
        fusedCallback?.let { callback ->
            runCatching { LocationServices.getFusedLocationProviderClient(this).removeLocationUpdates(callback) }
        }
        fusedCallback = null
        locationListener?.let { runCatching { locationManager.removeUpdates(it) } }
        locationListener = null
    }

    private suspend fun syncLoop(id: String) {
        var lastAttemptAt = 0L
        var uploadFailures = 0
        var retryUploadAt = 0L
        while (serviceScope.isActive) {
            val session = withContext(Dispatchers.IO) { runCatching { store.get(id) }.getOrNull() }
            if (session == null) {
                stopLocationUpdates()
                stopMotionSensors()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return
            }
            if (session.status == "active" && !hasLocationPermission()) pauseCapture(id)
            else if (session.status == "active" && locationListener == null) beginLocationUpdates(id)
            val pending = withContext(Dispatchers.IO) { runCatching { store.pending(id, MAX_BATCH) }.getOrDefault(emptyList()) }
            val now = SystemClock.elapsedRealtime()
            val shouldUpload = pending.isNotEmpty() && now >= retryUploadAt && (pending.size >= BATCH_SIZE || now - lastAttemptAt >= UPLOAD_INTERVAL_MS || session.status in setOf("finishing", "pausing"))
            if (shouldUpload) {
                lastAttemptAt = now
                if (uploadBatch(id, pending)) {
                    uploadFailures = 0
                    retryUploadAt = 0L
                } else {
                    uploadFailures = (uploadFailures + 1).coerceAtMost(4)
                    retryUploadAt = SystemClock.elapsedRealtime() + (5_000L shl uploadFailures).coerceAtMost(60_000L)
                }
            }

            val afterUpload = withContext(Dispatchers.IO) { runCatching { store.get(id) }.getOrNull() }
            if (afterUpload == null) {
                stopLocationUpdates()
                stopMotionSensors()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return
            }
            val remaining = withContext(Dispatchers.IO) { runCatching { store.pending(id, 1) }.getOrDefault(emptyList()) }
            if (afterUpload.status == "pausing" && remaining.isEmpty()) transitionPause(id)
            if (afterUpload.status == "resuming") transitionResume(id)
            if (afterUpload.status == "finishing" && remaining.isEmpty()) {
                finishOnServer(id)
                val finished = withContext(Dispatchers.IO) { runCatching { store.get(id)?.status == "finished" }.getOrDefault(false) }
                if (finished) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                    return
                }
            }
            delay(POLL_INTERVAL_MS)
        }
    }

    private suspend fun transitionPause(id: String) {
        val token = tokenForActivity(id) ?: run {
            withContext(Dispatchers.IO) { store.setError(id, "Sign in again to pause and sync this activity.") }
            return
        }
        try {
            repository.pauseActivity(token, id)
            withContext(Dispatchers.IO) { store.setStatus(id, "paused"); store.setError(id, null) }
            updateNotification("Paused. Your saved points are safe.")
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            withContext(Dispatchers.IO) { store.setError(id, error.message ?: "Couldn't pause yet. Saved points are safe.") }
        }
    }

    private suspend fun transitionResume(id: String) {
        val token = tokenForActivity(id) ?: run {
            withContext(Dispatchers.IO) { store.setError(id, "Sign in again to resume and sync this activity.") }
            return
        }
        try {
            repository.resumeActivity(token, id)
            withContext(Dispatchers.IO) { store.setStatus(id, "active"); store.setError(id, null) }
            beginLocationUpdates(id)
            updateNotification("Recording your trail. Take your time.")
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            withContext(Dispatchers.IO) { store.setError(id, error.message ?: "Couldn't resume yet. Your saved points are safe.") }
        }
    }

    private suspend fun uploadBatch(id: String, batch: List<com.stride.rpg.data.ActivitySample>): Boolean {
        val token = tokenForActivity(id) ?: run {
            withContext(Dispatchers.IO) { store.setError(id, "Sign in again to sync this activity. Saved points will be kept.") }
            return false
        }
        try {
            val sync = repository.uploadSamples(token, id, batch)
            withContext(Dispatchers.IO) {
                store.acknowledge(id, sync.nextSequence, sync.verifiedDistanceM, sync.excludedSamples)
                store.setError(id, null)
            }
            updateNotification("Trail saved · ${sync.verifiedDistanceM} m verified")
            return true
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            // A response can be lost after the server commits a batch. Ask its sequence cursor before retrying.
            var serverCursor: Int? = null
            try {
                val serverActivity = repository.activities(token).items.firstOrNull { it.id == id }
                if (serverActivity != null) {
                    serverCursor = serverActivity.nextSequence
                    if (serverActivity.nextSequence > batch.first().sequence) {
                        withContext(Dispatchers.IO) { store.reconcile(id, serverActivity.nextSequence, serverActivity.verifiedDistanceM) }
                        // This batch may have committed before the response was lost.
                        // Send the remaining suffix from the reconciled cursor next time.
                        return true
                    }
                }
            } catch (reconcileError: Exception) {
                if (reconcileError is CancellationException) throw reconcileError
            }
            // Only a confirmed structural rejection should discard queued points.
            // A paused or temporarily unavailable server session can still recover.
            if (error is ApiException && error.statusCode in setOf(400, 422) && serverCursor != null) {
                withContext(Dispatchers.IO) {
                    store.restartSamples(id, batch.first().sequence, batch.last().sequence, serverCursor)
                    store.setError(id, "Some route points were rejected by the server and skipped. The rest of your trail is safe.")
                }
                updateNotification("Skipped rejected route points · the rest of your trail is safe")
                return true
            }
            withContext(Dispatchers.IO) { store.setError(id, error.message ?: "Network unavailable. Saved points will retry.") }
            updateNotification("Offline · saved trail points will retry")
            return false
        }
    }

    private suspend fun finishOnServer(id: String) {
        val token = tokenForActivity(id) ?: run {
            withContext(Dispatchers.IO) { store.setError(id, "Sign in again to finish syncing this activity.") }
            return
        }
        try {
            val result = repository.finishActivity(token, id)
            withContext(Dispatchers.IO) { store.finish(id, result) }
            updateNotification("Activity saved · +${result.xpAwarded} XP")
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            withContext(Dispatchers.IO) { store.setError(id, error.message ?: "Couldn't finish syncing. Will retry.") }
            updateNotification("Waiting for a connection to finish syncing")
        }
    }

    /**
     * Prevent a sticky service from syncing one account's local route with a
     * different account's credential after logout or account switching.
     */
    private suspend fun tokenForActivity(id: String): String? {
        val activity = withContext(Dispatchers.IO) { store.get(id) } ?: return null
        val token = tokenStore.read() ?: return null
        val subject = runCatching {
            val payload = token.split('.').getOrNull(1) ?: return null
            val decoded = Base64.decode(payload, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
            JSONObject(String(decoded, Charsets.UTF_8)).optString("sub").takeIf { it.isNotBlank() }
        }.getOrNull() ?: return null
        val activeAccount = withContext(Dispatchers.IO) { store.activeAccountId() }
        return token.takeIf { subject == activity.ownerUserId && activeAccount == activity.ownerUserId }
    }

    private fun notification(message: String): Notification = NotificationCompat.Builder(this, CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_stat_stride)
        .setContentTitle("Stride activity")
        .setContentText(message)
        .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setCategory(NotificationCompat.CATEGORY_SERVICE)
        .build()

    private fun updateNotification(message: String) {
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(message))
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Activity tracking", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Keeps an activity running while Stride records your route"
                },
            )
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        stopLocationUpdates()
        stopMotionSensors()
        serviceScope.coroutineContext[Job]?.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "com.stride.rpg.tracking.START"
        const val ACTION_PAUSE = "com.stride.rpg.tracking.PAUSE"
        const val ACTION_RESUME = "com.stride.rpg.tracking.RESUME"
        const val ACTION_FINISH = "com.stride.rpg.tracking.FINISH"
        const val EXTRA_ACTIVITY_ID = "activity_id"
        private const val CHANNEL_ID = "stride_activity"
        private const val NOTIFICATION_ID = 4317
        private const val LOCATION_INTERVAL_MS = 2_000L
        private const val UPLOAD_INTERVAL_MS = 5_000L
        private const val POLL_INTERVAL_MS = 5_000L
        private const val BATCH_SIZE = 5
        private const val MAX_BATCH = 100

        fun command(context: Context, action: String, activityId: String? = null) {
            val intent = Intent(context, ActivityTrackingService::class.java).setAction(action)
            activityId?.let { intent.putExtra(EXTRA_ACTIVITY_ID, it) }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, ActivityTrackingService::class.java))
        }
    }
}
