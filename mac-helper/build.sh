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
# The release workflow stamps the version from the tag. For tests, GEPPETTO_HELPER_VERSION does.
[ -z "${GEPPETTO_HELPER_VERSION:-}" ] ||
    plutil -replace CFBundleShortVersionString -string "$GEPPETTO_HELPER_VERSION" "$APP/Contents/Info.plist"
printf 'APPL????' > "$APP/Contents/PkgInfo"
cp Resources/MenuBarIcon.svg "$APP/Contents/Resources/MenuBarIcon.svg"

# actool turns the Icon Composer file into Assets.car (macOS 26 and later) and AppIcon.icns (older
# versions). It comes with Xcode 26 and later, not with the command line tools alone. Give it full
# paths: its background process can remember another directory and write the files there.
if xcrun --find actool >/dev/null 2>&1; then
    PARTIAL="$(mktemp -t geppetto-icon)"
    xcrun actool "$PWD/Resources/AppIcon.icon" --compile "$PWD/$APP/Contents/Resources" \
        --platform macosx --minimum-deployment-target 13.0 \
        --app-icon AppIcon --output-partial-info-plist "$PARTIAL" --warnings --errors
    rm -f "$PARTIAL"
    for f in Assets.car AppIcon.icns; do
        [ -f "$APP/Contents/Resources/$f" ] || { echo "actool did not make $f" >&2; exit 1; }
    done
else
    echo "warning: no actool, so the app gets the generic icon. Install Xcode 26 or later." >&2
fi

# macOS ties the Accessibility permission and firewall rules to the signature. An ad hoc
# signature changes with every build, so each rebuild needs them granted again. Set
# GEPPETTO_HELPER_IDENTITY to a Developer ID (the one Spectre uses) to keep them across builds:
#   GEPPETTO_HELPER_IDENTITY="Developer ID Application: Sebastiano Poggi (PVDFPZ5D64)" ./build.sh
# An app built elsewhere can be signed again on the Mac that holds the identity with
# ./sign.sh "path/to/Geppetto Helper.app".
"$(dirname "$0")/sign.sh" "$APP"
echo "Built $APP"
