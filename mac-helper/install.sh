#!/bin/bash
# SPDX-License-Identifier: Apache-2.0
# Builds Geppetto Helper, signs it with Developer ID, has Apple notarize it, and installs it in
# /Applications in place of the running copy. It must be that folder: Vanilla 3 on macOS 27 hides the
# menu bar icons of apps that run from anywhere else, ~/Applications included. It uses the same two settings as Spectre, from
# ~/.gradle/gradle.properties:
#
#   compose.desktop.mac.signing.identity=Developer ID Application: Example Developer (TEAMID)
#   compose.desktop.mac.notarization.keychainProfile=<notary-profile>
#
# APPLE_DEVELOPER_IDENTITY and APPLE_NOTARY_KEYCHAIN_PROFILE replace them when set. Run it in
# Terminal on the Mac itself: over SSH the login keychain is locked, so signing fails.
#
#   ./install.sh             build, sign, notarize and install
#   ./install.sh --zip-only  the same without installing
#
# Both leave build/Geppetto-Helper.zip. Android builds on the same computer put it in the app, which
# then offers it to Macs (docs/HELPER.md). GEPPETTO_HELPER_VERSION gives the app another version, to
# test updates.
set -euo pipefail
cd "$(dirname "$0")"
APP="$PWD/build/Geppetto Helper.app"
DEST="${GEPPETTO_HELPER_FOLDER:-/Applications}/Geppetto Helper.app"
OLD="$HOME/Applications/Geppetto Helper.app"   # where earlier versions of this script put it
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT

property() {
    local file="$HOME/.gradle/gradle.properties"
    [ ! -f "$file" ] || awk -v key="$1=" 'index($0, key) == 1 { v = substr($0, length(key) + 1) } END { print v }' "$file"
}
IDENTITY="${APPLE_DEVELOPER_IDENTITY:-$(property compose.desktop.mac.signing.identity)}"
PROFILE="${APPLE_NOTARY_KEYCHAIN_PROFILE:-$(property compose.desktop.mac.notarization.keychainProfile)}"
if [ -z "$IDENTITY" ] || [ -z "$PROFILE" ]; then
    echo "Set the signing identity and the notary profile first. See the top of this script." >&2
    exit 1
fi

./build.sh
if ! GEPPETTO_HELPER_IDENTITY="$IDENTITY" ./sign.sh "$APP"; then
    echo "Signing failed. Run this in Terminal on the Mac itself, with the login keychain unlocked." >&2
    exit 1
fi

echo "Sending the app to Apple for notarization. This often takes a few minutes."
ditto -c -k --keepParent "$APP" "$WORK/helper.zip"
xcrun notarytool submit "$WORK/helper.zip" --keychain-profile "$PROFILE" --timeout 30m --wait 2>&1 | tee "$WORK/notary.log" || true
if ! grep -q 'status: Accepted' "$WORK/notary.log"; then
    echo "Apple did not accept the app. The installed copy is unchanged." >&2
    exit 1
fi
xcrun stapler staple "$APP"
xcrun stapler validate "$APP"
codesign --verify --deep --strict "$APP"
spctl --assess --type execute --verbose=2 "$APP"

rm -f build/Geppetto-Helper.zip
ditto -c -k --keepParent "$APP" build/Geppetto-Helper.zip
echo "Made $PWD/build/Geppetto-Helper.zip"
[ "${1:-}" != "--zip-only" ] || exit 0

# Copy the new app next to the old one first, so that a failed copy leaves the old one in place.
NEW="$DEST.new"
rm -rf "$NEW"
ditto "$APP" "$NEW"
running() { pgrep -U "$(id -u)" -f "^($DEST|$OLD)/Contents/MacOS/GeppettoHelper" || true; }
for pid in $(running); do kill "$pid"; done
for _ in 1 2 3 4 5 6 7 8 9 10; do [ -n "$(running)" ] || break; sleep 0.5; done
if [ -n "$(running)" ]; then
    rm -rf "$NEW"
    echo "The old helper did not quit. Quit it from its menu, then run this again." >&2
    exit 1
fi
rm -rf "$DEST" "$OLD"
mv "$NEW" "$DEST"
open "$DEST"
echo "Installed and started $DEST"
