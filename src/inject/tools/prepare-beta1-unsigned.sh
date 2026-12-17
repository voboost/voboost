#!/usr/bin/env bash
set -euo pipefail

if [[ $# -ne 1 ]]; then
    echo "usage: prepare-beta1-unsigned.sh <output-dir>" >&2
    exit 2
fi

tools=$(cd "$(dirname "$0")" && pwd -P)
names=(
    voboost-daemon
    voboost-inject
    voboost-install
    voboost-restore
    voboost-uninstall
    voboost-selinux
    voboost.rc
    libimplant-arm64-v8a.so
    libimplant-armeabi-v7a.so
)
[[ ${#names[@]} -eq 9 ]] || exit 2
# Both entry points use the same snapshot, checks and exclusive writer. Pass
# the product caller (not this wrapper) for the single-run handoff.
node "$tools/prepare-beta1-unsigned.ts" "$1" --shell "$PPID" "${names[@]}"
echo "prepare-beta1-unsigned: exported ${#names[@]} flat unsigned native artifacts"
