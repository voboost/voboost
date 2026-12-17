#!/usr/bin/env bash
# Local development packaging for macOS ONLY.
#
# Reuses the one full closure constructor (tools/release/build-closure.ts, the
# same mechanism CI uses, including the required QNX cluster set) and then packs
# the development installer DMG with the existing offline packager, reopening
# it with hdiutil. The result is signed by the explicit local test authority and
# is not a release: publication and the OTA channel are separate fail-closed
# CI authorities (beta1-publication.yml) and are never reachable from here.
# The full platform matrix (macos/windows/linux packages) is CI-only.
set -euo pipefail
umask 077

if [[ $# -ne 3 ]]; then
    echo "usage: build-local-installer.sh <workspace-root> <retained-authority-directory> <new-output-directory>" >&2
    exit 2
fi
[[ "$(uname -s)" == Darwin ]] || {
    echo "local packaging is macOS-only; windows and linux packages are built by CI only" >&2
    exit 2
}
product=$(cd "$(dirname "$0")/.." && pwd -P)
exec node "$product/tools/release/local-installer.ts" "$@"
