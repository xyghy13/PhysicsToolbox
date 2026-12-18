# CLAUDE.md

Physics Toolbox: an iPhone app (target device iPhone 15 / 15 Plus, iOS 26) with 25 measurement tools built on the phone's sensors: motion and environment (level, protractor, g-force, gyroscope, compass, magnetometer, barometer, altimeter, GPS), sound (SPL meter, spectrum, oscilloscope, tuner, tone generator, acoustic stopwatch), camera and AR (AR ruler, light meter, colour meter, stroboscope) and physics labs (pendulum, spring, friction, free fall, vibrometer, video motion tracking). English and Simplified Chinese.

`android/` holds the Android port for the Xiaomi 14 (Kotlin, Compose; same tools and strings). It has its own `android/CLAUDE.md` with commands and architecture; read it before working there. Its Chinese strings are generated from this app's `Localizable.xcstrings`, so after changing iOS strings run `python3 android/scripts/sync-strings.py`.

## Commands

```bash
# Logic tests (DSP, physics formulas, geometry, CSV, colour-blob tracking): run on the Mac
cd ToolboxKit && swift test

# Build the app for the simulator into build/ (the scripts below expect this path)
xcodebuild -project PhysicsToolbox.xcodeproj -scheme PhysicsToolbox \
  -destination 'platform=iOS Simulator,name=iPhone 15' -derivedDataPath build build

# Screenshot the home screen and every tool (needs a booted simulator; SIM=<udid> to pick one)
scripts/screenshots.sh /tmp/shots en          # or zh-Hans; optional tool ids after the language
# Every string used in code has a zh-Hans translation (run after a build)
python3 scripts/check-strings.py
# Regenerate the app icon
swift scripts/make-icon.swift PhysicsToolbox/Assets.xcassets/AppIcon.appiconset/icon-1024.png
```

Launch arguments (from `xcrun simctl launch <sim> dev.local.PhysicsToolbox …` or the scheme):
- `-OpenTool <id>`: open one tool at launch; ids are the `ToolID` cases (`level`, `soundMeter`, `videoTracking`, …).
- `-AutoDemo YES`: tools that need taps run their demo alone; the video lab tracks the sample clip and prints `VideoTracking: … ay -9.806 …` to stdout (use `simctl launch --console-pty`).
- `-SimulateSensors YES`: generated sensor data on a real device. The simulator always simulates, and Settings has a demo-mode switch.
- `-AppleLanguages "(zh-Hans)"`: run in Chinese.

Verify headlessly with these flags, `simctl io screenshot` and the scripts; don't drive the simulator or the screen with clicks.

## Layout

- `ToolboxKit/` (local Swift package, iOS + macOS): everything that can be tested without hardware. `DSP/` (vDSP FFT, A/C weighting biquads, SPL meter, YIN pitch, onset detector, signal generator), `Signal/` (ring buffer, filters, statistics, period estimation), `Physics/` (barometric formula, mechanics, inclinometer, photometry, colour science, free-fall and slide detectors), `Geometry/`, `Recording/` (CSV), `Tracking/` (colour-blob tracker and kinematic fit).
- `PhysicsToolbox/` (app; a folder-synced group, so new files are in the target automatically):
  - `Home/ToolCatalog.swift`: `ToolID` lists every tool with title, subtitle, SF Symbol, category, required `Capability` and view. `HomeView` is the grid with search and favourites.
  - `Sensors/`: one service per hardware (`MotionService`, `AltimeterService`, `LocationService`, `AudioInputService`, `ToneEngine`, `CameraService`, `TorchStrobe`, `VideoSupport`). Each has a simulated source (`MotionSimulator` with per-tool scenarios such as `.pendulum`, `AudioScenario.tone/.claps`, a synthetic 240 fps throw clip) used when `AppEnvironment.isSimulated`.
  - `Tools/<Group>/`: one file per tool: an `@Observable` model that subscribes to a service, plus its view inside `ToolContainer`.
  - `Components/`: `ToolContainer` (title, help sheet, simulated-data badge), readouts, `LiveChart` (Swift Charts with thinning; `fitSpan` for slowly changing values), `Recorder` (CSV export), `ToolHelp` (principle / usage / accuracy text per tool).
  - `Settings/`: demo mode, phone model and mass (171 g / 201 g) for the spring lab, calibration reset. Calibrations live in `UserDefaults` under keys like `level.x`, `sound.offset`, `light.factor`.

To add a tool: add a `ToolID` case with its title, subtitle, symbol, category, requirements and destination; a `ToolHelp` entry; the view under `Tools/`; a scenario in the simulator if it needs one; Chinese strings; then screenshot it in both languages.

## Conventions

- Swift 6 with `SWIFT_DEFAULT_ACTOR_ISOLATION = MainActor`. Code that runs on audio, camera or capture threads is `nonisolated` (`SampleQueue`, `ToneState`, `CaptureController`, `CameraReading`) and shares state through `Mutex`. Long work (video tracking) is a `nonisolated static func` with `@Sendable` progress.
- Strings: component parameters are `LocalizedStringKey` or `LocalizedStringResource`, so literals are extracted. Numbers and units use `Text(verbatim:)` or the `unit:` string, and units stay untranslated. Translations are in `PhysicsToolbox/Localizable.xcstrings` (zh-Hans); Info.plist usage text is in `InfoPlist.xcstrings`. After adding UI text, build and run `scripts/check-strings.py`.
- CoreMotion conventions: attitude in ±π, user acceleration in g, 100 Hz device motion. The simulator matches them.
- The iPhone 15 has no LiDAR, no public temperature, humidity or ambient-light sensor, and no force touch; the light meter estimates lux from camera exposure. Settings explains this to the user.

## Checks that need a real iPhone 15

The simulator can't exercise real sensors, AR or the torch. On a device: level reads 0.0° on a flat table and after a 180° turn; altimeter about +3 m per floor; AR ruler against a 30 cm ruler; SPL meter against a reference meter or 94 dB calibrator (calibrate the offset); tuner against a 440 Hz tone; pendulum lab gives g ≈ 9.8 m/s²; slow-motion recording reaches 240 fps.
