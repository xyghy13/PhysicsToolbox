import SwiftUI
import ToolboxKit

@MainActor
@Observable
final class CompassModel {
    var useTrueNorth = true
    var hold = false
    private(set) var reading: HeadingReading?
    @ObservationIgnored private var smoothing = AngleLowPassFilter(timeConstant: 0.15, sampleInterval: 0.05)
    private(set) var smoothed = 0.0

    func run() async {
        await LocationService.shared.streamHeadings { [weak self] r in
            guard let self, !self.hold else { return }
            self.reading = r
            self.smoothed = self.smoothing(self.heading(r))
        }
    }

    var trueNorthAvailable: Bool { (reading?.trueHeading ?? -1) >= 0 }

    private func heading(_ r: HeadingReading) -> Double {
        useTrueNorth && r.trueHeading >= 0 ? r.trueHeading : r.magnetic
    }

    /// Magnetic declination (true − magnetic), when known.
    var declination: Double? {
        guard let r = reading, r.trueHeading >= 0 else { return nil }
        return Inclinometer.wrap(r.trueHeading - r.magnetic)
    }
}

struct CompassTool: View {
    @State private var model = CompassModel()
    private var location = LocationService.shared

    var body: some View {
        ToolContainer(tool: .compass) {
            Card {
                CompassDial(heading: model.smoothed)
                    .frame(height: 300)
                BigReadout(value: model.smoothed.fixed(0), unit: "°")
                Text(Cardinal.name(for: model.smoothed))
                    .font(.title2.bold())
                    .foregroundStyle(.red)
            }
            Card {
                StatGrid(columns: 2) {
                    StatReadout(title: "Magnetic heading", value: model.reading.map { $0.magnetic.fixed(1) } ?? "—", unit: "°")
                    StatReadout(title: "True heading", value: model.trueNorthAvailable ? model.reading!.trueHeading.fixed(1) : "—", unit: "°")
                    StatReadout(title: "Declination", value: model.declination.map { $0.signed(1) } ?? "—", unit: "°")
                    StatReadout(title: "Accuracy", value: model.reading.map { $0.accuracy >= 0 ? "±" + $0.accuracy.fixed(0) : "—" } ?? "—", unit: "°",
                                tint: (model.reading?.accuracy ?? 99) > 20 ? .orange : .primary)
                }
                if let r = model.reading, r.accuracy < 0 || r.accuracy > 20 {
                    Label("Move the phone in a figure of eight to calibrate the compass.", systemImage: "infinity")
                        .font(.footnote)
                        .foregroundStyle(.orange)
                }
            }
            Card {
                Picker("North", selection: $model.useTrueNorth) {
                    Text("True north").tag(true)
                    Text("Magnetic north").tag(false)
                }
                .pickerStyle(.segmented)
                if model.useTrueNorth, !model.trueNorthAvailable {
                    Text("True north needs your location. Magnetic north is shown until it's known.")
                        .font(.footnote)
                        .foregroundStyle(.secondary)
                }
                Toggle(isOn: $model.hold) { Label("Hold", systemImage: "pause.circle") }
            }
            if location.isDenied {
                PermissionNotice(message: "Location access is off, so only magnetic north is available.")
            }
        }
        .task { await model.run() }
    }
}

/// Compass card that turns so north points to north; the lubber line is at the top.
struct CompassDial: View {
    let heading: Double

    var body: some View {
        ZStack {
            Canvas { context, size in
                let r = min(size.width, size.height) / 2 - 8
                let c = CGPoint(x: size.width / 2, y: size.height / 2)
                context.stroke(Path(ellipseIn: CGRect(x: c.x - r, y: c.y - r, width: 2 * r, height: 2 * r)), with: .color(.secondary), lineWidth: 2)
                for d in stride(from: 0, to: 360, by: 5) {
                    // Card rotated by -heading: the angle on screen of bearing d.
                    let a = (Double(d) - heading - 90).radians
                    let long = d % 30 == 0
                    let inner = r - (long ? 16 : d % 10 == 0 ? 10 : 5)
                    var tick = Path()
                    tick.move(to: CGPoint(x: c.x + cos(a) * inner, y: c.y + sin(a) * inner))
                    tick.addLine(to: CGPoint(x: c.x + cos(a) * r, y: c.y + sin(a) * r))
                    context.stroke(tick, with: .color(d == 0 ? .red : .secondary), lineWidth: long ? 2 : 1)
                    if long {
                        let p = CGPoint(x: c.x + cos(a) * (r - 32), y: c.y + sin(a) * (r - 32))
                        let label: Text
                        switch d {
                        case 0: label = Text(Cardinal.name(for: 0)).font(.title3.bold()).foregroundStyle(.red)
                        case 90: label = Text(Cardinal.name(for: 90)).font(.title3.bold())
                        case 180: label = Text(Cardinal.name(for: 180)).font(.title3.bold())
                        case 270: label = Text(Cardinal.name(for: 270)).font(.title3.bold())
                        default: label = Text(verbatim: "\(d)").font(.caption).foregroundStyle(.secondary)
                        }
                        context.draw(label, at: p)
                    }
                }
                // Lubber line.
                var lubber = Path()
                lubber.move(to: CGPoint(x: c.x, y: c.y - r - 6))
                lubber.addLine(to: CGPoint(x: c.x, y: c.y - r + 22))
                context.stroke(lubber, with: .color(.orange), style: StrokeStyle(lineWidth: 4, lineCap: .round))
                // Crosshair.
                var cross = Path()
                cross.move(to: CGPoint(x: c.x - 14, y: c.y)); cross.addLine(to: CGPoint(x: c.x + 14, y: c.y))
                cross.move(to: CGPoint(x: c.x, y: c.y - 14)); cross.addLine(to: CGPoint(x: c.x, y: c.y + 14))
                context.stroke(cross, with: .color(.secondary), lineWidth: 1)
            }
        }
    }
}
