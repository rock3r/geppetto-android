#!/bin/bash
# SPDX-License-Identifier: Apache-2.0
# Signs Geppetto Helper.app. Uses GEPPETTO_HELPER_IDENTITY when set (a Developer ID keeps the
# firewall and Accessibility grants across builds), otherwise an ad hoc signature.
set -euo pipefail
APP="${1:?usage: sign.sh path/to/Geppetto\ Helper.app}"
IDENTITY="${GEPPETTO_HELPER_IDENTITY:--}"
if [ "$IDENTITY" = "-" ]; then
    codesign --force --sign - --identifier dev.sebastiano.geppetto.helper --options runtime "$APP"
else
    codesign --force --sign "$IDENTITY" --identifier dev.sebastiano.geppetto.helper --options runtime --timestamp "$APP"
fi
codesign --verify --strict "$APP"
