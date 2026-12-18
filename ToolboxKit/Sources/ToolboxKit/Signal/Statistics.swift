import Foundation

public enum Statistics {
    public static func mean(_ x: [Double]) -> Double {
        x.isEmpty ? 0 : x.reduce(0, +) / Double(x.count)
    }

    public static func standardDeviation(_ x: [Double]) -> Double {
        guard x.count > 1 else { return 0 }
        let m = mean(x)
        return (x.reduce(0) { $0 + ($1 - m) * ($1 - m) } / Double(x.count - 1)).squareRoot()
    }

    public static func rms(_ x: [Double]) -> Double {
        x.isEmpty ? 0 : (x.reduce(0) { $0 + $1 * $1 } / Double(x.count)).squareRoot()
    }

    public struct LinearFit: Sendable, Equatable {
        public var slope: Double
        public var intercept: Double
        public var r2: Double
        public func callAsFunction(_ x: Double) -> Double { intercept + slope * x }
    }

    public static func linearFit(x: [Double], y: [Double]) -> LinearFit? {
        let n = min(x.count, y.count)
        guard n >= 2 else { return nil }
        let mx = mean(Array(x.prefix(n))), my = mean(Array(y.prefix(n)))
        var sxx = 0.0, sxy = 0.0, syy = 0.0
        for i in 0..<n {
            let dx = x[i] - mx, dy = y[i] - my
            sxx += dx * dx
            sxy += dx * dy
            syy += dy * dy
        }
        guard sxx > 0 else { return nil }
        let slope = sxy / sxx
        let r2 = syy > 0 ? (sxy * sxy) / (sxx * syy) : 1
        return LinearFit(slope: slope, intercept: my - slope * mx, r2: r2)
    }

    /// Least-squares y = c0 + c1·x + c2·x².
    public struct QuadraticFit: Sendable, Equatable {
        public var c0: Double
        public var c1: Double
        public var c2: Double
        public var r2: Double
        public func callAsFunction(_ x: Double) -> Double { c0 + c1 * x + c2 * x * x }
    }

    public static func quadraticFit(x: [Double], y: [Double]) -> QuadraticFit? {
        let n = min(x.count, y.count)
        guard n >= 3 else { return nil }
        // Centre x for conditioning, then shift the coefficients back.
        let xm = mean(Array(x.prefix(n)))
        var s = [Double](repeating: 0, count: 5) // Σu^0...Σu^4
        var t = [Double](repeating: 0, count: 3) // Σy·u^0...Σy·u^2
        for i in 0..<n {
            let u = x[i] - xm
            var p = 1.0
            for k in 0..<5 {
                s[k] += p
                if k < 3 { t[k] += y[i] * p }
                p *= u
            }
        }
        let m = [[s[0], s[1], s[2]], [s[1], s[2], s[3]], [s[2], s[3], s[4]]]
        guard let b = solve3x3(m, t) else { return nil }
        // y = b0 + b1(x - xm) + b2(x - xm)²
        let c2 = b[2]
        let c1 = b[1] - 2 * b[2] * xm
        let c0 = b[0] - b[1] * xm + b[2] * xm * xm
        let my = mean(Array(y.prefix(n)))
        var ssRes = 0.0, ssTot = 0.0
        for i in 0..<n {
            let u = x[i] - xm
            let fitted = b[0] + b[1] * u + b[2] * u * u
            ssRes += (y[i] - fitted) * (y[i] - fitted)
            ssTot += (y[i] - my) * (y[i] - my)
        }
        return QuadraticFit(c0: c0, c1: c1, c2: c2, r2: ssTot > 0 ? 1 - ssRes / ssTot : 1)
    }

    static func solve3x3(_ a: [[Double]], _ b: [Double]) -> [Double]? {
        func det(_ m: [[Double]]) -> Double {
            m[0][0] * (m[1][1] * m[2][2] - m[1][2] * m[2][1])
                - m[0][1] * (m[1][0] * m[2][2] - m[1][2] * m[2][0])
                + m[0][2] * (m[1][0] * m[2][1] - m[1][1] * m[2][0])
        }
        let d = det(a)
        guard abs(d) > 1e-300 else { return nil }
        return (0..<3).map { col in
            var m = a
            for row in 0..<3 { m[row][col] = b[row] }
            return det(m) / d
        }
    }
}
