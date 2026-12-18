import SwiftUI
import ToolboxKit

@MainActor
@Observable
final class SoundMeterModel {
    static let defaultOffset = 120.0

    private(set) var state = AudioState.starting
    var weighting = FrequencyWeighting.a {
        didSet { meter?.setWeighting(weighting) }
    }
    var timeWeighting = TimeWeighting.fast {
        didSet { meter?.timeWeighting = timeWeighting }
    }
    /// dB SPL = dBFS + offset.
    var offset = Settings.calibration("sound.offset", default: SoundMeterModel.defaultOffset) {
        didSet { Settings.setCalibration("sound.offset", offset) }
    }
    private(set) var level = -160.0
    private(set) var leq = -160.0
    private(set) var maxLevel = -160.0
    private(set) var minLevel = -160.0
    private(set) var peak = -160.0
    private(set) var duration = 0.0
    private(set) var points: [ChartPoint] = []
    @ObservationIgnored private var meter: SoundLevelMeter?
    @ObservationIgnored private var elapsed = 0.0
    @ObservationIgnored private var lastPoint = -1.0
    let recorder = Recorder(name: "sound-level", columns: ["level (dB)", "Leq (dB)"], minimumInterval: 0.1)

    func run() async {
        await pumpAudio(scenario: .tone, state: { self.state = $0 }) { samples, rate in
            self.process(samples, rate: rate)
        }
    }

    private func process(_ samples: [Float], rate: Double) {
        if meter == nil || meter?.sampleRate != rate {
            meter = SoundLevelMeter(sampleRate: rate, weighting: weighting, timeWeighting: timeWeighting)
        }
        meter!.process(samples)
        elapsed += Double(samples.count) / rate
        let m = meter!
        level = m.level + offset
        leq = m.leq + offset
        maxLevel = m.maxLevel + offset
        minLevel = m.minLevel + offset
        peak = m.peakLevel + offset
        duration = m.duration
        if elapsed - lastPoint >= 0.1 {
            lastPoint = elapsed
            points.append(ChartPoint(x: elapsed, y: level))
            if points.count > 600 { points.removeFirst(points.count - 600) }
        }
        recorder.append(time: elapsed, values: [level, leq])
    }

    func reset() { meter?.reset() }

    /// Sets the offset so the current reading matches a reference meter.
    func calibrate(to reference: Double) {
        offset += reference - (timeWeighting == .slow ? level : leq)
    }

    var unitLabel: String { "dB(\(weighting.rawValue))" }

    /// Everyday comparison for a level.
    static func comparison(_ dB: Double) -> LocalizedStringKey {
        switch dB {
        case ..<25: "Very quiet, like a recording studio"
        case ..<40: "Quiet, like a library"
        case ..<55: "Moderate, like a quiet office"
        case ..<70: "Conversation"
        case ..<85: "Loud, like busy traffic"
        case ..<100: "Very loud: limit exposure"
        default: "Painfully loud: protect your hearing"
        }
    }
}

struct SoundMeterTool: View {
    @State private var model = SoundMeterModel()
    @State private var reference = 94.0
    @State private var showCalibration = false

    var body: some View {
        ToolContainer(tool: .soundMeter) {
            AudioStateNotice(state: model.state)
            Card {
                BigReadout(value: model.level.fixed(1), unit: model.unitLabel, tint: color(for: model.level))
                Gauge(value: min(max(model.level, 20), 120), in: 20...120) { EmptyView() }
                    .gaugeStyle(.accessoryLinearCapacity)
                    .tint(Gradient(colors: [.green, .yellow, .orange, .red]))
                Text(SoundMeterModel.comparison(model.level))
                    .font(.footnote)
                    .foregroundStyle(.secondary)
                StatGrid(columns: 4) {
                    StatReadout(title: "Leq", value: model.leq.fixed(1))
                    StatReadout(title: "Max", value: model.maxLevel.fixed(1))
                    StatReadout(title: "Min", value: model.minLevel.fixed(1))
                    StatReadout(title: "Peak", value: model.peak.fixed(1))
                }
            }
            Card {
                LiveChart(series: [ChartSeries(name: "L", color: .pink, points: model.points)], yLabel: model.unitLabel,
                          yDomain: 20...120, xDomain: max(0, (model.points.last?.x ?? 0) - 30)...max(30, model.points.last?.x ?? 0))
            }
            Card {
                Picker("Frequency weighting", selection: $model.weighting) {
                    ForEach(FrequencyWeighting.allCases, id: \.self) { Text(verbatim: $0.rawValue).tag($0) }
                }
                .pickerStyle(.segmented)
                Picker("Time weighting", selection: $model.timeWeighting) {
                    Text("Fast").tag(TimeWeighting.fast)
                    Text("Slow").tag(TimeWeighting.slow)
                }
                .pickerStyle(.segmented)
                HStack {
                    Button("Reset", systemImage: "arrow.counterclockwise") { model.reset() }
                        .buttonStyle(.bordered)
                    Spacer()
                    Button("Calibrate", systemImage: "slider.horizontal.3") { showCalibration = true }
                        .buttonStyle(.bordered)
                }
            }
            Card { RecordControls(recorder: model.recorder) }
        }
        .task { await model.run() }
        .sheet(isPresented: $showCalibration) {
            NavigationStack {
                Form {
                    Section {
                        Stepper(value: $model.offset, in: 60...160, step: 0.5) {
                            LabeledContent("Offset") { Text(verbatim: "\(model.offset.fixed(1)) dB") }
                        }
                        Button("Restore default") { model.offset = SoundMeterModel.defaultOffset }
                    } footer: {
                        Text("The offset converts the microphone's digital level into sound pressure level. Each iPhone differs a little.")
                    }
                    Section {
                        Stepper(value: $reference, in: 30...130, step: 0.5) {
                            LabeledContent("Reference reading") { Text(verbatim: "\(reference.fixed(1)) dB") }
                        }
                        Button("Match the current reading") { model.calibrate(to: reference) }
                    } footer: {
                        Text("Play a steady sound (or use a 94 dB calibrator), read a reference sound level meter next to the phone, enter its value and tap Match.")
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
            .presentationDetents([.medium, .large])
        }
    }

    private func color(for level: Double) -> Color {
        switch level {
        case ..<70: .primary
        case ..<85: .orange
        default: .red
        }
    }
}
