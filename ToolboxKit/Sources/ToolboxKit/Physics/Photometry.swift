import Foundation

/// Light level from camera exposure. The iPhone's ambient light sensor isn't public, so the
/// light meter reads the camera's auto-exposure (aperture, shutter, ISO) instead.
public enum Photometry {
    /// Incident-light meter calibration constant C (ISO 2720, flat receptor ≈ 250).
    public static let incidentCalibration = 250.0

    /// Exposure value at ISO 100: EV₁₀₀ = log₂(N²/t) − log₂(S/100).
    public static func ev100(aperture: Double, exposureDuration: Double, iso: Double) -> Double {
        log2(aperture * aperture / exposureDuration) - log2(iso / 100)
    }

    /// Corrects the camera's exposure when auto-exposure didn't reach its target, using the
    /// frame's mean linear luminance (0...1). Auto-exposure aims at about 18% grey.
    public static func sceneEV100(cameraEV100: Double, meanLinearLuminance: Double, target: Double = 0.18) -> Double {
        guard meanLinearLuminance > 0 else { return cameraEV100 }
        return cameraEV100 + log2(meanLinearLuminance / target)
    }

    /// Estimated illuminance in lux for an exposure value at ISO 100: E = C/100 · 2^EV.
    /// `calibration` multiplies the result (set from a reference lux meter).
    public static func illuminance(ev100: Double, calibration: Double = 1) -> Double {
        incidentCalibration / 100 * pow(2, ev100) * calibration
    }

    public static func ev100(illuminance: Double) -> Double {
        log2(illuminance * 100 / incidentCalibration)
    }

    /// Shutter time (s) a camera at ISO 100 and the given aperture would need for this EV.
    public static func exposureDuration(ev100: Double, aperture: Double) -> Double {
        aperture * aperture / pow(2, ev100)
    }
}
