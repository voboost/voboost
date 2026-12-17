#!/usr/bin/env bash
set -euo pipefail

if [[ $# -ne 2 ]]; then
    echo "usage: local-beta1-ci.sh <workspace-root> <output-plan.tsv>" >&2
    exit 2
fi

workspace_root=$1
output=$2
product=$(cd "$(dirname "$0")/.." && pwd -P)
[[ $(cd "$workspace_root" && pwd -P) == "${product%/*}" ]] || { echo "foreign workspace" >&2; exit 2; }
[[ ! -e "$output" && ! -L "$output" ]] || exit 2
temporary=$(mktemp "${output}.tmp.XXXXXXXX")
trap 'rm -f -- "$temporary"' EXIT HUP INT TERM

record_artifact() {
    local component=$1
    local path=$2
    if [[ -f "$path" ]]; then
        local size digest
        size=$(stat -f %z "$path" 2>/dev/null || stat -c %s "$path")
        digest=$(shasum -a 256 "$path" | cut -d ' ' -f1)
        printf 'artifact\t%s\t%s\t%s\t%s\n' "$component" "$path" "$size" "$digest" >>"$temporary"
    else
        printf 'artifact-missing\t%s\t%s\t-\t-\n' "$component" "$path" >>"$temporary"
    fi
}

verify_wire_fixture_mirror() {
    local component=$1
    local mirror=$2
    local producer="$product/release/fixtures/wire"
    local expected_count=0 actual_count name digest
    local -a expected=(
        installed-healthy.json
        installed-unknown-no-version.json
        operation-install-complete.json
        SHA256SUMS
        startup-mode-hidden.json
        status-interface.json
        status-none.json
        uninstall-absence.json
    )

    [[ -d "$mirror" ]] || {
        echo "$component wire fixture mirror is missing: $mirror" >&2
        exit 1
    }
    actual_count=$(find "$mirror" -mindepth 1 -maxdepth 1 | wc -l | tr -d ' ')
    expected_count=${#expected[@]}
    [[ "$actual_count" == "$expected_count" ]] || {
        echo "$component wire fixture mirror has $actual_count entries; expected $expected_count" >&2
        exit 1
    }
    for name in "${expected[@]}"; do
        [[ -f "$producer/$name" && -f "$mirror/$name" ]] || {
            echo "$component wire fixture is missing: $name" >&2
            exit 1
        }
        cmp "$producer/$name" "$mirror/$name" || {
            echo "$component wire fixture differs from product authority: $name" >&2
            exit 1
        }
    done
    digest=$(shasum -a 256 "$producer/SHA256SUMS" | cut -d ' ' -f1)
    printf 'wire-corpus\t%s\t%s\t%s\n' "$component" "$mirror" "$digest" >>"$temporary"
}

printf 'schema\t2\nrelease\t1.0.0-beta1\nmode\tlocal-plan-no-publication\n' >"$temporary"
printf 'builder\tlocal-ephemeral\trelease/build-local-beta1.sh\n' >>"$temporary"
verify_wire_fixture_mirror inject "$product/src/inject/test/fixtures/wire"
verify_wire_fixture_mirror installer "$product/src/installer/src-tauri/tests/fixtures/wire"
node "$product/tools/release/local-source-admission.ts" row "$workspace_root" >>"$temporary"

record_artifact app "$product/src/app/build/outputs/apk/release/voboost-app.apk"
record_artifact app "$product/src/app/build/outputs/apk/release/voboost-app-evidence.json"
record_artifact agents "$product/src/agents/build/agents-bundle/agents.json"
record_artifact agents "$product/src/agents/build/agents-bundle/agents.json.sig"
record_artifact agents "$product/src/agents/build/agents-bundle/agent-common.dex"
if [[ -d "$product/src/agents/build/agents-bundle" ]]; then
    while IFS= read -r -d '' module; do record_artifact agents "$module"; done < <(find "$product/src/agents/build/agents-bundle" -maxdepth 1 -type f -name 'agent-*.dex' ! -name 'agent-common.dex' -print0 | sort -z)
fi
record_artifact inject "$product/src/inject/target/aarch64-linux-android/release/voboost-daemon"
record_artifact inject "$product/src/inject/target/aarch64-linux-android/release/voboost-install"
record_artifact inject "$product/src/inject/target/aarch64-linux-android/release/voboost-restore"
record_artifact inject "$product/src/inject/target/aarch64-linux-android/release/voboost-uninstall"
record_artifact inject "$product/src/inject/dist/selinux/arm64-v8a/voboost-selinux"
record_artifact inject "$product/src/inject/config/voboost.rc"
record_artifact inject "$product/src/inject/dist/payload/arm64-v8a/libimplant.so"
record_artifact inject "$product/src/inject/dist/payload/armeabi-v7a/libimplant.so"
record_artifact installer "$product/src/installer/src-tauri/target/release/voboost-installer"
record_artifact product "$product/release-output/voboost.json"
record_artifact product "$product/release-output/voboost.json.sig"

printf '%s\n' \
    $'stage\t1\tlocal ephemeral beta1 build' \
    $'stage\t2\tlocal vehicle gate over exact ephemeral bytes' \
    $'stage\t3\tverifiable uninstall and clean-state receipt' \
    $'stage\t4\tplan product commit against passed local bytes' \
    $'stage\t5\tcommit exact snapshot tree and push source only after local vehicle pass' \
    $'stage\t6\tbeta1-ci from exact product SHA and local delivery evidence' \
    $'stage\t7\tdownload exact CI artifact IDs and verify hashes' \
    $'stage\t8\tclean CI vehicle gate plus uninstall and clean-state receipt' \
    $'stage\t9\tseparate publication decision without rebuild or resign' \
    $'blocked\tsource-push\trequires passed local build vehicle uninstall clean-state evidence and a commit with the recorded tree' \
    $'blocked\tlocal-build\trequires successful build-local-beta1.sh evidence' \
    $'ready\truntime-readiness\tintegrated Android 9 gateway passed; local vehicle gate remains required' \
    $'blocked\ttag\tmanual protected publication gate' \
    $'blocked\tgithub-release\tmanual protected publication gate' \
    $'blocked\tchannel-update\tmanual protected publication gate' >>"$temporary"

mv "$temporary" "$output"
trap - EXIT HUP INT TERM
