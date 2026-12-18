import Accelerate
import Foundation

/// Real-input FFT of a fixed power-of-two size, with a Hann window.
///
/// `amplitudes(_:)` is scaled so that a sine of amplitude A centred on a bin reads A in that bin.
public final class SpectrumAnalyzer {
    public let size: Int
    private let log2n: vDSP_Length
    private let setup: FFTSetup
    private let window: [Float]
    private var real: [Float]
    private var imag: [Float]

    public init(size: Int) {
        precondition(size >= 16 && size & (size - 1) == 0, "FFT size must be a power of two")
        self.size = size
        log2n = vDSP_Length(Int(log2(Double(size)).rounded()))
        guard let setup = vDSP_create_fftsetup(log2n, FFTRadix(kFFTRadix2)) else {
            fatalError("vDSP_create_fftsetup failed for size \(size)")
        }
        self.setup = setup
        window = vDSP.window(ofType: Float.self, usingSequence: .hanningDenormalized, count: size, isHalfWindow: false)
        real = [Float](repeating: 0, count: size / 2)
        imag = [Float](repeating: 0, count: size / 2)
    }

    deinit { vDSP_destroy_fftsetup(setup) }

    /// Number of bins returned by `amplitudes(_:)` (DC up to just below Nyquist).
    public var binCount: Int { size / 2 }

    public func frequency(ofBin bin: Double, sampleRate: Double) -> Double {
        bin * sampleRate / Double(size)
    }

    /// Amplitude spectrum of the last `size` samples. Fewer samples are zero-padded at the front.
    public func amplitudes(_ samples: [Float]) -> [Float] {
        var input: [Float]
        if samples.count >= size {
            input = Array(samples.suffix(size))
        } else {
            input = [Float](repeating: 0, count: size - samples.count) + samples
        }
        vDSP.multiply(input, window, result: &input)

        let half = size / 2
        var magnitudes = [Float](repeating: 0, count: half)
        let n = size
        let log2n = log2n
        let setup = setup
        real.withUnsafeMutableBufferPointer { rp in
            imag.withUnsafeMutableBufferPointer { ip in
                var split = DSPSplitComplex(realp: rp.baseAddress!, imagp: ip.baseAddress!)
                input.withUnsafeBufferPointer { wp in
                    wp.baseAddress!.withMemoryRebound(to: DSPComplex.self, capacity: half) { cp in
                        vDSP_ctoz(cp, 2, &split, 1, vDSP_Length(half))
                    }
                }
                vDSP_fft_zrip(setup, &split, 1, log2n, FFTDirection(FFT_FORWARD))
                // Bin 0 packs DC (real) and Nyquist (imag); keep DC only.
                let dc = abs(rp[0]) / Float(n)
                ip[0] = 0
                rp[0] = 0
                vDSP_zvabs(&split, 1, &magnitudes, 1, vDSP_Length(half))
                // vDSP's packed real FFT is 2x the DFT; the Hann window halves a sine's peak.
                var scale = 2 / Float(n)
                vDSP_vsmul(magnitudes, 1, &scale, &magnitudes, 1, vDSP_Length(half))
                magnitudes[0] = dc
            }
        }
        return magnitudes
    }

    /// The strongest bin at or above `minBin`, refined between bins with Gaussian interpolation.
    public static func peak(in amplitudes: [Float], minBin: Int = 1, maxBin: Int? = nil) -> (bin: Double, amplitude: Float)? {
        let upper = min(maxBin ?? amplitudes.count - 1, amplitudes.count - 1)
        guard upper > minBin else { return nil }
        var best = minBin
        for k in minBin...upper where amplitudes[k] > amplitudes[best] { best = k }
        guard amplitudes[best] > 0 else { return nil }
        guard best > 0, best < amplitudes.count - 1 else { return (Double(best), amplitudes[best]) }
        let a = Double(max(amplitudes[best - 1], 1e-12))
        let b = Double(max(amplitudes[best], 1e-12))
        let c = Double(max(amplitudes[best + 1], 1e-12))
        let la = log(a), lb = log(b), lc = log(c)
        let denominator = la - 2 * lb + lc
        guard denominator < 0 else { return (Double(best), amplitudes[best]) }
        let delta = 0.5 * (la - lc) / denominator
        let peakLog = lb - 0.25 * (la - lc) * delta
        return (Double(best) + delta, Float(exp(peakLog)))
    }
}

/// Decibels of a linear amplitude, floored so silence doesn't give -infinity.
@inlinable
public func decibels(_ amplitude: Float, floor: Float = -160) -> Float {
    amplitude > 0 ? max(20 * log10(amplitude), floor) : floor
}
