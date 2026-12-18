import SwiftUI

struct StroboscopeTool: View {
    enum Source: String, CaseIterable { case torch, screen }

    @State private var frequency = 5.0
    @State private var duty = 0.15
    @State private var running = false
    @State private var source: Source = AppEnvironment.isSimulated ? .screen : .torch
    @State private var strobe = TorchStrobe()

    private var maxFrequency: Double { source == .torch ? 25 : 15 }

    var body: some View {
        ToolContainer(tool: .stroboscope) {
            Card {
                BigReadout(value: frequency.fixed(2), unit: "Hz", caption: "Flash rate")
                Text("\((frequency * 60).fixed(0)) rpm · \((1000 / frequency).fixed(1)) ms per flash")
                    .font(.subheadline.monospacedDigit())
                    .foregroundStyle(.secondary)
                    .frame(maxWidth: .infinity)
                Button {
                    running.toggle()
                } label: {
                    Label(running ? "Stop" : "Start", systemImage: running ? "stop.fill" : "bolt.fill")
                        .frame(maxWidth: .infinity)
                }
                .buttonStyle(.borderedProminent)
                .controlSize(.large)
                .tint(running ? .red : .accentColor)
            }
            Card(title: "Frequency") {
                Slider(value: $frequency, in: 0.5...maxFrequency)
                HStack {
                    Button { frequency = max(0.5, frequency / 2) } label: { Text(verbatim: "÷2") }
                    Button { frequency = max(0.5, frequency - 0.1) } label: { Text(verbatim: "−0.1") }
                    Button { frequency = min(maxFrequency, frequency + 0.1) } label: { Text(verbatim: "+0.1") }
                    Button { frequency = min(maxFrequency, frequency * 2) } label: { Text(verbatim: "×2") }
                }
                .buttonStyle(.bordered)
                LabeledContent("Flash length") {
                    Text(verbatim: "\((duty * 100).fixed(0)) %")
                }
                Slider(value: $duty, in: 0.05...0.5)
            }
            Card(title: "Light") {
                Picker("Light", selection: $source) {
                    Text("Torch").tag(Source.torch)
                    Text("Screen").tag(Source.screen)
                }
                .pickerStyle(.segmented)
                .disabled(!strobe.isAvailable)
                if !strobe.isAvailable {
                    Text("No torch here: the screen flashes instead.").font(.footnote).foregroundStyle(.secondary)
                }
                Label("Flashing lights can trigger seizures in people with photosensitive epilepsy.", systemImage: "exclamationmark.triangle")
                    .font(.footnote)
                    .foregroundStyle(.orange)
            }
        }
        .overlay {
            if running, source == .screen {
                ScreenStrobe(frequency: frequency, duty: duty)
                    .ignoresSafeArea()
                    .onTapGesture { running = false }
            }
        }
        .onChange(of: running) { apply() }
        .onChange(of: frequency) { apply() }
        .onChange(of: duty) { apply() }
        .onChange(of: source) {
            if source == .torch, !strobe.isAvailable { source = .screen }
            frequency = min(frequency, maxFrequency)
            apply()
        }
        .onAppear { if !strobe.isAvailable { source = .screen } }
        .onDisappear { strobe.stop() }
    }

    private func apply() {
        strobe.settings.withLock {
            $0.frequency = frequency
            $0.duty = duty
        }
        if running, source == .torch { strobe.start() } else { strobe.stop() }
    }
}

/// Full-screen flashing, timed from the display clock. Tap to stop.
struct ScreenStrobe: View {
    let frequency: Double
    let duty: Double

    var body: some View {
        TimelineView(.animation) { context in
            let t = context.date.timeIntervalSinceReferenceDate
            let phase = (t * frequency).truncatingRemainder(dividingBy: 1)
            (phase < duty ? Color.white : Color.black)
                .overlay(alignment: .bottom) {
                    Text("Tap to stop").font(.footnote).foregroundStyle(.gray).padding(.bottom, 40)
                }
        }
    }
}
