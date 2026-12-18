package dev.local.physicstoolbox.home

import android.content.Context
import android.content.pm.PackageManager
import dev.local.physicstoolbox.AppEnvironment
import dev.local.physicstoolbox.sensors.MotionService

/** What this phone's hardware offers. In demo mode everything is simulated, so everything is there. */
object DeviceCapabilities {
    private lateinit var pm: PackageManager

    fun init(context: Context) {
        pm = context.packageManager
    }

    fun has(capability: Capability): Boolean {
        if (AppEnvironment.isSimulated) return true
        if (!::pm.isInitialized) return true
        return when (capability) {
            Capability.MOTION -> MotionService.isAvailable
            Capability.MAGNETOMETER -> MotionService.isMagnetometerAvailable
            Capability.HEADING -> MotionService.isHeadingAvailable
            Capability.BAROMETER -> MotionService.isBarometerAvailable
            Capability.LOCATION -> pm.hasSystemFeature(PackageManager.FEATURE_LOCATION_GPS)
            Capability.MICROPHONE -> pm.hasSystemFeature(PackageManager.FEATURE_MICROPHONE)
            Capability.SPEAKER -> true
            Capability.CAMERA -> pm.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)
            Capability.TORCH -> pm.hasSystemFeature(PackageManager.FEATURE_CAMERA_FLASH)
            Capability.AR_TRACKING -> pm.hasSystemFeature(PackageManager.FEATURE_CAMERA_AR)
        }
    }
}
