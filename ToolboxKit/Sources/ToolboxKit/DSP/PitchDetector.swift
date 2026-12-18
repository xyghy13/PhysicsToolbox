import Accelerate
import Foundation

public struct PitchEstimate: Sendable, Equatable {
    public var frequency: Double
    /// 0...1, how periodic the frame is (1 - the YIN dip depth).
    public var clarity: Double
}

/// YIN fundamental frequency estimator (de Cheveigné & Kawahara, 2002).
public struct PitchDetector: Sendable {
    public let sampleRate: Double
    public var minFrequency: Double
    public var maxFrequency: Double
    public var threshold: Double

    public init(sampleRate: Double, minFrequency: Double = 50, maxFrequency: Double = 2000, threshold: Double = 0.15) {
        self.sampleRate = sampleRate
        self.minFrequency = minFrequency
        self.maxFrequency = maxFrequency
        self.threshold = threshold
    }

    /// Frame length that covers the lowest frequency with room to spare.
    public var preferredFrameLength: Int {
        let tauMax = Int(sampleRate / minFrequency)
        var n = 1024
        while n < tauMax * 3 { n *= 2 }
        return n
    }

    public func detect(_ x: [Float]) -> PitchEstimate? {
        let tauMax = min(Int(sampleRate / minFrequency), x.count / 2)
        let tauMin = max(2, Int(sampleRate / maxFrequency))
        let w = x.count - tauMax
        guard tauMax > tauMin + 2, w > 0 else { return nil }

        // r(τ) = Σ_{j<W} x[j]·x[j+τ] via vDSP correlation.
        var r = [Float](repeating: 0, count: tauMax + 1)
        x.withUnsafeBufferPointer { xp in
            vDSP_conv(xp.baseAddress!, 1, xp.baseAddress!, 1, &r, 1, vDSP_Length(tauMax + 1), vDSP_Length(w))
        }
        // Prefix sums of x² for the energy terms.
        var prefix = [Double](repeating: 0, count: x.count + 1)
        for i in 0..<x.count { prefix[i + 1] = prefix[i] + Double(x[i]) * Double(x[i]) }
        let e0 = prefix[w]
        guard e0 > 1e-12 else { return nil }

        // Cumulative mean normalized difference d'(τ).
        var cmnd = [Double](repeating: 1, count: tauMax + 1)
        var running = 0.0
        for tau in 1...tauMax {
            let et = prefix[tau + w] - prefix[tau]
            let d = max(e0 + et - 2 * Double(r[tau]), 0)
            running += d
            cmnd[tau] = running > 0 ? d * Double(tau) / running : 1
        }

        var tau = tauMin
        var found: Int?
        while tau < tauMax {
            if cmnd[tau] < threshold {
                while tau + 1 < tauMax, cmnd[tau + 1] < cmnd[tau] { tau += 1 }
                found = tau
                break
            }
            tau += 1
        }
        guard let best = found, best > 1, best < tauMax else { return nil }

        // Parabolic interpolation around the dip.
        let a = cmnd[best - 1], b = cmnd[best], c = cmnd[best + 1]
        let denominator = a - 2 * b + c
        let shift = denominator != 0 ? 0.5 * (a - c) / denominator : 0
        let refined = Double(best) + max(-1, min(1, shift))
        return PitchEstimate(frequency: sampleRate / refined, clarity: max(0, min(1, 1 - b)))
    }
}

/// The equal-tempered note nearest to a frequency.
public struct MusicalNote: Sendable, Equatable {
    public static let names = ["C", "C♯", "D", "D♯", "E", "F", "F♯", "G", "G♯", "A", "A♯", "B"]

    /// MIDI note number (A4 = 69).
    public let midi: Int
    /// Offset of the measured frequency from the note, in cents (-50...50).
    public let cents: Double

    public init(frequency: Double, a4: Double = 440) {
        let exact = 69 + 12 * log2(frequency / a4)
        let nearest = exact.rounded()
        midi = Int(nearest)
        cents = (exact - nearest) * 100
    }

    public var name: String { Self.names[((midi % 12) + 12) % 12] }
    public var octave: Int { Int((Double(midi) / 12).rounded(.down)) - 1 }
    public var fullName: String { "\(name)\(octave)" }

    public static func frequency(midi: Int, a4: Double = 440) -> Double {
        a4 * pow(2, Double(midi - 69) / 12)
    }
}
