@preconcurrency import AVFoundation
import CoreImage
import CoreVideo
import UIKit

/// A decoded, downscaled video frame (BGRA, top row first).
nonisolated struct VideoFrame: Sendable {
    var time: Double
    var width: Int
    var height: Int
    var pixels: [UInt8]

    var bytesPerRow: Int { width * 4 }

    func color(atX x: Int, y: Int, radius: Int = 2) -> (UInt8, UInt8, UInt8) {
        var r = 0, g = 0, b = 0, n = 0
        for yy in max(0, y - radius)...min(height - 1, y + radius) {
            for xx in max(0, x - radius)...min(width - 1, x + radius) {
                let p = yy * bytesPerRow + xx * 4
                b += Int(pixels[p]); g += Int(pixels[p + 1]); r += Int(pixels[p + 2]); n += 1
            }
        }
        guard n > 0 else { return (0, 0, 0) }
        return (UInt8(r / n), UInt8(g / n), UInt8(b / n))
    }

    var image: CGImage? {
        guard let provider = CGDataProvider(data: Data(pixels) as CFData) else { return nil }
        return CGImage(width: width, height: height, bitsPerComponent: 8, bitsPerPixel: 32, bytesPerRow: bytesPerRow,
                       space: CGColorSpaceCreateDeviceRGB(),
                       bitmapInfo: CGBitmapInfo(rawValue: CGImageAlphaInfo.premultipliedFirst.rawValue | CGBitmapInfo.byteOrder32Little.rawValue),
                       provider: provider, decode: nil, shouldInterpolate: true, intent: .defaultIntent)
    }
}

nonisolated struct VideoInfo: Sendable {
    var duration: Double
    var frameRate: Double
    var size: CGSize
}

/// Reads a movie frame by frame, applying its orientation and scaling the longer side to `maxDimension`.
nonisolated enum VideoFrameReader {
    static func info(url: URL) async throws -> VideoInfo {
        let asset = AVURLAsset(url: url)
        guard let track = try await asset.loadTracks(withMediaType: .video).first else { throw CocoaError(.fileReadCorruptFile) }
        let (rate, natural, transform) = try await track.load(.nominalFrameRate, .naturalSize, .preferredTransform)
        let duration = try await asset.load(.duration).seconds
        let size = natural.applying(transform)
        return VideoInfo(duration: duration, frameRate: Double(rate), size: CGSize(width: abs(size.width), height: abs(size.height)))
    }

    static func firstFrame(url: URL, maxDimension: Int) async throws -> VideoFrame? {
        var first: VideoFrame?
        try await read(url: url, maxDimension: maxDimension) { frame in
            first = frame
            return false
        }
        return first
    }

    /// Calls `handler` for each frame in order; return false from it to stop early.
    static func read(url: URL, maxDimension: Int, handler: (VideoFrame) -> Bool) async throws {
        let asset = AVURLAsset(url: url)
        guard let track = try await asset.loadTracks(withMediaType: .video).first else { throw CocoaError(.fileReadCorruptFile) }
        let transform = try await track.load(.preferredTransform)
        let reader = try AVAssetReader(asset: asset)
        let output = AVAssetReaderTrackOutput(track: track, outputSettings: [kCVPixelBufferPixelFormatTypeKey as String: kCVPixelFormatType_32BGRA])
        output.alwaysCopiesSampleData = false
        reader.add(output)
        guard reader.startReading() else { throw reader.error ?? CocoaError(.fileReadUnknown) }
        let context = CIContext(options: [.workingColorSpace: NSNull(), .outputColorSpace: NSNull()])
        while let sample = output.copyNextSampleBuffer() {
            if Task.isCancelled { reader.cancelReading(); return }
            guard let buffer = CMSampleBufferGetImageBuffer(sample) else { continue }
            let time = CMSampleBufferGetPresentationTimeStamp(sample).seconds
            var image = CIImage(cvPixelBuffer: buffer)
            // Core Image's y axis points up while the track transform assumes y down: flip, rotate, flip back.
            let h = image.extent.height
            let flip = CGAffineTransform(a: 1, b: 0, c: 0, d: -1, tx: 0, ty: h)
            image = image.transformed(by: flip.concatenating(transform))
            let h2 = image.extent.height
            image = image.transformed(by: CGAffineTransform(a: 1, b: 0, c: 0, d: -1, tx: 0, ty: h2 + 2 * image.extent.minY))
            image = image.transformed(by: CGAffineTransform(translationX: -image.extent.minX, y: -image.extent.minY))
            let scale = min(1, Double(maxDimension) / max(image.extent.width, image.extent.height))
            image = image.transformed(by: CGAffineTransform(scaleX: scale, y: scale))
            let width = Int(image.extent.width), height = Int(image.extent.height)
            guard width > 0, height > 0 else { continue }
            var pixels = [UInt8](repeating: 0, count: width * height * 4)
            context.render(image, toBitmap: &pixels, rowBytes: width * 4, bounds: CGRect(x: 0, y: 0, width: width, height: height),
                           format: .BGRA8, colorSpace: nil)
            if !handler(VideoFrame(time: time, width: width, height: height, pixels: pixels)) {
                reader.cancelReading()
                return
            }
        }
    }
}

