package dev.local.physicstoolbox.sensors

import android.annotation.SuppressLint
import android.content.Context
import android.hardware.GeomagneticField
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.GnssStatus
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Looper
import dev.local.physicstoolbox.AppEnvironment
import dev.local.physicstoolbox.core.physics.Barometric
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flow
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

data class PressureSample(
    val time: Double,
    /** hPa. */
    val pressure: Double,
    /** Metres above sea level from GPS, when there is a fix. */
    val gpsAltitude: Double? = null,
    val gpsAccuracy: Double? = null,
)

/** The barometer (TYPE_PRESSURE), with GPS altitude added when location is allowed. */
object PressureService {
    private lateinit var manager: SensorManager

    fun init(context: Context) {
        manager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    }

    /** Readings about twice a second. */
    fun samples(): Flow<PressureSample> = if (AppEnvironment.isSimulated) simulated() else real()

    private fun real(): Flow<PressureSample> = callbackFlow {
        val sensor = manager.getDefaultSensor(Sensor.TYPE_PRESSURE)
        if (sensor == null) {
            close()
            return@callbackFlow
        }
        var lastSent = 0L
        var fix: Location? = null
        val listener = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                // The sensor runs fast; average to the 2 Hz the tools use.
                if (e.timestamp - lastSent < 400_000_000L) return
                lastSent = e.timestamp
                val f = fix?.takeIf { it.hasAltitude() && (System.currentTimeMillis() - it.time) < 30_000 }
                trySend(PressureSample(e.timestamp / 1e9, e.values[0].toDouble(), f?.let { LocationService.mslAltitude(it) }, f?.let { if (it.hasVerticalAccuracy()) it.verticalAccuracyMeters.toDouble() else null }))
            }

            override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) {}
        }
        manager.registerListener(listener, sensor, 100_000)
        val stopLocation = LocationService.startQuietly { fix = it }
        awaitClose {
            manager.unregisterListener(listener)
            stopLocation()
        }
    }

    /** Demo: riding a lift up one floor (3 m) every 20 s, on a day with quickly falling pressure. */
    private fun simulated(): Flow<PressureSample> = flow {
        val start = System.nanoTime()
        while (true) {
            val t = (System.nanoTime() - start) / 1e9
            val floors = floor(t / 20)
            val ride = min(max(((t % 20) - 15) / 4, 0.0), 1.0)
            val height = 3 * (floors + ride) + 0.05 * sin(t)
            val seaLevel = 1012.4 - 0.4 * t / 3600 * 60 // falling fast so the trend shows
            val pressure = Barometric.pressure(42 + height, seaLevel)
            emit(PressureSample(t, pressure, 42 + height, 4.5))
            delay(500)
        }
    }
}

data class LocationReading(
    val timeMillis: Long,
    val latitude: Double,
    val longitude: Double,
    /** Metres above sea level (above the WGS84 ellipsoid on phones without the geoid model). */
    val altitude: Double?,
    val horizontalAccuracy: Double,
    val verticalAccuracy: Double?,
    /** m/s, null when unknown. */
    val speed: Double?,
    val speedAccuracy: Double?,
    /** Degrees from true north, null when unknown. */
    val course: Double?,
)

data class SatelliteStatus(val inView: Int, val used: Int, val dualFrequency: Int, val constellations: Set<Int>)

data class HeadingReading(
    val magnetic: Double,
    /** Null when true north is unknown (no location). */
    val trueHeading: Double?,
    /** −1 unreliable … 2 high. */
    val accuracy: Int,
)

/**
 * GPS through LocationManager's GPS provider, which needs no Google Play services: so it also
 * works on Xiaomi's China ROM. Compass heading comes from the rotation vector.
 */
object LocationService {
    private lateinit var manager: LocationManager
    private var lastFix: Location? = null

    fun init(context: Context) {
        manager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    }

    val isGpsEnabled: Boolean get() = ::manager.isInitialized && manager.isProviderEnabled(LocationManager.GPS_PROVIDER)

    fun toReading(l: Location) = LocationReading(
        timeMillis = l.time, latitude = l.latitude, longitude = l.longitude,
        altitude = if (l.hasAltitude()) mslAltitude(l) else null,
        horizontalAccuracy = if (l.hasAccuracy()) l.accuracy.toDouble() else 99.0,
        verticalAccuracy = if (l.hasVerticalAccuracy()) l.verticalAccuracyMeters.toDouble() else null,
        speed = if (l.hasSpeed()) l.speed.toDouble() else null,
        speedAccuracy = if (l.hasSpeedAccuracy()) l.speedAccuracyMetersPerSecond.toDouble() else null,
        course = if (l.hasBearing() && l.hasSpeed() && l.speed > 0.5f) l.bearing.toDouble() else null,
    )

    /** Altitude above mean sea level: Android 14 adds it from its geoid model, older versions give ellipsoid height. */
    fun mslAltitude(l: Location): Double =
        if (Build.VERSION.SDK_INT >= 34 && l.hasMslAltitude()) l.mslAltitudeMeters else l.altitude

