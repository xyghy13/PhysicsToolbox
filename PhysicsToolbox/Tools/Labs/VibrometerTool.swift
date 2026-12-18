import Charts
import SwiftUI
import ToolboxKit

@MainActor
@Observable
final class VibrometerModel {
    private(set) var spectrum: [ChartPoint] = []
    private(set) var dominant: (frequency: Double, amplitude: Double)?
    private(set) var rms = 0.0
    private(set) var peak = 0.0
    private(set) var history = History(names: ["a"], colors: [.green], window: 5)
    @ObservationIgnored private var buffer = History(names: ["a"], colors: [.green], window: 5)
    @ObservationIgnored private var axes = [RingBuffer<Double>(capacity: 1024), RingBuffer<Double>(capacity: 1024), RingBuffer<Double>(capacity: 1024)]
    /// Results start after 1.28 s with a 128-point FFT and sharpen to 512 points (5.12 s, 0.2 Hz bins).
    @ObservationIgnored private let analyzers = [128, 256, 512].map { SpectrumAnalyzer(size: $0) }
    @ObservationIgnored private var throttle = Throttle(hz: 20)
    @ObservationIgnored private var analysisThrottle = Throttle(hz: 4)
    @ObservationIgnored private var start: Double?
    @ObservationIgnored private var axis = 2
    let recorder = Recorder(name: "vibration", columns: ["x (m/s²)", "y (m/s²)", "z (m/s²)"])

    func run() async {
        await MotionService.shared.stream(scenario: .vibration) { [weak self] s in self?.receive(s) }
    }

    private func receive(_ s: MotionSample) {
        let t0 = start ?? s.time
        start = t0
        let a = s.userAcceleration * Mechanics.standardGravity
        for i in 0..<3 { axes[i].append(a[i]) }
        buffer.append(time: s.time - t0, values: [a[axis]])
        recorder.append(time: s.time, values: [a.x, a.y, a.z])
        if analysisThrottle.ready(s.time) { analyse() }
        if throttle.ready(s.time) { history = buffer }
    }

    private func analyse() {
        guard let analyzer = analyzers.last(where: { $0.size <= axes[0].count }) else { return }
        // The axis with the most vibration.
        let sd = axes.map { Statistics.standardDeviation($0.suffix(analyzer.size)) }
        axis = sd.indices.max { sd[$0] < sd[$1] } ?? 2
        let x = axes[axis].suffix(analyzer.size)
        let m = Statistics.mean(x)
        let centred = x.map { $0 - m }
        rms = Statistics.rms(centred)
        peak = centred.map(abs).max() ?? 0
        let amplitudes = analyzer.amplitudes(centred.map(Float.init))
        let rate = MotionService.rate
        spectrum = amplitudes.indices.dropFirst().map { ChartPoint(x: analyzer.frequency(ofBin: Double($0), sampleRate: rate), y: Double(amplitudes[$0])) }
        if let p = SpectrumAnalyzer.peak(in: amplitudes, minBin: 3), Double(p.amplitude) > 0.005 {
            dominant = (analyzer.frequency(ofBin: p.bin, sampleRate: rate), Double(p.amplitude))
        } else {
            dominant = nil
        }
    }

    var axisName: String { ["x", "y", "z"][axis] }

    /// Displacement amplitude at the dominant frequency: x = a/(2πf)².
    var displacement: Double? {
        guard let d = dominant, d.frequency > 0 else { return nil }
        let w = 2 * .pi * d.frequency
        return d.amplitude / (w * w)
    }
}

struct VibrometerTool: View {
    @State private var model = VibrometerModel()

    var body: some View {
        ToolContainer(tool: .vibrometer) {
            Card {
                BigReadout(value: model.dominant.map { $0.frequency.fixed(1) } ?? "—", unit: "Hz", caption: "Main vibration frequency")
                StatGrid(columns: 3) {
                    StatReadout(title: "RMS", value: model.rms.fixed(3), unit: "m/s²")
                    StatReadout(title: "Peak", value: model.peak.fixed(3), unit: "m/s²")
                    StatReadout(title: "Displacement", value: model.displacement.map { ($0 * 1000).fixed(2) } ?? "—", unit: "mm")
                }
            }
            Card(title: "Spectrum (0–50 Hz)") {
                Chart(model.spectrum) { p in
                    BarMark(x: .value("Hz", p.x), y: .value("m/s²", p.y), width: .fixed(2))
                        .foregroundStyle(.green)
                }
                .chartXScale(domain: 0...50)
                .chartXAxisLabel("Hz", alignment: .trailing)
                .chartYAxisLabel("m/s²")
                .frame(height: 180)
            }
            Card {
                LiveChart(series: model.history.series, yLabel: "m/s²", xDomain: model.history.xDomain, height: 140)
                Text("Axis with the most vibration: \(model.axisName)")
                    .font(.caption).foregroundStyle(.secondary)
            }
            Card { RecordControls(recorder: model.recorder) }
        }
        .task { await model.run() }
    }
}