/// Writes a short 240 fps clip of a ball thrown sideways and falling, with a 0.50 m scale bar,
/// so the tracking lab can be tried without filming (and in the simulator).
nonisolated enum SyntheticVideo {
    static let width = 360, height = 640
    static let metresPerPixel = 0.0025
    /// Scale bar end points in pixels (0.50 m long).
    static let scaleBar = (a: CGPoint(x: 80, y: 600), b: CGPoint(x: 280, y: 600))

    static func make() async throws -> URL {
        let url = FileManager.default.temporaryDirectory.appending(path: "sample-throw-240fps-v3.mov")
        if FileManager.default.fileExists(atPath: url.path) { return url }
        let partial = url.deletingLastPathComponent().appending(path: "sample-throw-partial.mov")
        try? FileManager.default.removeItem(at: partial)
        let writer = try AVAssetWriter(outputURL: partial, fileType: .mov)
        let input = AVAssetWriterInput(mediaType: .video, outputSettings: [
            AVVideoCodecKey: AVVideoCodecType.h264, AVVideoWidthKey: width, AVVideoHeightKey: height,
            AVVideoCompressionPropertiesKey: [AVVideoAverageBitRateKey: 8_000_000],
        ])
        input.expectsMediaDataInRealTime = false
        input.mediaTimeScale = 2400 // the default 600 can't hold 1/240 s exactly
        let adaptor = AVAssetWriterInputPixelBufferAdaptor(assetWriterInput: input, sourcePixelBufferAttributes: [
            kCVPixelBufferPixelFormatTypeKey as String: kCVPixelFormatType_32BGRA,
            kCVPixelBufferWidthKey as String: width, kCVPixelBufferHeightKey as String: height,
        ])
        writer.add(input)
        guard writer.startWriting() else { throw writer.error ?? CocoaError(.fileWriteUnknown) }
        writer.startSession(atSourceTime: .zero)
        let fps = 240.0
        let frames = 150 // 0.625 s
        for i in 0..<frames {
            while !input.isReadyForMoreMediaData { try await Task.sleep(for: .milliseconds(2)) }
            guard let pool = adaptor.pixelBufferPool else { throw CocoaError(.fileWriteUnknown) }
            var buffer: CVPixelBuffer?
            CVPixelBufferPoolCreatePixelBuffer(nil, pool, &buffer)
            guard let buffer else { throw CocoaError(.fileWriteUnknown) }
            draw(into: buffer, time: Double(i) / fps)
            adaptor.append(buffer, withPresentationTime: CMTime(value: CMTimeValue(i), timescale: 240))
        }
        input.markAsFinished()
        // Gives the last frame its 1/240 s, so the file reports 240 fps.
        writer.endSession(atSourceTime: CMTime(value: CMTimeValue(frames), timescale: 240))
        await writer.finishWriting()
        guard writer.status == .completed else { throw writer.error ?? CocoaError(.fileWriteUnknown) }
        try FileManager.default.moveItem(at: partial, to: url)
        return url
    }

    /// Ball position in pixels at time t: launched at 0.9 m/s sideways, 0.6 m/s up, g = 9.81 m/s².
    static func ballPosition(at t: Double) -> CGPoint {
        let x = 60 + 0.9 * t / metresPerPixel
        let y = 120 - (0.6 * t - 0.5 * 9.81 * t * t) / metresPerPixel
        return CGPoint(x: x, y: y)
    }

    private static func draw(into buffer: CVPixelBuffer, time: Double) {
        CVPixelBufferLockBaseAddress(buffer, [])
        defer { CVPixelBufferUnlockBaseAddress(buffer, []) }
        guard let context = CGContext(data: CVPixelBufferGetBaseAddress(buffer), width: width, height: height, bitsPerComponent: 8,
                                      bytesPerRow: CVPixelBufferGetBytesPerRow(buffer), space: CGColorSpaceCreateDeviceRGB(),
                                      bitmapInfo: CGImageAlphaInfo.premultipliedFirst.rawValue | CGBitmapInfo.byteOrder32Little.rawValue) else { return }
        // Draw with y down.
        context.translateBy(x: 0, y: CGFloat(height))
        context.scaleBy(x: 1, y: -1)
        context.setFillColor(UIColor(red: 0.82, green: 0.84, blue: 0.86, alpha: 1).cgColor)
        context.fill(CGRect(x: 0, y: 0, width: width, height: height))
        // Floor and a wall grid.
        context.setStrokeColor(UIColor(white: 0.7, alpha: 1).cgColor)
        context.setLineWidth(1)
        for gx in stride(from: 0, through: width, by: 40) {
            context.move(to: CGPoint(x: gx, y: 0)); context.addLine(to: CGPoint(x: gx, y: height))
        }
        for gy in stride(from: 0, through: height, by: 40) {
            context.move(to: CGPoint(x: 0, y: gy)); context.addLine(to: CGPoint(x: width, y: gy))
        }
        context.strokePath()
        // Scale bar: 0.50 m, black and white in 0.1 m segments.
        let bar = scaleBar
        for k in 0..<5 {
            let x0 = bar.a.x + CGFloat(k) * 40
            context.setFillColor((k % 2 == 0 ? UIColor.black : UIColor.white).cgColor)
            context.fill(CGRect(x: x0, y: bar.a.y - 4, width: 40, height: 8))
        }
        // Ball.
        let p = ballPosition(at: time)
        context.setFillColor(UIColor(red: 0.9, green: 0.1, blue: 0.15, alpha: 1).cgColor)
        context.fillEllipse(in: CGRect(x: p.x - 9, y: p.y - 9, width: 18, height: 18))
    }
}

