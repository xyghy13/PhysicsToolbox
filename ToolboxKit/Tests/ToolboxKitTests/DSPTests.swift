import Foundation
import Testing
@testable import ToolboxKit

func sine(_ frequency: Double, amplitude: Double = 1, sampleRate: Double = 48_000, count: Int, phase: Double = 0) -> [Float] {
    (0..<count).map { Float(amplitude * sin(2 * .pi * frequency * Double($0) / sampleRate + phase)) }
}

@Suite("Spectrum")
struct SpectrumTests {
    @Test func peakOf1kHzSine() throws {
        let fft = SpectrumAnalyzer(size: 4096)
        let amplitudes = fft.amplitudes(sine(1000, amplitude: 0.5, count: 4096))
        let peak = try #require(SpectrumAnalyzer.peak(in: amplitudes))
        let frequency = fft.frequency(ofBin: peak.bin, sampleRate: 48_000)
        #expect(abs(frequency - 1000) < 2, "peak at \(frequency) Hz")
    }

    @Test func amplitudeOfBinCentredSine() throws {
        let fft = SpectrumAnalyzer(size: 4096)
        let f = 85 * 48_000.0 / 4096 // exactly bin 85
        let amplitudes = fft.amplitudes(sine(f, amplitude: 0.5, count: 4096))
        #expect(abs(amplitudes[85] - 0.5) < 0.005, "amplitude \(amplitudes[85])")
        // Far from the tone the spectrum is (numerically) empty.
        #expect(amplitudes[400] < 1e-4)
    }
}

@Suite("Frequency weighting")
struct WeightingTests {
    // IEC 61672-1 nominal values.
    @Test(arguments: [(31.623, -39.4), (100.0, -19.1), (1000.0, 0.0), (4000.0, 1.0), (10_000.0, -2.5)])
    func aWeightingTable(frequency: Double, expected: Double) {
        #expect(abs(FrequencyWeighting.a.gain(atFrequency: frequency) - expected) < 0.1)
    }

    @Test(arguments: [(31.623, -3.0), (100.0, -0.3), (1000.0, 0.0), (10_000.0, -4.4)])
    func cWeightingTable(frequency: Double, expected: Double) {
        #expect(abs(FrequencyWeighting.c.gain(atFrequency: frequency) - expected) < 0.1)
    }

    @Test func digitalFilterFollowsTheCurve() {
        for weighting in [FrequencyWeighting.a, .c] {
            let filter = WeightingFilter(weighting: weighting, sampleRate: 48_000)
            for f in [20.0, 50, 100, 250, 500, 1000, 2000] {
                let error = filter.response(atFrequency: f) - weighting.gain(atFrequency: f)
                #expect(abs(error) < 0.3, "\(weighting) at \(f) Hz off by \(error) dB")
            }
            // Bilinear-transform droop near 5 kHz; Class 1 tolerance there is ±1.5 dB.
            for f in [4000.0, 5000] {
                let error = filter.response(atFrequency: f) - weighting.gain(atFrequency: f)
                #expect(abs(error) < 0.6, "\(weighting) at \(f) Hz off by \(error) dB")
            }
            // Class 1 tolerance at 10 kHz is +2.6/-3.6 dB.
            let error10k = filter.response(atFrequency: 10_000) - weighting.gain(atFrequency: 10_000)
            #expect(abs(error10k) < 1.5, "\(weighting) at 10 kHz off by \(error10k) dB")
        }
    }
}

@Suite("Sound level meter")
struct SoundLevelMeterTests {
    @Test func fullScaleSineReadsMinus3dB() {
        var meter = SoundLevelMeter(sampleRate: 48_000, weighting: .a, timeWeighting: .fast)
        let signal = sine(1000, count: 48_000)
        for chunk in stride(from: 0, to: signal.count, by: 1024) {
            meter.process(Array(signal[chunk..<min(chunk + 1024, signal.count)]))
        }
        #expect(abs(meter.level - -3.01) < 0.15, "level \(meter.level)")
        #expect(abs(meter.leq - -3.01) < 0.15, "Leq \(meter.leq)")
        #expect(meter.maxLevel >= meter.level)
    }

    @Test func aWeightingAttenuates100Hz() {
        var meter = SoundLevelMeter(sampleRate: 48_000, weighting: .a, timeWeighting: .slow)
        meter.process(sine(100, amplitude: 0.5, count: 96_000))
        meter.reset()
        meter.process(sine(100, amplitude: 0.5, count: 48_000, phase: 0))
        let expected = 20 * log10(0.5) - 3.01 - 19.1
        #expect(abs(meter.leq - expected) < 0.4, "Leq \(meter.leq), expected \(expected)")
    }

    @Test func zWeightingIsFlat() {
        var meter = SoundLevelMeter(sampleRate: 48_000, weighting: .z)
        meter.process(sine(100, amplitude: 0.1, count: 48_000))
        #expect(abs(meter.leq - (20 * log10(0.1) - 3.01)) < 0.1)
    }
}

