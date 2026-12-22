#!/usr/bin/env bash
set -euo pipefail
apk=app/build/outputs/apk/release/app-release.apk
aab=app/build/outputs/bundle/release/app-release.aab
tools="${ANDROID_HOME:?ANDROID_HOME gerekli}/build-tools/36.0.0"
mkdir -p qa-output
{
  echo "APK size: $(wc -c < "$apk") bytes"
  echo "AAB size: $(wc -c < "$aab") bytes"
  for f in "$apk" "$aab"; do
    test "$(wc -c < "$f")" -lt 3000000
    sha256sum "$f"
  done
  "$tools/apksigner" verify --print-certs "$apk"
  jarsigner -verify "$aab"
  permissions=$("$tools/aapt" dump permissions "$apk")
  echo "$permissions"
  if echo "$permissions" | grep -E 'android.permission.(INTERNET|CAMERA|RECORD_AUDIO|ACCESS_FINE_LOCATION|ACCESS_COARSE_LOCATION|BODY_SENSORS)'; then
    echo "Forbidden permission found"; exit 1
  fi
  echo "Size, signing and permission checks passed."
} | tee qa-output/build-report.txt
cp "$apk" qa-output/alarm-stage1-qa.apk
cp "$aab" qa-output/alarm-stage1-qa.aab
