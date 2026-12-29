#!/usr/bin/env bash
set -euo pipefail

cd "$(dirname "$0")/.."

echo "==> ./gradlew :protocol:build"
./gradlew :protocol:build --no-daemon

echo "==> ./build-apk.sh --ci --lint"
./build-apk.sh --ci --lint

apk="$PWD/release/tvcontrol-debug.apk"
[[ -f "$apk" ]] || { echo "APK missing: $apk" >&2; exit 1; }
echo "$apk"
