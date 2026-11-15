#!/usr/bin/env bash
# Boots the AOSP emulator image (no Google APIs) and waits until Android is up.
# Screenshots are taken with `adb exec-out screencap -p`, as in the README.
set -euo pipefail
cd "$(dirname "$0")/.."
ENV="$PWD/.build-env"
export ANDROID_HOME="$ENV/android-sdk"
export ANDROID_SDK_ROOT="$ANDROID_HOME"
export ANDROID_PREFS_ROOT="$ENV/home"
export ANDROID_USER_HOME="$ENV/home"
export ANDROID_AVD_HOME="$ENV/avd"
export TMPDIR="$ENV/tmp"
ADB="$ANDROID_HOME/platform-tools/adb"
PORT=${EMULATOR_PORT:-5556}

if "$ADB" -s "emulator-$PORT" shell getprop sys.boot_completed 2>/dev/null | grep -q 1; then
  echo "== already running on emulator-$PORT"
  exit 0
fi

"$ANDROID_HOME/emulator/emulator" -avd mymemos \
  -no-window -no-audio -no-boot-anim -no-snapshot \
  -gpu swiftshader_indirect -memory 3072 -cores 4 -port "$PORT" \
  >"$ENV/emulator.log" 2>&1 &

for _ in $(seq 1 120); do
  if "$ADB" -s "emulator-$PORT" shell getprop sys.boot_completed 2>/dev/null | grep -q 1; then
    "$ADB" -s "emulator-$PORT" shell input keyevent 82 >/dev/null 2>&1 || true
    echo "== booted: emulator-$PORT"
    exit 0
  fi
  sleep 2
done

echo "emulator did not boot; see $ENV/emulator.log" >&2
tail -20 "$ENV/emulator.log" >&2
exit 1
