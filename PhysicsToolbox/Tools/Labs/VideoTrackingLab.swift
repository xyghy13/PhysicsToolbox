import AVFoundation
import Charts
import PhotosUI
import SwiftUI
import ToolboxKit

/// A movie file picked from Photos or Files.
struct PickedMovie: Transferable {
    let url: URL

    static var transferRepresentation: some TransferRepresentation {
        FileRepresentation(contentType: .movie) { movie in
            SentTransferredFile(movie.url)
        } importing: { received in
            let copy = FileManager.default.temporaryDirectory.appending(path: "import-\(UUID().uuidString).\(received.file.pathExtension)")
            try FileManager.default.copyItem(at: received.file, to: copy)
            return PickedMovie(url: copy)
        }
    }
}

@MainActor
@Observable
final class VideoTrackingModel {
    nonisolated static let analysisSize = 480

    enum Phase: Equatable { case choosing, loading, ready, tracking(Double), done, failed(String) }

    private(set) var phase = Phase.choosing
    private(set) var url: URL?
    private(set) var info: VideoInfo?
    private(set) var firstFrame: VideoFrame?
    var target: (red: UInt8, green: UInt8, blue: UInt8)?
    var tolerance = 70.0
    /// Scale handles in frame pixels.
    var handleA = CGPoint(x: 80, y: 600)
    var handleB = CGPoint(x: 280, y: 600)
    var scaleLength = 0.5
    /// How many times slower than real time the file plays (1 for a real-time 240 fps file).
    var slowdown = 1.0
    private(set) var track: [TrackPoint] = []
    private(set) var pixelTrack: [CGPoint] = []
    private(set) var fit: Kinematics.AccelerationFit?
    private(set) var exportURL: URL?
    @ObservationIgnored private var trackingTask: Task<Void, Never>?

    func load(_ url: URL, isSample: Bool = false) async {
        phase = .loading
        self.url = url
        track = []
        pixelTrack = []
        fit = nil
        exportURL = nil
        do {
            info = try await VideoFrameReader.info(url: url)
            guard let first = try await VideoFrameReader.firstFrame(url: url, maxDimension: Self.analysisSize) else {
                throw CocoaError(.fileReadCorruptFile)
            }
            firstFrame = first
            if isSample {
                // The sample clip's scale bar and ball colour.
                let s = Double(first.width) / Double(SyntheticVideo.width)
                handleA = CGPoint(x: SyntheticVideo.scaleBar.a.x * s, y: SyntheticVideo.scaleBar.a.y * s)
                handleB = CGPoint(x: SyntheticVideo.scaleBar.b.x * s, y: SyntheticVideo.scaleBar.b.y * s)
                scaleLength = 0.5
                let ball = SyntheticVideo.ballPosition(at: 0)
                target = first.color(atX: Int(ball.x * s), y: Int(ball.y * s))
            } else {
                handleA = CGPoint(x: Double(first.width) * 0.25, y: Double(first.height) * 0.9)
                handleB = CGPoint(x: Double(first.width) * 0.75, y: Double(first.height) * 0.9)
                target = nil
            }
            phase = .ready
        } catch {
            phase = .failed(error.localizedDescription)
        }
    }

    func loadSample() async {
        phase = .loading
        do {
            let url = try await SyntheticVideo.make()
            await load(url, isSample: true)
        } catch {
            phase = .failed(error.localizedDescription)
        }
    }

    func pickTarget(at point: CGPoint) {
        guard let frame = firstFrame else { return }
        target = frame.color(atX: Int(point.x), y: Int(point.y))
    }

    var metresPerPixel: Double? {
        Kinematics.metresPerPixel(from: (handleA.x, handleA.y), to: (handleB.x, handleB.y), length: scaleLength)
    }

