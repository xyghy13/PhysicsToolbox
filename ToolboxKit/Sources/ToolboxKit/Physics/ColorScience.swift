import Foundation

/// An sRGB colour with components in 0...1 (gamma-encoded, as cameras and screens use).
public struct RGBColor: Sendable, Equatable {
    public var red: Double
    public var green: Double
    public var blue: Double

    public init(red: Double, green: Double, blue: Double) {
        self.red = red
        self.green = green
        self.blue = blue
    }

    public init(red8: UInt8, green8: UInt8, blue8: UInt8) {
        self.init(red: Double(red8) / 255, green: Double(green8) / 255, blue: Double(blue8) / 255)
    }

    public var hex: String {
        func byte(_ v: Double) -> Int { Int((max(0, min(1, v)) * 255).rounded()) }
        return String(format: "#%02X%02X%02X", byte(red), byte(green), byte(blue))
    }

    public var rgb8: (Int, Int, Int) {
        func byte(_ v: Double) -> Int { Int((max(0, min(1, v)) * 255).rounded()) }
        return (byte(red), byte(green), byte(blue))
    }

    /// Hue in degrees (0...360), saturation and value in 0...1.
    public var hsv: (hue: Double, saturation: Double, value: Double) {
        let maxC = max(red, green, blue), minC = min(red, green, blue)
        let delta = maxC - minC
        var hue = 0.0
        if delta > 0 {
            if maxC == red {
                hue = 60 * ((green - blue) / delta).truncatingRemainder(dividingBy: 6)
            } else if maxC == green {
                hue = 60 * ((blue - red) / delta + 2)
            } else {
                hue = 60 * ((red - green) / delta + 4)
            }
        }
        if hue < 0 { hue += 360 }
        return (hue, maxC > 0 ? delta / maxC : 0, maxC)
    }

    public static func linearize(_ c: Double) -> Double {
        c <= 0.04045 ? c / 12.92 : pow((c + 0.055) / 1.055, 2.4)
    }

    public var linear: SIMD3<Double> {
        SIMD3(Self.linearize(red), Self.linearize(green), Self.linearize(blue))
    }

    /// CIE XYZ (D65), Y = relative luminance.
    public var xyz: SIMD3<Double> {
        let l = linear
        return SIMD3(
            0.4124 * l.x + 0.3576 * l.y + 0.1805 * l.z,
            0.2126 * l.x + 0.7152 * l.y + 0.0722 * l.z,
            0.0193 * l.x + 0.1192 * l.y + 0.9505 * l.z
        )
    }

    public var luminance: Double { xyz.y }

    /// CIE 1931 chromaticity.
    public var chromaticity: (x: Double, y: Double)? {
        let v = xyz
        let sum = v.x + v.y + v.z
        guard sum > 1e-9 else { return nil }
        return (v.x / sum, v.y / sum)
    }

    /// Correlated colour temperature in kelvin (McCamy's approximation). Meaningful for
    /// near-white light only, roughly 2000–12000 K.
    public var correlatedColorTemperature: Double? {
        guard let c = chromaticity, c.y != 0.1858 else { return nil }
        let n = (c.x - 0.3320) / (0.1858 - c.y)
        let cct = 449 * n * n * n + 3525 * n * n + 6823.3 * n + 5520.33
        return cct.isFinite && cct > 0 ? cct : nil
    }
}