    /** Readings once a second while collected. */
    @SuppressLint("MissingPermission")
    fun locations(): Flow<LocationReading> = if (AppEnvironment.isSimulated) simulatedLocations() else callbackFlow {
        val listener = LocationListener { l ->
            lastFix = l
            trySend(toReading(l))
        }
        try {
            manager.getLastKnownLocation(LocationManager.GPS_PROVIDER)?.let { lastFix = it }
            manager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, listener, Looper.getMainLooper())
        } catch (e: SecurityException) {
            close()
            return@callbackFlow
        } catch (e: IllegalArgumentException) {
            close()
            return@callbackFlow
        }
        awaitClose { manager.removeUpdates(listener) }
    }

    /** Satellites seen and used, and how many use a second frequency (L5/E5a). */
    @SuppressLint("MissingPermission")
    fun satellites(): Flow<SatelliteStatus> = if (AppEnvironment.isSimulated) flow {
        while (true) {
            emit(SatelliteStatus(31, 22, 9, setOf(GnssStatus.CONSTELLATION_GPS, GnssStatus.CONSTELLATION_GALILEO, GnssStatus.CONSTELLATION_BEIDOU, GnssStatus.CONSTELLATION_GLONASS)))
            delay(1000)
        }
    } else callbackFlow {
        val callback = object : GnssStatus.Callback() {
            override fun onSatelliteStatusChanged(status: GnssStatus) {
                var used = 0
                var dual = 0
                val kinds = HashSet<Int>()
                for (i in 0 until status.satelliteCount) {
                    if (status.usedInFix(i)) used++
                    kinds.add(status.getConstellationType(i))
                    // L5 / E5a / B2a are near 1176 MHz.
                    if (status.hasCarrierFrequencyHz(i) && status.getCarrierFrequencyHz(i) < 1.3e9f) dual++
                }
                trySend(SatelliteStatus(status.satelliteCount, used, dual, kinds))
            }
        }
        try {
            manager.registerGnssStatusCallback(callback, android.os.Handler(Looper.getMainLooper()))
        } catch (e: SecurityException) {
            close()
            return@callbackFlow
        }
        awaitClose { manager.unregisterGnssStatusCallback(callback) }
    }

    /** Starts GPS for another service (true north, altitude) if allowed; returns a stop function. */
    @SuppressLint("MissingPermission")
    fun startQuietly(onFix: (Location) -> Unit): () -> Unit {
        if (AppEnvironment.isSimulated || !::manager.isInitialized) return {}
        val listener = LocationListener { l -> lastFix = l; onFix(l) }
        return try {
            (lastFix ?: manager.getLastKnownLocation(LocationManager.GPS_PROVIDER))?.let(onFix)
            manager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 2000L, 0f, listener, Looper.getMainLooper())
            val stop: () -> Unit = { manager.removeUpdates(listener) }
            stop
        } catch (e: Exception) {
            {}
        }
    }

    /** Compass headings about 20 times a second; true north once a position is known. */
    fun headings(): Flow<HeadingReading> = if (AppEnvironment.isSimulated) flow {
        val start = System.nanoTime()
        while (true) {
            val t = (System.nanoTime() - start) / 1e9
            val magnetic = normalizeDegrees(35 + 40 * sin(t / 6))
            emit(HeadingReading(magnetic, normalizeDegrees(magnetic - 0.4), 2)) // declination near London
            delay(50)
        }
    } else flow {
        var declination: Double? = null
        val stop = startQuietly { l ->
            declination = GeomagneticField(l.latitude.toFloat(), l.longitude.toFloat(), l.altitude.toFloat(), System.currentTimeMillis()).declination.toDouble()
        }
        try {
            var last = 0.0
            MotionService.samples().collect { s ->
                val h = s.heading ?: return@collect
                if (s.time - last < 0.05) return@collect
                last = s.time
                emit(HeadingReading(h, declination?.let { normalizeDegrees(h + it) }, s.magneticAccuracy))
            }
        } finally {
            stop()
        }
    }

    /** Demo: jogging round a 150 m circle near the Greenwich meridian. */
    private fun simulatedLocations(): Flow<LocationReading> = flow {
        val start = System.nanoTime()
        val lat0 = 51.4779
        val lon0 = -0.0015
        val radius = 150.0
        while (true) {
            val t = (System.nanoTime() - start) / 1e9
            val speed = 3.2 + 0.4 * sin(t / 7)
            val angle = speed * t / radius
            val north = radius * sin(angle)
            val east = radius * cos(angle)
            val lat = lat0 + north / 111_320
            val lon = lon0 + east / (111_320 * cos(lat0 * PI / 180))
            val course = normalizeDegrees(90 - (angle * 180 / PI + 90))
            emit(LocationReading(System.currentTimeMillis(), lat, lon, 46 + 2 * sin(angle), 4.7, 3.1, speed, 0.4, course))
            delay(1000)
        }
    }
}

/** The ambient light sensor next to the front camera (TYPE_LIGHT), in lux. */
object LightSensorService {
    private lateinit var manager: SensorManager

    fun init(context: Context) {
        manager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    }

    val isAvailable: Boolean get() = ::manager.isInitialized && manager.getDefaultSensor(Sensor.TYPE_LIGHT) != null
    val maximumRange: Float? get() = if (::manager.isInitialized) manager.getDefaultSensor(Sensor.TYPE_LIGHT)?.maximumRange else null

    /** (time s, lux). Demo: a desk lamp with clouds passing outside. */
    fun lux(): Flow<Pair<Double, Double>> = if (AppEnvironment.isSimulated) flow {
        val start = System.nanoTime()
        while (true) {
            val t = (System.nanoTime() - start) / 1e9
            emit(t to 420 + 120 * sin(t / 4) + 15 * sin(t * 3.1))
            delay(100)
        }
    } else callbackFlow {
        val sensor = manager.getDefaultSensor(Sensor.TYPE_LIGHT)
        if (sensor == null) {
            close()
            return@callbackFlow
        }
        val listener = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                trySend(e.timestamp / 1e9 to e.values[0].toDouble())
            }

            override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) {}
        }
        manager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
        awaitClose { manager.unregisterListener(listener) }
    }
}
