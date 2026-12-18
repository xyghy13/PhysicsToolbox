import SwiftUI
import ToolboxKit

@MainActor
@Observable
final class FrictionModel {
    struct Trial: Identifiable {
        let id = UUID()
        var angle: Double // radians
        var staticFriction: Double
        var kineticFriction: Double?
    }

    private(set) var angle = 0.0
    private(set) var downSlope = 0.0
    private(set) var sliding = false
    private(set) var trials: [Trial] = []
    private(set) var history = History(names: ["θ", "a"], colors: [.green, .orange], window: 15)
    @ObservationIgnored private var buffer = History(names: ["θ", "a"], colors: [.green, .orange], window: 15)
    @ObservationIgnored private var detector = SlideDetector()
    @ObservationIgnored private var angleFilter = LowPassFilter(timeConstant: 0.1, sampleInterval: 0.01)
    @ObservationIgnored private var throttle = Throttle(hz: 20)
    @ObservationIgnored private var start: Double?

    func run() async {
        await MotionService.shared.stream(scenario: .slide) { [weak self] s in self?.receive(s) }
    }

    private func receive(_ s: MotionSample) {
        let t0 = start ?? s.time
        start = t0
        let parts = SlideDetector.inclineComponents(gravity: s.gravity, userAcceleration: s.userAcceleration)
        let smoothedAngle = angleFilter(parts.angle)
        if let event = detector.process(time: s.time, angle: smoothedAngle, acceleration: parts.downSlope) {
            trials.insert(Trial(angle: event.angle, staticFriction: event.staticFriction, kineticFriction: event.kineticFriction), at: 0)
        }
        buffer.append(time: s.time - t0, values: [smoothedAngle.degrees, parts.downSlope])
        if throttle.ready(s.time) {
            angle = smoothedAngle
            downSlope = parts.downSlope
            sliding = detector.isSliding
            history = buffer
        }
    }

    /// Records the current angle as a trial (for when the slide wasn't caught automatically).
    func capture() {
        trials.insert(Trial(angle: angle, staticFriction: Mechanics.staticFriction(angle: angle), kineticFriction: nil), at: 0)
    }

    func clear() {
        trials = []
        detector.reset()
    }

    var averageStatic: Double? { trials.isEmpty ? nil : Statistics.mean(trials.map(\.staticFriction)) }
    var averageKinetic: Double? {
        let k = trials.compactMap(\.kineticFriction)
        return k.isEmpty ? nil : Statistics.mean(k)
    }
}

struct FrictionLab: View {
    @State private var model = FrictionModel()

    var body: some View {
        ToolContainer(tool: .friction) {
            Card {
                BigReadout(value: model.angle.degrees.fixed(1), unit: "°", caption: model.sliding ? "Sliding!" : "Incline angle",
                           tint: model.sliding ? .orange : .primary)
                StatGrid(columns: 2) {
                    StatReadout(title: "tan θ", value: tan(model.angle).fixed(3))
                    StatReadout(title: "Down-slope acceleration", value: model.downSlope.signed(2), unit: "m/s²")
                }
                Button("Capture this angle", systemImage: "hand.tap") { model.capture() }
                    .buttonStyle(.bordered)
            }
            Card {
                LiveChart(series: model.history.series, xDomain: model.history.xDomain)
                Text("Green: angle (°). Orange: acceleration down the slope (m/s²).")
                    .font(.caption2).foregroundStyle(.secondary)
            }
            Card(title: "Trials") {
                if model.trials.isEmpty {
                    Text("Raise the board slowly until the phone slides. Each slide is added here.")
                        .font(.footnote).foregroundStyle(.secondary)
                } else {
                    Grid(alignment: .trailing, horizontalSpacing: 16, verticalSpacing: 6) {
                        GridRow {
                            Text(verbatim: "θ").gridColumnAlignment(.leading)
                            Text(verbatim: "μs")
                            Text(verbatim: "μk")
                        }
                        .font(.caption.bold())
                        .foregroundStyle(.secondary)
                        ForEach(model.trials) { trial in
                            GridRow {
                                Text(verbatim: "\(trial.angle.degrees.fixed(1))°").gridColumnAlignment(.leading)
                                Text(verbatim: trial.staticFriction.fixed(3))
                                Text(verbatim: trial.kineticFriction.fixed(3))
                            }
                            .monospacedDigit()
                        }
                        Divider()
                        GridRow {
                            Text("Average").gridColumnAlignment(.leading)
                            Text(verbatim: model.averageStatic.fixed(3))
                            Text(verbatim: model.averageKinetic.fixed(3))
                        }
                        .bold()
                        .monospacedDigit()
                    }
                    Button("Clear", role: .destructive) { model.clear() }
                }
            }
        }
        .task { await model.run() }
    }
}
