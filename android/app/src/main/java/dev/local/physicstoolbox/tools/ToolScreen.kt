package dev.local.physicstoolbox.tools

import androidx.compose.runtime.Composable
import dev.local.physicstoolbox.home.ToolID

/** The screen of one tool. */
@Composable
fun ToolScreen(tool: ToolID, onBack: () -> Unit) {
    when (tool) {
        ToolID.LEVEL -> LevelTool(onBack)
        ToolID.PROTRACTOR -> ProtractorTool(onBack)
        ToolID.G_FORCE -> GForceTool(onBack)
        ToolID.GYROSCOPE -> GyroscopeTool(onBack)
        ToolID.COMPASS -> CompassTool(onBack)
        ToolID.MAGNETOMETER -> MagnetometerTool(onBack)
        ToolID.BAROMETER -> BarometerTool(onBack)
        ToolID.ALTIMETER -> AltimeterTool(onBack)
        ToolID.GPS -> GPSTool(onBack)
        ToolID.SOUND_METER -> SoundMeterTool(onBack)
        ToolID.SPECTRUM -> SpectrumTool(onBack)
        ToolID.OSCILLOSCOPE -> OscilloscopeTool(onBack)
        ToolID.TUNER -> TunerTool(onBack)
        ToolID.TONE_GENERATOR -> ToneGeneratorTool(onBack)
        ToolID.ACOUSTIC_STOPWATCH -> AcousticStopwatchTool(onBack)
        ToolID.AR_RULER -> ARRulerTool(onBack)
        ToolID.LIGHT_METER -> LightMeterTool(onBack)
        ToolID.COLOR_METER -> ColorMeterTool(onBack)
        ToolID.STROBOSCOPE -> StroboscopeTool(onBack)
        ToolID.PENDULUM -> PendulumLab(onBack)
        ToolID.SPRING -> SpringLab(onBack)
        ToolID.FRICTION -> FrictionLab(onBack)
        ToolID.FREE_FALL -> FreeFallLab(onBack)
        ToolID.VIBROMETER -> VibrometerTool(onBack)
        ToolID.VIDEO_TRACKING -> VideoTrackingLab(onBack)
    }
}
