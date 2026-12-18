import AVFoundation
import SwiftUI
import ToolboxKit

/// One analysed camera frame.
nonisolated struct CameraReading: Sendable {
    var iso: Double
    var exposureDuration: Double
    var aperture: Double
    /// Mean colour of a patch in the middle of the frame.
    var centerColor: RGBColor
    /// Mean linear luminance of the whole frame, 0...1.
    var meanLuminance: Double

    var cameraEV100: Double { Photometry.ev100(aperture: aperture, exposureDuration: exposureDuration, iso: iso) }
    var sceneEV100: Double { Photometry.sceneEV100(cameraEV100: cameraEV100, meanLinearLuminance: meanLuminance) }
}

/// Owns the capture session; everything in here runs on its own queue.
nonisolated final class CaptureController: NSObject, AVCaptureVideoDataOutputSampleBufferDelegate, @unchecked Sendable {
    let session = AVCaptureSession()
    private let queue = DispatchQueue(label: "camera.session")
    private let output = AVCaptureVideoDataOutput()
    private(set) var device: AVCaptureDevice?
    private var lastDelivery: CFTimeInterval = 0
    var onReading: (@Sendable (CameraReading) -> Void)?

    func configure(position: AVCaptureDevice.Position, fixedWhiteBalance: Bool) async -> Bool {
        await withCheckedContinuation { continuation in
            queue.async {
                continuation.resume(returning: self.configureNow(position: position, fixedWhiteBalance: fixedWhiteBalance))
            }
        }
    }

    private func configureNow(position: AVCaptureDevice.Position, fixedWhiteBalance: Bool) -> Bool {
        session.beginConfiguration()
        defer { session.commitConfiguration() }
        session.sessionPreset = .high
        for input in session.inputs { session.removeInput(input) }
        guard let device = AVCaptureDevice.default(.builtInWideAngleCamera, for: .video, position: position),
              let input = try? AVCaptureDeviceInput(device: device), session.canAddInput(input) else { return false }
        session.addInput(input)
        self.device = device
        if session.outputs.isEmpty {
            output.videoSettings = [kCVPixelBufferPixelFormatTypeKey as String: kCVPixelFormatType_32BGRA]
            output.alwaysDiscardsLateVideoFrames = true
            output.setSampleBufferDelegate(self, queue: queue)
            guard session.canAddOutput(output) else { return false }
            session.addOutput(output)
        }
        setWhiteBalance(fixed: fixedWhiteBalance)
        return true
    }

    /// Locks white balance to daylight (6500 K) so colours are measured, not neutralised.
    func setWhiteBalance(fixed: Bool) {
        guard let device, (try? device.lockForConfiguration()) != nil else { return }
        defer { device.unlockForConfiguration() }
        if fixed, device.isLockingWhiteBalanceWithCustomDeviceGainsSupported {
            var gains = device.deviceWhiteBalanceGains(for: .init(temperature: 6500, tint: 0))
            let maxGain = device.maxWhiteBalanceGain
            gains.redGain = min(max(gains.redGain, 1), maxGain)
            gains.greenGain = min(max(gains.greenGain, 1), maxGain)
            gains.blueGain = min(max(gains.blueGain, 1), maxGain)
            device.setWhiteBalanceModeLocked(with: gains, completionHandler: nil)
        } else if device.isWhiteBalanceModeSupported(.continuousAutoWhiteBalance) {
            device.whiteBalanceMode = .continuousAutoWhiteBalance
        }
    }

    func start() { queue.async { if !self.session.isRunning { self.session.startRunning() } } }
    func stop() { queue.async { if self.session.isRunning { self.session.stopRunning() } } }

    func setTorch(_ level: Float) {
        queue.async {
            guard let device = self.device, device.hasTorch, (try? device.lockForConfiguration()) != nil else { return }
            if level > 0 { try? device.setTorchModeOn(level: min(level, AVCaptureDevice.maxAvailableTorchLevel)) } else { device.torchMode = .off }
            device.unlockForConfiguration()
        }
    }

    func captureOutput(_ output: AVCaptureOutput, didOutput sampleBuffer: CMSampleBuffer, from connection: AVCaptureConnection) {
        let now = CACurrentMediaTime()
        guard now - lastDelivery >= 0.1, let device, let pixels = CMSampleBufferGetImageBuffer(sampleBuffer) else { return }
        lastDelivery = now
        CVPixelBufferLockBaseAddress(pixels, .readOnly)
        defer { CVPixelBufferUnlockBaseAddress(pixels, .readOnly) }
        guard let base = CVPixelBufferGetBaseAddress(pixels) else { return }
        let width = CVPixelBufferGetWidth(pixels), height = CVPixelBufferGetHeight(pixels)
        let rowBytes = CVPixelBufferGetBytesPerRow(pixels)
        let bytes = base.assumingMemoryBound(to: UInt8.self)

        // Centre patch: 4% of the shorter side.
        let half = max(4, min(width, height) / 50)
        var r = 0, g = 0, b = 0, n = 0
        for y in (height / 2 - half)..<(height / 2 + half) {
            for x in (width / 2 - half)..<(width / 2 + half) {
                let p = y * rowBytes + x * 4
                b += Int(bytes[p]); g += Int(bytes[p + 1]); r += Int(bytes[p + 2]); n += 1
            }
        }
        // Whole-frame mean luminance on a sparse grid.
        var luminance = 0.0, count = 0.0
        for y in stride(from: 0, to: height, by: 16) {
            for x in stride(from: 0, to: width, by: 16) {
                let p = y * rowBytes + x * 4
                let c = RGBColor(red8: bytes[p + 2], green8: bytes[p + 1], blue8: bytes[p])
                luminance += c.luminance
                count += 1
            }
        }
        let reading = CameraReading(
            iso: Double(device.iso),
            exposureDuration: device.exposureDuration.seconds,
            aperture: Double(device.lensAperture),
            centerColor: RGBColor(red: Double(r) / Double(n) / 255, green: Double(g) / Double(n) / 255, blue: Double(b) / Double(n) / 255),
            meanLuminance: count > 0 ? luminance / count : 0
        )
        onReading?(reading)
    }
}