    func startTracking() {
        guard let url, let target, let mpp = metresPerPixel, let frame = firstFrame else { return }
        let duration = info?.duration ?? 1
        let tolerance = tolerance
        let slowdown = max(slowdown, 1)
        let originY = Double(frame.height)
        phase = .tracking(0)
        trackingTask = Task {
            do {
                let result = try await Self.track(url: url, target: target, tolerance: tolerance, metresPerPixel: mpp,
                                                  originY: originY, slowdown: slowdown, duration: duration) { progress in
                    Task { @MainActor in
                        if case .tracking = self.phase { self.phase = .tracking(progress) }
                    }
                }
                guard !Task.isCancelled else { return }
                finish(points: result.points, pixels: result.pixels)
            } catch {
                phase = .failed(error.localizedDescription)
            }
        }
    }

    /// Tracks the object through every frame, off the main thread.
    nonisolated static func track(url: URL, target: (red: UInt8, green: UInt8, blue: UInt8), tolerance: Double, metresPerPixel mpp: Double,
                                  originY: Double, slowdown: Double, duration: Double,
                                  progress: @escaping @Sendable (Double) -> Void) async throws -> (points: [TrackPoint], pixels: [CGPoint]) {
        var tracker = ColorBlobTracker(target: target, tolerance: tolerance, searchRadius: 40, minimumPixels: 4)
        var points: [TrackPoint] = []
        var pixels: [CGPoint] = []
        var lastProgress = 0.0
        try await VideoFrameReader.read(url: url, maxDimension: analysisSize) { frame in
            let found = frame.pixels.withUnsafeBytes {
                tracker.locate(in: $0, width: frame.width, height: frame.height, bytesPerRow: frame.bytesPerRow, order: .bgra)
            }
            if let blob = found {
                let m = Kinematics.metres(pixelX: blob.x, pixelY: blob.y, origin: (0, originY), metresPerPixel: mpp)
                points.append(TrackPoint(time: frame.time / slowdown, x: m.x, y: m.y))
                pixels.append(CGPoint(x: blob.x, y: blob.y))
            }
            let fraction = frame.time / max(duration, 0.001)
            if fraction - lastProgress > 0.05 {
                lastProgress = fraction
                progress(min(fraction, 1))
            }
            return !Task.isCancelled
        }
        return (points, pixels)
    }

    func cancelTracking() {
        trackingTask?.cancel()
        phase = .ready
    }

    private func finish(points: [TrackPoint], pixels: [CGPoint]) {
        // Times from the first detection.
        let t0 = points.first?.time ?? 0
        track = points.map { TrackPoint(time: $0.time - t0, x: $0.x, y: $0.y) }
        pixelTrack = pixels
        fit = Kinematics.fitConstantAcceleration(track)
        if AppEnvironment.autoDemo, let fit {
            print("VideoTracking: \((info?.frameRate ?? 0).fixed(1)) fps, \(track.count) points, ax \(fit.ax.fixed(3)), ay \(fit.ay.fixed(3)), vx0 \(fit.vx0.fixed(3)), vy0 \(fit.vy0.fixed(3)), r2 \(fit.r2y.fixed(5))")
        }
        var series = SampleSeries(columns: ["x (m)", "y (m)", "vx (m/s)", "vy (m/s)"])
        for (p, v) in zip(track, Kinematics.velocities(track)) {
            series.append(time: p.time, values: [p.x, p.y, v.vx, v.vy])
        }
        let file = FileManager.default.temporaryDirectory.appending(path: "video-track.csv")
        exportURL = (try? series.csv().write(to: file, atomically: true, encoding: .utf8)) != nil ? file : nil
        phase = .done
    }

    func reset() {
        trackingTask?.cancel()
        phase = .choosing
        url = nil
        firstFrame = nil
        track = []
        pixelTrack = []
        fit = nil
    }
}

struct VideoTrackingLab: View {
    private static let resultsID = "results"
    @State private var model = VideoTrackingModel()
    @State private var pickerItem: PhotosPickerItem?
    @State private var showRecorder = false