/// Records slow-motion video at the camera's highest frame rate (240 fps on iPhone 15).
nonisolated final class HighSpeedRecorder: NSObject, AVCaptureFileOutputRecordingDelegate, @unchecked Sendable {
    let session = AVCaptureSession()
    private let output = AVCaptureMovieFileOutput()
    private let queue = DispatchQueue(label: "camera.highspeed")
    private(set) var frameRate = 0.0
    private var continuation: CheckedContinuation<URL?, Never>?

    func configure() async -> Bool {
        await withCheckedContinuation { c in
            queue.async { c.resume(returning: self.configureNow()) }
        }
    }

    private func configureNow() -> Bool {
        guard let device = AVCaptureDevice.default(.builtInWideAngleCamera, for: .video, position: .back),
              let input = try? AVCaptureDeviceInput(device: device) else { return false }
        session.beginConfiguration()
        defer { session.commitConfiguration() }
        session.sessionPreset = .inputPriority
        guard session.canAddInput(input), session.canAddOutput(output) else { return false }
        session.addInput(input)
        session.addOutput(output)
        // Highest frame rate, then the largest size up to 1080p.
        let candidates = device.formats.filter {
            let d = CMVideoFormatDescriptionGetDimensions($0.formatDescription)
            return d.width <= 1920 && d.height <= 1080
        }
        let best = candidates.max { a, b in
            let ra = a.videoSupportedFrameRateRanges.map(\.maxFrameRate).max() ?? 0
            let rb = b.videoSupportedFrameRateRanges.map(\.maxFrameRate).max() ?? 0
            if ra != rb { return ra < rb }
            let da = CMVideoFormatDescriptionGetDimensions(a.formatDescription), db = CMVideoFormatDescriptionGetDimensions(b.formatDescription)
            return da.width * da.height < db.width * db.height
        }
        guard let format = best, (try? device.lockForConfiguration()) != nil else { return false }
        let rate = format.videoSupportedFrameRateRanges.map(\.maxFrameRate).max() ?? 30
        device.activeFormat = format
        let duration = CMTime(value: 1, timescale: CMTimeScale(rate))
        device.activeVideoMinFrameDuration = duration
        device.activeVideoMaxFrameDuration = duration
        device.unlockForConfiguration()
        frameRate = rate
        if let connection = output.connection(with: .video), connection.isVideoRotationAngleSupported(90) {
            connection.videoRotationAngle = 90
        }
        return true
    }

    func start() { queue.async { self.session.startRunning() } }
    func stop() { queue.async { self.session.stopRunning() } }

    func startRecording() {
        let url = FileManager.default.temporaryDirectory.appending(path: "slowmo-\(UUID().uuidString).mov")
        queue.async { self.output.startRecording(to: url, recordingDelegate: self) }
    }

    /// Stops recording and returns the file.
    func stopRecording() async -> URL? {
        await withCheckedContinuation { c in
            queue.async {
                self.continuation = c
                self.output.stopRecording()
            }
        }
    }

    func fileOutput(_ output: AVCaptureFileOutput, didFinishRecordingTo outputFileURL: URL, from connections: [AVCaptureConnection], error: Error?) {
        let ok = error == nil || ((error as NSError?)?.userInfo[AVErrorRecordingSuccessfullyFinishedKey] as? Bool ?? false)
        queue.async {
            self.continuation?.resume(returning: ok ? outputFileURL : nil)
            self.continuation = nil
        }
    }
}
