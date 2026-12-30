#!/bin/bash
# Build the signed app from main and publish it as a GitHub release.
set -euo pipefail
cd "$(dirname "$0")/.."

fail() { echo "$1" >&2; exit 1; }

git fetch -q origin main --tags
[ -z "$(git status --porcelain)" ] || fail "Commit or remove the local changes first."
[ "$(git rev-parse HEAD)" = "$(git rev-parse origin/main)" ] || fail "Check out origin/main first."
[ -f "$HOME/.config/simple-gps-recorder/signing.properties" ] || fail "The signing key is missing."

version=$(sed -n 's/.*versionName = "\(.*\)"/\1/p' app/build.gradle.kts)
tag="v$version"
! git rev-parse -q --verify "refs/tags/$tag" >/dev/null || fail "$tag already exists. Raise versionCode and versionName."

./gradlew testDebugUnitTest lintDebug assembleRelease
apk="app/build/outputs/apk/release/simple-gps-recorder-$version.apk"
cp app/build/outputs/apk/release/app-release.apk "$apk"

gh release create "$tag" "$apk" --target "$(git rev-parse HEAD)" --title "$version" --generate-notes
