import Foundation

public enum PixelOrder: Sendable {
    case bgra // Core Video's kCVPixelFormatType_32BGRA
    case rgba
}

public struct BlobObservation: Sendable, Equatable {
    /// Centroid in pixels, origin top-left, y down.
    public var x: Double
    public var y: Double
    public var pixelCount: Int
}

/// Finds a coloured object in a frame: the centroid of pixels close to a target colour.
/// Used by video motion tracking on downscaled frames.
public struct ColorBlobTracker: Sendable {
    public var target: (red: UInt8, green: UInt8, blue: UInt8)
    /// Maximum Euclidean RGB distance (0...441) for a pixel to match.
    public var tolerance: Double
    /// When set, only pixels within this radius of the last position are searched.
    public var searchRadius: Int?
    /// Fewest matching pixels for a detection.
    public var minimumPixels: Int
    public private(set) var lastPosition: (x: Double, y: Double)?

    public init(target: (red: UInt8, green: UInt8, blue: UInt8), tolerance: Double = 70, searchRadius: Int? = nil, minimumPixels: Int = 4) {
        self.target = target
        self.tolerance = tolerance
        self.searchRadius = searchRadius
        self.minimumPixels = minimumPixels
    }

    public mutating func reset() { lastPosition = nil }

    public mutating func locate(in pixels: UnsafeRawBufferPointer, width: Int, height: Int, bytesPerRow: Int, order: PixelOrder) -> BlobObservation? {
        var x0 = 0, x1 = width, y0 = 0, y1 = height
        if let radius = searchRadius, let last = lastPosition {
            x0 = max(0, Int(last.x) - radius)
            x1 = min(width, Int(last.x) + radius + 1)
            y0 = max(0, Int(last.y) - radius)
            y1 = min(height, Int(last.y) + radius + 1)
        }
        if let found = scan(pixels, x0: x0, x1: x1, y0: y0, y1: y1, bytesPerRow: bytesPerRow, order: order) {
            lastPosition = (found.x, found.y)
            return found
        }
        // Lost it inside the window: search the whole frame once.
        if x0 != 0 || y0 != 0 || x1 != width || y1 != height,
           let found = scan(pixels, x0: 0, x1: width, y0: 0, y1: height, bytesPerRow: bytesPerRow, order: order) {
            lastPosition = (found.x, found.y)
            return found
        }
        return nil
    }

    private func scan(_ pixels: UnsafeRawBufferPointer, x0: Int, x1: Int, y0: Int, y1: Int, bytesPerRow: Int, order: PixelOrder) -> BlobObservation? {
        let limit = Int(tolerance * tolerance)
        let tr = Int(target.red), tg = Int(target.green), tb = Int(target.blue)
        let (ri, bi) = order == .bgra ? (2, 0) : (0, 2)
        var sumX = 0, sumY = 0, count = 0
        let base = pixels.bindMemory(to: UInt8.self)
        for y in y0..<y1 {
            let row = y * bytesPerRow
            for x in x0..<x1 {
                let p = row + x * 4
                let dr = Int(base[p + ri]) - tr
                let dg = Int(base[p + 1]) - tg
                let db = Int(base[p + bi]) - tb
                if dr * dr + dg * dg + db * db <= limit {
                    sumX += x
                    sumY += y
                    count += 1
                }
            }
        }
        guard count >= minimumPixels else { return nil }
        // +0.5: centroid of pixel centres.
        return BlobObservation(x: Double(sumX) / Double(count) + 0.5, y: Double(sumY) / Double(count) + 0.5, pixelCount: count)
    }
}

public struct TrackPoint: Sendable, Equatable {
    public var time: Double
    /// Metres, x to the right, y up.
    public var x: Double
    public var y: Double

    public init(time: Double, x: Double, y: Double) {
        self.time = time
        self.x = x
        self.y = y
    }
}

public enum Kinematics {
    /// Converts a pixel position (y down) to metres (y up) relative to an origin pixel.
    public static func metres(pixelX: Double, pixelY: Double, origin: (x: Double, y: Double), metresPerPixel: Double) -> (x: Double, y: Double) {
        ((pixelX - origin.x) * metresPerPixel, (origin.y - pixelY) * metresPerPixel)
    }

    /// Scale from two pixel positions a known distance apart.
    public static func metresPerPixel(from a: (x: Double, y: Double), to b: (x: Double, y: Double), length: Double) -> Double? {
        let d = ((a.x - b.x) * (a.x - b.x) + (a.y - b.y) * (a.y - b.y)).squareRoot()
        return d > 0 ? length / d : nil
    }

    /// Velocities by central differences (one-sided at the ends).
    public static func velocities(_ points: [TrackPoint]) -> [(time: Double, vx: Double, vy: Double)] {
        guard points.count >= 2 else { return [] }
        return points.indices.map { i in
            let a = points[max(0, i - 1)], b = points[min(points.count - 1, i + 1)]
            let dt = b.time - a.time
            return dt > 0 ? (points[i].time, (b.x - a.x) / dt, (b.y - a.y) / dt) : (points[i].time, 0, 0)
        }
    }

    public struct AccelerationFit: Sendable, Equatable {
        /// Fitted acceleration, m/s², per axis.
        public var ax: Double
        public var ay: Double
        /// Velocity at t = 0 of the fit window.
        public var vx0: Double
        public var vy0: Double
        public var r2y: Double
    }

    /// Fits x(t) and y(t) with parabolas: constant acceleration (projectile, free fall, incline).
    public static func fitConstantAcceleration(_ points: [TrackPoint]) -> AccelerationFit? {
        guard points.count >= 5 else { return nil }
        let t0 = points[0].time
        let t = points.map { $0.time - t0 }
        guard let fx = Statistics.quadraticFit(x: t, y: points.map(\.x)),
              let fy = Statistics.quadraticFit(x: t, y: points.map(\.y)) else { return nil }
        return AccelerationFit(ax: 2 * fx.c2, ay: 2 * fy.c2, vx0: fx.c1, vy0: fy.c1, r2y: fy.r2)
    }
}
