# Shared gates for workflows on Ubuntu. Call under bash with set -euo pipefail.

check_build_run() {
    local run=$1 run_id=$2 commit=$3 repository=$4
    jq -e --arg id "$run_id" --arg commit "$commit" --arg repository "$repository" '
        (.id | tostring) == $id and .status == "completed" and .conclusion == "success"
        and .event == "workflow_dispatch" and .head_branch == "main"
        and .path == ".github/workflows/beta1-build.yml"
        and .head_repository.full_name == $repository and .head_sha == $commit
        and .run_attempt == 1
    ' "$run" >/dev/null || {
        echo 'Expected a successful fresh beta1-build.yml dispatch on exact product main' >&2
        return 1
    }
}

check_build_artifact() {
    local metadata=$1 id=$2 run_id=$3 name=$4 digest=$5
    jq -e --arg id "$id" --arg run "$run_id" --arg name "$name" --arg digest "$digest" '
        (.id | tostring) == $id and (.workflow_run.id | tostring) == $run
        and .name == $name and .expired == false and .digest == $digest
    ' "$metadata" >/dev/null || {
        echo "Artifact $id is not the exact $name from build run $run_id" >&2
        return 1
    }
}

payload_sha256() {
    tar --sort=name --mtime='UTC 1970-01-01' --owner=0 --group=0 --numeric-owner -C "$1" -cf - . | sha256sum | cut -d ' ' -f1
}

download_build_artifact() {
    local directory=$1 id=$2 run_id=$3 name=$4 digest=$5 payload=$6
    [[ "$id" =~ ^[1-9][0-9]*$ && "$run_id" =~ ^[1-9][0-9]*$ && "$digest" =~ ^sha256:[0-9a-f]{64}$ && "$payload" =~ ^[0-9a-f]{64}$ ]]
    gh api "repos/$GITHUB_REPOSITORY/actions/artifacts/$id" > "$directory-meta.json"
    check_build_artifact "$directory-meta.json" "$id" "$run_id" "$name" "$digest"
    gh api "repos/$GITHUB_REPOSITORY/actions/artifacts/$id/zip" > "$directory.zip"
    test "sha256:$(sha256sum "$directory.zip" | cut -d ' ' -f1)" = "$digest"
    mkdir "$directory"
    unzip -q "$directory.zip" -d "$directory"
    test "$(payload_sha256 "$directory")" = "$payload"
}

