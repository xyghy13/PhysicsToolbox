package dev.local.physicstoolbox.sensors

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import dev.local.physicstoolbox.AppEnvironment
import dev.local.physicstoolbox.core.physics.Inclinometer
import dev.local.physicstoolbox.core.physics.Mechanics
import dev.local.physicstoolbox.core.signal.Vec3
import dev.local.physicstoolbox.core.dsp.SignalGenerator
import dev.local.physicstoolbox.core.dsp.Waveform
import dev.local.physicstoolbox.ui.degrees
import dev.local.physicstoolbox.ui.radians
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flow
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin

/**
 * One motion reading. Vectors are in the device frame (x right, y up the screen, z out of the
 * screen); accelerations in g, rotation in rad/s, magnetic field in µT.
 *
 * [gravity] points down, as on iOS: (0, 0, −1) for a phone lying face up.
 * [linearAcceleration] is the phone's own acceleration (Android's TYPE_LINEAR_ACCELERATION).
 * [specificForce] is what the accelerometer reads, Android's convention: (0, 0, +1) at rest face up.
 */
data class MotionSample(
    val time: Double,
    val gravity: Vec3,
    val linearAcceleration: Vec3,
    val rotationRate: Vec3,
    /** Roll, pitch, yaw in radians. */
    val attitude: Vec3,
    val magneticField: Vec3,
    /** −1 unreliable … 2 high. */
    val magneticAccuracy: Int,
    /** Degrees from magnetic north, of the top edge (lying flat) or the back camera (upright). */
    val heading: Double?,
) {
    val specificForce: Vec3 get() = linearAcceleration - gravity
}

/** What the simulated motion sensors act out (only in demo mode). */
enum class MotionScenario { HANDHELD, PENDULUM, SPRING, FREE_FALL, SLIDE, SPIN, VIBRATION }

/** SensorManager access: accelerometer, gravity, gyroscope, magnetometer and rotation vector, at 100 Hz. */
object MotionService {
    const val RATE = 100.0
    private const val G0 = SensorManager.GRAVITY_EARTH.toDouble()

    private lateinit var manager: SensorManager

    fun init(context: Context) {
        manager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    }

    private fun sensor(type: Int): Sensor? = if (::manager.isInitialized) manager.getDefaultSensor(type) else null

    val isAvailable: Boolean get() = sensor(Sensor.TYPE_ACCELEROMETER) != null && sensor(Sensor.TYPE_GYROSCOPE) != null
    val isMagnetometerAvailable: Boolean get() = sensor(Sensor.TYPE_MAGNETIC_FIELD) != null
    val isHeadingAvailable: Boolean get() = sensor(Sensor.TYPE_ROTATION_VECTOR) != null || isMagnetometerAvailable
    val isBarometerAvailable: Boolean get() = sensor(Sensor.TYPE_PRESSURE) != null
    val isLightSensorAvailable: Boolean get() = sensor(Sensor.TYPE_LIGHT) != null

    /** Every sensor the phone reports, for Settings. */
    fun allSensors(): List<Sensor> = if (::manager.isInitialized) manager.getSensorList(Sensor.TYPE_ALL) else emptyList()

    /** Fastest rate the accelerometer offers, in Hz. */
    val maxAccelerometerRate: Double
        get() = sensor(Sensor.TYPE_ACCELEROMETER)?.minDelay?.takeIf { it > 0 }?.let { 1e6 / it } ?: RATE

    /** Readings at 100 Hz while collected. In demo mode they come from [MotionSimulator] acting out [scenario]. */
    fun samples(scenario: MotionScenario = MotionScenario.HANDHELD): Flow<MotionSample> =
        if (AppEnvironment.isSimulated) simulated(scenario) else real()

    private fun simulated(scenario: MotionScenario): Flow<MotionSample> = flow {
        val start = System.nanoTime()
        val simulator = MotionSimulator()
        while (true) {
            val t = (System.nanoTime() - start) / 1e9
            // Catch up in 10 ms steps so the sample rate stays at 100 Hz.
            while (simulator.time + 0.01 <= t) emit(simulator.next(scenario))
            delay(10)
        }
    }

