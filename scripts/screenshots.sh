#!/bin/bash
# Screenshots every tool (plus the home screen) in the simulator with simulated sensors.
# Usage: scripts/screenshots.sh <output-dir> [en|zh-Hans] [tool ...]
# Needs a booted simulator and a build in build/ (see CLAUDE.md). SIM overrides the device.
set -euo pipefail
cd "$(dirname "$0")/.."

out=${1:?output directory}
lang=${2:-en}
shift $(( $# >= 2 ? 2 : $# ))
tools=("$@")
if [ ${#tools[@]} -eq 0 ]; then
    tools=(home level protractor gForce gyroscope compass magnetometer barometer altimeter gps
           soundMeter spectrum oscilloscope tuner toneGenerator acousticStopwatch
           arRuler lightMeter colorMeter stroboscope
           pendulum spring friction freeFall vibrometer videoTracking)
fi

sim=${SIM:-booted}
app=build/Build/Products/Debug-iphonesimulator/PhysicsToolbox.app
bundle=dev.local.PhysicsToolbox
mkdir -p "$out"
xcrun simctl install "$sim" "$app"

for tool in "${tools[@]}"; do
    args=(-AppleLanguages "($lang)" -AppleLocale "${lang/-/_}" -AutoDemo YES)
    [ "$tool" != home ] && args+=(-OpenTool "$tool")
    xcrun simctl launch --terminate-running-process "$sim" "$bundle" "${args[@]}" >/dev/null
    # Long enough for charts to fill and for the video lab to finish tracking.
    /bin/sleep "${WAIT:-4}"
    xcrun simctl io "$sim" screenshot "$out/$tool.png" >/dev/null 2>&1
    echo "$out/$tool.png"
done
xcrun simctl terminate "$sim" "$bundle" || true
