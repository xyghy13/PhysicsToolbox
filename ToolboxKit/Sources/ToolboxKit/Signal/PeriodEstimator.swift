import Foundation

public struct PeriodEstimate: Sendable, Equatable {
    /// Seconds.
    public var period: Double
    /// Number of whole cycles the estimate is based on.
    public var cycles: Int
    /// Relative spread of the individual cycle lengths (0 = perfectly regular).
    public var jitter: Double

    public var frequency: Double { 1 / period }
}

/// Period of an oscillation sampled at a fixed interval (pendulum, spring, rotation).
public enum PeriodEstimator {
    /// Mean time between upward zero crossings, with linear interpolation between samples and
    /// hysteresis against noise. The signal's mean is removed first.
    public static func zeroCrossings(of x: [Double], dt: Double, hysteresis: Double? = nil) -> PeriodEstimate? {
        guard x.count > 4 else { return nil }
        let m = Statistics.mean(x)
        let y = x.map { $0 - m }
        let h = hysteresis ?? 0.2 * Statistics.rms(y)
        guard h > 0 else { return nil }

        var crossings: [Double] = []
        var armed = false // true once the signal has been below -h
        for i in 1..<y.count {
            if y[i] < -h { armed = true }
            if armed, y[i - 1] < 0, y[i] >= 0 {
                // Confirm the crossing goes on above +h before the next dip.
                var j = i
                var confirmed = false
                while j < y.count, y[j] > -h {
                    if y[j] > h { confirmed = true; break }
                    j += 1
                }
                guard confirmed else { continue }
                let fraction = y[i - 1] / (y[i - 1] - y[i])
                crossings.append((Double(i - 1) + fraction) * dt)
                armed = false
            }
        }
        guard crossings.count >= 2 else { return nil }
        let intervals = zip(crossings.dropFirst(), crossings).map { $0 - $1 }
        let period = (crossings.last! - crossings.first!) / Double(crossings.count - 1)
        let jitter = intervals.count > 1 ? Statistics.standardDeviation(intervals) / period : 0
        return PeriodEstimate(period: period, cycles: crossings.count - 1, jitter: jitter)
    }

    /// Period from the first strong peak of the (unbiased) autocorrelation, refined with
    /// parabolic interpolation. Works on noisier signals than zero crossings.
    public static func autocorrelation(of x: [Double], dt: Double, minPeriod: Double, maxPeriod: Double) -> PeriodEstimate? {
        let n = x.count
        let minLag = max(1, Int(minPeriod / dt))
        let maxLag = min(n / 2, Int(maxPeriod / dt) + 1)
        guard maxLag > minLag + 2 else { return nil }
        let m = Statistics.mean(x)
        let y = x.map { $0 - m }
        var r = [Double](repeating: 0, count: maxLag + 2)
        for lag in 0...(maxLag + 1) {
            var s = 0.0
            for i in 0..<(n - lag) { s += y[i] * y[i + lag] }
            r[lag] = s / Double(n - lag)
        }
        guard r[0] > 0 else { return nil }
        // Skip the central lobe: start after r first drops below zero.
        var start = minLag
        while start < maxLag, r[start] > 0 { start += 1 }
        guard start < maxLag else { return nil }
        let globalMax = r[start...maxLag].max() ?? 0
        guard globalMax > 0.2 * r[0] else { return nil }
        var best: Int?
        for k in (start + 1)..<maxLag where r[k] >= r[k - 1] && r[k] >= r[k + 1] && r[k] >= 0.8 * globalMax {
            best = k
            break
        }
        guard let k = best else { return nil }
        let a = r[k - 1], b = r[k], c = r[k + 1]
        let denominator = a - 2 * b + c
        let shift = denominator != 0 ? 0.5 * (a - c) / denominator : 0
        let period = (Double(k) + shift) * dt
        return PeriodEstimate(period: period, cycles: Int(Double(n) * dt / period), jitter: 0)
    }

    /// Dominant frequency of a signal by FFT (for vibration), with the mean removed.
    public static func dominantFrequency(of x: [Double], sampleRate: Double, minFrequency: Double = 0.5) -> (frequency: Double, amplitude: Double)? {
        guard x.count >= 16 else { return nil }
        var size = 16
        while size * 2 <= x.count { size *= 2 }
        let m = Statistics.mean(x)
        let samples = x.suffix(size).map { Float($0 - m) }
        let analyzer = SpectrumAnalyzer(size: size)
        let amplitudes = analyzer.amplitudes(samples)
        let minBin = max(1, Int(minFrequency * Double(size) / sampleRate))
        guard let peak = SpectrumAnalyzer.peak(in: amplitudes, minBin: minBin) else { return nil }
        return (analyzer.frequency(ofBin: peak.bin, sampleRate: sampleRate), Double(peak.amplitude))
    }
}
