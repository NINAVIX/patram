#!/usr/bin/env bash
set -euo pipefail
pkg=com.patram.pdf.qa24
runner="$pkg.test/androidx.test.runner.AndroidJUnitRunner"
adb shell getprop ro.kernel.qemu | grep -q 1 || { echo "Use a dedicated emulator"; exit 1; }
run_tests() {
  local report
  report=$(adb shell am instrument -w "$@" "$runner")
  echo "$report"
  grep -Eq '^OK \([1-9][0-9]* tests?\)' <<< "$report"
}
original=$(adb shell settings get system font_scale | tr -d '\r')
restore() {
  if [[ $original == null ]]; then adb shell settings delete system font_scale
  else adb shell settings put system font_scale "$original"; fi
}
trap restore EXIT
for kind in form metadata compression; do
  for phase in seed restore; do
    adb shell am force-stop "$pkg"
    run_tests -e class com.patram.pdf.RestartTest -e phase "$phase" -e kind "$kind"
  done
done
run_tests -e notClass com.patram.pdf.RestartTest
for scale in 1.5 2.0; do
  adb shell settings put system font_scale "$scale"
  adb shell am force-stop "$pkg"
  run_tests -e class com.patram.pdf.PreviewInteractionTest -e fontScale "$scale"
done
