import SwiftUI
import ToolboxKit

@MainActor
@Observable
final class LevelModel {
    private(set) var gravity = SIMD3<Double>(0, 0, -1)
    var hold = false
    private(set) var flatZero = (x: Settings.calibration("level.x", default: 0), y: Settings.calibration("level.y", default: 0))
    private(set) var edgeZero = Settings.calibration("level.edge", default: 0)
    @ObservationIgnored private var filter = VectorLowPassFilter(timeConstant: 0.12, sampleInterval: 0.01)
    @ObservationIgnored private var throttle = Throttle(hz: 30)

    func run() async {
        await MotionService.shared.stream(scenario: .handheld) { [weak self] sample in
            self?.receive(sample)
        }
    }

    private func receive(_ s: MotionSample) {
        let g = filter(s.gravity)
        guard !hold, throttle.ready(s.time) else { return }
        gravity = g
    }

    var isFlat: Bool { Inclinometer.isFlat(gravity: gravity) }

    var tilt: (x: Double, y: Double) {
        let t = Inclinometer.flatTilt(gravity: gravity)
        return (t.x - flatZero.x, t.y - flatZero.y)
    }

    var edgeTilt: Double { Inclinometer.wrap(Inclinometer.edgeTilt(gravity: gravity) - edgeZero) }

    var mainAngle: Double {
        isFlat ? (tilt.x * tilt.x + tilt.y * tilt.y).squareRoot() : edgeTilt
    }

    var isLevel: Bool { abs(mainAngle) < 0.2 }

    func zero() {
        if isFlat {
            let t = Inclinometer.flatTilt(gravity: gravity)
            flatZero = (t.x, t.y)
            Settings.setCalibration("level.x", t.x)
            Settings.setCalibration("level.y", t.y)
        } else {
            edgeZero = Inclinometer.edgeTilt(gravity: gravity)
            Settings.setCalibration("level.edge", edgeZero)
        }
    }

    func resetZero() {
        flatZero = (0, 0)
        edgeZero = 0
        for key in ["level.x", "level.y", "level.edge"] { Settings.setCalibration(key, nil) }
    }
}

struct LevelTool: View {
    @State private var model = LevelModel()

    var body: some View {
        ToolContainer(tool: .level) {
            Card {
                if model.isFlat {
                    BubbleView(x: model.tilt.x, y: model.tilt.y, level: model.isLevel)
                        .frame(height: 300)
                } else {
                    VialView(angle: model.edgeTilt, level: model.isLevel)
                        .frame(height: 120)
                        .padding(.vertical, 90)
                }
            }
            Card {
                BigReadout(value: abs(model.mainAngle).fixed(1), unit: "°",
                           caption: model.isFlat ? "Lying flat" : "Standing on an edge",
                           tint: model.isLevel ? .green : .primary)
                if model.isFlat {
                    StatGrid(columns: 2) {
                        StatReadout(title: "Left–right", value: model.tilt.x.signed(1), unit: "°")
                        StatReadout(title: "Front–back", value: model.tilt.y.signed(1), unit: "°")
                    }
                }
            }
            HStack {
                Button("Zero", systemImage: "scope") { model.zero() }
                    .buttonStyle(.borderedProminent)
                Button("Reset zero") { model.resetZero() }
                    .buttonStyle(.bordered)
                Spacer()
                Toggle(isOn: $model.hold) { Label("Hold", systemImage: "pause.circle") }
                    .toggleStyle(.button)
                    .buttonStyle(.bordered)
            }
        }
        .sensoryFeedback(.success, trigger: model.isLevel) { _, new in new }
        .task { await model.run() }
    }
}

/// Round bubble level: the bubble floats to the raised side. Full scale is ±10°.
struct BubbleView: View {
    let x: Double
    let y: Double
    let level: Bool

    var body: some View {
        GeometryReader { geo in
            let size = min(geo.size.width, geo.size.height)
            let radius = size / 2
            let bubble = size * 0.16
            let scale = (radius - bubble / 2) / 10
            let r = (x * x + y * y).squareRoot()
            let clamp = r > 10 ? 10 / r : 1
            ZStack {
                Circle().fill(Color.green.opacity(0.12))
                Circle().stroke(Color.secondary.opacity(0.5), lineWidth: 2)
                ForEach([2.0, 5.0], id: \.self) { ring in
                    Circle()
                        .stroke(Color.secondary.opacity(0.3), style: StrokeStyle(lineWidth: 1, dash: [4, 4]))
                        .frame(width: ring * scale * 2 + bubble, height: ring * scale * 2 + bubble)
                }
                Path { p in
                    p.move(to: CGPoint(x: radius, y: 0)); p.addLine(to: CGPoint(x: radius, y: size))
                    p.move(to: CGPoint(x: 0, y: radius)); p.addLine(to: CGPoint(x: size, y: radius))
                }
                .stroke(Color.secondary.opacity(0.3), lineWidth: 1)
                Circle()
                    .stroke(Color.primary.opacity(0.6), lineWidth: 1.5)
                    .frame(width: bubble + 6, height: bubble + 6)
                Circle()
                    .fill(level ? Color.green : Color.yellow)
                    .overlay(Circle().fill(.white.opacity(0.5)).frame(width: bubble * 0.35).offset(x: -bubble * 0.15, y: -bubble * 0.15))
                    .frame(width: bubble, height: bubble)
                    .offset(x: x * clamp * scale, y: -y * clamp * scale)
                    .animation(.interactiveSpring, value: x)
            }
            .frame(width: size, height: size)
            .position(x: geo.size.width / 2, y: geo.size.height / 2)
        }
    }
}

/// Tube level for a phone standing on an edge. Full scale is ±10°.
struct VialView: View {
    let angle: Double
    let level: Bool

    var body: some View {
        GeometryReader { geo in
            let w = geo.size.width, h = geo.size.height
            let bubbleW = w * 0.2
            let travel = (w - bubbleW) / 2
            ZStack {
                Capsule().fill(Color.green.opacity(0.12))
                Capsule().stroke(Color.secondary.opacity(0.5), lineWidth: 2)
                HStack(spacing: bubbleW + 8) {
                    Rectangle().frame(width: 2)
                    Rectangle().frame(width: 2)
                }
                .foregroundStyle(Color.secondary.opacity(0.5))
                Capsule()
                    .fill(level ? Color.green : Color.yellow)
                    .frame(width: bubbleW, height: h * 0.55)
                    .offset(x: -max(-10, min(10, angle)) / 10 * travel)
                    .animation(.interactiveSpring, value: angle)
            }
        }
    }
}
