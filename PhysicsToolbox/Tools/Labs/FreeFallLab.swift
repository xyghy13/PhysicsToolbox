import SwiftUI
import ToolboxKit

@MainActor
@Observable
final class FreeFallModel {
    enum Mode: String, CaseIterable { case drop, toss }

    struct Result: Identifiable {
        let id = UUID()
        var mode: Mode
        var duration: Double
        var height: Double { mode == .drop ? Mechanics.fallHeight(duration: duration) : Mechanics.standardGravity * duration * duration / 8 }
        /// Impact speed for a drop, launch speed for a toss.
        var speed: Double { mode == .drop ? Mechanics.impactSpeed(duration: duration) : Mechanics.standardGravity * duration / 2 }
    }

    var mode = Mode.drop
    private(set) var falling = false
    private(set) var results: [Result] = []
    private(set) var history = History(names: ["|a|"], colors: [.green], window: 6)
    @ObservationIgnored private var buffer = History(names: ["|a|"], colors: [.green], window: 6)
    @ObservationIgnored private var detector = FreeFallDetector()
    @ObservationIgnored private var throttle = Throttle(hz: 20)
    @ObservationIgnored private var start: Double?

    func run() async {
        await MotionService.shared.stream(scenario: .freeFall) { [weak self] s in self?.receive(s) }
    }

    private func receive(_ s: MotionSample) {
        let t0 = start ?? s.time
        start = t0
        let a = s.totalAcceleration
        let magnitude = (a.x * a.x + a.y * a.y + a.z * a.z).squareRoot()
        if let event = detector.process(time: s.time, acceleration: magnitude), event.duration < 3 {
            results.insert(Result(mode: mode, duration: event.duration), at: 0)
        }
        buffer.append(time: s.time - t0, values: [magnitude])
        if throttle.ready(s.time) {
            falling = detector.isFalling
            history = buffer
        }
    }

    func clear() { results = [] }
}

struct FreeFallLab: View {
    @State private var model = FreeFallModel()

    var body: some View {
        ToolContainer(tool: .freeFall) {
            Card {
                Label("Only drop the phone onto something soft, like a bed or a thick cushion, from a low height.", systemImage: "exclamationmark.triangle.fill")
                    .font(.footnote.bold())
                    .foregroundStyle(.orange)
            }
            Card {
                if let last = model.results.first {
                    BigReadout(value: (last.height * 100).fixed(1), unit: "cm",
                               caption: last.mode == .drop ? "Drop height" : "Height of the throw")
                    StatGrid(columns: 2) {
                        StatReadout(title: "Time in the air", value: (last.duration * 1000).fixed(0), unit: "ms")
                        StatReadout(title: last.mode == .drop ? "Impact speed" : "Launch speed", value: last.speed.fixed(2), unit: "m/s")
                    }
                } else {
                    BigReadout(value: "—", unit: "cm", caption: model.falling ? "Falling…" : "Waiting for a fall")
                }
            }
            Card(title: "Total acceleration") {
                LiveChart(series: model.history.series, yLabel: "g", yDomain: 0...3, xDomain: model.history.xDomain)
            }
            Card {
                Picker("Mode", selection: $model.mode) {
                    Text("Drop").tag(FreeFallModel.Mode.drop)
                    Text("Toss and catch").tag(FreeFallModel.Mode.toss)
                }
                .pickerStyle(.segmented)
                Text(model.mode == .drop ? "h = ½gt²" : "h = gt²/8 (up and down)")
                    .font(.footnote.monospaced()).foregroundStyle(.secondary)
            }
            if !model.results.isEmpty {
                Card(title: "Results") {
                    ForEach(model.results) { r in
                        HStack {
                            Text(verbatim: "\((r.duration * 1000).fixed(0)) ms").monospacedDigit()
                            Spacer()
                            Text(verbatim: "\((r.height * 100).fixed(1)) cm").monospacedDigit().bold()
                        }
                    }
                    Button("Clear", role: .destructive) { model.clear() }
                }
            }
        }
        .task { await model.run() }
    }
}
