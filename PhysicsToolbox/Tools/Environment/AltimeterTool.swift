import SwiftUI
import ToolboxKit

@MainActor
@Observable
final class AltimeterModel {
    var floorHeight = 3.0
    private(set) var latest: AltitudeSample?
    private(set) var zero = 0.0
    private(set) var points: [ChartPoint] = []
    private(set) var highest = -Double.infinity
    private(set) var lowest = Double.infinity
    let recorder = Recorder(name: "altitude", columns: ["height change (m)", "pressure (hPa)"])

    func run() async {
        await AltimeterService.shared.stream { [weak self] s in self?.receive(s) }
    }

    private func receive(_ s: AltitudeSample) {
        latest = s
        let h = s.relativeAltitude - zero
        points.append(ChartPoint(x: s.time, y: h))
        highest = max(highest, h)
        lowest = min(lowest, h)
        recorder.append(time: s.time, values: [h, s.pressure])
    }

    var height: Double { (latest?.relativeAltitude ?? 0) - zero }
    var floors: Int { Barometric.floors(heightChange: height, floorHeight: floorHeight) }

    func reset() {
        zero = latest?.relativeAltitude ?? 0
        points = []
        highest = 0
        lowest = 0
    }
}

struct AltimeterTool: View {
    @State private var model = AltimeterModel()

    var body: some View {
        ToolContainer(tool: .altimeter) {
            Card {
                BigReadout(value: model.height.signed(2), unit: "m", caption: "Height change since reset")
                StatGrid(columns: 2) {
                    StatReadout(title: "Floors", value: model.floors.formatted(.number.sign(strategy: .always(includingZero: false))))
                    StatReadout(title: "Above sea level",
                                value: model.latest?.absoluteAltitude.map { $0.fixed(0) } ?? "—",
                                unit: model.latest?.absoluteAccuracy.map { "m ±" + $0.fixed(0) } ?? "m")
                    StatReadout(title: "Highest", value: model.highest.isFinite ? model.highest.signed(2) : "—", unit: "m")
                    StatReadout(title: "Lowest", value: model.lowest.isFinite ? model.lowest.signed(2) : "—", unit: "m")
                }
            }
            Card {
                LiveChart(series: [ChartSeries(name: "h", color: .teal, points: model.points)], yLabel: "m")
            }
            Card {
                Stepper(value: $model.floorHeight, in: 2...6, step: 0.1) {
                    LabeledContent("Floor height") { Text(verbatim: "\(model.floorHeight.fixed(1)) m") }
                }
                Button("Reset", systemImage: "arrow.counterclockwise") { model.reset() }
                    .buttonStyle(.borderedProminent)
            }
            Card { RecordControls(recorder: model.recorder) }
        }
        .task { await model.run() }
    }
}
