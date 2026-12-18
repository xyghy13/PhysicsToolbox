import SwiftUI
import ToolboxKit

struct ToneGeneratorTool: View {
    @State private var engine = ToneEngine.shared
    @State private var sweepOn = false
    @State private var sweepStart = 20.0
    @State private var sweepEnd = 20_000.0
    @State private var sweepDuration = 10.0
    @State private var logarithmic = true
    @State private var shownFrequency = 440.0

    private static let presets: [Double] = [100, 261.63, 440, 1000, 4000, 10_000]

    var body: some View {
        ToolContainer(tool: .toneGenerator) {
            Card {
                BigReadout(value: displayFrequency(shownFrequency), unit: shownFrequency >= 1000 ? "kHz" : "Hz",
                           caption: sweepOn ? "Sweeping" : nil)
                if !engine.waveform.isNoise {
                    Text(verbatim: MusicalNote(frequency: shownFrequency).fullName + "  " + MusicalNote(frequency: shownFrequency).cents.signed(0) + "¢")
                        .font(.subheadline.monospacedDigit())
                        .foregroundStyle(.secondary)
                }
                Button {
                    if engine.isPlaying { engine.stop() } else { applySweep(); engine.play() }
                } label: {
                    Label(engine.isPlaying ? "Stop" : "Play", systemImage: engine.isPlaying ? "stop.fill" : "play.fill")
                        .frame(maxWidth: .infinity)
                }
                .buttonStyle(.borderedProminent)
                .controlSize(.large)
                .tint(engine.isPlaying ? .red : .accentColor)
            }
            Card(title: "Waveform") {
                Picker("Waveform", selection: $engine.waveform) {
                    Text("Sine").tag(Waveform.sine)
                    Text("Square").tag(Waveform.square)
                    Text("Triangle").tag(Waveform.triangle)
                    Text("Sawtooth").tag(Waveform.sawtooth)
                }
                .pickerStyle(.segmented)
                Picker("Noise", selection: $engine.waveform) {
                    Text("White noise").tag(Waveform.whiteNoise)
                    Text("Pink noise").tag(Waveform.pinkNoise)
                }
                .pickerStyle(.segmented)
            }
            if !engine.waveform.isNoise {
                Card(title: "Frequency") {
                    Slider(value: Binding(get: { log10(engine.frequency) }, set: { engine.frequency = (pow(10, $0) * 10).rounded() / 10 }),
                           in: log10(20)...log10(20_000))
                        .disabled(sweepOn)
                    HStack {
                        ForEach([-10.0, -1, 1, 10], id: \.self) { step in
                            Button(step > 0 ? "+\(Int(step))" : "\(Int(step))") {
                                engine.frequency = min(20_000, max(20, engine.frequency + step))
                            }
                            .buttonStyle(.bordered)
                        }
                        Button { engine.frequency = min(20_000, engine.frequency * 2) } label: { Text(verbatim: "×2") }
                            .buttonStyle(.bordered)
                        Button { engine.frequency = max(20, engine.frequency / 2) } label: { Text(verbatim: "÷2") }
                            .buttonStyle(.bordered)
                    }
                    .disabled(sweepOn)
                    LazyVGrid(columns: Array(repeating: GridItem(.flexible()), count: 3)) {
                        ForEach(Self.presets, id: \.self) { f in
                            Button { engine.frequency = f } label: {
                                Text(verbatim: f >= 1000 ? "\(Int(f / 1000)) kHz" : "\(Int(f.rounded())) Hz").frame(maxWidth: .infinity)
                            }
                            .buttonStyle(.bordered)
                        }
                    }
                    .disabled(sweepOn)
                    Toggle("Sweep", isOn: $sweepOn)
                    if sweepOn {
                        LabeledContent("From") { frequencyField($sweepStart) }
                        LabeledContent("To") { frequencyField($sweepEnd) }
                        Stepper(value: $sweepDuration, in: 1...120, step: 1) {
                            LabeledContent("Duration") { Text(verbatim: "\(sweepDuration.fixed(0)) s") }
                        }
                        Toggle("Logarithmic", isOn: $logarithmic)
                    }
                }
                .onChange(of: sweepOn) { applySweep() }
                .onChange(of: sweepStart) { applySweep() }
                .onChange(of: sweepEnd) { applySweep() }
                .onChange(of: sweepDuration) { applySweep() }
                .onChange(of: logarithmic) { applySweep() }
            }
            Card(title: "Volume") {
                HStack {
                    Image(systemName: "speaker.fill").foregroundStyle(.secondary)
                    Slider(value: $engine.amplitude, in: 0...1)
                    Image(systemName: "speaker.wave.3.fill").foregroundStyle(.secondary)
                }
                Text("Start quietly. Loud high tones can damage hearing and speakers.")
                    .font(.footnote).foregroundStyle(.secondary)
            }
        }
        .task {
            // Follow the sweep while playing; stop when leaving the tool.
            while !Task.isCancelled {
                shownFrequency = engine.isPlaying ? engine.currentFrequency : (sweepOn ? sweepStart : engine.frequency)
                try? await Task.sleep(for: .milliseconds(50))
            }
            engine.stop()
        }
    }

    private func applySweep() {
        engine.sweep = sweepOn ? Sweep(startFrequency: sweepStart, endFrequency: sweepEnd, duration: sweepDuration, logarithmic: logarithmic) : nil
    }

    private func displayFrequency(_ f: Double) -> String {
        f >= 1000 ? (f / 1000).fixed(f >= 10_000 ? 1 : 2) : f.fixed(f < 100 ? 1 : 0)
    }

    private func frequencyField(_ value: Binding<Double>) -> some View {
        HStack(spacing: 4) {
            TextField("Hz", value: value, format: .number.precision(.fractionLength(0...1)))
                .keyboardType(.decimalPad)
                .multilineTextAlignment(.trailing)
                .frame(width: 90)
            Text(verbatim: "Hz").foregroundStyle(.secondary)
        }
    }
}
