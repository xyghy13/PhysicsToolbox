import Accelerate
import Foundation

/// Sound level meter frequency weightings (IEC 61672-1).
public enum FrequencyWeighting: String, CaseIterable, Sendable, Codable {
    case a = "A"
    case c = "C"
    case z = "Z"

    // Pole frequencies of the IEC 61672 weighting curves, in Hz.
    static let f1 = 20.598997
    static let f2 = 107.65265
    static let f3 = 737.86223
    static let f4 = 12194.217

    /// The ideal (analog) weighting gain in dB at frequency `f`.
    public func gain(atFrequency f: Double) -> Double {
        guard self != .z else { return 0 }
        let f2 = f * f
        let c1 = Self.f1 * Self.f1
        let c2 = Self.f2 * Self.f2
        let c3 = Self.f3 * Self.f3
        let c4 = Self.f4 * Self.f4
        switch self {
        case .a:
            let r = c4 * f2 * f2 / ((f2 + c1) * ((f2 + c2) * (f2 + c3)).squareRoot() * (f2 + c4))
            return 20 * log10(r) + 2.0
        case .c:
            let r = c4 * f2 / ((f2 + c1) * (f2 + c4))
            return 20 * log10(r) + 0.062
        case .z:
            return 0
        }
    }
}

/// Digital version of a frequency weighting: the analog poles mapped with a pre-warped bilinear
/// transform into a cascade of biquads, normalized to 0 dB at 1 kHz.
public struct WeightingFilter {
    public let weighting: FrequencyWeighting
    public let sampleRate: Double
    /// Biquad sections as [b0, b1, b2, a1, a2].
    public let sections: [[Double]]
    private var biquad: vDSP.Biquad<Float>?

    public init(weighting: FrequencyWeighting, sampleRate: Double) {
        self.weighting = weighting
        self.sampleRate = sampleRate
        let fs = sampleRate
        // Maps an analog pole at frequency f (Hz) to the z-plane, pre-warped so the pole stays at f.
        func pole(_ f: Double) -> Double {
            let warped = tan(Double.pi * min(f, fs * 0.49) / fs) // = ωa·T/2
            return (1 - warped) / (1 + warped)
        }
        func section(zeros z: (Double, Double), poles p: (Double, Double)) -> [Double] {
            [1, -(z.0 + z.1), z.0 * z.1, -(p.0 + p.1), p.0 * p.1]
        }
        let p1 = pole(FrequencyWeighting.f1)
        let p2 = pole(FrequencyWeighting.f2)
        let p3 = pole(FrequencyWeighting.f3)
        let p4 = pole(FrequencyWeighting.f4)
        var sections: [[Double]]
        switch weighting {
        case .a:
            // Four zeros at s = 0 (z = 1); two at infinity (z = -1).
            sections = [
                section(zeros: (1, 1), poles: (p1, p1)),
                section(zeros: (1, 1), poles: (p2, p3)),
                section(zeros: (-1, -1), poles: (p4, p4)),
            ]
        case .c:
            sections = [
                section(zeros: (1, 1), poles: (p1, p1)),
                section(zeros: (-1, -1), poles: (p4, p4)),
            ]
        case .z:
            sections = [[1, 0, 0, 0, 0]]
        }
        // Normalize to the analog curve's gain at 1 kHz.
        let target = pow(10, weighting.gain(atFrequency: 1000) / 20)
        let actual = Self.magnitude(of: sections, atFrequency: 1000, sampleRate: fs)
        let k = target / actual
        sections[0] = [sections[0][0] * k, sections[0][1] * k, sections[0][2] * k, sections[0][3], sections[0][4]]
        self.sections = sections
        biquad = vDSP.Biquad(coefficients: sections.flatMap { $0 }, channelCount: 1,
                             sectionCount: vDSP_Length(sections.count), ofType: Float.self)
    }

    /// Gain of the digital filter in dB at frequency `f`.
    public func response(atFrequency f: Double) -> Double {
        20 * log10(Self.magnitude(of: sections, atFrequency: f, sampleRate: sampleRate))
    }

    public mutating func process(_ samples: [Float]) -> [Float] {
        guard weighting != .z, var biquad else { return samples }
        let output = biquad.apply(input: samples)
        self.biquad = biquad
        return output
    }

    static func magnitude(of sections: [[Double]], atFrequency f: Double, sampleRate: Double) -> Double {
        let w = 2 * Double.pi * f / sampleRate
        // z^-1 = cos w - i sin w; z^-2 = cos 2w - i sin 2w
        var total = 1.0
        for s in sections {
            let numRe = s[0] + s[1] * cos(w) + s[2] * cos(2 * w)
            let numIm = -s[1] * sin(w) - s[2] * sin(2 * w)
            let denRe = 1 + s[3] * cos(w) + s[4] * cos(2 * w)
            let denIm = -s[3] * sin(w) - s[4] * sin(2 * w)
            total *= ((numRe * numRe + numIm * numIm) / (denRe * denRe + denIm * denIm)).squareRoot()
        }
        return total
    }
}
