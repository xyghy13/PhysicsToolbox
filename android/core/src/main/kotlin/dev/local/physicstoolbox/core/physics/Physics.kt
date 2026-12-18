package dev.local.physicstoolbox.core.physics

import dev.local.physicstoolbox.core.signal.Statistics
import dev.local.physicstoolbox.core.signal.Vec3
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.math.tan

private fun log2(x: Double) = ln(x) / ln(2.0)

/** International Standard Atmosphere relations between pressure and altitude (troposphere). */
object Barometric {
    /** Standard sea-level pressure, hPa. */
    const val STANDARD_SEA_LEVEL_PRESSURE = 1013.25
    private const val SCALE_HEIGHT = 44_330.77 // m
    private const val EXPONENT = 0.190_263 // R·L / (g·M)

    /** Altitude in metres for a pressure in hPa. */
    fun altitude(pressure: Double, seaLevelPressure: Double = STANDARD_SEA_LEVEL_PRESSURE): Double =
        SCALE_HEIGHT * (1 - (pressure / seaLevelPressure).pow(EXPONENT))

    /** Pressure in hPa at an altitude in metres. */
    fun pressure(altitude: Double, seaLevelPressure: Double = STANDARD_SEA_LEVEL_PRESSURE): Double =
        seaLevelPressure * (1 - altitude / SCALE_HEIGHT).pow(1 / EXPONENT)

    /** Sea-level (QNH-style) pressure from a station pressure measured at a known altitude. */
    fun seaLevelPressure(stationPressure: Double, altitude: Double): Double =
        stationPressure / (1 - altitude / SCALE_HEIGHT).pow(1 / EXPONENT)

    /** Pressure change in hPa per 3 hours (the weather-forecast convention), from a linear fit. */
    fun tendency(times: DoubleArray, pressures: DoubleArray): Double? {
        if (times.isEmpty() || times.last() - times.first() < 60) return null
        val fit = Statistics.linearFit(times, pressures) ?: return null
        return fit.slope * 3 * 3600
    }

    /** Whole floors climbed for a height change. */
    fun floors(heightChange: Double, floorHeight: Double = 3.0): Int =
        if (floorHeight > 0) Math.round(heightChange / floorHeight).toInt() else 0

    /** Boiling point of water at a pressure (Antoine equation), °C. */
    fun boilingPoint(hPa: Double): Double = 1730.63 / (8.07131 - log10(hPa * 0.750_062)) - 233.426
}

object Mechanics {
    /** Standard gravity, m/s². */
    const val STANDARD_GRAVITY = 9.80665

    /**
     * g from a simple pendulum's length (m) and period (s). [amplitude] (radians, from the vertical)
     * applies the finite-amplitude correction T = T₀(1 + θ²/16 + 11θ⁴/3072).
     */
    fun pendulumGravity(length: Double, period: Double, amplitude: Double = 0.0): Double {
        val t0 = period / pendulumAmplitudeFactor(amplitude)
        return 4 * PI * PI * length / (t0 * t0)
    }

    fun pendulumPeriod(length: Double, gravity: Double = STANDARD_GRAVITY, amplitude: Double = 0.0): Double =
        2 * PI * sqrt(length / gravity) * pendulumAmplitudeFactor(amplitude)

    private fun pendulumAmplitudeFactor(theta: Double): Double {
        val t2 = theta * theta
        return 1 + t2 / 16 + 11 * t2 * t2 / 3072
    }

    /** Spring constant (N/m) from the oscillating mass (kg) and period (s): k = 4π²m/T². */
    fun springConstant(mass: Double, period: Double): Double = 4 * PI * PI * mass / (period * period)

    /** Coefficient of static friction from the angle (radians) at which sliding starts. */
    fun staticFriction(angle: Double): Double = tan(angle)

    /** Kinetic friction from the incline (radians) and acceleration down the slope (m/s²): a = g(sin θ − μ cos θ). */
    fun kineticFriction(angle: Double, acceleration: Double, gravity: Double = STANDARD_GRAVITY): Double =
        tan(angle) - acceleration / (gravity * kotlin.math.cos(angle))

    fun fallHeight(duration: Double, gravity: Double = STANDARD_GRAVITY): Double = 0.5 * gravity * duration * duration
    fun impactSpeed(duration: Double, gravity: Double = STANDARD_GRAVITY): Double = gravity * duration

