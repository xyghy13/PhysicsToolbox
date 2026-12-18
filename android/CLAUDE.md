# CLAUDE.md (Android)

The Android port of Physics Toolbox, built for the **Xiaomi 14** (HyperOS, Android 14+; runs on Android 10+). It has the same 25 tools as the iOS app in `../PhysicsToolbox`, in English and Simplified Chinese, adapted to the Xiaomi 14's hardware. Package `dev.local.physicstoolbox`, Kotlin + Jetpack Compose, no Google Play services needed (ARCore is optional).

## Commands

Run from `android/`. Set `JAVA_HOME` to JDK 21. Set `ANDROID_HOME` or use `sdk.dir` in the untracked `local.properties` to locate the Android SDK with platform 37.

```bash
./gradlew :core:test :app:testDebugUnitTest   # logic tests (DSP, physics, tracking …) + every string has a translation
./gradlew :app:assembleRelease                # app/build/outputs/apk/release/app-release.apk (R8, ~5 MB, signed with the debug key)
./gradlew :app:assembleDebug :app:lintDebug   # debug APK and lint (0 errors expected)
./gradlew :app:installDebug                   # onto the connected phone or emulator
python3 scripts/sync-strings.py               # rebuild assets/i18n/zh-Hans.json after changing strings
scripts/screenshots.sh /tmp/shots en          # or zh-Hans; home, settings and every tool (or the tool ids given)
swift scripts/make-icon.swift                 # regenerate the launcher icon
```

Emulator: the `physics34` AVD (Android 14, 1200×2670 at 440 dpi like the Xiaomi 14) boots headless with
`$ANDROID_HOME/emulator/emulator -avd physics34 -no-window -no-audio -gpu swiftshader_indirect`.

Launch extras (`adb shell am start -n dev.local.physicstoolbox/.MainActivity …`):
- `--es tool <id>`: open one tool (`level`, `soundMeter`, `videoTracking`, … the `ToolID.id` values) or `settings`.
- `--ez autoDemo true`: tools that need taps run their demo alone. The video lab makes and tracks the synthetic 240 fps clip and logs `VideoTracking: 240.0 fps, 140 points, … ay -9.802 …` (logcat tag `PhysicsToolbox`).
- `--ez simulate true|false`: generated sensor data on a phone, or the emulator's own (virtual) sensors and camera instead of the simulation the emulator uses by default. Settings also has a demo-mode switch.

Verify with these extras, `adb exec-out screencap` and `scripts/screenshots.sh` rather than tapping through the UI.

## Layout

- `core/`: pure Kotlin/JVM port of the iOS `ToolboxKit` (FFT, A/C weighting, SPL meter, YIN pitch, onset detector, generators, filters, resampler, barometric formula, inclinometer, photometry, colour science, free-fall and slide detectors, measurement geometry, CSV, colour-blob tracker, kinematic fit). Tested by `:core:test`.
- `app/src/main/java/dev/local/physicstoolbox/`:
  - `AppEnvironment.kt`: launch extras, `isSimulated`, and `AppSettings` (SharedPreferences: demo mode, phone model and mass, favourites, calibrations under `calibration.<key>`).
  - `home/`: `ToolCatalog.kt` (`ToolID` with title, subtitle, icon, category, required `Capability`; `ToolHelp` texts), `HomeScreen`, `SettingsScreen`, `DeviceCapabilities`.
  - `sensors/`: one service per hardware, each with a simulated source. `MotionService` (accelerometer/gravity/gyro/magnetometer/rotation vector, `MotionSimulator` scenarios), `EnvironmentServices` (barometer, GPS via `LocationManager` with satellite status, heading with declination, light sensor), `AudioServices` (`AudioRecord` with the UNPROCESSED source when the phone has it, `ToneEngine`, `TorchStrobe`), `CameraSupport` (CameraX preview + analysis with Camera2 exposure readout), `VideoSupport` (MediaCodec decoding to RGBA, synthetic clip encoder), `HighSpeedRecorder` (Camera2 constrained high-speed session).
  - `tools/`: one model class (`mutableStateOf` fields) plus composable per tool, grouped by category; `ToolScreen.kt` dispatches by `ToolID`.
  - `ui/`: `ToolScaffold` (top bar, help sheet, simulated badge, keep-screen-on), readouts, `LiveChart` (Canvas), `Recorder` (CSV export via FileProvider), `Strings.kt` (i18n), theme.

To add a tool: a `ToolID` entry and its `ToolHelp`, the composable under `tools/` wired into `ToolScreen.kt`, a simulator scenario if it needs one, Chinese strings (then `sync-strings.py` and the unit tests), and screenshots in both languages.

## Conventions

- **Motion data** (`MotionSample`): `gravity` is a unit vector pointing down in g, Apple style (face up = (0, 0, −1)); `linearAcceleration` is the physical acceleration in g; `specificForce = linearAcceleration − gravity` is what Android's accelerometer reports (face up z = +1, which the g-force meter shows). Samples come from accelerometer events at 100 Hz; labs resample to an exact grid with `UniformResampler`. The vibrometer uses `fastAccelerometer()` (fastest rate, `HIGH_SAMPLING_RATE_SENSORS`) and measures the rate it gets.
- **Strings**: English text is the key. `tr("…")` translates, `trf("… %s …", …)` formats (no literal `%` and no `$` in keys), `en("…")` marks text stored for later translation (titles, help). Translations come from the iOS `Localizable.xcstrings` plus `i18n/android-zh-Hans.json` for Android-only text; `StringsTest` fails on any literal without a translation. Numbers and units aren't translated. The language follows the system or the per-app setting.
- **Threads**: sensor, audio and camera callbacks post to the main thread or a `Flow`; tool models are only touched on the main thread. Video decoding runs on `Dispatchers.Default`.
- Release builds use R8 (`isMinifyEnabled`); libraries bring their own keep rules. Check the release APK (`assembleRelease`, then install) after adding a library.

## Xiaomi 14 versus iPhone 15

- It has an ambient light sensor and the barometer is readable directly, so the light meter shows real lux (the camera estimate is a second mode) and the barometer shows raw pressure.
- No LiDAR or ToF camera. The AR ruler uses ARCore (Google Play Services for AR) when installed. Without it, for example on a China ROM without Google services, the ruler falls back to a rangefinder that works out distance from the camera's tilt and its height above the floor.
- Slow-motion recording uses a Camera2 constrained high-speed session when the phone offers one to other apps. Otherwise the lab sends the user to the Camera app's Slow motion mode and reads the capture frame rate from the file to set the slowdown.
- GNSS is dual-frequency (L1 + L5): the GPS tool lists satellites in view and in the fix, and how many are on the second frequency.
- The phone's mass for the spring lab is 193 g, or 188 g for the lighter version (GSMArena lists both), or a custom value.

## Checks that need a real Xiaomi 14

The emulator exercises the simulation, the virtual sensors and an emulated camera, but not real AR, the torch or high-speed capture. On the phone: level reads 0.0° on a flat table and after a 180° turn; light meter against a lux meter, in sensor and camera modes; altimeter about +3 m per floor; AR ruler (with ARCore) and rangefinder against a tape measure; SPL meter against a reference meter or a 94 dB calibrator (calibrate the offset; check that "unprocessed input" is reported in Settings); tuner against a 440 Hz tone; pendulum lab gives g ≈ 9.8 m/s²; vibrometer reports its sample rate (probably about 400 Hz); the torch strobes up to 25 Hz; slow-motion recording reaches 240 fps, or the Camera-app route works; GPS shows L5 satellites outdoors.
