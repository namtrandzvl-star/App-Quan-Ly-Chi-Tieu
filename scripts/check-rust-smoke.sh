#!/usr/bin/env bash
set -euo pipefail
result=$(mktemp)
trap 'rm -f "$result"' EXIT

preview=vn.namtran.chitieu.preview
apk=rust-app/build/outputs/apk/debug/rust-app-debug.apk
test_apk=rust-app/build/outputs/apk/androidTest/debug/rust-app-debug-androidTest.apk
sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:?Set ANDROID_HOME or ANDROID_SDK_ROOT}}"
aapt="$sdk/build-tools/35.0.0/aapt"

require_package() {
    local badging
    badging=$("$aapt" dump badging "$1")
    if ! grep -F "package: name='$2' " <<<"$badging" >/dev/null; then
        echo "Unexpected package in $1. Build with -PrustPreview=true." >&2
        return 1
    fi
}

require_package "$apk" "$preview"
require_package "$test_apk" "$preview.test"
adb install -r -t "$apk"
adb install -r -t "$test_apk"
adb shell pm grant "$preview" android.permission.POST_NOTIFICATIONS
adb shell cmd notification allow_listener "$preview/vn.namtran.chitieu.BankNotificationListener"
adb shell am instrument -w -r "$preview.test/vn.namtran.chitieu.RustSmokeInstrumentation" | tr -d '\r' | tee "$result"
grep -Fx "Rust smoke: PASS" "$result"
grep -Fx "INSTRUMENTATION_CODE: -1" "$result"
