@preconcurrency import AVFoundation
import Synchronization

/// Flashes the camera's torch LED at a set frequency on its own thread.
/// Switching the torch takes a few milliseconds, so this is for slow rotations (≲ 25 Hz).
nonisolated final class TorchStrobe: @unchecked Sendable {
    struct Settings {
        var frequency: Double = 5
        /// Fraction of each period the light is on.
        var duty: Double = 0.15
        var running = false
    }

    let settings = Mutex(Settings())
    private var thread: Thread?
    private let device = AVCaptureDevice.default(for: .video)

    var isAvailable: Bool { device?.hasTorch ?? false }

    func start() {
        let alreadyRunning = settings.withLock { s -> Bool in
            defer { s.running = true }
            return s.running
        }
        guard !alreadyRunning, let device, device.hasTorch else { return }
        let thread = Thread { [self] in
            var next = Date()
            while true {
                let s = self.settings.withLock { $0 }
                guard s.running else { break }
                let period = 1 / max(s.frequency, 0.1)
                if (try? device.lockForConfiguration()) != nil {
                    try? device.setTorchModeOn(level: AVCaptureDevice.maxAvailableTorchLevel)
                    device.unlockForConfiguration()
                }
                Thread.sleep(until: next.addingTimeInterval(period * s.duty))
                if (try? device.lockForConfiguration()) != nil {
                    device.torchMode = .off
                    device.unlockForConfiguration()
                }
                next = next.addingTimeInterval(period)
                if next < Date() { next = Date() } // fell behind: don't burst
                Thread.sleep(until: next)
            }
            if (try? device.lockForConfiguration()) != nil {
                device.torchMode = .off
                device.unlockForConfiguration()
            }
        }
        thread.qualityOfService = .userInteractive
        thread.start()
        self.thread = thread
    }

    func stop() {
        settings.withLock { $0.running = false }
        thread = nil
    }
}
