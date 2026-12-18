import ARKit
import AVFoundation
import CoreLocation
import CoreMotion

/// What this iPhone's hardware offers. In demo mode everything is simulated, so everything is there.
enum DeviceCapabilities {
    static func has(_ capability: Capability) -> Bool {
        if AppEnvironment.isSimulated { return true }
        switch capability {
        case .motion: return MotionService.shared.isAvailable
        case .magnetometer: return MotionService.shared.isMagnetometerAvailable
        case .barometer: return CMAltimeter.isRelativeAltitudeAvailable()
        case .location: return true
        case .heading: return CLLocationManager.headingAvailable()
        case .microphone, .speaker: return true // permission is asked for inside the tool
        case .camera: return AVCaptureDevice.default(.builtInWideAngleCamera, for: .video, position: .back) != nil
        case .torch: return AVCaptureDevice.default(for: .video)?.hasTorch ?? false
        case .arTracking: return ARWorldTrackingConfiguration.isSupported
        }
    }

    /// LiDAR (iPhone Pro models only). Not used in v1 but kept so tools can check.
    static var hasLiDAR: Bool {
        ARWorldTrackingConfiguration.supportsFrameSemantics(.sceneDepth)
    }
}
