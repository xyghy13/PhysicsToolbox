#!/usr/bin/env bash
# Screenshots of the home screen and every tool on the connected device or emulator.
#   scripts/screenshots.sh <out-dir> <en|zh-Hans> [tool ids...]
# Install the app first (./gradlew :app:installDebug). ADB=<path> and ANDROID_SERIAL=<serial> pick
# the adb binary and device. Tools run with --ez autoDemo true; the emulator always simulates
# sensors, and on a phone SIMULATE=1 adds --ez simulate true.
set -euo pipefail
out=${1:?usage: screenshots.sh <out-dir> <en|zh-Hans> [tool ids...]}
lang=${2:?language: en or zh-Hans}
shift 2
ADB=${ADB:-adb}
PKG=dev.local.physicstoolbox
ALL=(level protractor gForce gyroscope compass magnetometer barometer altimeter gps soundMeter spectrum oscilloscope
     tuner toneGenerator acousticStopwatch arRuler lightMeter colorMeter stroboscope pendulum spring friction freeFall
     vibrometer videoTracking)
if [ $# -gt 0 ]; then tools=("$@"); else tools=("${ALL[@]}"); fi
mkdir -p "$out"

case "$lang" in
  en) locale=en-US ;;
  zh-Hans) locale=zh-Hans-CN ;;
  *) echo "language must be en or zh-Hans" >&2; exit 1 ;;
esac
# Per-app language (Android 13+); the app reads it at launch.
"$ADB" shell cmd locale set-app-locales "$PKG" --locales "$locale"
# Grant the runtime permissions so the tools show their readings rather than permission cards.
for p in RECORD_AUDIO CAMERA ACCESS_FINE_LOCATION ACCESS_COARSE_LOCATION; do
  "$ADB" shell pm grant "$PKG" "android.permission.$p" 2>/dev/null || true
done
simulate=()
if [ "${SIMULATE:-0}" = 1 ]; then simulate=(--ez simulate true); fi

shot() {
  "$ADB" exec-out screencap -p > "$out/$1.png"
  echo "$out/$1.png"
}

"$ADB" shell am start -S -W -n "$PKG/.MainActivity" ${simulate[@]+"${simulate[@]}"} > /dev/null
sleep 3
shot "home-$lang"
"$ADB" shell am start -S -W -n "$PKG/.MainActivity" --es tool settings ${simulate[@]+"${simulate[@]}"} > /dev/null
sleep 3
shot "settings-$lang"
for id in "${tools[@]}"; do
  "$ADB" shell am start -S -W -n "$PKG/.MainActivity" --es tool "$id" --ez autoDemo true ${simulate[@]+"${simulate[@]}"} > /dev/null
  # Let charts fill and demos run.
  sleep "${WAIT:-4}"
  shot "$id-$lang"
done
