import ARKit
import Combine
import RealityKit
import SwiftUI
import ToolboxKit

enum ARMeasureMode: String, CaseIterable, Identifiable {
    case distance, height, area, angle
    var id: String { rawValue }

    var title: LocalizedStringResource {
        switch self {
        case .distance: "Distance"
        case .height: "Height"
        case .area: "Area"
        case .angle: "Angle"
        }
    }

    var hint: LocalizedStringResource {
        switch self {
        case .distance: "Add points along a path; each segment and the total are measured."
        case .height: "Put the first point on the floor, then aim at the top and tap Add."
        case .area: "Add the corners of a flat shape in order around its edge."
        case .angle: "Add three points: the middle one is the corner of the angle."
        }
    }

    var maxPoints: Int {
        switch self {
        case .distance, .area: 30
        case .height: 2
        case .angle: 3
        }
    }
}

@MainActor
@Observable
final class ARRulerModel {
    var mode = ARMeasureMode.distance { didSet { clear() } }
    private(set) var points: [SIMD3<Float>] = []
    /// Where the centre of the screen meets a surface (or, in height mode, the vertical above the first point).
    private(set) var aim: SIMD3<Float>?
    /// Screen positions of the points, for labels.
    private(set) var screenPoints: [CGPoint] = []
    private(set) var aimScreenPoint: CGPoint?
    private(set) var tracking: LocalizedStringResource? = "Move the iPhone slowly to find surfaces."
    let isDemo = AppEnvironment.isSimulated || !ARWorldTrackingConfiguration.isSupported

    func update(aim: SIMD3<Float>?, screenPoints: [CGPoint], aimScreenPoint: CGPoint?, tracking: LocalizedStringResource?) {
        self.aim = aim
        self.screenPoints = screenPoints
        self.aimScreenPoint = aimScreenPoint
        self.tracking = tracking
    }

    var canAdd: Bool { aim != nil && points.count < mode.maxPoints }

    func add() {
        guard let aim, canAdd else { return }
        points.append(aim)
    }

    func undo() { if !points.isEmpty { points.removeLast() } }
    func clear() { points = [] }

    /// Points plus the live aim point, as the measurement would be if Add were tapped now.
    var previewPoints: [SIMD3<Float>] {
        guard let aim, points.count < mode.maxPoints else { return points }
        return points + [aim]
    }

    var segments: [Float] { MeasureGeometry.segmentLengths(previewPoints) }

    var primary: (value: String, unit: String)? {
        let p = previewPoints
        switch mode {
        case .distance:
            guard p.count >= 2 else { return nil }
            return Self.length(MeasureGeometry.pathLength(p))
        case .height:
            guard p.count == 2 else { return nil }
            return Self.length(abs(p[1].y - p[0].y))
        case .area:
            guard p.count >= 3 else { return nil }
            let a = MeasureGeometry.polygonArea(p)
            return a < 1 ? ((a * 10_000).rounded().formatted(), "cm²") : (Double(a).fixed(2), "m²")
        case .angle:
            guard p.count == 3 else { return nil }
            return (Double(MeasureGeometry.angle(at: p[1], p[0], p[2])).degrees.fixed(1), "°")
        }
    }

    static func length(_ metres: Float) -> (String, String) {
        metres < 1 ? (Double(metres * 100).fixed(1), "cm") : (Double(metres).fixed(3), "m")
    }

    /// Demo measurement of a 1.20 × 0.80 m table top, drawn on a placeholder picture.
    /// Corners of the demo table top as fractions of the view, clear of the controls at the bottom.
    static let demoTable = [CGPoint(x: 0.14, y: 0.52), CGPoint(x: 0.86, y: 0.5), CGPoint(x: 0.72, y: 0.24), CGPoint(x: 0.28, y: 0.25)]

    func loadDemo(in size: CGSize) {
        let corners: [SIMD3<Float>] = [[0, 0.75, 0], [1.2, 0.75, 0], [1.2, 0.75, -0.8], [0, 0.75, -0.8]]
        let screen = ARRulerModel.demoTable
            .map { CGPoint(x: $0.x * size.width, y: $0.y * size.height) }
        let count = mode == .angle ? 3 : mode == .height ? 2 : mode == .distance ? 3 : 4
        if mode == .height {
            points = [[0, 0, 0]]
            update(aim: [0, 0.75, 0], screenPoints: [CGPoint(x: size.width * 0.14, y: size.height * 0.64)],
                   aimScreenPoint: screen[0], tracking: nil)
        } else {
            points = Array(corners.prefix(count))
            update(aim: nil, screenPoints: Array(screen.prefix(count)), aimScreenPoint: nil, tracking: nil)
        }
    }
}

struct ARRulerTool: View {
    @State private var model = ARRulerModel()

