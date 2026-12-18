import Foundation

/// Exponential time weighting of a sound level meter.
public enum TimeWeighting: String, CaseIterable, Sendable, Codable {
    case fast
    case slow

    public var timeConstant: Double {
        switch self {
        case .fast: 0.125
        case .slow: 1.0
        }
    }
}

/// A sound level meter working in dB relative to full scale (dBFS, where a full-scale
/// sine reads -3.01 dB). The app adds a calibration offset to turn these into dB SPL.
public struct SoundLevelMeter {
    public let sampleRate: Double
    public private(set) var weighting: FrequencyWeighting
    public var timeWeighting: TimeWeighting
    private var filter: WeightingFilter
    private var meanSquare: Double = 0
    private var hasStarted = false
    private var energySum: Double = 0
    private var energyCount: Double = 0
    private var maxMeanSquare: Double = 0
    private var minMeanSquare: Double = .infinity
    private var samplesSeen = 0
    public private(set) var peak: Float = 0

    public init(sampleRate: Double, weighting: FrequencyWeighting = .a, timeWeighting: TimeWeighting = .fast) {
        self.sampleRate = sampleRate
        self.weighting = weighting
        self.timeWeighting = timeWeighting
        filter = WeightingFilter(weighting: weighting, sampleRate: sampleRate)
    }

    public mutating func setWeighting(_ weighting: FrequencyWeighting) {
        guard weighting != self.weighting else { return }
        self.weighting = weighting
        filter = WeightingFilter(weighting: weighting, sampleRate: sampleRate)
        reset()
    }

    /// Clears Leq, max, min and peak (the running level keeps going).
    public mutating func reset() {
        energySum = 0
        energyCount = 0
        maxMeanSquare = 0
        minMeanSquare = .infinity
        peak = 0
        samplesSeen = 0
    }

    public mutating func process(_ samples: [Float]) {
        guard !samples.isEmpty else { return }
        let weighted = filter.process(samples)
        let alpha = 1 - exp(-1 / (timeWeighting.timeConstant * sampleRate))
        var ms = meanSquare
        if !hasStarted {
            ms = weighted.reduce(0) { $0 + Double($1) * Double($1) } / Double(weighted.count)
            hasStarted = true
        }
        var maxMS = maxMeanSquare
        var blockEnergy = 0.0
        var blockPeak = peak
        for x in weighted {
            let x2 = Double(x) * Double(x)
            blockEnergy += x2
            ms += alpha * (x2 - ms)
            if ms > maxMS { maxMS = ms }
            let ax = abs(x)
            if ax > blockPeak { blockPeak = ax }
        }
        meanSquare = ms
        maxMeanSquare = maxMS
        peak = blockPeak
        energySum += blockEnergy
        energyCount += Double(weighted.count)
        samplesSeen += weighted.count
        // Ignore the first time constant for the minimum, while the average settles.
        if Double(samplesSeen) > timeWeighting.timeConstant * sampleRate {
            minMeanSquare = min(minMeanSquare, ms)
        }
    }

    /// Current time-weighted level in dBFS.
    public var level: Double { Self.dB(meanSquare) }
    /// Equivalent continuous level since the last reset, in dBFS.
    public var leq: Double { energyCount > 0 ? Self.dB(energySum / energyCount) : -160 }
    public var maxLevel: Double { Self.dB(maxMeanSquare) }
    public var minLevel: Double { minMeanSquare.isFinite ? Self.dB(minMeanSquare) : level }
    /// Peak sample amplitude (weighted) in dBFS, where full scale is 0 dB.
    public var peakLevel: Double { Double(decibels(peak)) }
    public var duration: Double { energyCount / sampleRate }

    static func dB(_ meanSquare: Double) -> Double {
        meanSquare > 0 ? max(10 * log10(meanSquare), -160) : -160
    }
}
