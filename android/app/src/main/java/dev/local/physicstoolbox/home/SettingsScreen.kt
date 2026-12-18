package dev.local.physicstoolbox.home

import android.app.LocaleManager
import android.content.Context
import android.hardware.Sensor
import android.os.Build
import android.os.LocaleList
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.local.physicstoolbox.AppEnvironment
import dev.local.physicstoolbox.AppSettings
import dev.local.physicstoolbox.sensors.AudioInputService
import dev.local.physicstoolbox.sensors.MotionService
import dev.local.physicstoolbox.ui.Caption
import dev.local.physicstoolbox.ui.Card
import dev.local.physicstoolbox.ui.I18n
import dev.local.physicstoolbox.ui.LabeledSwitch
import dev.local.physicstoolbox.ui.Palette
import dev.local.physicstoolbox.ui.Stepper
import dev.local.physicstoolbox.ui.fixed
import dev.local.physicstoolbox.ui.tr

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var confirmReset by remember { mutableStateOf(false) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(tr("Settings")) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("Back")) } },
            )
        },
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Card(tr("Phone")) {
                AppSettings.PhoneModel.entries.forEach { model ->
                    RadioRow(phoneTitle(model), AppSettings.phoneModel == model) { AppSettings.updatePhoneModel(model) }
                }
                if (AppSettings.phoneModel == AppSettings.PhoneModel.CUSTOM) {
                    Stepper(
                        tr("Mass"), "${AppSettings.customMassGrams.fixed(0)} g",
                        onMinus = { AppSettings.updateCustomMass((AppSettings.customMassGrams - 1).coerceAtLeast(100.0)) },
                        onPlus = { AppSettings.updateCustomMass((AppSettings.customMassGrams + 1).coerceAtMost(400.0)) },
                    )
                }
                Caption(tr("The spring lab uses the phone's mass. Include the case if you leave it on."))
            }

            Card {
                LabeledSwitch(tr("Demo mode"), AppSettings.demoMode || AppEnvironment.isEmulator, enabled = !AppEnvironment.isEmulator) {
                    AppSettings.updateDemoMode(it)
                }
                Caption(tr("Replaces the sensors with generated signals, to try the tools without an experiment. Always on in the emulator."))
            }

            if (Build.VERSION.SDK_INT >= 33) {
                Card(tr("Language")) {
                    val manager = context.getSystemService(LocaleManager::class.java)
                    val current = manager.applicationLocales.toLanguageTags()
                    RadioRow(tr("System"), current.isEmpty()) { setLanguage(context, "") }
                    RadioRow("English", current.startsWith("en")) { setLanguage(context, "en") }
                    RadioRow("简体中文", current.startsWith("zh")) { setLanguage(context, "zh-Hans") }
                }
            }

            Card {
                TextButton(onClick = { confirmReset = true }) { Text(tr("Reset all calibrations"), color = Palette.red) }
                Caption(tr("Zero points of the level and protractor, the sound meter offset and the light meter factor."))
            }

            Card(tr("What the Xiaomi 14 can't measure")) {
                Text(tr("Temperature and humidity: the phone has no sensor apps can read. Use a Bluetooth thermometer."), style = MaterialTheme.typography.bodySmall)
                Text(tr("Weight: the screen doesn't sense pressure, so it can't be used as a scale."), style = MaterialTheme.typography.bodySmall)
                Text(tr("Depth: there is no LiDAR or time-of-flight camera, so the AR ruler tracks the camera image instead."), style = MaterialTheme.typography.bodySmall)
                Text(tr("Unlike the iPhone, the light sensor and the barometer can be read directly: the light meter shows real lux."), style = MaterialTheme.typography.bodySmall)
            }

            Card(tr("Sensors in this phone")) {
                val sensors = remember { MotionService.allSensors().sortedBy { it.type } }
                if (sensors.isEmpty()) Caption(tr("No sensors reported."))
                sensors.filter { it.type in interestingSensors }.forEach { s ->
                    Column {
                        Text(s.name, style = MaterialTheme.typography.bodyMedium)
                        val rate = if (s.minDelay > 0) "${(1e6 / s.minDelay).fixed(0)} Hz" else tr("on change")
                        Caption("${s.vendor} · ${tr("max")} $rate · ${tr("range")} ${s.maximumRange.toDouble().fixed(1)}")
                    }
                }
                Caption(trMicrophone())
            }
        }
    }
    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text(tr("Reset all calibrations?")) },
            confirmButton = {
                TextButton(onClick = { AppSettings.resetAllCalibrations(); confirmReset = false }) { Text(tr("Reset"), color = Palette.red) }
            },
            dismissButton = { TextButton(onClick = { confirmReset = false }) { Text(tr("Cancel")) } },
        )
    }
}

private val interestingSensors = setOf(
    Sensor.TYPE_ACCELEROMETER, Sensor.TYPE_GYROSCOPE, Sensor.TYPE_MAGNETIC_FIELD, Sensor.TYPE_PRESSURE,
    Sensor.TYPE_LIGHT, Sensor.TYPE_PROXIMITY, Sensor.TYPE_GRAVITY, Sensor.TYPE_LINEAR_ACCELERATION, Sensor.TYPE_ROTATION_VECTOR,
    Sensor.TYPE_AMBIENT_TEMPERATURE, Sensor.TYPE_RELATIVE_HUMIDITY,
)

private fun trMicrophone(): String =
    if (AudioInputService.supportsUnprocessed) tr("Microphone: unprocessed measurement input is available.") else tr("Microphone: no unprocessed input; the voice-recognition input is used.")

private fun phoneTitle(model: AppSettings.PhoneModel): String = when (model) {
    AppSettings.PhoneModel.XIAOMI_14 -> tr("Xiaomi 14 (193 g)")
    AppSettings.PhoneModel.XIAOMI_14_188 -> tr("Xiaomi 14, lighter version (188 g)")
    AppSettings.PhoneModel.CUSTOM -> tr("Custom")
}

private fun setLanguage(context: Context, tag: String) {
    if (Build.VERSION.SDK_INT < 33) return
    context.getSystemService(LocaleManager::class.java).applicationLocales =
        if (tag.isEmpty()) LocaleList.getEmptyLocaleList() else LocaleList.forLanguageTags(tag)
    I18n.load(context)
}

@Composable
private fun RadioRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(selected = selected, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Text(label)
    }
}