    var body: some View {
        ToolContainer(tool: .arRuler, scrolls: false) {
            ZStack {
                GeometryReader { geo in
                    ZStack {
                        if model.isDemo {
                            demoBackground
                                .onAppear { model.loadDemo(in: geo.size) }
                                .onChange(of: model.mode) { model.loadDemo(in: geo.size) }
                        } else {
                            ARMeasureView(model: model)
                        }
                        MeasurementOverlay(model: model)
                        Crosshair(active: model.aim != nil)
                    }
                }
                VStack {
                    if let tracking = model.tracking {
                        Text(tracking)
                            .font(.footnote.bold())
                            .padding(8)
                            .background(.ultraThinMaterial, in: Capsule())
                            .padding(.top, 8)
                    }
                    if model.isDemo {
                        Text("AR needs a real iPhone. Showing a demo measurement.")
                            .font(.caption.bold())
                            .padding(6)
                            .background(.purple.opacity(0.8), in: Capsule())
                            .foregroundStyle(.white)
                    }
                    Spacer()
                    controls
                }
            }
        }
    }

    private var controls: some View {
        VStack(spacing: 10) {
            if let p = model.primary {
                HStack(alignment: .firstTextBaseline, spacing: 4) {
                    Text(verbatim: p.value).font(.system(size: 44, weight: .semibold, design: .rounded)).monospacedDigit()
                    Text(verbatim: p.unit).font(.title3).foregroundStyle(.secondary)
                }
                if model.mode == .area, model.previewPoints.count >= 3 {
                    let perimeter = ARRulerModel.length(MeasureGeometry.perimeter(model.previewPoints))
                    Text("Perimeter \(perimeter.0) \(perimeter.1)").font(.footnote).foregroundStyle(.secondary)
                }
            } else {
                Text(model.mode.hint).font(.footnote).multilineTextAlignment(.center).foregroundStyle(.secondary)
            }
            Picker("Mode", selection: $model.mode) {
                ForEach(ARMeasureMode.allCases) { Text($0.title).tag($0) }
            }
            .pickerStyle(.segmented)
            HStack {
                Button("Undo", systemImage: "arrow.uturn.backward") { model.undo() }
                    .disabled(model.points.isEmpty)
                Spacer()
                Button {
                    model.add()
                } label: {
                    Image(systemName: "plus").font(.title.bold()).frame(width: 64, height: 64)
                }
                .buttonStyle(.borderedProminent)
                .buttonBorderShape(.circle)
                .disabled(!model.canAdd || model.isDemo)
                .sensoryFeedback(.impact, trigger: model.points.count)
                Spacer()
                Button("Clear", systemImage: "trash") { model.clear() }
                    .disabled(model.points.isEmpty)
            }
            .buttonStyle(.bordered)
        }
        .padding()
        .background(.regularMaterial, in: RoundedRectangle(cornerRadius: 20))
        .padding()
    }

    private var demoBackground: some View {
        ZStack {
            LinearGradient(colors: [Color(white: 0.85), Color(white: 0.6)], startPoint: .top, endPoint: .bottom)
            GeometryReader { geo in
                Path { p in
                    let w = geo.size.width, h = geo.size.height
                    p.addLines(ARRulerModel.demoTable.map { CGPoint(x: $0.x * w, y: $0.y * h) })
                    p.closeSubpath()
                }
                .fill(Color.brown.opacity(0.55))
            }
        }
    }
}

/// Lines and length labels drawn over the camera picture.
struct MeasurementOverlay: View {
    let model: ARRulerModel

    var body: some View {
        let pts = model.screenPoints + (model.aimScreenPoint.map { [$0] } ?? [])
        let closed = model.mode == .area && pts.count >= 3
        ZStack {
            Path { p in
                guard let first = pts.first else { return }
                p.move(to: first)
                for q in pts.dropFirst() { p.addLine(to: q) }
                if closed { p.closeSubpath() }
            }
            .stroke(Color.yellow, style: StrokeStyle(lineWidth: 3, lineCap: .round, dash: model.aimScreenPoint == nil ? [] : [1]))
            if closed {
                Path { p in
                    p.move(to: pts[0])
                    for q in pts.dropFirst() { p.addLine(to: q) }
                    p.closeSubpath()
                }
                .fill(Color.yellow.opacity(0.2))
            }
            ForEach(Array(model.screenPoints.enumerated()), id: \.offset) { _, p in
                Circle().fill(.white).frame(width: 12, height: 12).overlay(Circle().stroke(.yellow, lineWidth: 2)).position(p)
            }
            if model.mode != .angle, model.mode != .height {
                let lengths = model.segments
                ForEach(Array(zip(pts, pts.dropFirst()).enumerated()), id: \.offset) { i, pair in
                    if i < lengths.count {
                        let l = ARRulerModel.length(lengths[i])
                        Text(verbatim: "\(l.0) \(l.1)")
                            .font(.caption.bold().monospacedDigit())
                            .padding(.horizontal, 6).padding(.vertical, 3)
                            .background(.black.opacity(0.6), in: Capsule())
                            .foregroundStyle(.white)
                            .position(x: (pair.0.x + pair.1.x) / 2, y: (pair.0.y + pair.1.y) / 2 - 14)
                    }
                }
            }
        }
        .allowsHitTesting(false)
    }
}

