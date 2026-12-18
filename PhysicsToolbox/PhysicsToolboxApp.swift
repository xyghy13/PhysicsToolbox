import SwiftUI

@main
struct PhysicsToolboxApp: App {
    var body: some Scene {
        WindowGroup {
            HomeView()
        }
    }
}

/// Launch options and simulation. Launch arguments become user defaults, so
/// `-SimulateSensors YES -OpenTool level` works from Xcode's scheme or `simctl launch`.
enum AppEnvironment {
    #if targetEnvironment(simulator)
    static let isSimulator = true
    #else
    static let isSimulator = false
    #endif

    /// Sensors are replaced with generated signals: always in the simulator (it has almost no
    /// sensors), on a device with `-SimulateSensors YES` or the demo mode setting.
    static var isSimulated: Bool {
        isSimulator || UserDefaults.standard.bool(forKey: "SimulateSensors") || UserDefaults.standard.bool(forKey: Settings.demoModeKey)
    }

    /// Tool to open at launch (`-OpenTool <id>`), for screenshots.
    static var initialTool: ToolID? {
        UserDefaults.standard.string(forKey: "OpenTool").flatMap(ToolID.init(rawValue:))
    }

    /// `-AutoDemo YES`: tools that need taps to show results run their demo on their own
    /// (the video lab tracks the sample clip), for screenshots and headless checks.
    static var autoDemo: Bool {
        UserDefaults.standard.bool(forKey: "AutoDemo")
    }
}

/// Runs until the surrounding task is cancelled (a view's `.task` ends when the view goes away).
func waitUntilCancelled() async {
    while !Task.isCancelled {
        try? await Task.sleep(for: .seconds(3600))
    }
}