/// Camera readings for the light meter and colour meter.
@MainActor
@Observable
final class CameraService {
    enum State { case idle, running, denied, failed }

    private(set) var state = State.idle
    private(set) var latest: CameraReading?
    var position: AVCaptureDevice.Position = .back
    @ObservationIgnored let controller = CaptureController()
    @ObservationIgnored private var simulation: Task<Void, Never>?
    @ObservationIgnored var onReading: ((CameraReading) -> Void)?

    /// Runs the camera for as long as the calling task runs.
    func run(fixedWhiteBalance: Bool) async {
        if AppEnvironment.isSimulated {
            state = .running
            await simulate()
            state = .idle
            return
        }
        guard await AVCaptureDevice.requestAccess(for: .video) else {
            state = .denied
            return
        }
        controller.onReading = { [weak self] reading in
            Task { @MainActor in self?.receive(reading) }
        }
        guard await controller.configure(position: position, fixedWhiteBalance: fixedWhiteBalance) else {
            state = .failed
            return
        }
        controller.start()
        state = .running
        await waitUntilCancelled()
        controller.setTorch(0)
        controller.stop()
        state = .idle
    }

    func switchCamera(fixedWhiteBalance: Bool) {
        position = position == .back ? .front : .back
        guard !AppEnvironment.isSimulated else { return }
        Task { _ = await controller.configure(position: position, fixedWhiteBalance: fixedWhiteBalance) }
    }

    private func receive(_ reading: CameraReading) {
        latest = reading
        onReading?(reading)
    }

    /// Demo: a room light slowly getting brighter and dimmer, the target slowly changing colour.
    private func simulate() async {
        let start = ContinuousClock.now
        while !Task.isCancelled {
            let t = (ContinuousClock.now - start).seconds
            let ev = 8.2 + 0.8 * sin(t / 3)
            let iso = 100.0
            let aperture = 1.6
            let duration = Photometry.exposureDuration(ev100: ev, aperture: aperture) // shutter for ISO 100
            let hue = (t * 12).truncatingRemainder(dividingBy: 360)
            let color = Self.color(hue: hue, saturation: 0.55, value: 0.85)
            receive(CameraReading(iso: iso, exposureDuration: duration, aperture: aperture, centerColor: color, meanLuminance: 0.18))
            try? await Task.sleep(for: .milliseconds(100))
        }
    }

    static func color(hue: Double, saturation: Double, value: Double) -> RGBColor {
        let c = value * saturation
        let x = c * (1 - abs((hue / 60).truncatingRemainder(dividingBy: 2) - 1))
        let m = value - c
        let (r, g, b): (Double, Double, Double) = switch hue {
        case ..<60: (c, x, 0)
        case ..<120: (x, c, 0)
        case ..<180: (0, c, x)
        case ..<240: (0, x, c)
        case ..<300: (x, 0, c)
        default: (c, 0, x)
        }
        return RGBColor(red: r + m, green: g + m, blue: b + m)
    }
}

/// Live camera picture.
struct CameraPreview: UIViewRepresentable {
    let session: AVCaptureSession

    final class PreviewView: UIView {
        override class var layerClass: AnyClass { AVCaptureVideoPreviewLayer.self }
        var previewLayer: AVCaptureVideoPreviewLayer { layer as! AVCaptureVideoPreviewLayer }
    }

    func makeUIView(context: Context) -> PreviewView {
        let view = PreviewView()
        view.previewLayer.session = session
        view.previewLayer.videoGravity = .resizeAspectFill
        view.backgroundColor = .black
        return view
    }

    func updateUIView(_ uiView: PreviewView, context: Context) {}
}

/// Stand-in for the camera picture in demo mode.
struct SimulatedCameraView: View {
    var body: some View {
        TimelineView(.animation(minimumInterval: 0.1)) { context in
            let t = context.date.timeIntervalSinceReferenceDate
            LinearGradient(colors: [Color(hue: (t / 30).truncatingRemainder(dividingBy: 1), saturation: 0.5, brightness: 0.8),
                                    Color(hue: (t / 30 + 0.3).truncatingRemainder(dividingBy: 1), saturation: 0.4, brightness: 0.5)],
                           startPoint: .topLeading, endPoint: .bottomTrailing)
                .overlay {
                    Image(systemName: "camera.fill").font(.largeTitle).foregroundStyle(.white.opacity(0.4))
                }
        }
    }
}
