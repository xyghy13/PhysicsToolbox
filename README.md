# Physics Toolbox

Use your phone’s sensors for 25 measurement tools and physics experiments. Both the [iPhone](PhysicsToolbox/) and [Android](android/) apps support English and Simplified Chinese.

**Downloads** · [Android APK](https://github.com/xyghy13/PhysicsToolbox/releases/download/v1.0.0/PhysicsToolbox-1.0.0-Android.apk) · [iOS Simulator for Apple silicon](https://github.com/xyghy13/PhysicsToolbox/releases/download/v1.0.0/PhysicsToolbox-1.0.0-iOS-Simulator-arm64.zip) · [All releases and installation instructions](https://github.com/xyghy13/PhysicsToolbox/releases/latest)

The Android APK uses a debug signing certificate for sideloading. The iPhone IPA requires signing and provisioning before installation.

| iOS | Android |
|:---:|:---:|
| <img src="docs/screenshots/ios-home.png" alt="Physics Toolbox home screen on iOS with motion and environment tools" height="500"> | <img src="docs/screenshots/android-home.png" alt="Physics Toolbox home screen on Android with motion and environment tools" height="500"> |

## Tools

| Group | Tools |
|---|---|
| Motion | Bubble level, protractor, g-force meter, gyroscope / tachometer |
| Environment | Compass, magnetometer / metal finder, barometer, altimeter, GPS speedometer |
| Sound | Sound level meter (dB A/C/Z, Leq), spectrum analyser and spectrogram, oscilloscope, tuner, tone and sweep generator, acoustic stopwatch (speed of sound) |
| Camera & AR | AR ruler (distance, height, area, angle), light meter (lux estimate), colour meter, stroboscope |
| Physics labs | Pendulum (g), spring (k), friction (μ), free fall (height), vibrometer, video motion tracking (240 fps) |

Every tool explains how it works, how to use it and how accurate it is, and most can record their data to CSV. Calibrations (level zero, sound offset, light factor) are kept per phone.

## iPhone

Built for the iPhone 15 / 15 Plus (iOS 26). It doesn't need LiDAR. The iPhone has no temperature, humidity or public ambient-light sensor, so none of those are measured; the light meter estimates lux from the camera's exposure.

## Android (Xiaomi 14)

`android/` is a port of the same 25 tools for the Xiaomi 14, in Kotlin and Jetpack Compose. Where the Xiaomi's hardware differs from the iPhone's, the tools use it: the light meter reads the ambient light sensor directly, the GPS tool lists dual-frequency satellites, and the AR ruler uses ARCore, falling back to a tilt rangefinder when ARCore isn't installed.

## Build

**iPhone** · Open `PhysicsToolbox.xcodeproj` in Xcode with the iOS 26 SDK or later. The simulator uses generated sensor data. For a physical device, create `Signing.local.xcconfig` next to the project with `DEVELOPMENT_TEAM = YOUR_TEAM_ID` and choose a unique bundle identifier if needed. Run the logic tests on macOS 26 with `swift test --package-path ToolboxKit`. See the [iOS development guide](CLAUDE.md).

**Android** · Set `JAVA_HOME` to a JDK 21 installation and `ANDROID_HOME` to an Android SDK with platform 37. From the repository root, run the following commands.

```sh
cd android
./gradlew :core:test :app:testDebugUnitTest :app:assembleDebug
```

The APK is in `app/build/outputs/apk/debug/`. The release variant also uses a debug signing key for local installation. See the [Android development guide](android/CLAUDE.md).
