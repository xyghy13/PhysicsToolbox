import SwiftUI
import ToolboxKit

enum AccelerationUnit: String, CaseIterable, Identifiable {
    case g, metresPerSecondSquared
    var id: String { rawValue }
    var symbol: String { self == .g ? "g" : "m/s²" }
    var factor: Double { self == .g ? 1 : Mechanics.standardGravity }
}

@MainActor
@Observable
final class GForceModel {
    var includeGravity = true
    var unit = AccelerationUnit.g
    private(set) var current = SIMD3<Double>(0, 0, -1)
    private(set) var peak = 0.0
    private(set) var history = History(names: ["x", "y", "z", "|a|"], colors: [.red, .green, .blue, .primary])
    @ObservationIgnored private var buffer = History(names: ["x", "y", "z", "|a|"], colors: [.red, .green, .blue, .primary])
    @ObservationIgnored private var throttle = Throttle(hz: 25)
    @ObservationIgnored private var start: Double?
    let recorder = Recorder(name: "acceleration", columns: ["x (g)", "y (g)", "z (g)", "total (g)"])

    func run() async {
        await MotionService.shared.stream(scenario: .handheld) { [weak self] s in self?.receive(s) }
    }

    private func receive(_ s: MotionSample) {
        let a = includeGravity ? s.totalAcceleration : s.userAcceleration
        let magnitude = (a.x * a.x + a.y * a.y + a.z * a.z).squareRoot()
        let t0 = start ?? s.time
        start = t0
        buffer.append(time: s.time - t0, values: [a.x, a.y, a.z, magnitude])
        recorder.append(time: s.time, values: [a.x, a.y, a.z, magnitude])
        if magnitude > peak { peak = magnitude }
        if throttle.ready(s.time) {
            current = a
            history = buffer
        }
    }

    var magnitude: Double { (current.x * current.x + current.y * current.y + current.z * current.z).squareRoot() }

    func resetPeak() { peak = 0 }

    func scaled(_ series: [ChartSeries]) -> [ChartSeries] {
        series.map { s in ChartSeries(name: s.name, color: s.color, points: s.points.map { ChartPoint(x: $0.x, y: $0.y * unit.factor) }) }
    }
}

struct GForceTool: View {
    @State private var model = GForceModel()

    var body: some View {
        let f = model.unit.factor
        ToolContainer(tool: .gForce) {
            Card {
                BigReadout(value: (model.magnitude * f).fixed(model.unit == .g ? 3 : 2), unit: model.unit.symbol,
                           caption: model.includeGravity ? "Total acceleration" : "Acceleration without gravity")
                StatGrid(columns: 4) {
                    StatReadout(title: "x", value: (model.current.x * f).signed(2), tint: .red)
                    StatReadout(title: "y", value: (model.current.y * f).signed(2), tint: .green)
                    StatReadout(title: "z", value: (model.current.z * f).signed(2), tint: .blue)
                    StatReadout(title: "Peak", value: (model.peak * f).fixed(2))
                }
            }
            Card {
                LiveChart(series: model.scaled(model.history.series), yLabel: model.unit.symbol, xDomain: model.history.xDomain)
            }
            Card {
                Toggle("Include gravity", isOn: $model.includeGravity)
                Picker("Unit", selection: $model.unit) {
                    ForEach(AccelerationUnit.allCases) { Text(verbatim: $0.symbol).tag($0) }
                }
                .pickerStyle(.segmented)
                Button("Reset peak") { model.resetPeak() }
            }
            Card { RecordControls(recorder: model.recorder) }
        }
        .task { await model.run() }
    }
}