    /** Revolutions per minute from an angular velocity in rad/s. */
    fun rpm(angularVelocity: Double): Double = abs(angularVelocity) * 60 / (2 * PI)

    fun centripetalAcceleration(angularVelocity: Double, radius: Double): Double = angularVelocity * angularVelocity * radius
}

/**
 * Tilt angles from the gravity vector in the device frame (x to the right, y to the top of the
 * screen, z out of the screen). `gravity` points DOWN, in g: a phone lying face up reads (0, 0, -1).
 * (That is the iOS Core Motion convention; Android's gravity sensor reads the opposite sign, and
 * MotionService converts.)
 */
object Inclinometer {
    const val DEGREES_PER_RADIAN = 180 / PI

    /** Whether the phone is lying closer to flat than to standing on an edge. */
    fun isFlat(g: Vec3): Boolean {
        val n = g.length
        return n > 0 && abs(g.z) / n > 0.7
    }

    /** Tilt of a phone lying roughly flat, degrees: x > 0 when the right edge is raised, y when the top is. */
    fun flatTilt(g: Vec3): Pair<Double, Double> {
        val down = if (g.z <= 0) -g.z else g.z // works face up or face down
        return Pair(atan2(-g.x, down) * DEGREES_PER_RADIAN, atan2(-g.y, down) * DEGREES_PER_RADIAN)
    }

    /** Angle between the screen and the horizontal plane, degrees (0 = flat). */
    fun inclination(g: Vec3): Double {
        val n = g.length
        if (n <= 0) return 0.0
        return acos(minOf(1.0, abs(g.z) / n)) * DEGREES_PER_RADIAN
    }

    /** Rotation in the screen plane, degrees, 0 upright in portrait, clockwise positive, -180...180. */
    fun screenRotation(g: Vec3): Double = atan2(g.x, -g.y) * DEGREES_PER_RADIAN

    /** For a phone standing on any edge: how far that edge is from level, degrees, clockwise positive. */
    fun edgeTilt(g: Vec3): Double {
        val rotation = screenRotation(g)
        return rotation - Math.round(rotation / 90).toDouble() * 90
    }

    /** Angle in degrees between two vectors. */
    fun angle(a: Vec3, b: Vec3): Double {
        val na = a.length
        val nb = b.length
        if (na <= 0 || nb <= 0) return 0.0
        return acos(((a dot b) / (na * nb)).coerceIn(-1.0, 1.0)) * DEGREES_PER_RADIAN
    }

    /** Wraps an angle in degrees into -180...180. */
    fun wrap(degrees: Double): Double {
        var d = degrees % 360
        if (d > 180) d -= 360
        if (d < -180) d += 360
        return d
    }

    /**
     * How far the back camera's line of sight points below the horizon, degrees (negative when
     * aiming up). The back camera looks along -z of the device.
     */
    fun cameraDepression(g: Vec3): Double {
        val n = g.length
        if (n <= 0) return 0.0
        val s = (-g.z / n).coerceIn(-1.0, 1.0)
        return Math.toDegrees(kotlin.math.asin(s))
    }
}

/**
 * Distance and height with no AR: the phone held at a known height, aimed with the back camera.
 * The angle below the horizon to the foot of an object gives its distance; the angle to its top
 * then gives its height.
 */
object Rangefinder {
    /** Horizontal distance (m) to a point on the floor seen [depression] degrees below the horizon. */
    fun distance(cameraHeight: Double, depression: Double): Double? {
        if (depression <= 0.5) return null
        return cameraHeight / tan(Math.toRadians(depression))
    }

    /** Height (m) of a point at horizontal [distance] seen [depression] degrees below the horizon. */
    fun height(cameraHeight: Double, distance: Double, depression: Double): Double =
        cameraHeight - distance * tan(Math.toRadians(depression.coerceIn(-89.0, 89.0)))
}

/**
 * Light level from camera exposure, for phones (or a front camera) where the ambient light sensor
 * isn't usable: reads the camera's auto-exposure (aperture, shutter, ISO) instead.
 */
object Photometry {
    /** Incident-light meter calibration constant C (ISO 2720, flat receptor ≈ 250). */
    const val INCIDENT_CALIBRATION = 250.0

    /** Exposure value at ISO 100: EV₁₀₀ = log₂(N²/t) − log₂(S/100). */
    fun ev100(aperture: Double, exposureDuration: Double, iso: Double): Double =
        log2(aperture * aperture / exposureDuration) - log2(iso / 100)

