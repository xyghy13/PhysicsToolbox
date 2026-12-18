package dev.local.physicstoolbox.home

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Air
import androidx.compose.material.icons.filled.Architecture
import androidx.compose.material.icons.filled.ChangeHistory
import androidx.compose.material.icons.filled.Colorize
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.Expand
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.SatelliteAlt
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Straighten
import androidx.compose.material.icons.filled.Terrain
import androidx.compose.material.icons.filled._360
import androidx.compose.material.icons.filled.Timelapse
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.TripOrigin
import androidx.compose.material.icons.filled.VerticalAlignBottom
import androidx.compose.material.icons.filled.Vibration
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import dev.local.physicstoolbox.ui.Palette
import dev.local.physicstoolbox.ui.en

enum class ToolCategory(val title: String, val tint: Color) {
    MOTION(en("Motion"), Palette.orange),
    ENVIRONMENT(en("Environment"), Palette.teal),
    SOUND(en("Sound"), Palette.pink),
    CAMERA(en("Camera & AR"), Palette.indigo),
    LABS(en("Physics Labs"), Palette.green),
}

/** Hardware a tool needs. */
enum class Capability { MOTION, MAGNETOMETER, BAROMETER, LOCATION, HEADING, MICROPHONE, SPEAKER, CAMERA, TORCH, AR_TRACKING }

/**
 * Every tool. Titles and subtitles are English keys for [tr]; `id` matches the iOS `ToolID` raw
 * values, so `--es tool <id>` takes the same names as `-OpenTool <id>` there.
 */
enum class ToolID(
    val id: String,
    val category: ToolCategory,
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val requirements: List<Capability>,
) {
    LEVEL("level", ToolCategory.MOTION, en("Bubble Level"), en("Tilt in two axes or on an edge"), Icons.Filled.TripOrigin, listOf(Capability.MOTION)),
    PROTRACTOR("protractor", ToolCategory.MOTION, en("Protractor"), en("Angles by tilting the phone"), Icons.Filled.Architecture, listOf(Capability.MOTION)),
    G_FORCE("gForce", ToolCategory.MOTION, en("G-Force Meter"), en("Acceleration in three axes"), Icons.Filled.Speed, listOf(Capability.MOTION)),
    GYROSCOPE("gyroscope", ToolCategory.MOTION, en("Gyroscope"), en("Rotation rate and RPM"), Icons.Filled._360, listOf(Capability.MOTION)),
    COMPASS("compass", ToolCategory.ENVIRONMENT, en("Compass"), en("Magnetic and true heading"), Icons.Filled.Explore, listOf(Capability.HEADING)),
    MAGNETOMETER("magnetometer", ToolCategory.ENVIRONMENT, en("Magnetometer"), en("Magnetic field and metal finder"), Icons.Filled.Sensors, listOf(Capability.MAGNETOMETER)),
    BAROMETER("barometer", ToolCategory.ENVIRONMENT, en("Barometer"), en("Air pressure and its trend"), Icons.Filled.Air, listOf(Capability.BAROMETER)),
    ALTIMETER("altimeter", ToolCategory.ENVIRONMENT, en("Altimeter"), en("Height change and floors"), Icons.Filled.Terrain, listOf(Capability.BAROMETER)),
    GPS("gps", ToolCategory.ENVIRONMENT, en("GPS Speedometer"), en("Speed, position and distance"), Icons.Filled.SatelliteAlt, listOf(Capability.LOCATION)),
    SOUND_METER("soundMeter", ToolCategory.SOUND, en("Sound Level Meter"), en("dB(A), dB(C), Leq and max"), Icons.AutoMirrored.Filled.VolumeUp, listOf(Capability.MICROPHONE)),
    SPECTRUM("spectrum", ToolCategory.SOUND, en("Spectrum Analyzer"), en("Frequencies and spectrogram"), Icons.Filled.Equalizer, listOf(Capability.MICROPHONE)),
    OSCILLOSCOPE("oscilloscope", ToolCategory.SOUND, en("Oscilloscope"), en("Live sound waveform"), Icons.AutoMirrored.Filled.ShowChart, listOf(Capability.MICROPHONE)),
    TUNER("tuner", ToolCategory.SOUND, en("Tuner"), en("Pitch, note and cents"), Icons.Filled.MusicNote, listOf(Capability.MICROPHONE)),
    TONE_GENERATOR("toneGenerator", ToolCategory.SOUND, en("Tone Generator"), en("Tones, noise and sweeps"), Icons.Filled.GraphicEq, listOf(Capability.SPEAKER)),
    ACOUSTIC_STOPWATCH("acousticStopwatch", ToolCategory.SOUND, en("Acoustic Stopwatch"), en("Timing started by a sound"), Icons.Filled.Timer, listOf(Capability.MICROPHONE)),
    AR_RULER("arRuler", ToolCategory.CAMERA, en("AR Ruler"), en("Distance, height, area, angle"), Icons.Filled.Straighten, listOf(Capability.CAMERA)),
    LIGHT_METER("lightMeter", ToolCategory.CAMERA, en("Light Meter"), en("Illuminance in lux"), Icons.Filled.WbSunny, emptyList()),
    COLOR_METER("colorMeter", ToolCategory.CAMERA, en("Color Meter"), en("RGB, hex and colour temperature"), Icons.Filled.Colorize, listOf(Capability.CAMERA)),
    STROBOSCOPE("stroboscope", ToolCategory.CAMERA, en("Stroboscope"), en("Flashing light for rotation"), Icons.Filled.FlashOn, emptyList()),
    PENDULUM("pendulum", ToolCategory.LABS, en("Pendulum Lab"), en("Period of a pendulum gives g"), Icons.Filled.Timelapse, listOf(Capability.MOTION)),
    SPRING("spring", ToolCategory.LABS, en("Spring Lab"), en("Oscillation gives the spring constant"), Icons.Filled.Expand, listOf(Capability.MOTION)),
    FRICTION("friction", ToolCategory.LABS, en("Friction Lab"), en("Sliding angle gives μ"), Icons.Filled.ChangeHistory, listOf(Capability.MOTION)),
    FREE_FALL("freeFall", ToolCategory.LABS, en("Free Fall Lab"), en("Drop time gives height"), Icons.Filled.VerticalAlignBottom, listOf(Capability.MOTION)),
    VIBROMETER("vibrometer", ToolCategory.LABS, en("Vibrometer"), en("Vibration frequency and strength"), Icons.Filled.Vibration, listOf(Capability.MOTION)),
    VIDEO_TRACKING("videoTracking", ToolCategory.LABS, en("Video Motion Tracking"), en("Track a ball in slow-motion video"), Icons.Filled.Videocam, emptyList()),
    ;

    val isAvailable: Boolean get() = requirements.all { DeviceCapabilities.has(it) }

    companion object {
        fun fromId(id: String): ToolID? = entries.firstOrNull { it.id.equals(id, ignoreCase = true) || it.name.equals(id, ignoreCase = true) }
    }
}

