// swift-tools-version: 6.2
import PackageDescription

// Measurement logic for the Physics Toolbox app: signal processing, physics formulas,
// geometry, recording and video tracking. Foundation, simd and Accelerate only (no UIKit,
// SwiftUI, AVFoundation or CoreMotion), so all of it runs and is tested on a Mac with `swift test`.
let package = Package(
    name: "ToolboxKit",
    platforms: [.iOS(.v26), .macOS(.v26)],
    products: [
        .library(name: "ToolboxKit", targets: ["ToolboxKit"]),
    ],
    targets: [
        .target(name: "ToolboxKit", linkerSettings: [.linkedFramework("Accelerate")]),
        .testTarget(name: "ToolboxKitTests", dependencies: ["ToolboxKit"]),
    ]
)
