#!/usr/bin/env bash
set -euo pipefail
apk=app/build/outputs/apk/release/app-release.apk
aab=app/build/outputs/bundle/release/app-release.aab
tools="${ANDROID_HOME:?ANDROID_HOME gerekli}/build-tools/36.0.0"
mkdir -p qa-output
{
  echo "Build commit: $(git rev-parse HEAD)"
  echo "Build tree: $(git rev-parse HEAD^{tree})"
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
  actual_perms=$(echo "$permissions" | grep -E '^uses-permission' | LC_ALL=C sort || true)
  expected_perms=$(printf "%s\n" \
    "uses-permission: name='android.permission.FOREGROUND_SERVICE'" \
    "uses-permission: name='android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK'" \
    "uses-permission: name='android.permission.POST_NOTIFICATIONS'" \
    "uses-permission: name='android.permission.RECEIVE_BOOT_COMPLETED'" \
    "uses-permission: name='android.permission.SCHEDULE_EXACT_ALARM'" \
    "uses-permission: name='android.permission.USE_FULL_SCREEN_INTENT'" \
    "uses-permission: name='android.permission.VIBRATE'" \
    "uses-permission: name='android.permission.WAKE_LOCK'" | LC_ALL=C sort)
  if ! diff -u <(printf "%s\n" "$expected_perms") <(printf "%s\n" "$actual_perms"); then
    echo "APK permission allowlist mismatch"; exit 1
  fi
  python3 - "$aab" <<'PYTHON'
import re, sys, zipfile
expected = {
    "android.permission.FOREGROUND_SERVICE",
    "android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK",
    "android.permission.POST_NOTIFICATIONS",
    "android.permission.RECEIVE_BOOT_COMPLETED",
    "android.permission.SCHEDULE_EXACT_ALARM",
    "android.permission.USE_FULL_SCREEN_INTENT",
    "android.permission.VIBRATE",
    "android.permission.WAKE_LOCK",
}
with zipfile.ZipFile(sys.argv[1]) as z:
    raw = z.read("base/manifest/AndroidManifest.xml").decode("latin1")
found = set(re.findall(r"android\.permission\.[A-Z0-9_]+", raw))
if found != expected:
    print(f"AAB permission allowlist mismatch: expected={sorted(expected)} found={sorted(found)}")
    sys.exit(1)
print(f"AAB permission allowlist verified: {sorted(found)}")
PYTHON
  echo "Size, signing and strict permission allowlist checks passed."
} | tee qa-output/build-report.txt
cp "$apk" qa-output/alarm-qa.apk
cp "$aab" qa-output/alarm-qa.aab