check_installer_files() (
    local directory=$1
    shift
    shopt -s dotglob nullglob
    local entries=("$directory"/*) entry
    test "${#entries[@]}" = "$#" || return 1
    for entry in "$@"; do
        test -f "$directory/$entry" && test ! -L "$directory/$entry" && test -s "$directory/$entry" || return 1
    done
)

check_installer_set() {
    check_installer_files "$1" voboost-installer-1.0.0-beta1-{arm64,x86_64}.dmg \
        voboost-installer-1.0.0-beta1.exe voboost-installer-1.0.0-beta1.tar.bz2
}

check_publication_roots() {
    # CI-only build roots cannot stand in for the separately provisioned publication trust.
    jq -e --slurpfile build release/beta1-build-public-roots.json '
        .state == "provisioned" and (
            .roots as $trusted | $build[0] as $ci |
            $trusted.androidCertificateSha256 == $ci.androidCertificateSha256
            and $trusted.agentCatalogPublicKeyHex == $ci.roots["agent-catalog"]
            and $trusted.productPublicKeyHex == $ci.roots.product
            and $trusted.nativeExecutablePublicKeyHex == $ci.roots["native-executable"]
            and $trusted.restorePublicKeyHex == $ci.roots.restore
        )
    ' release/1.0.0-beta1-trust.json >/dev/null || {
        echo 'Publication trust is unprovisioned or differs from the build authority' >&2
        return 1
    }
}

check_build_receipt() {
    local receipt=$1 product_sha=$2 definition_sha=$3 certificate=$4
    jq -e --arg product "$product_sha" --arg definition "$definition_sha" --arg cert "$certificate" '
        .schemaVersion == 2 and .kind == "source-build" and .profile == "machine"
        and .sourceMode == "exact-source" and .agentSet == "release" and .release == "1.0.0-beta1"
        and .definitionSha256 == $definition and .androidCertificateSha256 == $cert
        and (.sources | type == "array" and length == 1)
        and .sources[0].name == "product" and .sources[0].head == $product and .sources[0].clean == true
    ' "$receipt" >/dev/null || {
        echo 'Expected an exact-source machine/release build receipt for this product commit' >&2
        return 1
    }
}

check_channel_manifest() {
    local channel=$1 manifest_sha=$2 manifest_size=$3
    jq -e --arg sha "$manifest_sha" --arg size "$manifest_size" '
        .releaseIdentity == "1.0.0-beta1" and .manifestSha256 == $sha
        and (.manifestSize | tostring) == $size
    ' "$channel" >/dev/null || {
        echo 'Channel does not identify the admitted beta1 manifest' >&2
        return 1
    }
}

release_cli() {
    cargo run --manifest-path release/Cargo.toml --locked -- "$@"
}

verify_release_closure() {
    local closure=$1 product_key=$2
    release_cli verify-product-closure "$closure" "$product_key"
    test "$(jq -r .releaseIdentity "$closure/voboost.json")" = 1.0.0-beta1
    release_cli verify-release-inject-profile "$closure/voboost-inject"
    node --input-type=module - "$closure" <<'NODE'
import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { verifyProfileMarkers } from './tools/release/closure-steps.ts';
verifyProfileMarkers('machine', (file) => readFileSync(join(process.argv[2], file)));
NODE
}

verify_final_closure() {
    local closure=$1 work=$2 certificate=$3 definition=$4 role file
    verify_release_closure "$closure" "$work/product.pub"
    release_cli verify-file "$work/agent-catalog.pub" "$closure/agents.json" "$closure/agents.json.sig"
    release_cli verify-restore "$definition" "$closure/voboost.json" "$closure" "$work/restore.pub"
    release_cli inspect-apk "$definition" "$closure" "$ANDROID_SDK_ROOT" "$work/apk-evidence.json"
    test "$(jq -r .certificateSha256 "$work/apk-evidence.json")" = "$certificate"
    release_cli verify-apk-product-root "$closure/voboost-app.apk" "$work/product.pub"
    for role in daemon inject install restore uninstall selinux; do
        file="$closure/voboost-$role"
        release_cli verify-native-executable "$role" "$work/native-executable.pub" "$file"
        release_cli verify-embedded-root "$work/native-executable.pub" "$file"
    done
    release_cli verify-native-executable daemon "$work/native-executable.pub" "$closure/voboost-cluster-daemon"
    for role in agent-catalog product native-executable restore; do
        release_cli verify-embedded-root "$work/$role.pub" "$closure/voboost-cluster-daemon"
    done
    for role in agent-catalog product; do
        for file in voboost-inject voboost-install; do
            release_cli verify-embedded-root "$work/$role.pub" "$closure/$file"
        done
    done
    release_cli verify-embedded-root "$work/agent-catalog.pub" "$closure/voboost-daemon"
    release_cli verify-embedded-root "$work/product.pub" "$closure/voboost-restore"
    for file in voboost-inject voboost-install voboost-restore voboost-uninstall; do
        release_cli verify-embedded-root "$work/restore.pub" "$closure/$file"
    done
    release_cli verify-uninstall-signer "$closure/voboost-uninstall" "$closure/voboost-app.apk"
}

# Use fresh runner storage, never an authored historical v1 snapshot.
resolve_product_definition() {
    node tools/release/release-identity.ts release/version.toml "$RUNNER_TEMP/inputs" > "$RUNNER_TEMP/resolved.json"
    jq -e --arg commit "$GITHUB_SHA" --arg tree "$(git rev-parse HEAD^{tree})" '
        .release == "1.0.0-beta1" and .source.commit == $commit and .source.tree == $tree
    ' "$RUNNER_TEMP/resolved.json" >/dev/null
    source_definition_sha=$(jq -er .sha256 "$RUNNER_TEMP/resolved.json")
    product_tree=$(jq -er .source.tree "$RUNNER_TEMP/resolved.json")
}