    var body: some View {
        ToolContainer(tool: .videoTracking) {
            ScrollViewReader { proxy in
                VStack(spacing: 16) {
                    switch model.phase {
                    case .choosing:
                        sourceChoice
                    case .loading:
                        Card { ProgressView("Opening the video…").frame(maxWidth: .infinity) }
                    case .failed(let message):
                        Card {
                            Label(message, systemImage: "exclamationmark.triangle").foregroundStyle(.orange)
                            Button("Choose another video") { model.reset() }
                        }
                    case .ready, .tracking, .done:
                        analysis
                    }
                }
                .onChange(of: model.phase) {
                    guard model.phase == .done else { return }
                    withAnimation { proxy.scrollTo(Self.resultsID, anchor: .top) }
                }
            }
        }
        .onChange(of: pickerItem) {
            guard let item = pickerItem else { return }
            Task {
                if let movie = try? await item.loadTransferable(type: PickedMovie.self) {
                    await model.load(movie.url)
                }
                pickerItem = nil
            }
        }
        .fullScreenCover(isPresented: $showRecorder) {
            SlowMotionRecorderView { url in
                showRecorder = false
                if let url { Task { await model.load(url) } }
            }
        }
        .task { await runAutoDemo() }
    }

    private var sourceChoice: some View {
        VStack(spacing: 12) {
            Card {
                Text("Film a moving object side-on from a tripod, with something of known length in the picture (a metre stick works well). A brightly coloured ball against a plain background tracks best.")
                    .font(.subheadline)
            }
            Button {
                showRecorder = true
            } label: {
                Label("Record slow motion", systemImage: "video.circle.fill").frame(maxWidth: .infinity)
            }
            .buttonStyle(.borderedProminent)
            .controlSize(.large)
            .disabled(AppEnvironment.isSimulator)
            PhotosPicker(selection: $pickerItem, matching: .videos) {
                Label("Choose a video", systemImage: "photo.on.rectangle").frame(maxWidth: .infinity)
            }
            .buttonStyle(.bordered)
            .controlSize(.large)
            Button {
                Task { await model.loadSample() }
            } label: {
                Label("Try the sample clip", systemImage: "sparkles").frame(maxWidth: .infinity)
            }
            .buttonStyle(.bordered)
            .controlSize(.large)
        }
    }

    @ViewBuilder
    private var analysis: some View {
        if let frame = model.firstFrame, let image = frame.image {
            Card {
                FrameEditor(image: image, frameSize: CGSize(width: frame.width, height: frame.height), model: model)
                    .frame(maxHeight: 420)
                Text(model.target == nil ? "Tap the moving object to pick its colour." : "Drag the blue handles to the ends of the scale object.")
                    .font(.footnote)
                    .foregroundStyle(.secondary)
            }
            Card(title: "Setup") {
                HStack {
                    Text("Object colour")
                    Spacer()
                    if let t = model.target {
                        RoundedRectangle(cornerRadius: 6)
                            .fill(Color(red: Double(t.red) / 255, green: Double(t.green) / 255, blue: Double(t.blue) / 255))
                            .frame(width: 44, height: 28)
                    } else {
                        Text("Not set").foregroundStyle(.secondary)
                    }
                }
                LabeledContent("Colour tolerance") {
                    Slider(value: $model.tolerance, in: 20...150).frame(width: 160)
                }
                LabeledContent("Scale length") {
                    HStack(spacing: 4) {
                        TextField("m", value: $model.scaleLength, format: .number.precision(.fractionLength(0...3)))
                            .keyboardType(.decimalPad)
                            .multilineTextAlignment(.trailing)
                            .frame(width: 70)
                        Text(verbatim: "m").foregroundStyle(.secondary)
                    }
                }
                if let info = model.info {
                    LabeledContent("Video") {
                        Text(verbatim: "\(info.frameRate.fixed(0)) fps · \(info.duration.fixed(2)) s")
                    }
                }
                Stepper(value: $model.slowdown, in: 1...16, step: 1) {
                    LabeledContent("Played slowed down") { Text(verbatim: "×\(model.slowdown.fixed(0))") }
                }
                Text("Leave at ×1 for videos recorded here. Use it for a file that plays back slowed down (for example ×8 for 240 fps saved as 30 fps).")
                    .font(.caption).foregroundStyle(.secondary)
            }
            switch model.phase {
            case .tracking(let progress):
                Card {
                    ProgressView(value: progress) { Text("Tracking…") }
                    Button("Cancel", role: .cancel) { model.cancelTracking() }
                }
            default:
                Button {
                    model.startTracking()
                } label: {
                    Label("Track", systemImage: "scope").frame(maxWidth: .infinity)
                }
                .buttonStyle(.borderedProminent)
                .controlSize(.large)
                .disabled(model.target == nil || model.metresPerPixel == nil)
            }
            if model.phase == .done {
                results.id(Self.resultsID)
            }
            Button("Choose another video") { model.reset() }
                .buttonStyle(.bordered)
        }
    }

