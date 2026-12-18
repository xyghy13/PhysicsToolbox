import SwiftUI
import ToolboxKit

@MainActor
@Observable
final class MagnetometerModel {
    private(set) var field = SIMD3<Double>(repeating: 0)
    private(set) var accuracy = -1
    private(set) var baseline: Double?
    private(set) var peak = 0.0
    var sound = false {
        didSet { if !sound { ToneEngine.shared.stop() } }
    }
    private(set) var history = History(names: ["x", "y", "z", "|B|"], colors: [.red, .green, .blue, .primary])
    @ObservationIgnored private var buffer = History(names: ["x", "y", "z", "|B|"], colors: [.red, .green, .blue, .primary])
    @ObservationIgnored private var filter = VectorLowPassFilter(timeConstant: 0.08, sampleInterval: 0.01)
    @ObservationIgnored private var throttle = Throttle(hz: 25)
    @ObservationIgnored private var start: Double?
    let recorder = Recorder(name: "magnetic-field", columns: ["x (µT)", "y (µT)", "z (µT)", "total (µT)"])

    func run() async {
        await MotionService.shared.stream(scenario: .handheld) { [weak self] s in self?.receive(s) }
        ToneEngine.shared.stop()
    }

    private func receive(_ s: MotionSample) {
        let b = filter(s.magneticField)
        let total = (b.x * b.x + b.y * b.y + b.z * b.z).squareRoot()
        let t0 = start ?? s.time
        start = t0
        buffer.append(time: s.time - t0, values: [b.x, b.y, b.z, total])
        recorder.append(time: s.time, values: [b.x, b.y, b.z, total])
        if total > peak { peak = total }
        guard throttle.ready(s.time) else { return }
        field = b
        accuracy = s.magneticAccuracy
        history = buffer
        if sound {
            // Pitch rises with the change from the zero point: 300 Hz + 15 Hz per µT.
            let change = abs(total - (baseline ?? total))
            let engine = ToneEngine.shared
            engine.amplitude = 0.25
            engine.frequency = min(300 + 15 * change, 3000)
            if !engine.isPlaying { engine.play() }
        }
    }

    var total: Double { (field.x * field.x + field.y * field.y + field.z * field.z).squareRoot() }
    var change: Double? { baseline.map { total - $0 } }

    func zero() {
        baseline = total
        peak = total
    }
}

struct MagnetometerTool: View {
    @State private var model = MagnetometerModel()

    var body: some View {
        ToolContainer(tool: .magnetometer) {
            Card {
                BigReadout(value: model.total.fixed(1), unit: "µT", caption: "Total field")
                StatGrid(columns: 4) {
                    StatReadout(title: "x", value: model.field.x.signed(1), tint: .red)
                    StatReadout(title: "y", value: model.field.y.signed(1), tint: .green)
                    StatReadout(title: "z", value: model.field.z.signed(1), tint: .blue)
                    StatReadout(title: "Peak", value: model.peak.fixed(0))
                }
            }
            if let change = model.change {
                Card(title: "Metal finder") {
                    HStack {
                        StatReadout(title: "Change from zero", value: change.signed(1), unit: "µT",
                                    tint: abs(change) > 10 ? .red : .primary)
                        Gauge(value: min(abs(change), 100), in: 0...100) { EmptyView() }
                            .gaugeStyle(.accessoryLinearCapacity)
                            .tint(Gradient(colors: [.green, .yellow, .red]))
                    }
                }
            }
            Card {
                LiveChart(series: model.history.series, yLabel: "µT", xDomain: model.history.xDomain)
            }
            Card {
                HStack {
                    Button("Zero", systemImage: "scope") { model.zero() }
                        .buttonStyle(.borderedProminent)
                    Spacer()
                    Toggle(isOn: $model.sound) { Label("Sound", systemImage: "speaker.wave.2") }
                        .toggleStyle(.button)
                        .buttonStyle(.bordered)
                }
                Text(model.accuracy < 0 ? "Raw sensor: includes the phone's own field." : "Calibrated field.")
                    .font(.footnote)
                    .foregroundStyle(.secondary)
            }
            Card { RecordControls(recorder: model.recorder) }
        }
        .task { await model.run() }
    }
}
