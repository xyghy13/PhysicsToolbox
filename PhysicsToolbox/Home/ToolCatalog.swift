import SwiftUI

enum ToolCategory: String, CaseIterable, Identifiable {
    case motion, environment, sound, camera, labs

    var id: String { rawValue }

    var title: LocalizedStringResource {
        switch self {
        case .motion: "Motion"
        case .environment: "Environment"
        case .sound: "Sound"
        case .camera: "Camera & AR"
        case .labs: "Physics Labs"
        }
    }

    var tint: Color {
        switch self {
        case .motion: .orange
        case .environment: .teal
        case .sound: .pink
        case .camera: .indigo
        case .labs: .green
        }
    }
}

/// Hardware a tool needs.
enum Capability {
    case motion, magnetometer, barometer, location, heading, microphone, speaker, camera, torch, arTracking
}

enum ToolID: String, CaseIterable, Identifiable, Hashable {
    case level, protractor, gForce, gyroscope
    case compass, magnetometer, barometer, altimeter, gps
    case soundMeter, spectrum, oscilloscope, tuner, toneGenerator, acousticStopwatch
    case arRuler, lightMeter, colorMeter, stroboscope
    case pendulum, spring, friction, freeFall, vibrometer, videoTracking

    var id: String { rawValue }

    var category: ToolCategory {
        switch self {
        case .level, .protractor, .gForce, .gyroscope: .motion
        case .compass, .magnetometer, .barometer, .altimeter, .gps: .environment
        case .soundMeter, .spectrum, .oscilloscope, .tuner, .toneGenerator, .acousticStopwatch: .sound
        case .arRuler, .lightMeter, .colorMeter, .stroboscope: .camera
        case .pendulum, .spring, .friction, .freeFall, .vibrometer, .videoTracking: .labs
        }
    }

    var title: LocalizedStringResource {
        switch self {
        case .level: "Bubble Level"
        case .protractor: "Protractor"
        case .gForce: "G-Force Meter"
        case .gyroscope: "Gyroscope"
        case .compass: "Compass"
        case .magnetometer: "Magnetometer"
        case .barometer: "Barometer"
        case .altimeter: "Altimeter"
        case .gps: "GPS Speedometer"
        case .soundMeter: "Sound Level Meter"
        case .spectrum: "Spectrum Analyzer"
        case .oscilloscope: "Oscilloscope"
        case .tuner: "Tuner"
        case .toneGenerator: "Tone Generator"
        case .acousticStopwatch: "Acoustic Stopwatch"
        case .arRuler: "AR Ruler"
        case .lightMeter: "Light Meter"
        case .colorMeter: "Color Meter"
        case .stroboscope: "Stroboscope"
        case .pendulum: "Pendulum Lab"
        case .spring: "Spring Lab"
        case .friction: "Friction Lab"
        case .freeFall: "Free Fall Lab"
        case .vibrometer: "Vibrometer"
        case .videoTracking: "Video Motion Tracking"
        }
    }

    var subtitle: LocalizedStringResource {
        switch self {
        case .level: "Tilt in two axes or on an edge"
        case .protractor: "Angles by tilting the phone"
        case .gForce: "Acceleration in three axes"
        case .gyroscope: "Rotation rate and RPM"
        case .compass: "Magnetic and true heading"
        case .magnetometer: "Magnetic field and metal finder"
        case .barometer: "Air pressure and its trend"
        case .altimeter: "Height change and floors"
        case .gps: "Speed, position and distance"
        case .soundMeter: "dB(A), dB(C), Leq and max"
        case .spectrum: "Frequencies and spectrogram"
        case .oscilloscope: "Live sound waveform"
        case .tuner: "Pitch, note and cents"
        case .toneGenerator: "Tones, noise and sweeps"
        case .acousticStopwatch: "Timing started by a sound"
        case .arRuler: "Distance, height, area, angle"
        case .lightMeter: "Illuminance estimate in lux"
        case .colorMeter: "RGB, hex and colour temperature"
        case .stroboscope: "Flashing light for rotation"
        case .pendulum: "Period of a pendulum gives g"
        case .spring: "Oscillation gives the spring constant"
        case .friction: "Sliding angle gives μ"
        case .freeFall: "Drop time gives height"
        case .vibrometer: "Vibration frequency and strength"
        case .videoTracking: "Track a ball in slow-motion video"
        }
    }

    var symbol: String {
        switch self {
        case .level: "level"
        case .protractor: "angle"
        case .gForce: "gauge.with.dots.needle.67percent"
        case .gyroscope: "gyroscope"
        case .compass: "location.north.circle"
        case .magnetometer: "dot.radiowaves.left.and.right"
        case .barometer: "barometer"
        case .altimeter: "mountain.2"
        case .gps: "speedometer"
        case .soundMeter: "speaker.wave.3"
        case .spectrum: "chart.bar.xaxis"
        case .oscilloscope: "waveform.path"
        case .tuner: "tuningfork"
        case .toneGenerator: "waveform"
        case .acousticStopwatch: "stopwatch"
        case .arRuler: "ruler"
        case .lightMeter: "sun.max"
        case .colorMeter: "eyedropper"
        case .stroboscope: "light.beacon.max"
        case .pendulum: "metronome"
        case .spring: "arrow.up.and.down.circle"
        case .friction: "triangle.bottomhalf.filled"
        case .freeFall: "arrow.down.to.line"
        case .vibrometer: "waveform.path.ecg"
        case .videoTracking: "video"
        }
    }

    var requirements: [Capability] {
        switch self {
        case .level, .protractor, .gForce, .gyroscope, .pendulum, .spring, .friction, .freeFall, .vibrometer: [.motion]
        case .compass: [.heading]
        case .magnetometer: [.magnetometer]
        case .barometer, .altimeter: [.barometer]
        case .gps: [.location]
        case .soundMeter, .spectrum, .oscilloscope, .tuner, .acousticStopwatch: [.microphone]
        case .toneGenerator: [.speaker]
        case .arRuler: [.arTracking]
        case .lightMeter, .colorMeter, .videoTracking: [.camera]
        case .stroboscope: []
        }
    }

    var isAvailable: Bool { requirements.allSatisfy(DeviceCapabilities.has) }

    @ViewBuilder
    var destination: some View {
        switch self {
        case .level: LevelTool()
        case .protractor: ProtractorTool()
        case .gForce: GForceTool()
        case .gyroscope: GyroscopeTool()
        case .compass: CompassTool()
        case .magnetometer: MagnetometerTool()
        case .barometer: BarometerTool()
        case .altimeter: AltimeterTool()
        case .gps: GPSTool()
        case .soundMeter: SoundMeterTool()
        case .spectrum: SpectrumTool()
        case .oscilloscope: OscilloscopeTool()
        case .tuner: TunerTool()
        case .toneGenerator: ToneGeneratorTool()
        case .acousticStopwatch: AcousticStopwatchTool()
        case .arRuler: ARRulerTool()
        case .lightMeter: LightMeterTool()
        case .colorMeter: ColorMeterTool()
        case .stroboscope: StroboscopeTool()
        case .pendulum: PendulumLab()
        case .spring: SpringLab()
        case .friction: FrictionLab()
        case .freeFall: FreeFallLab()
        case .vibrometer: VibrometerTool()
        case .videoTracking: VideoTrackingLab()
        }
    }
}