    private func runAutoDemo() async {
        guard AppEnvironment.autoDemo, model.phase == .choosing else { return }
        await model.loadSample()
        model.startTracking()
    }

    @ViewBuilder
    private var results: some View {
        if model.track.count < 5 {
            UnavailableNotice(message: "The object wasn't found in enough frames. Pick its colour again or raise the tolerance.")
        } else {
            Card(title: "Results") {
                if let fit = model.fit {
                    StatGrid(columns: 2) {
                        StatReadout(title: "Vertical acceleration", value: fit.ay.signed(2), unit: "m/s²", tint: .green)
                        StatReadout(title: "Horizontal acceleration", value: fit.ax.signed(2), unit: "m/s²")
                        StatReadout(title: "Initial vertical speed", value: fit.vy0.signed(2), unit: "m/s")
                        StatReadout(title: "Horizontal speed", value: fit.vx0.signed(2), unit: "m/s")
                    }
                    Text("Points tracked: \(model.track.count). Fit quality R² = \(fit.r2y.fixed(4)).")
                        .font(.caption).foregroundStyle(.secondary)
                }
                if let url = model.exportURL {
                    ShareLink(item: url) { Label("CSV", systemImage: "square.and.arrow.up") }
                        .buttonStyle(.bordered)
                }
            }
            Card(title: "Height y(t)") {
                LiveChart(series: [ChartSeries(name: "y", color: .green, points: model.track.map { ChartPoint(x: $0.time, y: $0.y) })], yLabel: "m", height: 160)
            }
            Card(title: "Vertical velocity vy(t)") {
                LiveChart(series: [ChartSeries(name: "vy", color: .orange, points: Kinematics.velocities(model.track).map { ChartPoint(x: $0.time, y: $0.vy) })],
                          yLabel: "m/s", height: 160)
            }
            Card(title: "Horizontal position x(t)") {
                LiveChart(series: [ChartSeries(name: "x", color: .blue, points: model.track.map { ChartPoint(x: $0.time, y: $0.x) })], yLabel: "m", height: 140)
            }
        }
    }
}

/// The first frame with the tracked path, a tap to pick the colour and two scale handles.
struct FrameEditor: View {
    let image: CGImage
    let frameSize: CGSize
    @Bindable var model: VideoTrackingModel

