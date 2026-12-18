import SwiftUI
import ToolboxKit

enum PressureUnit: String, CaseIterable, Identifiable {
    case hPa, kPa, mmHg, inHg
    var id: String { rawValue }
    var symbol: String { rawValue }
    func convert(_ hPa: Double) -> Double {
        switch self {
        case .hPa: hPa
        case .kPa: hPa / 10
        case .mmHg: hPa * 0.750_062
        case .inHg: hPa * 0.029_530
        }
    }
    var digits: Int { self == .kPa || self == .inHg ? 3 : 2 }
}

@MainActor
@Observable
final class BarometerModel {
    var unit = PressureUnit.hPa
    private(set) var latest: AltitudeSample?
    private(set) var times: [Double] = []
    private(set) var pressures: [Double] = []
    let recorder = Recorder(name: "pressure", columns: ["pressure (hPa)"])

    func run() async {
        await AltimeterService.shared.stream { [weak self] s in
            guard let self else { return }
            self.latest = s
            self.times.append(s.time)
            self.pressures.append(s.pressure)
            self.recorder.append(time: s.time, values: [s.pressure])
        }
    }

    var tendency: Double? { Barometric.tendency(times: times, pressures: pressures) }

    var seaLevelPressure: Double? {
        guard let s = latest, let altitude = s.absoluteAltitude else { return nil }
        return Barometric.seaLevelPressure(stationPressure: s.pressure, altitude: altitude)
    }

    var series: [ChartSeries] {
        [ChartSeries(name: "p", color: .teal, points: zip(times, pressures).map { ChartPoint(x: $0, y: unit.convert($1)) })]
    }
}

struct BarometerTool: View {
    @State private var model = BarometerModel()

    var body: some View {
        ToolContainer(tool: .barometer) {
            if let s = model.latest {
                Card {
                    BigReadout(value: model.unit.convert(s.pressure).fixed(model.unit.digits), unit: model.unit.symbol, caption: "Air pressure")
                    StatGrid(columns: 2) {
                        StatReadout(title: "Trend per 3 h", value: model.tendency.map { $0.signed(2) } ?? "—", unit: "hPa")
                        StatReadout(title: "Sea-level pressure", value: model.seaLevelPressure.fixed(1), unit: "hPa")
                        StatReadout(title: "Pressure altitude", value: Barometric.altitude(pressure: s.pressure).fixed(0), unit: "m")
                        StatReadout(title: "Boiling point of water", value: boilingPoint(hPa: s.pressure).fixed(1), unit: "°C")
                    }
                    if let t = model.tendency {
                        Label(t < -1 ? "Falling: weather may get worse" : t > 1 ? "Rising: weather may improve" : "Steady",
                              systemImage: t < -1 ? "arrow.down.right" : t > 1 ? "arrow.up.right" : "arrow.right")
                            .font(.footnote.bold())
                            .foregroundStyle(t < -1 ? .orange : t > 1 ? .green : .secondary)
                    } else {
                        Text("The trend appears after a minute of readings.")
                            .font(.footnote).foregroundStyle(.secondary)
                    }
                }
                Card {
                    LiveChart(series: model.series, yLabel: model.unit.symbol, fitSpan: model.unit.convert(1))
                }
            } else {
                Card { ProgressView("Waiting for the barometer…") }
            }
            Card {
                Picker("Unit", selection: $model.unit) {
                    ForEach(PressureUnit.allCases) { Text(verbatim: $0.symbol).tag($0) }
                }
                .pickerStyle(.segmented)
            }
            Card { RecordControls(recorder: model.recorder) }
        }
        .task { await model.run() }
    }

    /// Boiling point of water at a pressure (Antoine equation, °C).
    private func boilingPoint(hPa: Double) -> Double {
        let mmHg = hPa * 0.750_062
        return 1730.63 / (8.07131 - log10(mmHg)) - 233.426
    }
}
