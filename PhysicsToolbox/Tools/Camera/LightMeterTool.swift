import AVFoundation
import SwiftUI
import ToolboxKit

@MainActor
@Observable
final class LightMeterModel {
    let camera = CameraService()
    var calibration = Settings.calibration("light.factor", default: 1) {
        didSet { Settings.setCalibration("light.factor", calibration) }
    }
    var hold = false
    private(set) var lux: Double?
    private(set) var ev: Double?
    private(set) var points: [ChartPoint] = []
    private(set) var minLux = Double.infinity
    private(set) var maxLux = 0.0
    @ObservationIgnored private var smoothing = LowPassFilter(timeConstant: 0.4, sampleInterval: 0.1)
    @ObservationIgnored private var start = ContinuousClock.now
    let recorder = Recorder(name: "light", columns: ["illuminance (lx)", "EV100"])

    func run() async {
        camera.onReading = { [weak self] r in self?.receive(r) }
        await camera.run(fixedWhiteBalance: false)
    }

    /// Illuminance without the calibration factor.
    private(set) var rawLux: Double?

    private func receive(_ r: CameraReading) {
        guard !hold else { return }
        let ev = r.sceneEV100
        let raw = Photometry.illuminance(ev100: ev)
        rawLux = raw
        // Smooth in the log domain: light levels span many decades.
        let smoothed = pow(2, smoothing(log2(raw)))
        let value = smoothed * calibration
        lux = value
        self.ev = ev
        minLux = min(minLux, value)
        maxLux = max(maxLux, value)
        let t = (ContinuousClock.now - start).seconds
        points.append(ChartPoint(x: t, y: value))
        if points.count > 600 { points.removeFirst(points.count - 600) }
        recorder.append(time: t, values: [value, ev])
    }

    func calibrate(to reference: Double) {
        guard let rawLux, rawLux > 0, reference > 0 else { return }
        calibration = reference / rawLux
    }

    func resetStats() {
        minLux = .infinity
        maxLux = 0
    }

    static func comparison(_ lux: Double) -> LocalizedStringKey {
        switch lux {
        case ..<10: "Dark: twilight or a dim room"
        case ..<100: "Dim: living room at night"
        case ..<300: "Home lighting"
        case ..<750: "Office or classroom lighting"
        case ..<2000: "Bright workspace or overcast day"
        case ..<20_000: "Daylight in the shade"
        default: "Direct sunlight"
        }
    }
}

struct LightMeterTool: View {
    @State private var model = LightMeterModel()
    @State private var reference = 500.0
    @State private var showCalibration = false

    var body: some View {
        ToolContainer(tool: .lightMeter) {
            if model.camera.state == .denied {
                PermissionNotice(message: "Camera access is off. Allow it in Settings to measure light.")
            }
            Card {
                ZStack(alignment: .topTrailing) {
                    Group {
                        if AppEnvironment.isSimulated {
                            SimulatedCameraView()
                        } else {
                            CameraPreview(session: model.camera.controller.session)
                        }
                    }
                    .frame(height: 150)
                    .clipShape(RoundedRectangle(cornerRadius: 12))
                    Button {
                        model.camera.switchCamera(fixedWhiteBalance: false)
                    } label: {
                        Image(systemName: "arrow.triangle.2.circlepath.camera").padding(8)
                    }
                    .buttonStyle(.bordered)
                    .padding(6)
                }
                BigReadout(value: model.lux.map(format) ?? "—", unit: "lx", caption: "Illuminance (estimate)")
                if let lux = model.lux {
                    Text(LightMeterModel.comparison(lux)).font(.footnote).foregroundStyle(.secondary)
                }
            }
            Card {
                let r = model.camera.latest
                StatGrid(columns: 3) {
                    StatReadout(title: "EV100", value: model.ev.fixed(1))
                    StatReadout(title: "Min", value: model.minLux.isFinite ? format(model.minLux) : "—", unit: "lx")
                    StatReadout(title: "Max", value: model.maxLux > 0 ? format(model.maxLux) : "—", unit: "lx")
                    StatReadout(title: "ISO", value: r.map { $0.iso.fixed(0) } ?? "—")
                    StatReadout(title: "Shutter", value: r.map { shutter($0.exposureDuration) } ?? "—", unit: "s")
                    StatReadout(title: "Aperture", value: r.map { "f/" + $0.aperture.fixed(1) } ?? "—")
                }
            }
            Card {
                LiveChart(series: [ChartSeries(name: "lx", color: .yellow, points: model.points)], yLabel: "lx")
            }
            Card {
                HStack {
                    Toggle(isOn: $model.hold) { Label("Hold", systemImage: "pause.circle") }
                        .toggleStyle(.button)
                    Button("Reset min/max") { model.resetStats() }
                    Spacer()
                    Button("Calibrate", systemImage: "slider.horizontal.3") { showCalibration = true }
                }
                .buttonStyle(.bordered)
            }
            Card { RecordControls(recorder: model.recorder) }
        }
        .task { await model.run() }
        .sheet(isPresented: $showCalibration) {
            NavigationStack {
                Form {
                    Section {
                        LabeledContent("Reference reading") {
                            TextField("lx", value: $reference, format: .number)
                                .keyboardType(.decimalPad)
                                .multilineTextAlignment(.trailing)
                        }
                        Button("Match the current reading") { model.calibrate(to: reference) }
                        LabeledContent("Factor") { Text(verbatim: model.calibration.fixed(3)) }
                        Button("Restore default") { model.calibration = 1 }
                    } footer: {
                        Text("Hold the phone next to a lux meter, aimed the same way, enter its reading and tap Match.")
                    }
                }
                .navigationTitle("Calibration")
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .confirmationAction) {
                        Button("Done") { showCalibration = false }
                    }
                }
            }
            .presentationDetents([.medium])
        }
    }

    private func format(_ lux: Double) -> String {
        lux >= 1000 ? lux.formatted(.number.precision(.significantDigits(3))) : lux.fixed(lux < 10 ? 1 : 0)
    }

    private func shutter(_ seconds: Double) -> String {
        seconds >= 0.5 ? seconds.fixed(1) : "1/" + (1 / seconds).fixed(0)
    }
}
