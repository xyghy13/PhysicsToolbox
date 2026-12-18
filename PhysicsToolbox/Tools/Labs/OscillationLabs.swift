import SwiftUI
import ToolboxKit

/// Shared analysis for the pendulum and spring labs: keeps the last seconds of a signal and
/// estimates its period.
struct OscillationAnalysis {
    var window = 20.0
    private(set) var signal = RingBuffer<Double>(capacity: 3000)
    private(set) var estimate: PeriodEstimate?
    /// Amplitude of the signal (peak), from its RMS over the last few periods.
    private(set) var amplitude = 0.0

    mutating func append(_ value: Double) { signal.append(value) }

    mutating func analyse(dt: Double, minPeriod: Double, maxPeriod: Double) {
        let n = Int(window / dt)
        let x = signal.suffix(n)
        guard x.count > Int(2 * minPeriod / dt) else { estimate = nil; return }
        var e = PeriodEstimator.zeroCrossings(of: x, dt: dt)
        if e == nil || (e!.jitter > 0.1) || e!.period < minPeriod || e!.period > maxPeriod {
            e = PeriodEstimator.autocorrelation(of: x, dt: dt, minPeriod: minPeriod, maxPeriod: maxPeriod)
        }
        estimate = e
        if let period = e?.period {
            let recent = Array(x.suffix(Int(2 * period / dt)))
            amplitude = Statistics.rms(recent.map { $0 - Statistics.mean(recent) }) * 2.squareRoot()
        }
    }

    mutating func reset() {
        signal.removeAll()
        estimate = nil
        amplitude = 0
    }
}

// MARK: - Pendulum

@MainActor
@Observable
final class PendulumModel {
    var length = 1.0
    var correctAmplitude = true
    private(set) var analysis = OscillationAnalysis()
    private(set) var history = History(names: ["ω"], colors: [.green], window: 10)
    @ObservationIgnored private var axisBuffers = [RingBuffer<Double>(capacity: 2000), RingBuffer<Double>(capacity: 2000), RingBuffer<Double>(capacity: 2000)]
    @ObservationIgnored private var buffer = History(names: ["ω"], colors: [.green], window: 10)
    @ObservationIgnored private var throttle = Throttle(hz: 20)
    @ObservationIgnored private var analysisThrottle = Throttle(hz: 2)
    @ObservationIgnored private var start: Double?
    @ObservationIgnored private var axis = 2
    let recorder = Recorder(name: "pendulum", columns: ["ωx (rad/s)", "ωy (rad/s)", "ωz (rad/s)"])

    func run() async {
        await MotionService.shared.stream(scenario: .pendulum) { [weak self] s in self?.receive(s) }
    }

    private func receive(_ s: MotionSample) {
        let t0 = start ?? s.time
        start = t0
        let r = s.rotationRate
        for i in 0..<3 { axisBuffers[i].append(r[i]) }
        // Follow the axis that swings the most.
        if axisBuffers[0].count % 100 == 0 {
            let variances = axisBuffers.map { Statistics.standardDeviation($0.elements) }
            axis = variances.indices.max { variances[$0] < variances[$1] } ?? 2
        }
        analysis.append(r[axis])
        buffer.append(time: s.time - t0, values: [r[axis].degrees])
        recorder.append(time: s.time, values: [r.x, r.y, r.z])
        if analysisThrottle.ready(s.time) {
            analysis.analyse(dt: 1 / MotionService.rate, minPeriod: 0.3, maxPeriod: 6)
        }
        if throttle.ready(s.time) { history = buffer }
    }

    var period: Double? { analysis.estimate?.period }

    /// Swing amplitude in radians: angular velocity amplitude Ω = θ₀·2π/T.
    var amplitude: Double? {
        guard let period else { return nil }
        return analysis.amplitude * period / (2 * .pi)
    }

    var gravity: Double? {
        guard let period else { return nil }
        return Mechanics.pendulumGravity(length: length, period: period, amplitude: correctAmplitude ? (amplitude ?? 0) : 0)
    }

    /// Uncertainty of g from the spread of the cycle lengths.
    var gravityUncertainty: Double? {
        guard let e = analysis.estimate, let g = gravity, e.cycles > 1 else { return nil }
        return g * 2 * e.jitter / Double(e.cycles).squareRoot()
    }

    func reset() {
        analysis.reset()
        buffer.removeAll()
        history = buffer
        for i in axisBuffers.indices { axisBuffers[i].removeAll() }
    }
}

struct PendulumLab: View {
    @State private var model = PendulumModel()

