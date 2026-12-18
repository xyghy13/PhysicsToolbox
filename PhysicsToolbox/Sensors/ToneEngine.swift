import AVFoundation
import Synchronization
import ToolboxKit

/// Generator state shared with the audio render thread.
nonisolated final class ToneState: Sendable {
    struct Values {
        var generator = SignalGenerator()
        var gain: Float = 0
        var targetGain: Float = 0
    }

    let values = Mutex(Values())
}

/// Plays generated signals through the speaker (tone generator, metal-detector beeps).
@MainActor
@Observable
final class ToneEngine {
    static let shared = ToneEngine()

    private(set) var isPlaying = false
    @ObservationIgnored private let state = ToneState()
    @ObservationIgnored private var engine: AVAudioEngine?
    @ObservationIgnored private var stopTask: Task<Void, Never>?
    let sampleRate = 48_000.0

    var waveform: Waveform = .sine { didSet { update { $0.generator.waveform = waveform } } }
    var frequency: Double = 440 { didSet { update { $0.generator.frequency = frequency } } }
    var amplitude: Double = 0.5 { didSet { update { $0.generator.amplitude = amplitude } } }
    var sweep: Sweep? {
        didSet {
            update {
                $0.generator.sweep = sweep
                $0.generator.restartSweep()
            }
        }
    }

    /// Frequency being played right now (moves during a sweep).
    var currentFrequency: Double {
        state.values.withLock { $0.generator.currentFrequency }
    }

    private func update(_ change: (inout ToneState.Values) -> Void) {
        state.values.withLock { change(&$0) }
    }

    func play() {
        stopTask?.cancel()
        update {
            $0.generator.waveform = waveform
            $0.generator.frequency = frequency
            $0.generator.amplitude = amplitude
            $0.generator.sweep = sweep
            $0.generator.restartSweep()
            $0.targetGain = 1
        }
        if engine == nil {
            let session = AVAudioSession.sharedInstance()
            try? session.setCategory(.playback, mode: .default, options: [])
            try? session.setActive(true)
            let engine = AVAudioEngine()
            let format = AVAudioFormat(standardFormatWithSampleRate: sampleRate, channels: 1)!
            let source = Self.makeSource(state: state, sampleRate: sampleRate)
            engine.attach(source)
            engine.connect(source, to: engine.mainMixerNode, format: format)
            do {
                try engine.start()
                self.engine = engine
            } catch {
                return
            }
        }
        isPlaying = true
    }

    /// Fades out over ~30 ms, then stops the engine.
    func stop() {
        update { $0.targetGain = 0 }
        isPlaying = false
        stopTask?.cancel()
        stopTask = Task {
            try? await Task.sleep(for: .milliseconds(80))
            guard !Task.isCancelled else { return }
            engine?.stop()
            engine = nil
            try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
        }
    }

    nonisolated private static func makeSource(state: ToneState, sampleRate: Double) -> AVAudioSourceNode {
        AVAudioSourceNode { _, _, frameCount, bufferList -> OSStatus in
            let buffers = UnsafeMutableAudioBufferListPointer(bufferList)
            guard let first = buffers.first, let data = first.mData else { return noErr }
            let out = UnsafeMutableBufferPointer(start: data.assumingMemoryBound(to: Float.self), count: Int(frameCount))
            state.values.withLock { v in
                v.generator.render(into: out, sampleRate: sampleRate)
                // Gain ramp (≈ 20 ms) so starting and stopping don't click.
                let step: Float = 1 / Float(sampleRate * 0.02)
                for i in 0..<out.count {
                    if v.gain < v.targetGain { v.gain = min(v.targetGain, v.gain + step) }
                    else if v.gain > v.targetGain { v.gain = max(v.targetGain, v.gain - step) }
                    out[i] *= v.gain
                }
            }
            for other in buffers.dropFirst() {
                if let d = other.mData { memcpy(d, data, Int(frameCount) * MemoryLayout<Float>.size) }
            }
            return noErr
        }
    }
}