    /** Corrects the camera's exposure using the frame's mean linear luminance; auto-exposure aims at ~18 % grey. */
    fun sceneEV100(cameraEV100: Double, meanLinearLuminance: Double, target: Double = 0.18): Double =
        if (meanLinearLuminance > 0) cameraEV100 + log2(meanLinearLuminance / target) else cameraEV100

    /** Estimated illuminance in lux for an EV at ISO 100: E = C/100 · 2^EV, times [calibration]. */
    fun illuminance(ev100: Double, calibration: Double = 1.0): Double =
        INCIDENT_CALIBRATION / 100 * 2.0.pow(ev100) * calibration

    fun ev100(illuminance: Double): Double = log2(illuminance * 100 / INCIDENT_CALIBRATION)

    /** Shutter time (s) a camera at ISO 100 and the given aperture would need for this EV. */
    fun exposureDuration(ev100: Double, aperture: Double): Double = aperture * aperture / 2.0.pow(ev100)
}

/** An sRGB colour with components in 0...1 (gamma-encoded, as cameras and screens use). */
data class RGBColor(val red: Double, val green: Double, val blue: Double) {
    private fun byte(v: Double) = (v.coerceIn(0.0, 1.0) * 255).roundToInt()

    val hex: String get() = String.format(java.util.Locale.ROOT, "#%02X%02X%02X", byte(red), byte(green), byte(blue))
    val rgb8: Triple<Int, Int, Int> get() = Triple(byte(red), byte(green), byte(blue))

    /** Hue in degrees (0...360), saturation and value in 0...1. */
    val hsv: Triple<Double, Double, Double>
        get() {
            val maxC = maxOf(red, green, blue)
            val minC = minOf(red, green, blue)
            val delta = maxC - minC
            var hue = 0.0
            if (delta > 0) {
                hue = when (maxC) {
                    red -> 60 * (((green - blue) / delta) % 6)
                    green -> 60 * ((blue - red) / delta + 2)
                    else -> 60 * ((red - green) / delta + 4)
                }
            }
            if (hue < 0) hue += 360
            return Triple(hue, if (maxC > 0) delta / maxC else 0.0, maxC)
        }

    val linear: Vec3 get() = Vec3(linearize(red), linearize(green), linearize(blue))

    /** CIE XYZ (D65), Y = relative luminance. */
    val xyz: Vec3
        get() {
            val l = linear
            return Vec3(
                0.4124 * l.x + 0.3576 * l.y + 0.1805 * l.z,
                0.2126 * l.x + 0.7152 * l.y + 0.0722 * l.z,
                0.0193 * l.x + 0.1192 * l.y + 0.9505 * l.z,
            )
        }

    val luminance: Double get() = xyz.y

    /** CIE 1931 chromaticity. */
    val chromaticity: Pair<Double, Double>?
        get() {
            val v = xyz
            val sum = v.x + v.y + v.z
            if (sum <= 1e-9) return null
            return Pair(v.x / sum, v.y / sum)
        }

    /** Correlated colour temperature in kelvin (McCamy). Meaningful for near-white light, about 2000–12000 K. */
    val correlatedColorTemperature: Double?
        get() {
            val c = chromaticity ?: return null
            if (c.second == 0.1858) return null
            val n = (c.first - 0.3320) / (0.1858 - c.second)
            val cct = 449 * n * n * n + 3525 * n * n + 6823.3 * n + 5520.33
            return if (cct.isFinite() && cct > 0) cct else null
        }

    companion object {
        fun fromBytes(r: Int, g: Int, b: Int) = RGBColor(r / 255.0, g / 255.0, b / 255.0)

        fun linearize(c: Double): Double = if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)

        fun fromHsv(hue: Double, saturation: Double, value: Double): RGBColor {
            val c = value * saturation
            val x = c * (1 - abs((hue / 60) % 2 - 1))
            val m = value - c
            val (r, g, b) = when {
                hue < 60 -> Triple(c, x, 0.0)
                hue < 120 -> Triple(x, c, 0.0)
                hue < 180 -> Triple(0.0, c, x)
                hue < 240 -> Triple(0.0, x, c)
                hue < 300 -> Triple(x, 0.0, c)
                else -> Triple(c, 0.0, x)
            }
            return RGBColor(r + m, g + m, b + m)
        }
    }
}