    private fun real(): Flow<MotionSample> = callbackFlow {
        val accel = sensor(Sensor.TYPE_ACCELEROMETER)
        if (accel == null) {
            close()
            return@callbackFlow
        }
        val gravitySensor = sensor(Sensor.TYPE_GRAVITY)
        val gyro = sensor(Sensor.TYPE_GYROSCOPE)
        val magnetic = sensor(Sensor.TYPE_MAGNETIC_FIELD)
        val rotation = sensor(Sensor.TYPE_ROTATION_VECTOR)

        var gravityUp: Vec3? = null // m/s², Android's sign (up when at rest)
        var lowPassGravity: Vec3? = null
        var rate = Vec3.ZERO
        var field = Vec3.ZERO
        var fieldAccuracy = -1
        var attitude = Vec3.ZERO
        var heading: Double? = null
        val matrix = FloatArray(9)
        val remapped = FloatArray(9)
        val orientation = FloatArray(3)

        val listener = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                val v = Vec3(e.values[0].toDouble(), e.values[1].toDouble(), e.values[2].toDouble())
                when (e.sensor.type) {
                    Sensor.TYPE_GRAVITY -> gravityUp = v
                    Sensor.TYPE_GYROSCOPE -> rate = v
                    Sensor.TYPE_MAGNETIC_FIELD -> field = v
                    Sensor.TYPE_ROTATION_VECTOR -> {
                        SensorManager.getRotationMatrixFromVector(matrix, e.values)
                        SensorManager.getOrientation(matrix, orientation)
                        // Apple-style attitude: roll about y, pitch about x (top up positive), yaw counter-clockwise.
                        attitude = Vec3(orientation[2].toDouble(), -orientation[1].toDouble(), -orientation[0].toDouble())
                        // Heading of the top edge when lying flat; of the back camera when held upright.
                        val upright = kotlin.math.abs(matrix[8]) < 0.5
                        heading = if (upright) {
                            SensorManager.remapCoordinateSystem(matrix, SensorManager.AXIS_X, SensorManager.AXIS_Z, remapped)
                            SensorManager.getOrientation(remapped, orientation)
                            normalizeDegrees(orientation[0].toDouble().degrees)
                        } else {
                            normalizeDegrees(orientation[0].toDouble().degrees)
                        }
                    }
                    Sensor.TYPE_ACCELEROMETER -> {
                        val g = gravityUp ?: run {
                            // No gravity sensor: a 0.2 s low-pass of the accelerometer.
                            val lp = lowPassGravity?.let { it + (v - it) * 0.05 } ?: v
                            lowPassGravity = lp
                            lp
                        }
                        trySend(
                            MotionSample(
                                time = e.timestamp / 1e9,
                                gravity = -g / G0,
                                linearAcceleration = (v - g) / G0,
                                rotationRate = rate,
                                attitude = attitude,
                                magneticField = field,
                                magneticAccuracy = fieldAccuracy,
                                heading = if (rotation != null) heading else null,
                            ),
                        )
                    }
                }
            }

            override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) {
                if (sensor.type == Sensor.TYPE_MAGNETIC_FIELD) {
                    fieldAccuracy = when (accuracy) {
                        SensorManager.SENSOR_STATUS_ACCURACY_HIGH -> 2
                        SensorManager.SENSOR_STATUS_ACCURACY_MEDIUM -> 1
                        SensorManager.SENSOR_STATUS_ACCURACY_LOW -> 0
                        else -> -1
                    }
                }
            }
        }
        val period = (1e6 / RATE).toInt()
        listOfNotNull(gravitySensor, gyro, magnetic, rotation, accel).forEach { manager.registerListener(listener, it, period) }
        awaitClose { manager.unregisterListener(listener) }
    }.buffer(Channel.UNLIMITED)

    /**
     * Raw accelerometer at the fastest rate the phone allows (about 400 Hz on the Xiaomi 14, with
     * the high-sampling-rate permission): time in s and specific force in g. Demo mode: the vibration scenario at 400 Hz.
     */
    fun fastAccelerometer(): Flow<Pair<Double, Vec3>> =
        if (AppEnvironment.isSimulated) {
            flow {
                val start = System.nanoTime()
                var n = 0L
                val noise = SignalGenerator(waveform = Waveform.WHITE_NOISE, amplitude = 1.0)
                while (true) {
                    val t = (System.nanoTime() - start) / 1e9
                    while ((n + 1) / 400.0 <= t) {
                        n++
                        val s = n / 400.0
                        val w = noise.render(3, 400.0)
                        val a = vibration(s) + Vec3(w[0] * 0.004, w[1] * 0.004, w[2] * 0.004)
                        emit(s to Vec3(a.x, a.y, 1 + a.z))
                    }
                    delay(10)
                }
            }
        } else {
            callbackFlow {
                val accel = sensor(Sensor.TYPE_ACCELEROMETER)
                if (accel == null) {
                    close()
                    return@callbackFlow
                }
                val listener = object : SensorEventListener {
                    override fun onSensorChanged(e: SensorEvent) {
                        trySend(e.timestamp / 1e9 to Vec3(e.values[0] / G0, e.values[1] / G0, e.values[2] / G0))
                    }

                    override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) {}
                }
                manager.registerListener(listener, accel, SensorManager.SENSOR_DELAY_FASTEST)
                awaitClose { manager.unregisterListener(listener) }
            }.buffer(Channel.UNLIMITED)
        }

    /** The washing-machine vibration of the demo, in g. */
    fun vibration(t: Double) = Vec3(
        0.01 * sin(2 * PI * 24.5 * t),
        0.006 * sin(2 * PI * 12.2 * t),
        0.05 * sin(2 * PI * 24.5 * t + 0.3) + 0.02 * sin(2 * PI * 49 * t) + 0.008 * sin(2 * PI * 137 * t),
    )
}

fun normalizeDegrees(d: Double): Double {
    val r = d % 360
    return if (r < 0) r + 360 else r
}

