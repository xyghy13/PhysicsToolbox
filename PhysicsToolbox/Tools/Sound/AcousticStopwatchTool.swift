import SwiftUI
import ToolboxKit

@MainActor
@Observable
final class AcousticStopwatchModel {
    enum Phase: Equatable { case armed, running, stopped }

    private(set) var state = AudioState.starting
    private(set) var phase = Phase.armed
    /// Trigger level in dBFS.
    var threshold = -12.0 { didSet { detector?.threshold = Float(pow(10, threshold / 20)) } }
    /// Seconds after a sound during which it can't trigger again.
    var holdoff = 0.05 { didSet { detector?.holdoff = holdoff } }
    private(set) var inputLevel = -160.0
    private(set) var interval: Double?
    private(set) var running = 0.0
    private(set) var results: [Double] = []
    @ObservationIgnored private var detector: OnsetDetector?
    @ObservationIgnored private var startSample: Int64?

    func run() async {
        await pumpAudio(scenario: .claps, state: { self.state = $0 }) { new, rate in
            self.process(new, rate: rate)
        }
    }

    private func process(_ samples: [Float], rate: Double) {
        if detector == nil || detector?.sampleRate != rate {
            detector = OnsetDetector(sampleRate: rate, threshold: Float(pow(10, threshold / 20)), holdoff: holdoff)
        }
        let peak = samples.map(abs).max() ?? 0
        inputLevel = Double(decibels(peak))
        let onsets = detector!.process(samples)
        for onset in onsets {
            switch phase {
            case .armed:
                startSample = onset
                phase = .running
            case .running:
                if let start = startSample {
                    let dt = Double(onset - start) / rate
                    interval = dt
                    results.insert(dt, at: 0)
                    phase = .stopped
                }
            case .stopped:
                break
            }
        }
        if phase == .running, let start = startSample, let d = detector {
            running = Double(d.sampleIndex - start) / rate
        }
    }

    func rearm() {
        phase = .armed
        startSample = nil
        running = 0
    }

    func clearResults() { results = [] }

    var shown: Double? {
        switch phase {
        case .armed: interval
        case .running: running
        case .stopped: interval
        }
    }
}

struct AcousticStopwatchTool: View {
    @State private var model = AcousticStopwatchModel()
    @State private var distance = 10.0
    @State private var echo = true

    var body: some View {
        ToolContainer(tool: .acousticStopwatch) {
            AudioStateNotice(state: model.state)
            Card {
                BigReadout(value: model.shown.map { $0.fixed(4) } ?? "0.0000", unit: "s",
                           caption: phaseText, tint: model.phase == .running ? .orange : .primary)
                Button(model.phase == .armed ? "Waiting for a sound…" : "Re-arm", systemImage: "arrow.counterclockwise") {
                    model.rearm()
                }
                .buttonStyle(.borderedProminent)
                .disabled(model.phase == .armed)
                .frame(maxWidth: .infinity)
            }
            Card(title: "Trigger") {
                LevelBar(level: model.inputLevel, threshold: model.threshold)
                    .frame(height: 16)
                LabeledContent("Threshold") {
                    Text(verbatim: "\(model.threshold.fixed(0)) dBFS").monospacedDigit()
                }
                Slider(value: $model.threshold, in: -50...(-1), step: 1)
                LabeledContent("Ignore after a sound") {
                    Text(verbatim: "\((model.holdoff * 1000).fixed(0)) ms").monospacedDigit()
                }
                Slider(value: $model.holdoff, in: 0.005...0.5)
            }
            if let t = model.interval {
                Card(title: "Speed of sound") {
                    Toggle("Echo from a wall (sound travels there and back)", isOn: $echo)
                    Stepper(value: $distance, in: 1...500, step: 0.5) {
                        LabeledContent(echo ? "Distance to the wall" : "Distance between the sounds") {
                            Text(verbatim: "\(distance.fixed(1)) m")
                        }
                    }
                    let v = (echo ? 2 * distance : distance) / t
                    StatGrid(columns: 2) {
                        StatReadout(title: "Speed", value: v.fixed(1), unit: "m/s")
                        let celsius = ((v / 331.3) * (v / 331.3) - 1) * 273.15
                        StatReadout(title: "Implied air temperature", value: (-60...80).contains(celsius) ? celsius.fixed(1) : "—", unit: "°C")
                    }
                }
            }
            if !model.results.isEmpty {
                Card(title: "Results") {
                    ForEach(Array(model.results.prefix(10).enumerated()), id: \.offset) { i, r in
                        HStack {
                            Text(verbatim: "#\(model.results.count - i)").foregroundStyle(.secondary)
                            Spacer()
                            Text(verbatim: "\(r.fixed(4)) s").monospacedDigit()
                        }
                    }
                    if model.results.count > 1 {
                        Divider()
                        HStack {
                            Text("Average")
                            Spacer()
                            Text(verbatim: "\(Statistics.mean(model.results).fixed(4)) s ± \(Statistics.standardDeviation(model.results).fixed(4))")
                                .monospacedDigit()
                        }
                        .font(.subheadline.bold())
                    }
                    Button("Clear", role: .destructive) { model.clearResults() }
                }
            }
        }
        .task { await model.run() }
    }

    private var phaseText: LocalizedStringKey {
        switch model.phase {
        case .armed: "Armed: the first loud sound starts the clock"
        case .running: "Running: the next sound stops it"
        case .stopped: "Stopped"
        }
    }
}

/// Input level with a threshold marker, -60…0 dBFS.
struct LevelBar: View {
    let level: Double
    let threshold: Double

    var body: some View {
        GeometryReader { geo in
            let w = geo.size.width
            let x = { (db: Double) in CGFloat(max(0, min(1, (db + 60) / 60))) * w }
            ZStack(alignment: .leading) {
                Capsule().fill(Color.secondary.opacity(0.2))
                Capsule().fill(level >= threshold ? Color.orange : Color.green).frame(width: x(level))
                Rectangle().fill(Color.red).frame(width: 2).offset(x: x(threshold) - 1)
            }
        }
    }
}