    var body: some View {
        GeometryReader { geo in
            let scale = min(geo.size.width / frameSize.width, geo.size.height / frameSize.height)
            let shown = CGSize(width: frameSize.width * scale, height: frameSize.height * scale)
            let origin = CGPoint(x: (geo.size.width - shown.width) / 2, y: (geo.size.height - shown.height) / 2)
            let toView = { (p: CGPoint) in CGPoint(x: origin.x + p.x * scale, y: origin.y + p.y * scale) }
            let toFrame = { (p: CGPoint) in CGPoint(x: (p.x - origin.x) / scale, y: (p.y - origin.y) / scale) }
            ZStack(alignment: .topLeading) {
                Image(decorative: image, scale: 1)
                    .resizable()
                    .frame(width: shown.width, height: shown.height)
                    .position(x: geo.size.width / 2, y: geo.size.height / 2)
                    .onTapGesture { location in model.pickTarget(at: toFrame(location)) }
                Path { p in
                    for (i, q) in model.pixelTrack.enumerated() where i % 3 == 0 {
                        let v = toView(q)
                        p.addEllipse(in: CGRect(x: v.x - 2, y: v.y - 2, width: 4, height: 4))
                    }
                }
                .fill(Color.yellow)
                .allowsHitTesting(false)
                Path { p in
                    p.move(to: toView(model.handleA))
                    p.addLine(to: toView(model.handleB))
                }
                .stroke(Color.blue, style: StrokeStyle(lineWidth: 2, dash: [6, 4]))
                .allowsHitTesting(false)
                handle(at: toView(model.handleA)) { model.handleA = clamp(toFrame($0)) }
                handle(at: toView(model.handleB)) { model.handleB = clamp(toFrame($0)) }
            }
        }
        .aspectRatio(frameSize.width / frameSize.height, contentMode: .fit)
    }

    private func clamp(_ p: CGPoint) -> CGPoint {
        CGPoint(x: min(max(p.x, 0), frameSize.width), y: min(max(p.y, 0), frameSize.height))
    }

    private func handle(at point: CGPoint, moved: @escaping (CGPoint) -> Void) -> some View {
        Circle()
            .fill(Color.blue.opacity(0.3))
            .overlay(Circle().stroke(Color.blue, lineWidth: 2))
            .overlay(Circle().fill(Color.blue).frame(width: 4, height: 4))
            .frame(width: 30, height: 30)
            .position(point)
            .gesture(DragGesture().onChanged { moved($0.location) })
    }
}

/// Full-screen camera for recording at 240 fps.
struct SlowMotionRecorderView: View {
    let done: (URL?) -> Void
    @State private var recorder = HighSpeedRecorder()
    @State private var ready = false
    @State private var recording = false
    @State private var failed = false

    var body: some View {
        ZStack {
            Color.black.ignoresSafeArea()
            if ready {
                CameraPreview(session: recorder.session).ignoresSafeArea()
            }
            VStack {
                HStack {
                    Button("Cancel") {
                        recorder.stop()
                        done(nil)
                    }
                    .buttonStyle(.bordered)
                    .tint(.white)
                    Spacer()
                    if ready {
                        Text(verbatim: "\(recorder.frameRate.fixed(0)) fps")
                            .font(.caption.bold())
                            .padding(6)
                            .background(.black.opacity(0.5), in: Capsule())
                            .foregroundStyle(.white)
                    }
                }
                .padding()
                Spacer()
                if failed {
                    Text("The camera couldn't be started.").foregroundStyle(.white)
                }
                Button {
                    if recording {
                        recording = false
                        Task {
                            let url = await recorder.stopRecording()
                            recorder.stop()
                            done(url)
                        }
                    } else {
                        recording = true
                        recorder.startRecording()
                    }
                } label: {
                    ZStack {
                        Circle().stroke(.white, lineWidth: 4).frame(width: 76, height: 76)
                        RoundedRectangle(cornerRadius: recording ? 6 : 32)
                            .fill(.red)
                            .frame(width: recording ? 30 : 62, height: recording ? 30 : 62)
                    }
                }
                .disabled(!ready)
                .padding(.bottom, 30)
            }
        }
        .task {
            guard await AVCaptureDevice.requestAccess(for: .video), await recorder.configure() else {
                failed = true
                return
            }
            recorder.start()
            ready = true
        }
    }
}
