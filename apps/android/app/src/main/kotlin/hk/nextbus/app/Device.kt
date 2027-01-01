package hk.nextbus.app

import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.hardware.GeomagneticField
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.Network
import android.os.Build
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.core.content.getSystemService
import androidx.core.location.LocationListenerCompat
import androidx.core.location.LocationManagerCompat
import androidx.core.location.LocationRequestCompat
import hk.nextbus.kernel.LatLng
import hk.nextbus.kernel.normalizeDeg
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.nanoseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Whether the phone has a network at all. */
fun online(context: Context, scope: CoroutineScope): StateFlow<Boolean> {
    val manager = context.getSystemService<ConnectivityManager>()!!
    return callbackFlow {
        val heard = AtomicBoolean()
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                heard.set(true)
                trySend(true)
            }

            override fun onLost(network: Network) {
                trySend(false)
            }
        }
        manager.registerDefaultNetworkCallback(callback)
        // With no network the callback stays silent. Asking the manager here instead is no use: a process
        // that is just starting can be told there is none.
        launch {
            delay(1.seconds)
            if (!heard.get()) trySend(false)
        }
        awaitClose { manager.unregisterNetworkCallback(callback) }
    }.stateIn(scope, SharingStarted.Eagerly, manager.activeNetwork != null)
}

enum class LocationAccess { NONE, APPROXIMATE, PRECISE }

/** [remembered] is a position from before the rider opened the app, not a reading taken now. */
data class Fix(
    val at: LatLng,
    val accuracyM: Float,
    val takenAt: Long,
    val remembered: Boolean,
    /** Which way they are moving, clockwise from north, where the phone can tell. */
    val courseDeg: Double? = null,
)

/** Better, or simply later by enough that the old one no longer says where the rider is. */
fun Fix.replaces(held: Fix?): Boolean =
    held == null || held.remembered || accuracyM <= held.accuracyM * 1.5f ||
        takenAt - held.takenAt > 30.seconds.inWholeMilliseconds

class LocationSource(private val context: Context) {
    private val manager = context.getSystemService<LocationManager>()!!

    fun access(): LocationAccess {
        fun granted(permission: String) =
            ContextCompat.checkSelfPermission(context, permission) == PERMISSION_GRANTED
        return when {
            granted(ACCESS_FINE_LOCATION) -> LocationAccess.PRECISE
            granted(ACCESS_COARSE_LOCATION) -> LocationAccess.APPROXIMATE
            else -> LocationAccess.NONE
        }
    }

    /** The phone's own location switch. */
    val switchedOn: Flow<Boolean> = callbackFlow {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                trySend(LocationManagerCompat.isLocationEnabled(manager))
            }
        }
        ContextCompat.registerReceiver(
            context,
            receiver,
            IntentFilter(LocationManager.MODE_CHANGED_ACTION),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        trySend(LocationManagerCompat.isLocationEnabled(manager))
        awaitClose { context.unregisterReceiver(receiver) }
    }.conflate()

    /** The best position the phone already holds, or null. */
    @SuppressLint("MissingPermission")
    fun lastKnown(): Fix? {
        if (access() == LocationAccess.NONE) return null
        return manager.allProviders
            .mapNotNull { runCatching { manager.getLastKnownLocation(it) }.getOrNull() }
            .maxByOrNull { it.elapsedRealtimeNanos }
            ?.toFix()
    }

    /** [lastKnown] first, then every fix worth moving for. Listens only while collected. */
    @SuppressLint("MissingPermission")
    fun fixes(access: LocationAccess): Flow<Fix> = callbackFlow {
        var held: Fix? = null
        fun offer(fix: Fix) {
            if (!fix.replaces(held)) return
            held = fix
            trySend(fix)
        }
        lastKnown()?.let(::offer)
        val listener = LocationListenerCompat { offer(it.toFix()) }
        val request = LocationRequestCompat.Builder(10.seconds.inWholeMilliseconds)
            .setMinUpdateIntervalMillis(5.seconds.inWholeMilliseconds)
            .setMinUpdateDistanceMeters(10f)
            .setQuality(LocationRequestCompat.QUALITY_HIGH_ACCURACY)
            .build()
        providers(access).forEach {
            LocationManagerCompat.requestLocationUpdates(
                manager, it, request, ContextCompat.getMainExecutor(context), listener,
            )
        }
        awaitClose { manager.removeUpdates(listener) }
    }.conflate()

    /** Where the rider is, for as long as it is collected; nothing without permission. */
    val current: Flow<Fix> = flow { access().let { if (it != LocationAccess.NONE) emitAll(fixes(it)) } }

    private fun providers(access: LocationAccess): List<String> {
        val all = manager.allProviders
        val modern = Build.VERSION.SDK_INT >= 31
        val fused = modern && LocationManager.FUSED_PROVIDER in all
        return listOfNotNull(
            if (fused) LocationManager.FUSED_PROVIDER else LocationManager.NETWORK_PROVIDER,
            // For an approximate position, fused will not start the GPS on its own; Android blurs it for us.
            LocationManager.GPS_PROVIDER.takeIf {
                if (access == LocationAccess.PRECISE) !fused else modern
            },
        ).filter { it in all }
    }

    private fun Location.toFix(): Fix {
        val age = (SystemClock.elapsedRealtimeNanos() - elapsedRealtimeNanos).nanoseconds
        return Fix(
            at = LatLng(latitude, longitude),
            accuracyM = if (hasAccuracy()) accuracy else Float.MAX_VALUE,
            takenAt = SystemClock.elapsedRealtime().milliseconds.minus(age).inWholeMilliseconds,
            remembered = age > 2.minutes,
            courseDeg = if (hasBearing() && age < 20.seconds) bearing.toDouble() else null,
        )
    }
}

/** Which way the top of the phone points, clockwise from true north at [at]; null while the compass is no use. */
fun compass(context: Context, at: LatLng): Flow<Double?> = callbackFlow {
    val manager = context.getSystemService<SensorManager>()!!
    val sensor = manager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    val display = ContextCompat.getDisplayOrDefault(context)
    val north = GeomagneticField(at.lat.toFloat(), at.lng.toFloat(), 0f, System.currentTimeMillis()).declination
    val listener = object : SensorEventListener {
        private val turn = FloatArray(9)
        private val angles = FloatArray(3)
        private var told: Double? = null
        private var trusted = true

        override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) {
            trusted = accuracy != SensorManager.SENSOR_STATUS_UNRELIABLE
            if (!trusted) tell(null)
        }

        override fun onSensorChanged(event: SensorEvent) {
            if (!trusted) return
            SensorManager.getRotationMatrixFromVector(turn, event.values)
            SensorManager.getOrientation(turn, angles)
            // The sensor speaks of the phone held upright, whichever way the screen is turned.
            val deg = normalizeDeg(Math.toDegrees(angles[0].toDouble()) + north + display.rotation * 90)
            // A hand is never still, and each change draws the map again.
            val moved = told?.let { abs(normalizeDeg(deg - it + 180) - 180) }
            if (moved == null || moved >= 3) tell(deg)
        }

        private fun tell(deg: Double?) {
            told = deg
            trySend(deg)
        }
    }
    if (sensor == null) trySend(null) else manager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
    awaitClose { manager.unregisterListener(listener) }
}.conflate()
