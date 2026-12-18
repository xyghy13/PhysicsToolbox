import SwiftUI
import ToolboxKit

@MainActor
@Observable
final class ProtractorModel {
    private(set) var gravity = SIMD3<Double>(0, -1, 0)
    private(set) var reference: SIMD3<Double>?
    var hold = false
    @ObservationIgnored private var filter = VectorLowPassFilter(timeConstant: 0.15, sampleInterval: 0.01)
    @ObservationIgnored private var throttle = Throttle(hz: 30)

    func run() async {
        await MotionService.shared.stream(scenario: .handheld) { [weak self] s in
            guard let self else { return }
            let g = self.filter(s.gravity)
            guard !self.hold, self.throttle.ready(s.time) else { return }
            self.gravity = g
        }
    }

    /// Angle of the screen from horizontal.
    var inclination: Double { Inclinometer.inclination(gravity: gravity) }
    /// Rotation in the screen plane (phone upright = 0°).
    var rotation: Double { Inclinometer.screenRotation(gravity: gravity) }

    /// Angle turned since Set Zero: in the screen plane when upright, in 3D otherwise.
    var angleFromReference: Double? {
        guard let reference else { return nil }
        if !Inclinometer.isFlat(gravity: gravity), !Inclinometer.isFlat(gravity: reference) {
            return Inclinometer.wrap(rotation - Inclinometer.screenRotation(gravity: reference))
        }
        return Inclinometer.angle(between: reference, and: gravity)
    }

    /// The angle shown on the dial.
    var dialAngle: Double {
        angleFromReference ?? (Inclinometer.isFlat(gravity: gravity) ? inclination : rotation)
    }

    func setZero() { reference = gravity }
    func clearZero() { reference = nil }
}

struct ProtractorTool: View {
    @State private var model = ProtractorModel()

    var body: some View {
        ToolContainer(tool: .protractor) {
            Card {
                ProtractorDial(angle: model.dialAngle)
                    .frame(height: 200)
                BigReadout(value: model.dialAngle.fixed(1), unit: "°",
                           caption: model.reference == nil ? "Angle from horizontal or upright" : "Angle turned since Set Zero")
            }
            Card {
                StatGrid(columns: 2) {
                    StatReadout(title: "Screen from horizontal", value: model.inclination.fixed(1), unit: "°")
                    StatReadout(title: "Rotation from upright", value: model.rotation.signed(1), unit: "°")
                    StatReadout(title: "Complement", value: (90 - abs(model.dialAngle)).fixed(1), unit: "°")
                    StatReadout(title: "Slope", value: (tan(min(abs(model.inclination), 89.9).radians) * 100).fixed(1), unit: "%")
                }
            }
            HStack {
                Button("Set Zero", systemImage: "scope") { model.setZero() }
                    .buttonStyle(.borderedProminent)
                if model.reference != nil {
                    Button("Clear") { model.clearZero() }.buttonStyle(.bordered)
                }
                Spacer()
                Toggle(isOn: $model.hold) { Label("Hold", systemImage: "pause.circle") }
                    .toggleStyle(.button)
                    .buttonStyle(.bordered)
            }
        }
        .task { await model.run() }
    }
}

/// Half-circle protractor with a needle at `angle` degrees (0 = right, 90 = up; negative angles mirror).
struct ProtractorDial: View {
    let angle: Double

    var body: some View {
        Canvas { context, size in
            let r = min(size.width / 2, size.height) - 12
            let c = CGPoint(x: size.width / 2, y: size.height - 4)
            var arc = Path()
            arc.addArc(center: c, radius: r, startAngle: .degrees(180), endAngle: .degrees(360), clockwise: false)
            context.stroke(arc, with: .color(.secondary), lineWidth: 2)
            for d in stride(from: 0, through: 180, by: 5) {
                let a = Double(d).radians
                let long = d % 30 == 0
                let inner = r - (long ? 16 : d % 10 == 0 ? 10 : 6)
                var tick = Path()
                tick.move(to: CGPoint(x: c.x + cos(a) * inner, y: c.y - sin(a) * inner))
                tick.addLine(to: CGPoint(x: c.x + cos(a) * r, y: c.y - sin(a) * r))
                context.stroke(tick, with: .color(.secondary), lineWidth: long ? 2 : 1)
                if long {
                    let p = CGPoint(x: c.x + cos(a) * (r - 30), y: c.y - sin(a) * (r - 30))
                    context.draw(Text(verbatim: "\(d)").font(.caption2).foregroundStyle(.secondary), at: p)
                }
            }
            let shown = min(180, abs(angle))
            let a = shown.radians
            var needle = Path()
            needle.move(to: c)
            needle.addLine(to: CGPoint(x: c.x + cos(a) * (r - 2), y: c.y - sin(a) * (r - 2)))
            context.stroke(needle, with: .color(.orange), style: StrokeStyle(lineWidth: 3, lineCap: .round))
            var wedge = Path()
            wedge.move(to: c)
            wedge.addArc(center: c, radius: r * 0.35, startAngle: .degrees(0), endAngle: .degrees(-shown), clockwise: true)
            wedge.closeSubpath()
            context.fill(wedge, with: .color(.orange.opacity(0.25)))
            context.fill(Path(ellipseIn: CGRect(x: c.x - 5, y: c.y - 5, width: 10, height: 10)), with: .color(.orange))
        }
    }
}
