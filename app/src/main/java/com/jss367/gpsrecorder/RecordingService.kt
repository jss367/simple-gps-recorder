package com.jss367.gpsrecorder

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.GnssStatus
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.location.LocationRequest
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import java.io.IOException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class RecorderState(
    val recording: Boolean = false,
    val startedRealtime: Long = 0,
    val points: Int = 0,
    val lastPoint: TrackPoint? = null,
    val lastPointRealtime: Long = 0,
    val lastAccuracyMeters: Float? = null,
    /** Satellites the phone hears right now, or null before the first report. */
    val satellites: Int? = null,
    val satellitesUsed: Int? = null,
    val satelliteStatusRealtime: Long? = null,
    /** Set while the newest fix is too uncertain to save. */
    val rejectedAccuracyMeters: Float? = null,
    val locationOn: Boolean = true,
    val problem: String? = null,
    /** Counts closed tracks, so the screen reloads even when nothing else here changed. */
    val tracksClosed: Int = 0,
)

/** Records positions while the app is off screen, behind a visible notification. */
class RecordingService : Service() {
    private lateinit var store: TrackStore
    private lateinit var locations: LocationManager
    private lateinit var notifications: NotificationManager
    private lateinit var log: TrackLog
    private lateinit var filter: PointFilter

    private val gps = object : LocationListener {
        override fun onLocationChanged(location: Location) = record(location, approximate = false)
        override fun onProviderDisabled(provider: String) = setLocationOn(false)
        override fun onProviderEnabled(provider: String) = setLocationOn(true)
    }

    /** The phone's blended position, the one map apps show indoors. */
    private val blended = LocationListener { location ->
        // These points use the phone's clock. One set by hand could be hours ahead,
        // and every GPS point after it would then look too old to save.
        if (phoneClockIsAutomatic()) record(location, approximate = true)
    }