/** The help sheet of each tool: English keys for [tr]. Text that names iPhone hardware was rewritten for the Xiaomi 14. */
data class ToolHelp(val principle: String, val usage: String, val accuracy: String) {
    companion object {
        fun text(tool: ToolID): ToolHelp = when (tool) {
            ToolID.LEVEL -> ToolHelp(
                en("The accelerometer measures the direction of gravity. When the phone is level, gravity points straight through the screen; any tilt shows up as a sideways component."),
                en("Lay the phone on the surface, or stand it on one of its edges. Tap Zero on a surface you know is level to remove the phone's own offset (a camera bump or case tilts it)."),
                en("About 0.1° after zeroing. Readings settle within a quarter of a second."),
            )
            ToolID.PROTRACTOR -> ToolHelp(
                en("The angle between two directions of gravity relative to the phone is the angle the phone has turned through."),
                en("Put the phone against the first line or surface and tap Set Zero. Then turn it against the second one and read the angle."),
                en("About 0.1° for slow, steady positions."),
            )
            ToolID.G_FORCE -> ToolHelp(
                en("The accelerometer measures acceleration along three axes, including gravity (1 g = 9.81 m/s²). With gravity removed, it shows only the phone's own acceleration."),
                en("Watch the axes while you move, ride a lift, a car or a swing. Record to save the data as CSV."),
                en("About ±0.01 g. Updated 100 times per second, so vibrations faster than 50 Hz are not seen."),
            )
            ToolID.GYROSCOPE -> ToolHelp(
                en("The gyroscope measures how fast the phone rotates about each of its three axes."),
                en("Put the phone on a turntable, wheel or spinning chair to read its speed in RPM. Rotation about the screen's axis (z) is a turntable's rotation."),
                en("About ±0.5°/s. It saturates at about 2000°/s (333 rpm)."),
            )
            ToolID.COMPASS -> ToolHelp(
                en("The magnetometer measures Earth's magnetic field. Magnetic north comes from its horizontal direction; true north adds the local declination from your location."),
                en("Hold the phone flat, away from metal, magnets and electronics. If the accuracy is poor, move the phone in a figure of eight."),
                en("Usually within 5° after calibration; much worse near steel, speakers or cables."),
            )
            ToolID.MAGNETOMETER -> ToolHelp(
                en("The magnetometer measures the magnetic field in microtesla along three axes. Earth's field is 25–65 µT; magnets, steel and wires carrying current change it."),
                en("Tap Zero away from metal, then move the phone slowly over a wall or table: the change grows near steel studs, screws and magnets. Turn on the sound to hear it."),
                en("About ±1 µT. The phone removes its own field from the calibrated readings; uncalibrated readings include it."),
            )
            ToolID.BAROMETER -> ToolHelp(
                en("A pressure sensor measures the weight of the air above you. Pressure falls by about 0.12 hPa per metre of height, and changes with the weather."),
                en("Watch the trend over hours: falling pressure often means bad weather is coming, rising pressure means it's clearing up."),
                en("Absolute pressure within about ±1 hPa; changes as small as 0.01 hPa (10 cm of height) are visible."),
            )
            ToolID.ALTIMETER -> ToolHelp(
                en("Height changes come from changes in air pressure (about 12 Pa per metre). Height above sea level comes from GPS, when there is a fix."),
                en("Tap Reset at the start, then climb stairs or ride a lift. Set the floor height to count floors."),
                en("Relative height to about 0.1 m over a few minutes; weather slowly shifts it over hours."),
            )
            ToolID.GPS -> ToolHelp(
                en("Satellite positioning (GPS, Galileo, BeiDou and others, on two frequencies) gives position; speed comes from the Doppler shift of the satellite signals."),
                en("Use it outdoors with a clear view of the sky. Distance adds up the track while you move."),
                en("Position usually within 5 m outdoors; speed within about 0.5 km/h when moving steadily."),
            )
            ToolID.SOUND_METER -> ToolHelp(
                en("The microphone signal is filtered with a frequency weighting (A matches the ear's sensitivity at normal levels) and averaged with a time constant (Fast 125 ms, Slow 1 s)."),
                en("Point the bottom of the phone at the sound. Leq is the average level since Reset, Max the highest level. Calibrate the offset against a sound level meter or a 94 dB calibrator."),
                en("Uncalibrated, readings can be off by 5 dB or more. After calibration about ±2 dB from 30 to 110 dB. Very loud sounds clip the microphone."),
            )
            ToolID.SPECTRUM -> ToolHelp(
                en("A fast Fourier transform splits the microphone signal into its frequencies. The spectrogram shows how the spectrum changes over time."),
                en("Play or sing a note and look for its fundamental and harmonics. The strongest frequency is shown with its musical note."),
                en("Frequency resolution is the sample rate divided by the FFT size (about 12 Hz for 4096 points); the peak is interpolated to well below that."),
            )
            ToolID.OSCILLOSCOPE -> ToolHelp(
                en("The waveform is the microphone signal itself: air pressure against time. A trigger starts each sweep at the same point of the wave, so periodic sounds stand still."),
                en("Choose the time span to see a few periods. Tap Freeze to stop the picture. Try a tuning fork, a whistle or different vowels."),
                en("48,000 samples per second, so sounds up to about 20 kHz are captured."),
            )
            ToolID.TUNER -> ToolHelp(
                en("The YIN algorithm finds the repeating period of the sound, which gives its fundamental frequency even when harmonics are stronger."),
                en("Play one note at a time close to the phone. The needle shows how many cents (hundredths of a semitone) it is sharp or flat."),
                en("About ±1 cent for a steady tone above 80 Hz."),
            )
            ToolID.TONE_GENERATOR -> ToolHelp(
                en("The speaker plays a computed waveform. A sweep glides through frequencies, logarithmically so each octave takes the same time."),
                en("Use it for resonance in tubes and glasses, beats between two phones, the limits of your hearing, or standing waves. Start quietly."),
                en("Frequency is exact to the sample rate; the phone's speakers reproduce little below about 200 Hz."),
            )
            ToolID.ACOUSTIC_STOPWATCH -> ToolHelp(
                en("The stopwatch starts on the first loud sound and stops on the next one, timed to the audio sample (1/48,000 s)."),
                en("Set the threshold above the background noise. To measure the speed of sound, stand a known distance from a wall and time a clap's echo (twice the distance), or use two people clapping at two phones."),
                en("Timing to about 0.1 ms; the sound's own rise time matters more."),
            )
            ToolID.AR_RULER -> ToolHelp(
                en("ARCore tracks the phone's position using the camera and motion sensors, and finds surfaces. Points are placed where the centre of the screen meets a surface. Without ARCore, the rangefinder works out distance from the camera's tilt and its height above the floor."),
                en("Move the phone slowly until surfaces are found. Aim the cross at a point and tap Add. For height, put the first point on the floor, then aim at the top. For the rangefinder, enter the camera's height and aim at the foot of the object."),
                en("About 1 cm per metre on textured, well-lit surfaces; worse on blank walls and in the dark. (The Xiaomi 14 has no depth sensor.) The rangefinder is within a few percent up to about 5 m."),
            )
            ToolID.LIGHT_METER -> ToolHelp(
                en("The ambient light sensor next to the front camera measures illuminance in lux. The camera can estimate it instead, from its exposure: aperture, shutter time and ISO, assuming an average scene."),
                en("Hold the phone with the screen facing the light, without shading the top edge. Or switch to the camera and point it at the scene. Enter a reference meter's reading to calibrate."),
                en("The light sensor is within about ±15% for daylight and white LEDs after calibration. The camera estimate is within about ±20% after calibration and a factor of 2 without."),
            )
            ToolID.COLOR_METER -> ToolHelp(
                en("The camera averages the colour in the middle of the frame. White balance is fixed to daylight so colours of lights and surfaces are measured, not corrected."),
                en("Aim the cross at a surface or a light. Colour temperature is meaningful for white light only."),
                en("Camera colours are approximate; good for comparisons, not for colour matching."),
            )
            ToolID.STROBOSCOPE -> ToolHelp(
                en("A flashing light makes a rotating or vibrating object appear still when the flash rate matches its rotation rate (or a whole fraction of it)."),
                en("Shine the light on a fan or wheel and adjust the frequency until the object stands still. Its rate is the frequency (or a multiple of it)."),
                en("The torch can't switch faster than about 25 times a second, so use it for slow rotations. Avoid if flashing lights affect you."),
            )
            ToolID.PENDULUM -> ToolHelp(
                en("A pendulum's period depends on its length and gravity: T = 2π√(L/g). The gyroscope follows the swing, so the period and g can be measured."),
                en("Hang the phone on a string, measure the length from the pivot to the middle of the phone, and let it swing gently in one plane."),
                en("g within 1% with a well-measured length and small swings (under 15°)."),
            )
            ToolID.SPRING -> ToolHelp(
                en("A mass on a spring oscillates with period T = 2π√(m/k). The accelerometer gives the period; with the phone's mass this gives the spring constant k."),
                en("Hang the phone (in a bag if needed, and add its mass) from the spring, pull it down a little and let go."),
                en("About 2%. The spring's own mass makes k slightly too small; a third of the spring's mass can be added."),
            )
            ToolID.FRICTION -> ToolHelp(
                en("An object starts sliding when the slope's angle θ reaches tan θ = μs. While sliding, its acceleration a = g(sin θ − μk cos θ) gives the kinetic friction."),
                en("Put the phone (or the phone in a box) on a board and raise one end slowly. The angle is caught automatically when it starts to slide."),
                en("μ to about ±0.02. Raise the board slowly and smoothly."),
            )
            ToolID.FREE_FALL -> ToolHelp(
                en("In free fall the accelerometer reads almost zero. The time without gravity gives the height: h = ½gt² for a drop, h = gt²/8 for a throw."),
                en("Drop the phone only onto a soft cushion or bed, from a low height. Or toss it straight up a little and catch it."),
                en("Time to ±10 ms, so the height within a few percent for drops of half a metre or more."),
            )
            ToolID.VIBROMETER -> ToolHelp(
                en("The accelerometer records vibrations; a Fourier transform shows their frequencies."),
                en("Put the phone on a washing machine, a table or a bridge. The strongest frequency and the size of the vibration are shown."),
                en("Frequencies up to half the sample rate, which is shown (about 200 Hz on the Xiaomi 14). Faster vibrations appear at wrong, lower frequencies."),
            )
            ToolID.VIDEO_TRACKING -> ToolHelp(
                en("A slow-motion video (240 frames per second) records an object's position many times a second. Tracking its colour frame by frame gives position, velocity and acceleration."),
                en("Film from a tripod, side-on, with something of known length in the picture. Tap the object to pick its colour, set the scale with the two handles, then track."),
                en("Acceleration within a few percent when the object is clearly coloured against the background and the scale is accurate."),
            )
        }
    }
}
