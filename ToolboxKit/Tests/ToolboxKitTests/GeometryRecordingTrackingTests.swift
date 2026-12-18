import Foundation
import Testing
@testable import ToolboxKit

@Suite("Geometry")
struct GeometryTests {
    @Test func lengthsAreaAngle() {
        let square: [SIMD3<Float>] = [[0, 0, 0], [1, 0, 0], [1, 0, 1], [0, 0, 1]]
        #expect(abs(MeasureGeometry.polygonArea(square) - 1) < 1e-6)
        #expect(abs(MeasureGeometry.perimeter(square) - 4) < 1e-6)
        let path: [SIMD3<Float>] = [[0, 0, 0], [3, 0, 0], [3, 4, 0]]
        #expect(MeasureGeometry.segmentLengths(path) == [3, 4])
        #expect(abs(MeasureGeometry.angle(at: [3, 0, 0], [0, 0, 0], [3, 4, 0]) - .pi / 2) < 1e-6)
        // A tilted triangle keeps its area.
        let triangle: [SIMD3<Float>] = [[0, 0, 0], [2, 0, 0], [0, 1.2, 1.6]]
        #expect(abs(MeasureGeometry.polygonArea(triangle) - 2) < 1e-5)
    }

    @Test func heightFromAimingRay() throws {
        // Floor point at the origin; camera 1.5 m up and 2 m away, aiming at 1.8 m on the vertical.
        let camera = SIMD3<Float>(0, 1.5, 2)
        let target = SIMD3<Float>(0, 1.8, 0)
        let top = try #require(MeasureGeometry.closestPointOnLine(lineOrigin: .zero, lineDirection: [0, 1, 0],
                                                                  rayOrigin: camera, rayDirection: target - camera))
        #expect(abs(top.y - 1.8) < 1e-5)
        // Ray offset sideways by 5 cm still gives the height of closest approach.
        let off = try #require(MeasureGeometry.closestPointOnLine(lineOrigin: .zero, lineDirection: [0, 1, 0],
                                                                  rayOrigin: camera, rayDirection: SIMD3(0.05, 1.8, 0) - camera))
        #expect(abs(off.y - 1.8) < 0.01)
    }
}

@Suite("Recording")
struct RecordingTests {
    @Test func csvRoundTrip() throws {
        var series = SampleSeries(columns: ["x (g)", "y (g)", "label, with comma"])
        series.append(time: 0, values: [0.1, -0.25, 3])
        series.append(time: 0.01, values: [1e-7, 12345.678, -0.5])
        let csv = series.csv()
        #expect(csv.hasPrefix("time (s),x (g),y (g),\"label, with comma\"\n0,0.1,-0.25,3\n"))
        let parsed = try SampleSeries(csv: csv)
        #expect(parsed == series)
    }

    @Test func badRowIsReported() {
        #expect(throws: SampleSeries.ParseError.badRow(line: 3)) {
            try SampleSeries(csv: "time (s),a\n0,1\n0.1,oops\n")
        }
    }
}

@Suite("Video tracking")
struct TrackingTests {
    /// Draws a red disc on a grey background into an RGBA frame.
    func frame(width: Int, height: Int, centre: (x: Double, y: Double), radius: Double) -> [UInt8] {
        var pixels = [UInt8](repeating: 0, count: width * height * 4)
        for y in 0..<height {
            for x in 0..<width {
                let p = (y * width + x) * 4
                let dx = Double(x) + 0.5 - centre.x, dy = Double(y) + 0.5 - centre.y
                let inside = dx * dx + dy * dy <= radius * radius
                pixels[p] = inside ? 220 : 128
                pixels[p + 1] = inside ? 30 : 128
                pixels[p + 2] = inside ? 40 : 128
                pixels[p + 3] = 255
            }
        }
        return pixels
    }

    /// A generated 240 fps clip of a ball in free fall, 4 mm per pixel: tracking plus a parabola
    /// fit must recover g within 3%.
    @Test func freeFallClipGivesG() throws {
        let width = 120, height = 400, fps = 240.0, scale = 0.004
        let g = Mechanics.standardGravity
        var tracker = ColorBlobTracker(target: (220, 30, 40), tolerance: 60, searchRadius: 30)
        var points: [TrackPoint] = []
        for i in 0..<120 { // 0.5 s
            let t = Double(i) / fps
            let fallen = 0.5 * g * t * t // metres
            let centre = (x: 60.3, y: 20.0 + fallen / scale)
            let pixels = frame(width: width, height: height, centre: centre, radius: 7)
            let found = pixels.withUnsafeBytes {
                tracker.locate(in: $0, width: width, height: height, bytesPerRow: width * 4, order: .rgba)
            }
            let blob = try #require(found, "lost the ball in frame \(i)")
            let m = Kinematics.metres(pixelX: blob.x, pixelY: blob.y, origin: (0, Double(height)), metresPerPixel: scale)
            points.append(TrackPoint(time: t, x: m.x, y: m.y))
        }
        let fit = try #require(Kinematics.fitConstantAcceleration(points))
        #expect(abs(-fit.ay - g) / g < 0.03, "a = \(fit.ay) m/s²")
        #expect(abs(fit.ax) < 0.3)
        #expect(fit.r2y > 0.999)
        let v = Kinematics.velocities(points)
        #expect(abs(v[60].vy + g * 0.25) < 0.15, "v at 0.25 s = \(v[60].vy)")
    }

    @Test func scaleFromKnownLength() throws {
        let mpp = try #require(Kinematics.metresPerPixel(from: (10, 10), to: (310, 410), length: 1))
        #expect(abs(mpp - 0.002) < 1e-12)
    }
}