@Suite("Pitch")
struct PitchTests {
    @Test func findsA440WithHarmonicsAndNoise() throws {
        var generator = SignalGenerator(waveform: .whiteNoise, amplitude: 0.02)
        let noise = generator.render(count: 4096, sampleRate: 48_000)
        let a = sine(440, amplitude: 0.5, count: 4096)
        let h2 = sine(880, amplitude: 0.25, count: 4096)
        let h3 = sine(1320, amplitude: 0.12, count: 4096)
        let frame = (0..<4096).map { a[$0] + h2[$0] + h3[$0] + noise[$0] }
        let detector = PitchDetector(sampleRate: 48_000)
        let pitch = try #require(detector.detect(frame))
        #expect(abs(pitch.frequency - 440) < 0.5, "found \(pitch.frequency) Hz")
        #expect(pitch.clarity > 0.8)
    }

    @Test func findsLowE() throws {
        let detector = PitchDetector(sampleRate: 48_000)
        let pitch = try #require(detector.detect(sine(82.41, amplitude: 0.3, count: detector.preferredFrameLength)))
        #expect(abs(pitch.frequency - 82.41) < 0.3, "found \(pitch.frequency) Hz")
    }

    @Test func silenceHasNoPitch() {
        #expect(PitchDetector(sampleRate: 48_000).detect([Float](repeating: 0, count: 4096)) == nil)
    }

    @Test func noteNamesAndCents() {
        let a4 = MusicalNote(frequency: 440)
        #expect(a4.fullName == "A4")
        #expect(abs(a4.cents) < 1e-9)
        let sharp = MusicalNote(frequency: 445)
        #expect(sharp.fullName == "A4")
        #expect(abs(sharp.cents - 19.56) < 0.05)
        #expect(MusicalNote(frequency: 261.63).fullName == "C4")
        #expect(MusicalNote(frequency: 82.41).fullName == "E2")
        #expect(abs(MusicalNote.frequency(midi: 60) - 261.6256) < 0.001)
    }
}

@Suite("Onsets and trigger")
struct OnsetTests {
    @Test func timesTheGapBetweenTwoClicks() {
        var signal = [Float](repeating: 0.001, count: 96_000)
        for start in [24_000, 83_232] { // 0.5 s and 1.734 s
            for i in 0..<480 { signal[start + i] = Float(0.8 * exp(-Double(i) / 60) * (i % 2 == 0 ? 1 : -1)) }
        }
        var detector = OnsetDetector(sampleRate: 48_000, threshold: 0.3, holdoff: 0.05)
        var onsets: [Int64] = []
        for chunk in stride(from: 0, to: signal.count, by: 1000) {
            onsets += detector.process(Array(signal[chunk..<min(chunk + 1000, signal.count)]))
        }
        #expect(onsets.count == 2)
        if onsets.count == 2 {
            let gap = detector.time(ofSample: onsets[1]) - detector.time(ofSample: onsets[0])
            #expect(abs(gap - 1.234) < 0.0001, "gap \(gap)")
        }
    }

    @Test func risingEdge() {
        let x = sine(1000, count: 480)
        // 48 samples per period; sin(2πi/48) first reaches 0.1 at i = 1 of each period.
        #expect(ScopeTrigger.risingEdge(in: x, level: 0.1, range: 10..<480) == 49)
        #expect(ScopeTrigger.risingEdge(in: x, level: 2) == nil)
    }
}

@Suite("Signal generator")
struct SignalGeneratorTests {
    @Test func sineHasTheRightFrequencyAndAmplitude() throws {
        var generator = SignalGenerator(waveform: .sine, frequency: 1000, amplitude: 0.5)
        let out = generator.render(count: 4096, sampleRate: 48_000)
        let fft = SpectrumAnalyzer(size: 4096)
        let peak = try #require(SpectrumAnalyzer.peak(in: fft.amplitudes(out)))
        #expect(abs(fft.frequency(ofBin: peak.bin, sampleRate: 48_000) - 1000) < 2)
        #expect(abs(peak.amplitude - 0.5) < 0.03)
        #expect(out.allSatisfy { abs($0) <= 0.5001 })
    }

    @Test func sweepEndsAtEndFrequency() {
        let sweep = Sweep(startFrequency: 20, endFrequency: 20_000, duration: 10, logarithmic: true, repeats: false)
        #expect(abs(sweep.frequency(at: 0) - 20) < 1e-9)
        #expect(abs(sweep.frequency(at: 5) - 632.46) < 0.01) // geometric mean
        #expect(abs(sweep.frequency(at: 10) - 20_000) < 1e-6)
    }

    @Test func squareWaveHasOddHarmonics() {
        var generator = SignalGenerator(waveform: .square, frequency: 375, amplitude: 1) // bin 32 at 4096/48k
        let out = generator.render(count: 4096, sampleRate: 48_000)
        let amplitudes = SpectrumAnalyzer(size: 4096).amplitudes(out)
        // Fundamental 4/π, third harmonic 4/(3π), almost no second harmonic.
        #expect(abs(amplitudes[32] - Float(4 / Double.pi)) < 0.05)
        #expect(abs(amplitudes[96] - Float(4 / (3 * Double.pi))) < 0.03)
        #expect(amplitudes[64] < 0.02)
    }
}