/** Generates believable motion data for demo mode, sample by sample at 100 Hz. */
class MotionSimulator {
    var time = 0.0
        private set
    private val noise = SignalGenerator(waveform = Waveform.WHITE_NOISE, amplitude = 1.0)
    private var previousAttitude = Vec3.ZERO
    private val dt = 0.01

    private fun n(scale: Double) = noise.render(1, 100.0)[0] * scale

    /** Gravity (pointing down) for a phone lying face up, tilted by roll (about y) and pitch (about x). */
    private fun gravity(roll: Double, pitch: Double) = Vec3(-sin(roll) * cos(pitch), -sin(pitch), -cos(roll) * cos(pitch))

    fun next(scenario: MotionScenario): MotionSample {
        time += dt
        val t = time
        var roll = 0.0
        var pitch = 0.0
        var yaw = 0.2 * t
        // The phone's own (physical) acceleration in g.
        var user = Vec3(n(0.004), n(0.004), n(0.004))
        val g: Vec3
        when (scenario) {
            MotionScenario.HANDHELD -> {
                roll = 3.0.radians * sin(0.31 * t) + 0.4.radians * sin(2.1 * t)
                pitch = 2.0.radians * sin(0.23 * t + 1)
                g = gravity(roll, pitch)
                user += Vec3(0.03 * sin(2 * PI * 1.3 * t), 0.02 * sin(2 * PI * 0.9 * t), 0.04 * sin(2 * PI * 1.7 * t))
            }
            MotionScenario.PENDULUM -> {
                // Phone hanging upright on a 1 m string, swinging in the screen plane.
                val period = Mechanics.pendulumPeriod(1.0, amplitude = 12.0.radians)
                val theta = 12.0.radians * exp(-0.01 * t) * cos(2 * PI * t / period)
                g = Vec3(sin(theta), -cos(theta), 0.0)
                roll = theta
                pitch = PI / 2
                yaw = 0.0
            }
            MotionScenario.SPRING -> {
                // Hanging upright, bouncing on a spring with a 0.8 s period.
                g = Vec3(0.0, -1.0, 0.0)
                pitch = PI / 2
                yaw = 0.0
                user = Vec3(user.x, user.y + 0.3 * exp(-0.03 * t) * sin(2 * PI * t / 0.8), user.z)
            }
            MotionScenario.FREE_FALL -> {
                // Lying flat; dropped every 5 s for 0.45 s, then a bump on the cushion.
                g = Vec3(0.0, 0.0, -1.0)
                val phase = t % 5
                if (phase > 2 && phase < 2.45) {
                    user = g + Vec3(n(0.02), n(0.02), n(0.02)) // falling: accelerating downwards at 1 g
                } else if (phase >= 2.45 && phase < 2.52) {
                    user = Vec3(0.0, 0.0, 2.5 * sin((phase - 2.45) / 0.07 * PI))
                }
            }
            MotionScenario.SLIDE -> {
                // A board tilted up slowly; the phone slides at 20° every 15 s.
                val phase = t % 15
                val angle = min(phase / 10, 1.0) * 20.0.radians
                pitch = angle
                g = gravity(0.0, angle)
                if (phase > 10.2 && phase < 11) {
                    val a = Mechanics.STANDARD_GRAVITY * (sin(20.0.radians) - 0.28 * cos(20.0.radians))
                    user = Vec3(user.x, user.y - a / Mechanics.STANDARD_GRAVITY, user.z) // down the slope is −y
                } else if (phase >= 11 && phase < 11.05) {
                    user = Vec3(user.x, user.y + 0.6, user.z)
                }
            }
            MotionScenario.SPIN -> {
                // Lying flat on a turntable at 33⅓ rpm.
                yaw = 2 * PI * (100.0 / 3 / 60) * t
                g = Vec3(0.0, 0.0, -1.0)
            }
            MotionScenario.VIBRATION -> {
                g = Vec3(0.0, 0.0, -1.0)
                user += MotionService.vibration(t)
            }
        }
        val attitude = Vec3(roll, pitch, yaw)
        var rate = (attitude - previousAttitude) / dt
        if (scenario == MotionScenario.PENDULUM) rate = Vec3(0.0, 0.0, rate.x) // swing is about the screen normal
        if (time <= dt) rate = Vec3.ZERO
        previousAttitude = attitude
        rate += Vec3(n(0.003), n(0.003), n(0.003))

        // Earth's field: 25 µT horizontal toward north, 40 µT down; rotated by yaw.
        val field = Vec3(25 * cos(yaw), -25 * sin(yaw), -40.0) + Vec3(n(0.3), n(0.3), n(0.3))
        val heading = normalizeDegrees((-yaw).degrees)
        return MotionSample(
            time = t, gravity = g, linearAcceleration = user, rotationRate = rate,
            attitude = Vec3(Inclinometer.wrap(roll.degrees), Inclinometer.wrap(pitch.degrees), Inclinometer.wrap(yaw.degrees)) * (PI / 180),
            magneticField = field, magneticAccuracy = 2, heading = heading,
        )
    }
}