    private val satellites = object : GnssStatus.Callback() {
        override fun onSatelliteStatusChanged(status: GnssStatus) {
            val heard = (0 until status.satelliteCount).count { status.getCn0DbHz(it) > 0 }
            val used = (0 until status.satelliteCount).count { status.usedInFix(it) }
            mutableState.update { it.copy(satellites = heard, satellitesUsed = used, satelliteStatusRealtime = SystemClock.elapsedRealtime()) }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        store = TrackStore(this)
        locations = getSystemService(LocationManager::class.java)
        notifications = getSystemService(NotificationManager::class.java)
        notifications.createNotificationChannel(
            NotificationChannel(CHANNEL, "Recording", NotificationManager.IMPORTANCE_LOW),
        )
        notifications.createNotificationChannel(
            NotificationChannel(ALERT_CHANNEL, "Recording stopped unexpectedly", NotificationManager.IMPORTANCE_HIGH),
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            finish()
            return START_NOT_STICKY
        }
        if (mutableState.value.recording) return START_STICKY
        // A null intent means Android restarted the service after killing the process.
        if (intent == null && store.openId == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        return if (begin()) START_STICKY else START_NOT_STICKY
    }

    private fun begin(): Boolean {
        // With only approximate location, Android sends positions up to 2 km off instead of an error.
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            return reportInterruption(SecurityException("Precise location is not granted"))
        }
        try {
            startForeground(RECORDING_ID, recordingNotification(true), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        } catch (error: SecurityException) {
            return reportInterruption(error)
        } catch (error: IllegalStateException) {
            return reportInterruption(error)
        }
        notifications.cancel(INTERRUPTED_ID)
        log = store.open()
        val earlier = log.segments().flatten()
        filter = PointFilter(
            store.intervalSeconds, SystemClock.elapsedRealtime(), earlier.lastOrNull()?.timeMillis ?: Long.MIN_VALUE,
        )
        mutableState.value = RecorderState(
            recording = true,
            startedRealtime = SystemClock.elapsedRealtime(),
            points = earlier.size,
            locationOn = locations.isProviderEnabled(LocationManager.GPS_PROVIDER),
            tracksClosed = mutableState.value.tracksClosed,
        )
        requestLocations()
        return true
    }

    /**
     * A service that Android restarted may no longer be allowed to use location,
     * and only the app's screen can ask for the permission again.
     */
    private fun reportInterruption(error: Exception): Boolean {
        Log.w(TAG, "Could not resume recording in the background", error)
        notifications.notify(
            INTERRUPTED_ID,
            Notification.Builder(this, ALERT_CHANNEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("Recording stopped")
                .setContentText("Your points so far are safe. Open Simple GPS Recorder to resume.")
                .setContentIntent(openApp())
                .setAutoCancel(true)
                .build(),
        )
        stopSelf()
        return false
    }

    /** The screen asks for the permission before it starts this service. */
    @SuppressLint("MissingPermission")
    private fun requestLocations() {
        val request = LocationRequest.Builder(store.intervalSeconds * 1000L)
            .setQuality(LocationRequest.QUALITY_HIGH_ACCURACY)
            .build()
        locations.requestLocationUpdates(LocationManager.GPS_PROVIDER, request, mainExecutor, gps)
        if (locations.hasProvider(LocationManager.FUSED_PROVIDER)) {
            locations.requestLocationUpdates(LocationManager.FUSED_PROVIDER, request, mainExecutor, blended)
        }
        locations.registerGnssStatusCallback(mainExecutor, satellites)
    }

    private fun stopLocations() {
        locations.removeUpdates(gps)
        locations.removeUpdates(blended)
        locations.unregisterGnssStatusCallback(satellites)
    }

    private fun phoneClockIsAutomatic() = Settings.Global.getInt(contentResolver, Settings.Global.AUTO_TIME, 0) == 1

    private fun record(location: Location, approximate: Boolean) {
        val accuracy = if (location.hasAccuracy()) location.accuracy.takeIf { it.isFinite() && it >= 0 } else null
        when (filter.check(location.time, accuracy, approximate, SystemClock.elapsedRealtime())) {
            PointFilter.Result.OUT_OF_ORDER, PointFilter.Result.GPS_IS_ENOUGH -> return
            PointFilter.Result.TOO_UNCERTAIN ->
                mutableState.update { it.copy(rejectedAccuracyMeters = accuracy ?: Float.POSITIVE_INFINITY) }
            PointFilter.Result.SAVE -> {
                val point = TrackPoint(location.time, location.latitude, location.longitude, seaLevel(location), approximate, accuracy)
                if (!saving { log.append(point) }) return
                mutableState.update {
                    it.copy(
                        points = it.points + 1,
                        lastPoint = point,
                        lastPointRealtime = location.elapsedRealtimeNanos / 1_000_000,
                        lastAccuracyMeters = accuracy,
                        rejectedAccuracyMeters = null,
                        problem = null,
                    )
                }
            }
        }
    }

    /** GPX heights are above sea level. Older phones only report height above the ellipsoid. */
    private fun seaLevel(location: Location): Double? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && location.hasMslAltitude()) {
            location.mslAltitudeMeters
        } else {
            null
        }

    private fun setLocationOn(on: Boolean) {
        mutableState.update { it.copy(locationOn = on) }
        notifications.notify(RECORDING_ID, recordingNotification(on))
    }

    private fun saving(write: () -> Unit): Boolean = try {
        write()
        true
    } catch (error: IOException) {
        Log.e(TAG, "Could not write the track", error)
        mutableState.update { it.copy(problem = "Points are not being saved. Check the phone's free storage.") }
        false
    }

    private fun finish() {
        stopLocations()
        val kept = store.close()
        mutableState.value = RecorderState(
            problem = if (kept) null else "No GPS points arrived, so there was no track to save.",
            tracksClosed = mutableState.value.tracksClosed + 1,
        )
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        stopLocations()
        // Stopped by something other than the Stop button: the track stays open so it can be resumed.
        mutableState.update { it.copy(recording = false) }
    }

    private fun recordingNotification(locationOn: Boolean): Notification {
        val stop = PendingIntent.getService(this, 0, stopIntent(this), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(if (locationOn) "Recording your location" else "Location is off")
            .setContentText(
                if (locationOn) "Simple GPS Recorder is saving a track on this phone."
                else "No points are being saved. Turn on Location to continue.",
            )
            .setContentIntent(openApp())
            .addAction(Notification.Action.Builder(null, "Stop and save", stop).build())
            .setOngoing(true)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    private fun openApp(): PendingIntent = PendingIntent.getActivity(
        this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
    )

    companion object {
        private const val TAG = "GpsRecorder"
        private const val CHANNEL = "recording"
        private const val ALERT_CHANNEL = "interrupted"
        private const val RECORDING_ID = 1
        private const val INTERRUPTED_ID = 2
        private const val ACTION_STOP = "com.jss367.gpsrecorder.STOP"

        private val mutableState = MutableStateFlow(RecorderState())
        val state: StateFlow<RecorderState> = mutableState.asStateFlow()

        private fun stopIntent(context: Context) =
            Intent(context, RecordingService::class.java).setAction(ACTION_STOP)

        fun start(context: Context) {
            context.startForegroundService(Intent(context, RecordingService::class.java))
        }

        /** Also closes a track that an earlier process left open. */
        fun stop(context: Context) {
            context.startService(stopIntent(context))
        }
    }
}
