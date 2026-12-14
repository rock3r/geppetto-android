#!/bin/sh
# SPDX-License-Identifier: Apache-2.0
# Builds "Geppetto Helper.app" in mac-helper/build, signed ad hoc for local development.
# Release builds (Developer ID, hardened runtime, notarization) are described in docs/HELPER.md.
#
#   ./build.sh            native architecture, release configuration
#   ./build.sh --universal  arm64 and x86_64 (needs a full Xcode)
set -eu

cd "$(dirname "$0")"
APP="build/Geppetto Helper.app"

if [ "${1:-}" = "--universal" ]; then
    swift build -c release --arch arm64 --arch x86_64
    BIN="$(swift build -c release --arch arm64 --arch x86_64 --show-bin-path)/GeppettoHelper"
else
    swift build -c release
    BIN="$(swift build -c release --show-bin-path)/GeppettoHelper"
fi

rm -rf "$APP"
mkdir -p "$APP/Contents/MacOS" "$APP/Contents/Resources"
cp "$BIN" "$APP/Contents/MacOS/GeppettoHelper"
cp Resources/Info.plist "$APP/Contents/Info.plist"
printf 'APPL????' > "$APP/Contents/PkgInfo"

# Ad hoc signature. macOS ties the Accessibility permission to the bundle ID and the signature,
# so a rebuilt ad hoc app may need the permission again.
codesign --force --sign - --identifier dev.sebastiano.geppetto.helper --options runtime "$APP"
codesign --verify --strict "$APP"
echo "Built $APP"
