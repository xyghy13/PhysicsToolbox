import Foundation

public enum Waveform: String, CaseIterable, Sendable, Codable {
    case sine, square, triangle, sawtooth, whiteNoise, pinkNoise

    public var isNoise: Bool { self == .whiteNoise || self == .pinkNoise }
}

public struct Sweep: Sendable, Equatable {
    public var startFrequency: Double
    public var endFrequency: Double
    public var duration: Double
    public var logarithmic: Bool
    public var repeats: Bool

    public init(startFrequency: Double, endFrequency: Double, duration: Double, logarithmic: Bool = true, repeats: Bool = true) {
        self.startFrequency = startFrequency
        self.endFrequency = endFrequency
        self.duration = duration
        self.logarithmic = logarithmic
        self.repeats = repeats
    }

    public func frequency(at t: Double) -> Double {
        let p = duration > 0 ? (repeats ? t.truncatingRemainder(dividingBy: duration) : min(t, duration)) / duration : 1
        if logarithmic, startFrequency > 0, endFrequency > 0 {
            return startFrequency * pow(endFrequency / startFrequency, p)
        }
        return startFrequency + (endFrequency - startFrequency) * p
    }
}

/// Audio signal generator used by the tone generator (inside the audio render callback) and by
/// the simulated microphone. Band-limited square and sawtooth (PolyBLEP).
public struct SignalGenerator: Sendable {
    public var waveform: Waveform
    public var frequency: Double
    /// Peak amplitude, 0...1.
    public var amplitude: Double
    public var sweep: Sweep?

    private var phase: Double = 0
    private var elapsed: Double = 0
    private var rng: UInt64 = 0x9E37_79B9_7F4A_7C15
    private var pink: (Double, Double, Double, Double, Double, Double, Double) = (0, 0, 0, 0, 0, 0, 0)

    public init(waveform: Waveform = .sine, frequency: Double = 440, amplitude: Double = 0.5, sweep: Sweep? = nil) {
        self.waveform = waveform
        self.frequency = frequency
        self.amplitude = amplitude
        self.sweep = sweep
    }

    /// The frequency being produced right now (follows the sweep).
    public var currentFrequency: Double { sweep?.frequency(at: elapsed) ?? frequency }

    public mutating func restartSweep() { elapsed = 0 }

    public mutating func render(count: Int, sampleRate: Double) -> [Float] {
        var out = [Float](repeating: 0, count: count)
        out.withUnsafeMutableBufferPointer { render(into: $0, sampleRate: sampleRate) }
        return out
    }

    public mutating func render(into buffer: UnsafeMutableBufferPointer<Float>, sampleRate: Double) {
        let dt = 1 / sampleRate
        for i in 0..<buffer.count {
            let f = sweep?.frequency(at: elapsed) ?? frequency
            let inc = min(f * dt, 0.5)
            let value: Double
            switch waveform {
            case .sine:
                value = sin(2 * .pi * phase)
            case .square:
                var v = phase < 0.5 ? 1.0 : -1.0
                v += Self.polyBLEP(phase, inc)
                v -= Self.polyBLEP((phase + 0.5).truncatingRemainder(dividingBy: 1), inc)
                value = v
            case .triangle:
                value = phase < 0.5 ? 4 * phase - 1 : 3 - 4 * phase
            case .sawtooth:
                value = 2 * phase - 1 - Self.polyBLEP(phase, inc)
            case .whiteNoise:
                value = nextRandom()
            case .pinkNoise:
                value = nextPink()
            }
            buffer[i] = Float(value * amplitude)
            phase += inc
            if phase >= 1 { phase -= 1 }
            elapsed += dt
        }
    }

    static func polyBLEP(_ t: Double, _ dt: Double) -> Double {
        guard dt > 0 else { return 0 }
        if t < dt {
            let x = t / dt
            return x + x - x * x - 1
        } else if t > 1 - dt {
            let x = (t - 1) / dt
            return x * x + x + x + 1
        }
        return 0
    }

    private mutating func nextRandom() -> Double {
        // xorshift64*, uniform in -1...1
        rng ^= rng >> 12
        rng ^= rng << 25
        rng ^= rng >> 27
        let v = rng &* 2_685_821_657_736_338_717
        return Double(v >> 11) / Double(1 << 53) * 2 - 1
    }

    private mutating func nextPink() -> Double {
        // Paul Kellet's refined pink noise filter.
        let white = nextRandom()
        pink.0 = 0.99886 * pink.0 + white * 0.0555179
        pink.1 = 0.99332 * pink.1 + white * 0.0750759
        pink.2 = 0.96900 * pink.2 + white * 0.1538520
        pink.3 = 0.86650 * pink.3 + white * 0.3104856
        pink.4 = 0.55000 * pink.4 + white * 0.5329522
        pink.5 = -0.7616 * pink.5 - white * 0.0168980
        let out = pink.0 + pink.1 + pink.2 + pink.3 + pink.4 + pink.5 + pink.6 + white * 0.5362
        pink.6 = white * 0.115926
        return max(-1, min(1, out * 0.11))
    }
}