struct Crosshair: View {
    let active: Bool
    var body: some View {
        ZStack {
            Circle().stroke(active ? Color.yellow : Color.white.opacity(0.7), lineWidth: 2).frame(width: 28, height: 28)
            Circle().fill(active ? Color.yellow : Color.white.opacity(0.7)).frame(width: 4, height: 4)
        }
        .shadow(radius: 2)
        .allowsHitTesting(false)
    }
}

/// RealityKit view: tracks the world, raycasts from the screen centre, draws markers.
struct ARMeasureView: UIViewRepresentable {
    let model: ARRulerModel

    func makeCoordinator() -> Coordinator { Coordinator(model: model) }

    func makeUIView(context: Context) -> ARView {
        let view = ARView(frame: .zero, cameraMode: .ar, automaticallyConfigureSession: false)
        let configuration = ARWorldTrackingConfiguration()
        configuration.planeDetection = [.horizontal, .vertical]
        if ARWorldTrackingConfiguration.supportsSceneReconstruction(.mesh) {
            configuration.sceneReconstruction = .mesh // LiDAR models only
        }
        view.session.run(configuration)
        context.coordinator.attach(to: view)
        return view
    }

    func updateUIView(_ view: ARView, context: Context) {}

    static func dismantleUIView(_ view: ARView, coordinator: Coordinator) {
        coordinator.subscription?.cancel()
        view.session.pause()
    }

    @MainActor
    final class Coordinator {
        let model: ARRulerModel
        var subscription: (any Cancellable)?
        private weak var view: ARView?
        private let anchor = AnchorEntity(world: .zero)
        private var markerCount = -1
        private var lastUpdate: TimeInterval = 0

        init(model: ARRulerModel) { self.model = model }

        func attach(to view: ARView) {
            self.view = view
            view.scene.addAnchor(anchor)
            subscription = view.scene.subscribe(to: SceneEvents.Update.self) { [weak self] _ in
                self?.tick()
            }
        }

        private func tick() {
            guard let view else { return }
            let now = CACurrentMediaTime()
            guard now - lastUpdate > 1.0 / 30 else { return }
            lastUpdate = now
            let centre = CGPoint(x: view.bounds.midX, y: view.bounds.midY)
            var aim: SIMD3<Float>?
            if model.mode == .height, let base = model.points.first {
                // Closest point on the vertical through the floor point to the camera's line of sight.
                let m = view.cameraTransform.matrix
                let origin = SIMD3(m.columns.3.x, m.columns.3.y, m.columns.3.z)
                let forward = -SIMD3(m.columns.2.x, m.columns.2.y, m.columns.2.z)
                aim = MeasureGeometry.closestPointOnLine(lineOrigin: base, lineDirection: [0, 1, 0], rayOrigin: origin, rayDirection: forward)
            } else if let hit = view.raycast(from: centre, allowing: .estimatedPlane, alignment: .any).first {
                let c = hit.worldTransform.columns.3
                aim = SIMD3(c.x, c.y, c.z)
            }
            let tracking: LocalizedStringResource?
            switch view.session.currentFrame?.camera.trackingState {
            case .normal: tracking = aim == nil ? "Aim at a surface." : nil
            case .limited(.insufficientFeatures): tracking = "Not enough detail: aim at a textured, well-lit surface."
            case .limited(.excessiveMotion): tracking = "Move the iPhone more slowly."
            case .limited: tracking = "Move the iPhone slowly to find surfaces."
            case .notAvailable, .none: tracking = "Tracking isn't available."
            }
            let screen = model.points.compactMap { view.project($0) }
            let aimScreen = model.points.count < model.mode.maxPoints ? aim.flatMap { view.project($0) } : nil
            model.update(aim: aim, screenPoints: screen, aimScreenPoint: aimScreen, tracking: tracking)
            if markerCount != model.points.count { rebuildMarkers() }
        }

        /// Small spheres at the placed points.
        private func rebuildMarkers() {
            markerCount = model.points.count
            for child in anchor.children { child.removeFromParent() }
            let material = UnlitMaterial(color: .white)
            for p in model.points {
                let sphere = ModelEntity(mesh: .generateSphere(radius: 0.005), materials: [material])
                sphere.position = p
                anchor.addChild(sphere)
            }
        }
    }
}
