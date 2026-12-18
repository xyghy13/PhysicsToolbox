package dev.local.physicstoolbox.core.signal

import kotlin.math.sqrt

/** A 3-vector in a sensor or world frame. */
data class Vec3(val x: Double, val y: Double, val z: Double) {
    operator fun plus(o: Vec3) = Vec3(x + o.x, y + o.y, z + o.z)
    operator fun minus(o: Vec3) = Vec3(x - o.x, y - o.y, z - o.z)
    operator fun times(k: Double) = Vec3(x * k, y * k, z * k)
    operator fun div(k: Double) = Vec3(x / k, y / k, z / k)
    operator fun unaryMinus() = Vec3(-x, -y, -z)
    operator fun get(i: Int) = when (i) {
        0 -> x
        1 -> y
        else -> z
    }

    infix fun dot(o: Vec3) = x * o.x + y * o.y + z * o.z
    infix fun cross(o: Vec3) = Vec3(y * o.z - z * o.y, z * o.x - x * o.z, x * o.y - y * o.x)
    val length: Double get() = sqrt(x * x + y * y + z * z)
    fun normalized(): Vec3 = length.let { if (it > 0) this / it else this }
    fun distance(o: Vec3) = (this - o).length

    companion object {
        val ZERO = Vec3(0.0, 0.0, 0.0)
    }
}
