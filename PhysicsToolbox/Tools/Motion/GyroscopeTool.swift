import SwiftUI
import ToolboxKit

@MainActor
@Observable
final class GyroscopeModel {
    var inDegrees = true
    private(set) var rate = SIMD3<Double>(repeating: 0)
    private(set) var attitude = SIMD3<Double>(repeating: 0)
    private(set) var history = History(names: ["x", "y", "z"], colors: [.red, .green, .blue])
    @ObservationIgnored private var buffer = History(names: ["x", "y", "z"], colors: [.red, .green, .blue])
    @ObservationIgnored private var smoothed = VectorLowPassFilter(timeConstant: 0.1, sampleInterval: 0.01)
    @ObservationIgnored private var throttle = Throttle(hz: 25)
    @ObservationIgnored private var start: Double?
    let recorder = Recorder(name: "rotation", columns: ["x (rad/s)", "y (rad/s)", "z (rad/s)"])

    func run() async {
        await MotionService.shared.stream(scenario: .spin) { [weak self] s in self?.receive(s) }
    }

    private func receive(_ s: MotionSample) {
        let t0 = start ?? s.time
        start = t0
        let r = smoothed(s.rotationRate)
        buffer.append(time: s.time - t0, values: [s.rotationRate.x, s.rotationRate.y, s.rotationRate.z])
        recorder.append(time: s.time, values: [s.rotationRate.x, s.rotationRate.y, s.rotationRate.z])
        if throttle.ready(s.time) {
            rate = r
            attitude = s.attitude
            history = buffer
        }
    }

    var magnitude: Double { (rate.x * rate.x + rate.y * rate.y + rate.z * rate.z).squareRoot() }
    var rpm: Double { Mechanics.rpm(angularVelocity: magnitude) }
    func display(_ radPerSecond: Double) -> Double { inDegrees ? radPerSecond.degrees : radPerSecond }
    var unit: String { inDegrees ? "°/s" : "rad/s" }
}

struct GyroscopeTool: View {
    @State private var model = GyroscopeModel()

    var body: some View {
        ToolContainer(tool: .gyroscope) {
            Card {
                BigReadout(value: model.rpm.fixed(1), unit: "rpm", caption: "Rotation speed")
                StatGrid(columns: 4) {
                    StatReadout(title: "x", value: model.display(model.rate.x).signed(1), tint: .red)
                    StatReadout(title: "y", value: model.display(model.rate.y).signed(1), tint: .green)
                    StatReadout(title: "z", value: model.display(model.rate.z).signed(1), tint: .blue)
                    StatReadout(title: "Total", value: model.display(model.magnitude).fixed(1))
                }
                Text(verbatim: model.unit).font(.caption).foregroundStyle(.secondary)
            }
            Card {
                LiveChart(series: model.history.series.map { s in
                    ChartSeries(name: s.name, color: s.color, points: s.points.map { ChartPoint(x: $0.x, y: model.display($0.y)) })
                }, yLabel: model.unit, xDomain: model.history.xDomain)
            }
            Card(title: "Attitude") {
                StatGrid(columns: 3) {
                    StatReadout(title: "Roll", value: model.attitude.x.degrees.signed(1), unit: "°")
                    StatReadout(title: "Pitch", value: model.attitude.y.degrees.signed(1), unit: "°")
                    StatReadout(title: "Yaw", value: model.attitude.z.degrees.signed(1), unit: "°")
                }
            }
            Card {
                Picker("Unit", selection: $model.inDegrees) {
                    Text(verbatim: "°/s").tag(true)
                    Text(verbatim: "rad/s").tag(false)
                }
                .pickerStyle(.segmented)
            }
            Card { RecordControls(recorder: model.recorder) }
        }
        .task { await model.run() }
    }
}
