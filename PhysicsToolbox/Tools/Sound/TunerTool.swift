import SwiftUI
import ToolboxKit

@MainActor
@Observable
final class TunerModel {
    private(set) var state = AudioState.starting
    var a4 = 440.0
    private(set) var frequency: Double?
    private(set) var clarity = 0.0
    @ObservationIgnored private var buffer: [Float] = []
    @ObservationIgnored private var recent: [Double] = []
    @ObservationIgnored private var detector: PitchDetector?
    @ObservationIgnored private var silentFrames = 0

    func run() async {
        await pumpAudio(scenario: .tone, state: { self.state = $0 }) { new, rate in
            self.process(new, rate: rate)
        }
    }

    private func process(_ new: [Float], rate: Double) {
        if detector == nil || detector?.sampleRate != rate {
            detector = PitchDetector(sampleRate: rate, minFrequency: 40, maxFrequency: 2000, threshold: 0.12)
        }
        let frame = detector!.preferredFrameLength
        buffer.append(contentsOf: new)
        if buffer.count > frame { buffer.removeFirst(buffer.count - frame) }
        guard buffer.count == frame else { return }
        let rms = (buffer.reduce(0) { $0 + $1 * $1 } / Float(frame)).squareRoot()
        if rms > 0.003, let pitch = detector!.detect(buffer), pitch.clarity > 0.85 {
            silentFrames = 0
            recent.append(pitch.frequency)
            if recent.count > 5 { recent.removeFirst() }
            // Median of the last few estimates removes octave slips.
            frequency = recent.sorted()[recent.count / 2]
            clarity = pitch.clarity
        } else {
            silentFrames += 1
            if silentFrames > 15 {
                frequency = nil
                recent = []
            }
        }
    }

    var note: MusicalNote? { frequency.map { MusicalNote(frequency: $0, a4: a4) } }
}

struct TunerTool: View {
    @State private var model = TunerModel()

    var body: some View {
        ToolContainer(tool: .tuner) {
            AudioStateNotice(state: model.state)
            Card {
                let note = model.note
                let inTune = note.map { abs($0.cents) < 5 } ?? false
                Text(verbatim: note?.fullName ?? "—")
                    .font(.system(size: 96, weight: .bold, design: .rounded))
                    .foregroundStyle(inTune ? .green : .primary)
                    .frame(maxWidth: .infinity)
                CentsMeter(cents: note?.cents)
                    .frame(height: 80)
                StatGrid(columns: 3) {
                    StatReadout(title: "Frequency", value: model.frequency.fixed(2), unit: "Hz")
                    StatReadout(title: "Cents", value: note.map { $0.cents.signed(0) } ?? "—")
                    StatReadout(title: "Target", value: note.map { MusicalNote.frequency(midi: $0.midi, a4: model.a4).fixed(2) } ?? "—", unit: "Hz")
                }
            }
            Card {
                Stepper(value: $model.a4, in: 415...466, step: 1) {
                    LabeledContent("Reference A4") { Text(verbatim: "\(model.a4.fixed(0)) Hz") }
                }
            }
        }
        .task { await model.run() }
    }
}

/// Needle from -50 to +50 cents.
struct CentsMeter: View {
    let cents: Double?

    var body: some View {
        GeometryReader { geo in
            let w = geo.size.width, h = geo.size.height
            ZStack(alignment: .topLeading) {
                ForEach(-5...5, id: \.self) { i in
                    Rectangle()
                        .fill(i == 0 ? Color.green : Color.secondary.opacity(0.5))
                        .frame(width: i == 0 ? 3 : 1.5, height: i % 5 == 0 ? h * 0.5 : h * 0.3)
                        .position(x: w / 2 + CGFloat(i) * w / 11, y: h * 0.3)
                }
                Text(verbatim: "−50").font(.caption2).foregroundStyle(.secondary).position(x: w / 2 - 5 * w / 11, y: h * 0.8)
                Text(verbatim: "0").font(.caption2).foregroundStyle(.secondary).position(x: w / 2, y: h * 0.8)
                Text(verbatim: "+50").font(.caption2).foregroundStyle(.secondary).position(x: w / 2 + 5 * w / 11, y: h * 0.8)
                if let cents {
                    Capsule()
                        .fill(abs(cents) < 5 ? Color.green : abs(cents) < 15 ? Color.yellow : Color.red)
                        .frame(width: 6, height: h * 0.65)
                        .position(x: w / 2 + CGFloat(max(-50, min(50, cents)) / 10) * w / 11, y: h * 0.3)
                        .animation(.easeOut(duration: 0.15), value: cents)
                }
            }
        }
    }
}
