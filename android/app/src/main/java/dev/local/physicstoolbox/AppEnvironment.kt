package dev.local.physicstoolbox

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import dev.local.physicstoolbox.home.ToolID

/**
 * Launch options and simulation, from intent extras so headless checks work with `adb shell am start`:
 *   --es tool <id>        open one tool (ids are ToolID.id: level, soundMeter, videoTracking, …),
 *                         or "settings" for the settings screen
 *   --ez simulate true    generated sensor data on a real phone (false: real sensors on the emulator)
 *   --ez autoDemo true    tools that need taps run their demo alone; the video lab tracks the sample
 *                         clip and logs "VideoTracking: … ay -9.806 …" (logcat tag PhysicsToolbox)
 */
object AppEnvironment {
    const val LOG_TAG = "PhysicsToolbox"

    val isEmulator: Boolean by lazy {
        Build.FINGERPRINT.startsWith("generic") || Build.FINGERPRINT.contains("emulator") ||
            Build.HARDWARE == "ranchu" || Build.HARDWARE == "goldfish" || Build.PRODUCT.contains("sdk")
    }

    private var simulateOverride: Boolean? = null
    var initialTool: ToolID? = null
        private set
    var autoDemo = false
        private set
    private var openSettings = false

    fun applyIntent(intent: Intent?) {
        intent ?: return
        if (intent.hasExtra("simulate")) simulateOverride = intent.getBooleanExtra("simulate", false)
        if (intent.hasExtra("autoDemo")) autoDemo = intent.getBooleanExtra("autoDemo", false)
        val tool = intent.getStringExtra("tool")
        openSettings = tool == "settings"
        initialTool = tool?.let { ToolID.fromId(it) }
    }

    fun consumeInitialTool(): ToolID? = initialTool.also { initialTool = null }

    fun consumeOpenSettings(): Boolean = openSettings.also { openSettings = false }

    /**
     * Sensors are replaced with generated signals: on the emulator (its sensors don't move), on a
     * phone with `--ez simulate true` or the demo mode setting.
     */
    val isSimulated: Boolean
        get() = simulateOverride ?: (isEmulator || AppSettings.demoMode)
}

/** App-wide settings and calibration storage. */
object AppSettings {
    private lateinit var prefs: SharedPreferences

    enum class PhoneModel(val id: String, val grams: Double?) {
        XIAOMI_14("xiaomi14", 193.0),
        XIAOMI_14_188("xiaomi14_188", 188.0),
        CUSTOM("custom", null),
    }

    var demoMode by mutableStateOf(false)
        private set
    var phoneModel by mutableStateOf(PhoneModel.XIAOMI_14)
        private set
    var customMassGrams by mutableStateOf(200.0)
        private set
    var favorites by mutableStateOf(listOf<String>())
        private set

    fun init(context: Context) {
        if (::prefs.isInitialized) return
        prefs = context.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)
        demoMode = prefs.getBoolean("demoMode", false)
        phoneModel = PhoneModel.entries.firstOrNull { it.id == prefs.getString("phoneModel", null) } ?: PhoneModel.XIAOMI_14
        customMassGrams = prefs.getFloat("customPhoneMassGrams", 200f).toDouble()
        favorites = prefs.getString("favoriteTools", "")!!.split(',').filter { it.isNotEmpty() }
    }

    fun updateDemoMode(on: Boolean) {
        demoMode = on
        prefs.edit { putBoolean("demoMode", on) }
    }

    fun updatePhoneModel(model: PhoneModel) {
        phoneModel = model
        prefs.edit { putString("phoneModel", model.id) }
    }

    fun updateCustomMass(grams: Double) {
        customMassGrams = grams
        prefs.edit { putFloat("customPhoneMassGrams", grams.toFloat()) }
    }

    fun toggleFavorite(id: String) {
        favorites = if (id in favorites) favorites - id else favorites + id
        prefs.edit { putString("favoriteTools", favorites.joinToString(",")) }
    }

    /** Mass of the phone in kg (with any case, if the custom value includes it). */
    val phoneMass: Double
        get() = (phoneModel.grams ?: customMassGrams.takeIf { it > 0 } ?: 193.0) / 1000

    fun calibration(key: String, default: Double): Double =
        if (::prefs.isInitialized && prefs.contains("calibration.$key")) {
            java.lang.Double.longBitsToDouble(prefs.getLong("calibration.$key", 0))
        } else default

    fun setCalibration(key: String, value: Double?) {
        prefs.edit {
            if (value != null) putLong("calibration.$key", java.lang.Double.doubleToRawLongBits(value)) else remove("calibration.$key")
        }
    }

    fun resetAllCalibrations() {
        prefs.edit { prefs.all.keys.filter { it.startsWith("calibration.") }.forEach { remove(it) } }
    }

    fun string(key: String, default: String): String = prefs.getString(key, default) ?: default
    fun setString(key: String, value: String) = prefs.edit { putString(key, value) }
}
