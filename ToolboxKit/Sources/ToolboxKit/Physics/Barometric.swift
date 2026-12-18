import Foundation

/// International Standard Atmosphere relations between pressure and altitude (troposphere).
public enum Barometric {
    /// Standard sea-level pressure, hPa.
    public static let standardSeaLevelPressure = 1013.25
    static let scaleHeight = 44_330.77 // m
    static let exponent = 0.190_263 // R·L / (g·M)

    /// Altitude in metres for a pressure in hPa.
    public static func altitude(pressure: Double, seaLevelPressure: Double = standardSeaLevelPressure) -> Double {
        scaleHeight * (1 - pow(pressure / seaLevelPressure, exponent))
    }

    /// Pressure in hPa at an altitude in metres.
    public static func pressure(altitude: Double, seaLevelPressure: Double = standardSeaLevelPressure) -> Double {
        seaLevelPressure * pow(1 - altitude / scaleHeight, 1 / exponent)
    }

    /// Sea-level (QNH-style) pressure from a station pressure measured at a known altitude.
    public static func seaLevelPressure(stationPressure: Double, altitude: Double) -> Double {
        stationPressure / pow(1 - altitude / scaleHeight, 1 / exponent)
    }

    /// Pressure change in hPa per 3 hours (the weather-forecast convention), from a linear fit.
    /// - Parameters: times in seconds, pressures in hPa.
    public static func tendency(times: [Double], pressures: [Double]) -> Double? {
        guard let first = times.first, let last = times.last, last - first >= 60,
              let fit = Statistics.linearFit(x: times, y: pressures) else { return nil }
        return fit.slope * 3 * 3600
    }

    /// Whole floors climbed for a height change.
    public static func floors(heightChange: Double, floorHeight: Double = 3.0) -> Int {
        guard floorHeight > 0 else { return 0 }
        return Int((heightChange / floorHeight).rounded())
    }
}
