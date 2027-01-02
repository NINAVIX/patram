#!/usr/bin/env bash
set -euo pipefail
pkg=com.patram.pdf.qa24
runner="$pkg.test/androidx.test.runner.AndroidJUnitRunner"
adb shell getprop ro.kernel.qemu | grep -q 1 || { echo "Use a dedicated emulator"; exit 1; }
mkdir -p qa-reports
run_tests() {
  local path="qa-reports/$1.txt"
  shift
  adb shell am instrument -w -r "$@" "$runner" | tr -d '\r' | tee "$path" || return 1
  grep -Eq '^OK \([1-9][0-9]* tests?\)' "$path" || return 1
  grep -q '^INSTRUMENTATION_CODE: -1' "$path"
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
    run_tests "$kind-$phase" -e class com.patram.pdf.RestartTest -e phase "$phase" -e kind "$kind"
  done
done
# Start WebView and the print spooler without any editor windows from the menu sweep.
web='com.patram.pdf.MenuTest#offlineWebPageReachesSystemPdfPreview'
adb shell am force-stop "$pkg"
if ! run_tests web -e class "$web"; then
  # Only retry when the system, not the preview, owned focus at timeout.
  grep -Eq 'Timed out waiting for one rendered web page active=(android|none) window=' qa-reports/web.txt || exit 1
  mv qa-reports/web.txt qa-reports/web-first-attempt.txt
  adb shell dumpsys window windows | grep -E 'mCurrentFocus|mFocusedApp' || true
  adb logcat -d -t 300 -s AndroidRuntime:E ActivityManager:W PrintSpooler:W || true
  adb shell am force-stop "$pkg"
  adb shell am force-stop com.android.printspooler
  adb shell input keyevent HOME
  run_tests web -e class "$web"
fi
adb shell am force-stop "$pkg"
run_tests core -e notClass "com.patram.pdf.RestartTest,$web"
cat qa-reports/web.txt qa-reports/core.txt > qa-reports/suite.txt
python3 scripts/check-tool-results.py qa-reports/suite.txt
for scale in 1.5 2.0; do
  adb shell settings put system font_scale "$scale"
  adb shell am force-stop "$pkg"
  run_tests "font-$scale" -e class com.patram.pdf.PreviewInteractionTest -e fontScale "$scale"
done
