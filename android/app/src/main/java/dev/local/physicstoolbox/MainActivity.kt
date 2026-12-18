package dev.local.physicstoolbox

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import dev.local.physicstoolbox.home.DeviceCapabilities
import dev.local.physicstoolbox.home.HomeScreen
import dev.local.physicstoolbox.home.SettingsScreen
import dev.local.physicstoolbox.home.ToolID
import dev.local.physicstoolbox.sensors.AudioInputService
import dev.local.physicstoolbox.sensors.LightSensorService
import dev.local.physicstoolbox.sensors.LocationService
import dev.local.physicstoolbox.sensors.MotionService
import dev.local.physicstoolbox.sensors.PressureService
import dev.local.physicstoolbox.tools.ToolScreen
import dev.local.physicstoolbox.ui.I18n
import dev.local.physicstoolbox.ui.PhysicsTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        initServices(this)
        I18n.load(this)
        AppEnvironment.applyIntent(intent)
        val launchTool = if (savedInstanceState == null) AppEnvironment.consumeInitialTool() else null
        val launchSettings = savedInstanceState == null && AppEnvironment.consumeOpenSettings()
        Log.i(AppEnvironment.LOG_TAG, "start: simulated=${AppEnvironment.isSimulated} emulator=${AppEnvironment.isEmulator} tool=${launchTool?.id}")
        setContent {
            PhysicsTheme {
                AppRoot(launchTool, launchSettings)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        AppEnvironment.applyIntent(intent)
        recreate()
    }

    companion object {
        fun initServices(context: Context) {
            val app = context.applicationContext
            AppSettings.init(app)
            MotionService.init(app)
            PressureService.init(app)
            LocationService.init(app)
            LightSensorService.init(app)
            AudioInputService.init(app)
            DeviceCapabilities.init(app)
        }
    }
}

@Composable
private fun AppRoot(launchTool: ToolID?, launchSettings: Boolean) {
    var toolId by rememberSaveable { mutableStateOf(launchTool?.id) }
    var showSettings by rememberSaveable { mutableStateOf(launchSettings) }
    val tool = toolId?.let { ToolID.fromId(it) }
    BackHandler(enabled = tool != null || showSettings) {
        if (showSettings) showSettings = false else toolId = null
    }
    val screen = when {
        showSettings -> "settings"
        tool != null -> tool.id
        else -> "home"
    }
    AnimatedContent(screen, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "screen") { current ->
        when (current) {
            "settings" -> SettingsScreen(onBack = { showSettings = false })
            "home" -> HomeScreen(onOpen = { toolId = it.id }, onSettings = { showSettings = true })
            else -> ToolID.fromId(current)?.let { ToolScreen(it, onBack = { toolId = null }) }
        }
    }
}
