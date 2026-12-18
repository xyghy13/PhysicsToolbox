import AVFoundation
import Synchronization
import ToolboxKit

/// Samples handed from the audio thread to the main thread.
nonisolated final class SampleQueue: Sendable {
    private let storage = Mutex<[Float]>([])
    /// Older samples are dropped beyond this many (the reader fell behind).
    let capacity: Int

    init(capacity: Int = 48_000 * 4) {
        self.capacity = capacity
    }

    func append(_ samples: UnsafeBufferPointer<Float>) {
        storage.withLock { buffer in
            buffer.append(contentsOf: samples)
            if buffer.count > capacity { buffer.removeFirst(buffer.count - capacity) }
        }
    }

    func append(_ samples: [Float]) {
        samples.withUnsafeBufferPointer { append($0) }
    }

    func drain() -> [Float] {
        storage.withLock { buffer in
            let out = buffer
            buffer.removeAll(keepingCapacity: true)
            return out
        }
    }
}

/// What the simulated microphone plays in demo mode.
nonisolated enum AudioScenario {
    /// A sung A4 with harmonics over background noise, getting louder and softer.
    case tone
    /// Background noise with a clap every 4 seconds and its echo from a wall 10 m away
    /// (20 m at 343.2 m/s, 20 °C: 58.3 ms later, at half the amplitude).
    case claps
}

/// The microphone, in measurement mode (no automatic gain or noise suppression).
@MainActor
final class AudioInputService {
    static let shared = AudioInputService()

    enum StartResult { case running, denied, failed }

    private let engine = AVAudioEngine()
    private let queue = SampleQueue()
    private var simulation: Task<Void, Never>?
    private(set) var sampleRate: Double = 48_000
    private(set) var isRunning = false

    func start(scenario: AudioScenario = .tone) async -> StartResult {
        if isRunning { return .running }
        _ = queue.drain()
        if AppEnvironment.isSimulated {
            sampleRate = 48_000
            isRunning = true
            simulation = Task { await Self.simulate(into: queue, scenario: scenario, sampleRate: sampleRate) }
            return .running
        }
        guard await AVAudioApplication.requestRecordPermission() else { return .denied }
        do {
            let session = AVAudioSession.sharedInstance()
            try session.setCategory(.record, mode: .measurement, options: [])
            try? session.setPreferredSampleRate(48_000)
            try session.setActive(true)
            Self.preferBottomMicrophone(session)
            let input = engine.inputNode
            let format = input.outputFormat(forBus: 0)
            sampleRate = format.sampleRate
            input.installTap(onBus: 0, bufferSize: 1024, format: format, block: Self.makeTap(queue: queue))
            try engine.start()
            isRunning = true
            return .running
        } catch {
            engine.inputNode.removeTap(onBus: 0)
            return .failed
        }
    }

    func stop() {
        simulation?.cancel()
        simulation = nil
        if engine.isRunning {
            engine.inputNode.removeTap(onBus: 0)
            engine.stop()
        }
        if isRunning, !AppEnvironment.isSimulated {
            try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
        }
        isRunning = false
    }

    /// All samples captured since the last call.
    func drain() -> [Float] { queue.drain() }

    nonisolated private static func makeTap(queue: SampleQueue) -> AVAudioNodeTapBlock {
        { buffer, _ in
            guard let channels = buffer.floatChannelData else { return }
            queue.append(UnsafeBufferPointer(start: channels[0], count: Int(buffer.frameLength)))
        }
    }

    /// The bottom microphone is the main one and points the same way for every tool.
    private static func preferBottomMicrophone(_ session: AVAudioSession) {
        guard let mic = session.availableInputs?.first(where: { $0.portType == .builtInMic }) else { return }
        try? session.setPreferredInput(mic)
        if let bottom = mic.dataSources?.first(where: { $0.orientation == .bottom }) {
            try? mic.setPreferredDataSource(bottom)
        }
    }

    nonisolated private static func simulate(into queue: SampleQueue, scenario: AudioScenario, sampleRate: Double) async {
        var voice = [SignalGenerator(waveform: .sine, frequency: 440, amplitude: 0.06),
                     SignalGenerator(waveform: .sine, frequency: 880, amplitude: 0.025),
                     SignalGenerator(waveform: .sine, frequency: 1320, amplitude: 0.012)]
        var noise = SignalGenerator(waveform: .pinkNoise, amplitude: scenario == .tone ? 0.01 : 0.004)
        var produced = 0
        let start = ContinuousClock.now
        while !Task.isCancelled {
            let due = Int((ContinuousClock.now - start).seconds * sampleRate)
            let count = due - produced
            if count > 0 {
                var block = noise.render(count: count, sampleRate: sampleRate)
                switch scenario {
                case .tone:
                    for i in voice.indices {
                        let tone = voice[i].render(count: count, sampleRate: sampleRate)
                        for j in 0..<count {
                            let t = Double(produced + j) / sampleRate
                            let envelope = 0.55 + 0.45 * sin(2 * .pi * t / 6) // swells every 6 s
                            block[j] += tone[j] * Float(envelope)
                        }
                    }
                case .claps:
                    let period = Int(4 * sampleRate)
                    let second = Int(20 / 343.2 * sampleRate)
                    for j in 0..<count {
                        let n = (produced + j) % period
                        for (onset, gain) in [(Int(sampleRate), 0.7), (Int(sampleRate) + second, 0.35)] where n >= onset && n < onset + 2400 {
                            let k = Double(n - onset)
                            block[j] += Float(gain * exp(-k / 300) * sin(k * 1.7))
                        }
                    }
                }
                queue.append(block)
                produced += count
            }
            try? await Task.sleep(for: .milliseconds(20))
        }
    }
}
