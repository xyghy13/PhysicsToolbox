import Foundation

/// The "How it works" sheet of each tool.
struct ToolHelp {
    var principle: LocalizedStringResource
    var usage: LocalizedStringResource
    var accuracy: LocalizedStringResource

    static func text(for tool: ToolID) -> ToolHelp {
        switch tool {
        case .level:
            ToolHelp(principle: "The accelerometer measures the direction of gravity. When the phone is level, gravity points straight through the screen; any tilt shows up as a sideways component.",
                     usage: "Lay the phone on the surface, or stand it on one of its edges. Tap Zero on a surface you know is level to remove the phone's own offset (a camera bump or case tilts it).",
                     accuracy: "About 0.1° after zeroing. Readings settle within a quarter of a second.")
        case .protractor:
            ToolHelp(principle: "The angle between two directions of gravity relative to the phone is the angle the phone has turned through.",
                     usage: "Put the phone against the first line or surface and tap Set Zero. Then turn it against the second one and read the angle.",
                     accuracy: "About 0.1° for slow, steady positions.")
        case .gForce:
            ToolHelp(principle: "The accelerometer measures acceleration along three axes, including gravity (1 g = 9.81 m/s²). With gravity removed, it shows only the phone's own acceleration.",
                     usage: "Watch the axes while you move, ride a lift, a car or a swing. Record to save the data as CSV.",
                     accuracy: "About ±0.01 g. Updated 100 times per second, so vibrations faster than 50 Hz are not seen.")
        case .gyroscope:
            ToolHelp(principle: "The gyroscope measures how fast the phone rotates about each of its three axes.",
                     usage: "Put the phone on a turntable, wheel or spinning chair to read its speed in RPM. Rotation about the screen's axis (z) is a turntable's rotation.",
                     accuracy: "About ±0.5°/s. It saturates at about 2000°/s (333 rpm).")
        case .compass:
            ToolHelp(principle: "The magnetometer measures Earth's magnetic field. Magnetic north comes from its horizontal direction; true north adds the local declination from your location.",
                     usage: "Hold the phone flat, away from metal, magnets and electronics. If the accuracy is poor, move the phone in a figure of eight.",
                     accuracy: "Usually within 5° after calibration; much worse near steel, speakers or cables.")
        case .magnetometer:
            ToolHelp(principle: "The magnetometer measures the magnetic field in microtesla along three axes. Earth's field is 25–65 µT; magnets, steel and wires carrying current change it.",
                     usage: "Tap Zero away from metal, then move the phone slowly over a wall or table: the change grows near steel studs, screws and magnets. Turn on the sound to hear it.",
                     accuracy: "About ±1 µT. Readings from the uncalibrated sensor include the phone's own field.")
        case .barometer:
            ToolHelp(principle: "A pressure sensor measures the weight of the air above you. Pressure falls by about 0.12 hPa per metre of height, and changes with the weather.",
                     usage: "Watch the trend over hours: falling pressure often means bad weather is coming, rising pressure means it's clearing up.",
                     accuracy: "Absolute pressure within about ±1 hPa; changes as small as 0.01 hPa (10 cm of height) are visible.")
        case .altimeter:
            ToolHelp(principle: "Height changes come from changes in air pressure (about 12 Pa per metre). Height above sea level comes from GPS combined with the barometer.",
                     usage: "Tap Reset at the start, then climb stairs or ride a lift. Set the floor height to count floors.",
                     accuracy: "Relative height to about 0.1 m over a few minutes; weather slowly shifts it over hours.")
        case .gps:
            ToolHelp(principle: "Satellite positioning (GPS, Galileo, BeiDou and others, on two frequencies) gives position; speed comes from the Doppler shift of the satellite signals.",
                     usage: "Use it outdoors with a clear view of the sky. Distance adds up the track while you move.",
                     accuracy: "Position usually within 5 m outdoors; speed within about 0.5 km/h when moving steadily.")
        case .soundMeter:
            ToolHelp(principle: "The microphone signal is filtered with a frequency weighting (A matches the ear's sensitivity at normal levels) and averaged with a time constant (Fast 125 ms, Slow 1 s).",
                     usage: "Point the bottom of the phone at the sound. Leq is the average level since Reset, Max the highest level. Calibrate the offset against a sound level meter or a 94 dB calibrator.",
                     accuracy: "Uncalibrated, readings can be off by 5 dB or more. After calibration about ±2 dB from 30 to 110 dB. Very loud sounds clip the microphone.")
        case .spectrum:
            ToolHelp(principle: "A fast Fourier transform splits the microphone signal into its frequencies. The spectrogram shows how the spectrum changes over time.",
                     usage: "Play or sing a note and look for its fundamental and harmonics. The strongest frequency is shown with its musical note.",
                     accuracy: "Frequency resolution is the sample rate divided by the FFT size (about 12 Hz for 4096 points); the peak is interpolated to well below that.")
        case .oscilloscope:
            ToolHelp(principle: "The waveform is the microphone signal itself: air pressure against time. A trigger starts each sweep at the same point of the wave, so periodic sounds stand still.",
                     usage: "Choose the time span to see a few periods. Tap Freeze to stop the picture. Try a tuning fork, a whistle or different vowels.",
                     accuracy: "48,000 samples per second, so sounds up to about 20 kHz are captured.")
        case .tuner:
            ToolHelp(principle: "The YIN algorithm finds the repeating period of the sound, which gives its fundamental frequency even when harmonics are stronger.",
                     usage: "Play one note at a time close to the phone. The needle shows how many cents (hundredths of a semitone) it is sharp or flat.",
                     accuracy: "About ±1 cent for a steady tone above 80 Hz.")
        case .toneGenerator:
            ToolHelp(principle: "The speaker plays a computed waveform. A sweep glides through frequencies, logarithmically so each octave takes the same time.",
                     usage: "Use it for resonance in tubes and glasses, beats between two phones, the limits of your hearing, or standing waves. Start quietly.",
                     accuracy: "Frequency is exact to the sample rate; the iPhone speaker reproduces little below about 200 Hz.")
        case .acousticStopwatch:
            ToolHelp(principle: "The stopwatch starts on the first loud sound and stops on the next one, timed to the audio sample (1/48,000 s).",
                     usage: "Set the threshold above the background noise. To measure the speed of sound, stand a known distance from a wall and time a clap's echo (twice the distance), or use two people clapping at two phones.",
                     accuracy: "Timing to about 0.1 ms; the sound's own rise time matters more.")
        case .arRuler:
            ToolHelp(principle: "ARKit tracks the phone's position using the camera and motion sensors, and finds surfaces. Points are placed where the centre of the screen meets a surface.",
                     usage: "Move the phone slowly until surfaces are found. Aim the cross at a point and tap Add. For height, put the first point on the floor, then aim at the top.",
                     accuracy: "About 1 cm per metre on textured, well-lit surfaces; worse on blank walls and in the dark. (iPhone 15 has no LiDAR.)")
        case .lightMeter:
            ToolHelp(principle: "The iPhone's ambient light sensor isn't available to apps, so this estimates illuminance from the camera's exposure: aperture, shutter time and ISO, assuming an average scene.",
                     usage: "Point the camera at the scene, or use the front camera facing the light. Enter a reference meter's reading to calibrate.",
                     accuracy: "Roughly ±20% after calibration; uncalibrated, within a factor of 2. Very dark and very bright scenes are less accurate.")
        case .colorMeter:
            ToolHelp(principle: "The camera averages the colour in the middle of the frame. White balance is fixed to daylight so colours of lights and surfaces are measured, not corrected.",
                     usage: "Aim the cross at a surface or a light. Colour temperature is meaningful for white light only.",
                     accuracy: "Camera colours are approximate; good for comparisons, not for colour matching.")
        case .stroboscope:
            ToolHelp(principle: "A flashing light makes a rotating or vibrating object appear still when the flash rate matches its rotation rate (or a whole fraction of it).",
                     usage: "Shine the light on a fan or wheel and adjust the frequency until the object stands still. Its rate is the frequency (or a multiple of it).",
                     accuracy: "The torch can't switch faster than about 25 times a second, so use it for slow rotations. Avoid if flashing lights affect you.")
        case .pendulum:
            ToolHelp(principle: "A pendulum's period depends on its length and gravity: T = 2π√(L/g). The gyroscope follows the swing, so the period and g can be measured.",
                     usage: "Hang the phone on a string, measure the length from the pivot to the middle of the phone, and let it swing gently in one plane.",
                     accuracy: "g within 1% with a well-measured length and small swings (under 15°).")
        case .spring:
            ToolHelp(principle: "A mass on a spring oscillates with period T = 2π√(m/k). The accelerometer gives the period; with the phone's mass this gives the spring constant k.",
                     usage: "Hang the phone (in a bag if needed, and add its mass) from the spring, pull it down a little and let go.",
                     accuracy: "About 2%. The spring's own mass makes k slightly too small; a third of the spring's mass can be added.")
        case .friction:
            ToolHelp(principle: "An object starts sliding when the slope's angle θ reaches tan θ = μs. While sliding, its acceleration a = g(sin θ − μk cos θ) gives the kinetic friction.",
                     usage: "Put the phone (or the phone in a box) on a board and raise one end slowly. The angle is caught automatically when it starts to slide.",
                     accuracy: "μ to about ±0.02. Raise the board slowly and smoothly.")
        case .freeFall:
            ToolHelp(principle: "In free fall the accelerometer reads almost zero. The time without gravity gives the height: h = ½gt² for a drop, h = gt²/8 for a throw.",
                     usage: "Drop the phone only onto a soft cushion or bed, from a low height. Or toss it straight up a little and catch it.",
                     accuracy: "Time to ±10 ms, so the height within a few percent for drops of half a metre or more.")
        case .vibrometer:
            ToolHelp(principle: "The accelerometer records vibrations; a Fourier transform shows their frequencies.",
                     usage: "Put the phone on a washing machine, a table or a bridge. The strongest frequency and the size of the vibration are shown.",
                     accuracy: "Frequencies up to 50 Hz (half the 100 Hz sample rate). Faster vibrations appear at wrong, lower frequencies.")
        case .videoTracking:
            ToolHelp(principle: "A slow-motion video (240 frames per second) records an object's position many times a second. Tracking its colour frame by frame gives position, velocity and acceleration.",
                     usage: "Film from a tripod, side-on, with something of known length in the picture. Tap the object to pick its colour, set the scale with the two handles, then track.",
                     accuracy: "Acceleration within a few percent when the object is clearly coloured against the background and the scale is accurate.")
        }
    }
}
