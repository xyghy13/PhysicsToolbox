import Foundation

/// Finds sudden sounds (claps, clicks, impacts) for the acoustic stopwatch: the first sample whose
/// amplitude reaches the threshold, then nothing for `holdoff` seconds. Sample-accurate.
public struct OnsetDetector: Sendable {
    public let sampleRate: Double
    /// Linear amplitude, 0...1 of full scale.
    public var threshold: Float
    /// Seconds after an onset during which new onsets are ignored (the sound's own tail).
    public var holdoff: Double
    /// Index of the next sample to be processed, counted from the first sample ever passed in.
    public private(set) var sampleIndex: Int64 = 0
    private var lastOnset: Int64?

    public init(sampleRate: Double, threshold: Float = 0.3, holdoff: Double = 0.1) {
        self.sampleRate = sampleRate
        self.threshold = threshold
        self.holdoff = holdoff
    }

    /// Processes the next block and returns the absolute sample indices of any onsets in it.
    public mutating func process(_ samples: [Float]) -> [Int64] {
        var onsets: [Int64] = []
        let hold = Int64(holdoff * sampleRate)
        for (i, x) in samples.enumerated() where abs(x) >= threshold {
            let index = sampleIndex + Int64(i)
            if let last = lastOnset, index - last < hold { continue }
            lastOnset = index
            onsets.append(index)
        }
        sampleIndex += Int64(samples.count)
        return onsets
    }

    public func time(ofSample index: Int64) -> Double { Double(index) / sampleRate }

    public mutating func reset() {
        lastOnset = nil
    }
}

/// Oscilloscope trigger.
public enum ScopeTrigger {
    /// First index i in `range` where the signal crosses `level` going up (x[i-1] < level ≤ x[i]).
    public static func risingEdge(in x: [Float], level: Float, range: Range<Int>? = nil) -> Int? {
        let r = range ?? 1..<x.count
        let lower = max(1, r.lowerBound)
        let upper = min(x.count, r.upperBound)
        guard lower < upper else { return nil }
        for i in lower..<upper where x[i - 1] < level && x[i] >= level { return i }
        return nil
    }
}
