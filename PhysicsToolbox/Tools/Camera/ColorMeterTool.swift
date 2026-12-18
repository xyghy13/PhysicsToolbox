import SwiftUI
import ToolboxKit

@MainActor
@Observable
final class ColorMeterModel {
    let camera = CameraService()
    var fixedWhiteBalance = true {
        didSet { camera.controller.setWhiteBalance(fixed: fixedWhiteBalance) }
    }
    var hold = false
    private(set) var color: RGBColor?
    @ObservationIgnored private var r = LowPassFilter(timeConstant: 0.25, sampleInterval: 0.1)
    @ObservationIgnored private var g = LowPassFilter(timeConstant: 0.25, sampleInterval: 0.1)
    @ObservationIgnored private var b = LowPassFilter(timeConstant: 0.25, sampleInterval: 0.1)

    func run() async {
        camera.onReading = { [weak self] reading in
            guard let self, !self.hold else { return }
            let c = reading.centerColor
            self.color = RGBColor(red: self.r(c.red), green: self.g(c.green), blue: self.b(c.blue))
        }
        await camera.run(fixedWhiteBalance: fixedWhiteBalance)
    }
}

struct ColorMeterTool: View {
    @State private var model = ColorMeterModel()
    @State private var copied = false

    var body: some View {
        ToolContainer(tool: .colorMeter) {
            if model.camera.state == .denied {
                PermissionNotice(message: "Camera access is off. Allow it in Settings to measure colour.")
            }
            Card {
                ZStack {
                    if AppEnvironment.isSimulated {
                        SimulatedCameraView()
                    } else {
                        CameraPreview(session: model.camera.controller.session)
                    }
                    Rectangle()
                        .stroke(.white, lineWidth: 2)
                        .frame(width: 36, height: 36)
                        .shadow(radius: 2)
                }
                .frame(height: 220)
                .clipShape(RoundedRectangle(cornerRadius: 12))
            }
            if let c = model.color {
                Card {
                    HStack(spacing: 16) {
                        RoundedRectangle(cornerRadius: 12)
                            .fill(Color(red: c.red, green: c.green, blue: c.blue))
                            .frame(width: 90, height: 90)
                            .overlay(RoundedRectangle(cornerRadius: 12).stroke(.secondary.opacity(0.4)))
                        VStack(alignment: .leading, spacing: 6) {
                            Text(verbatim: c.hex).font(.system(.largeTitle, design: .monospaced).bold())
                            Button(copied ? "Copied" : "Copy", systemImage: copied ? "checkmark" : "doc.on.doc") {
                                UIPasteboard.general.string = c.hex
                                copied = true
                            }
                            .buttonStyle(.bordered)
                        }
                    }
                    let rgb = c.rgb8
                    let hsv = c.hsv
                    StatGrid(columns: 3) {
                        StatReadout(title: "R", value: "\(rgb.0)", tint: .red)
                        StatReadout(title: "G", value: "\(rgb.1)", tint: .green)
                        StatReadout(title: "B", value: "\(rgb.2)", tint: .blue)
                        StatReadout(title: "Hue", value: hsv.hue.fixed(0), unit: "°")
                        StatReadout(title: "Saturation", value: (hsv.saturation * 100).fixed(0), unit: "%")
                        StatReadout(title: "Brightness", value: (hsv.value * 100).fixed(0), unit: "%")
                    }
                    StatGrid(columns: 2) {
                        StatReadout(title: "Colour temperature", value: c.correlatedColorTemperature.map { $0 >= 1500 && $0 <= 15_000 ? $0.fixed(0) : "—" } ?? "—", unit: "K")
                        StatReadout(title: "Chromaticity x, y", value: c.chromaticity.map { "\($0.x.fixed(3)), \($0.y.fixed(3))" } ?? "—")
                    }
                }
            }
            Card {
                Toggle("Fixed daylight white balance", isOn: $model.fixedWhiteBalance)
                Text("On: colours of lights and surfaces are measured as they are. Off: the camera corrects colour casts like your eyes do.")
                    .font(.footnote).foregroundStyle(.secondary)
                Toggle(isOn: $model.hold) { Label("Hold", systemImage: "pause.circle") }
                    .toggleStyle(.button)
                    .buttonStyle(.bordered)
            }
        }
        .onChange(of: model.color?.hex) { copied = false }
        .task { await model.run() }
    }
}
