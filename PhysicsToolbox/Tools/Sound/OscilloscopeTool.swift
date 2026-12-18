import SwiftUI
import ToolboxKit

@MainActor
@Observable
final class OscilloscopeModel {
    private(set) var state = AudioState.starting
    /// Visible time span in milliseconds.
    var span = 10.0
    var gain = 1.0
    var autoGain = true
    var freeze = false
    private(set) var trace: [Float] = []
    private(set) var frequency: Double?
    private(set) var peak: Float = 0
    @ObservationIgnored private var buffer: [Float] = []
    @ObservationIgnored private var sampleRate = 48_000.0
    @ObservationIgnored private var detector: PitchDetector?

    func run() async {
        await pumpAudio(scenario: .tone, state: { self.state = $0 }) { new, rate in
            self.process(new, rate: rate)
        }
    }

    private func process(_ new: [Float], rate: Double) {
        sampleRate = rate
        buffer.append(contentsOf: new)
        if buffer.count > 16_384 { buffer.removeFirst(buffer.count - 16_384) }
        guard !freeze else { return }
        let count = Int(span / 1000 * rate)
        guard buffer.count > count * 2 else { return }
        // Trigger on a rising zero crossing in the older half, so a full window follows it.
        let searchEnd = buffer.count - count
        let searchStart = max(1, searchEnd - count * 2)
        let start = ScopeTrigger.risingEdge(in: buffer, level: 0, range: searchStart..<searchEnd) ?? searchEnd
        trace = Array(buffer[start..<(start + count)])
        peak = trace.map(abs).max() ?? 0
        if autoGain { gain = peak > 1e-4 ? Double(min(1000, 0.8 / peak)) : 1 }
        if detector == nil || detector?.sampleRate != rate { detector = PitchDetector(sampleRate: rate) }
        frequency = detector?.detect(Array(buffer.suffix(4096))).map(\.frequency)
    }
}

struct OscilloscopeTool: View {
    @State private var model = OscilloscopeModel()
    private let spans: [Double] = [1, 2, 5, 10, 20, 50]

    var body: some View {
        ToolContainer(tool: .oscilloscope) {
            AudioStateNotice(state: model.state)
            Card {
                ScopeScreen(trace: model.trace, gain: model.gain)
                    .frame(height: 260)
                StatGrid(columns: 3) {
                    StatReadout(title: "Frequency", value: model.frequency.fixed(1), unit: "Hz")
                    StatReadout(title: "Peak", value: Double(decibels(model.peak)).fixed(1), unit: "dBFS")
                    StatReadout(title: "Per division", value: (model.span / 10).fixed(model.span < 10 ? 1 : 0), unit: "ms")
                }
            }
            Card {
                Picker("Time span", selection: $model.span) {
                    ForEach(spans, id: \.self) { Text(verbatim: "\($0.fixed(0)) ms").tag($0) }
                }
                .pickerStyle(.segmented)
                Toggle("Automatic gain", isOn: $model.autoGain)
                if !model.autoGain {
                    LabeledContent("Gain") {
                        Slider(value: Binding(get: { log10(model.gain) }, set: { model.gain = pow(10, $0) }), in: 0...3)
                    }
                }
                Toggle(isOn: $model.freeze) { Label("Freeze", systemImage: "pause.circle") }
                    .toggleStyle(.button)
                    .buttonStyle(.bordered)
            }
        }
        .task { await model.run() }
    }
}

/// Oscilloscope graticule (10 × 8 divisions) with the trace.
struct ScopeScreen: View {
    let trace: [Float]
    let gain: Double

    var body: some View {
        Canvas { context, size in
            context.fill(Path(roundedRect: CGRect(origin: .zero, size: size), cornerRadius: 10), with: .color(.black))
            var grid = Path()
            for i in 0...10 {
                let x = size.width * CGFloat(i) / 10
                grid.move(to: CGPoint(x: x, y: 0)); grid.addLine(to: CGPoint(x: x, y: size.height))
            }
            for j in 0...8 {
                let y = size.height * CGFloat(j) / 8
                grid.move(to: CGPoint(x: 0, y: y)); grid.addLine(to: CGPoint(x: size.width, y: y))
            }
            context.stroke(grid, with: .color(.green.opacity(0.2)), lineWidth: 0.5)
            var axis = Path()
            axis.move(to: CGPoint(x: 0, y: size.height / 2)); axis.addLine(to: CGPoint(x: size.width, y: size.height / 2))
            context.stroke(axis, with: .color(.green.opacity(0.4)), lineWidth: 1)
            guard trace.count > 1 else { return }
            var path = Path()
            let step = max(1, trace.count / Int(size.width * 2))
            for i in stride(from: 0, to: trace.count, by: step) {
                let x = size.width * CGFloat(i) / CGFloat(trace.count - 1)
                let v = max(-1, min(1, Double(trace[i]) * gain))
                let y = size.height / 2 - CGFloat(v) * size.height / 2
                if i == 0 { path.move(to: CGPoint(x: x, y: y)) } else { path.addLine(to: CGPoint(x: x, y: y)) }
            }
            context.stroke(path, with: .color(.green), lineWidth: 2)
        }
    }
}
