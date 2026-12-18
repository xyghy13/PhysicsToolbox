import Foundation

/// Lets fast sensor updates through to the screen at a lower rate.
struct Throttle {
    let interval: Double
    private var last = -Double.infinity

    init(hz: Double) { interval = 1 / hz }

    mutating func ready(_ time: Double) -> Bool {
        guard time - last >= interval || time < last else { return false }
        last = time
        return true
    }
}

/// Compass point names for a heading in degrees.
enum Cardinal {
    static func name(for degrees: Double) -> LocalizedStringResource {
        let names: [LocalizedStringResource] = ["N", "NE", "E", "SE", "S", "SW", "W", "NW"]
        var d = degrees.truncatingRemainder(dividingBy: 360)
        if d < 0 { d += 360 }
        return names[Int((d / 45).rounded()) % 8]
    }
}