    var body: some View {
        ToolContainer(tool: .pendulum) {
            Card {
                BigReadout(value: model.gravity.fixed(3), unit: "m/s²", caption: "Gravitational acceleration g")
                if let u = model.gravityUncertainty {
                    Text(verbatim: "± \(u.fixed(3)) m/s²").font(.footnote.monospacedDigit()).foregroundStyle(.secondary)
                }
                StatGrid(columns: 3) {
                    StatReadout(title: "Period", value: model.period.fixed(3), unit: "s")
                    StatReadout(title: "Cycles", value: model.analysis.estimate.map { "\($0.cycles)" } ?? "—")
                    StatReadout(title: "Amplitude", value: model.amplitude.map { $0.degrees.fixed(1) } ?? "—", unit: "°",
                                tint: (model.amplitude ?? 0).degrees > 15 ? .orange : .primary)
                }
            }
            Card(title: "Angular velocity") {
                LiveChart(series: model.history.series, yLabel: "°/s", xDomain: model.history.xDomain)
            }
            Card(title: "Pendulum") {
                Stepper(value: $model.length, in: 0.1...5, step: 0.01) {
                    LabeledContent("Length to the phone's centre") { Text(verbatim: "\(model.length.fixed(2)) m") }
                }
                Toggle("Correct for swing amplitude", isOn: $model.correctAmplitude)
                Text("Theory: T = 2π√(L/g). For L = \(model.length.fixed(2)) m and g = 9.81 m/s², T = \(Mechanics.pendulumPeriod(length: model.length).fixed(3)) s.")
                    .font(.footnote).foregroundStyle(.secondary)
                Button("Reset", systemImage: "arrow.counterclockwise") { model.reset() }
                    .buttonStyle(.bordered)
            }
            Card { RecordControls(recorder: model.recorder) }
        }
        .task { await model.run() }
    }
}

// MARK: - Spring

@MainActor
@Observable
final class SpringModel {
    var extraMass = 0.0 // grams
    private(set) var analysis = OscillationAnalysis()
    private(set) var history = History(names: ["a"], colors: [.green], window: 10)
    @ObservationIgnored private var buffer = History(names: ["a"], colors: [.green], window: 10)
    @ObservationIgnored private var throttle = Throttle(hz: 20)
    @ObservationIgnored private var analysisThrottle = Throttle(hz: 2)
    @ObservationIgnored private var start: Double?
    let recorder = Recorder(name: "spring", columns: ["vertical acceleration (m/s²)"])

    func run() async {
        analysis.window = 15
        await MotionService.shared.stream(scenario: .spring) { [weak self] s in self?.receive(s) }
    }

    private func receive(_ s: MotionSample) {
        let t0 = start ?? s.time
        start = t0
        let g = s.gravity
        let n = (g.x * g.x + g.y * g.y + g.z * g.z).squareRoot()
        guard n > 0 else { return }
        // Acceleration along gravity (down), m/s².
        let a = (s.userAcceleration.x * g.x + s.userAcceleration.y * g.y + s.userAcceleration.z * g.z) / n * Mechanics.standardGravity
        analysis.append(a)
        buffer.append(time: s.time - t0, values: [a])
        recorder.append(time: s.time, values: [a])
        if analysisThrottle.ready(s.time) {
            analysis.analyse(dt: 1 / MotionService.rate, minPeriod: 0.15, maxPeriod: 5)
        }
        if throttle.ready(s.time) { history = buffer }
    }

    var mass: Double { Settings.phoneMass + extraMass / 1000 }
    var period: Double? { analysis.estimate?.period }
    var springConstant: Double? { period.map { Mechanics.springConstant(mass: mass, period: $0) } }

    /// Displacement amplitude from the acceleration amplitude: x = a/ω².
    var displacement: Double? {
        guard let period else { return nil }
        let w = 2 * .pi / period
        return analysis.amplitude / (w * w)
    }

    func reset() {
        analysis.reset()
        buffer.removeAll()
        history = buffer
    }
}

struct SpringLab: View {
    @State private var model = SpringModel()

    var body: some View {
        ToolContainer(tool: .spring) {
            Card {
                BigReadout(value: model.springConstant.fixed(2), unit: "N/m", caption: "Spring constant k")
                StatGrid(columns: 3) {
                    StatReadout(title: "Period", value: model.period.fixed(3), unit: "s")
                    StatReadout(title: "Frequency", value: model.period.map { (1 / $0).fixed(2) } ?? "—", unit: "Hz")
                    StatReadout(title: "Amplitude", value: model.displacement.map { ($0 * 100).fixed(1) } ?? "—", unit: "cm")
                }
            }
            Card(title: "Vertical acceleration") {
                LiveChart(series: model.history.series, yLabel: "m/s²", xDomain: model.history.xDomain)
            }
            Card(title: "Mass") {
                LabeledContent("Phone (set in Settings)") { Text(verbatim: "\((Settings.phoneMass * 1000).fixed(0)) g") }
                Stepper(value: $model.extraMass, in: 0...2000, step: 5) {
                    LabeledContent("Added mass (bag, weights)") { Text(verbatim: "\(model.extraMass.fixed(0)) g") }
                }
                LabeledContent("Total") { Text(verbatim: "\((model.mass * 1000).fixed(0)) g").bold() }
                Button("Reset", systemImage: "arrow.counterclockwise") { model.reset() }
                    .buttonStyle(.bordered)
            }
            Card { RecordControls(recorder: model.recorder) }
        }
        .task { await model.run() }
    }
}
