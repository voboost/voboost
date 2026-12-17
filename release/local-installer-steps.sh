# Private shell steps called by the Node checkout owner. No standalone mode.
set -euo pipefail
umask 077
product=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd -P)
installer="$product/src/installer"
workspace_root=$1 keys=$2 output=$3 work=$3.work bundle=$4
release_cli=(cargo run --manifest-path "$product/release/Cargo.toml" --locked --offline --)

validate_local_inputs() {
    source "$product/release/local-build-paths.sh"
    canonical_new_durable_path "$workspace_root" "$output" output >/dev/null
    canonical_new_durable_path "$workspace_root" "$work" work >/dev/null
    validate_local_test_authority "$workspace_root" "$keys" >/dev/null
}

prepare_local_inputs() {
    mkdir "$work/package"

    # Freeze the product-owned definition before any component build.
    node "$product/tools/release/installer-version.ts" "$product/release/version.toml" "$work/inputs" > "$work/installer-version.json"
    product_version=$(jq -er .productVersion "$work/installer-version.json")
    definition="$work/inputs/$product_version.toml"
    node "$product/tools/release/release-identity.ts" --verify "$definition" > "$work/source.json"

    "$product/release/local-beta1-ci.sh" "$workspace_root" "$work/snapshot-before.tsv"
    node "$product/tools/release/local-source-admission.ts" capture "$workspace_root" "$work/sources-before.json"
    "${release_cli[@]}" check-definition "$definition"
}

package_local_installer() {
    product_version=$(jq -er .productVersion "$work/installer-version.json")
    definition="$work/inputs/$product_version.toml"
    # The scenario of build-local-beta1.sh (no QNX steps, closure below
    # required_inventory) is explicitly not used as success: require the same
    # closure inventory the CI closure must satisfy.
    for file in voboost-cluster-daemon voboost-cluster-startup.sh libvoboost-cluster-inject.so libvoboost-runtime-cluster.so libagent-font-cyrillic.so; do
        [[ -f "$bundle/closure/$file" ]] || { echo "closure is missing the required QNX artifact: $file" >&2; exit 1; }
    done

    # Reopen the published closure bytes and verify them again.
    mkdir "$work/reopened-closure"
    cp -R "$bundle/closure/." "$work/reopened-closure/"
    mkdir "$work/no-packages"
    node "$product/tools/beta1-evidence.ts" inventory "$bundle/closure" "$work/no-packages" "$work/closure-inventory.json"
    node "$product/tools/beta1-evidence.ts" inventory "$work/reopened-closure" "$work/no-packages" "$work/reopened-closure-inventory.json"
    cmp "$work/closure-inventory.json" "$work/reopened-closure-inventory.json"
    "${release_cli[@]}" verify-product-closure "$work/reopened-closure" "$keys/product.pub"
    "${release_cli[@]}" verify-apk-product-root "$work/reopened-closure/voboost-app.apk" "$keys/product.pub"

    # Development package: one universal macOS DMG from the verified closure.
    (
        cd "$installer"
        VOBOOST_PRODUCT_VERSION="$product_version" \
        VOBOOST_PRODUCT_MANIFEST_PUBLIC_KEY_PEM="$keys/product.pem" \
        VOBOOST_RESTORE_PUBLIC_KEY_PEM="$keys/restore.pem" \
        VOBOOST_NATIVE_EXECUTABLE_PUBLIC_KEY_PEM="$keys/native-executable.pem" \
        VOBOOST_PRODUCT_MANIFEST_ROLE_FIXTURE_SIGNATURE="$keys/fixtures/release-catalog.sig" \
        VOBOOST_RESTORE_ROLE_FIXTURE_SIGNATURE="$keys/fixtures/restore.sig" \
        VOBOOST_NATIVE_EXECUTABLE_ROLE_FIXTURE_SIGNATURE="$keys/fixtures/native-executable.sig" \
            scripts/build-macos-universal-app.sh "$work/universal-app/Voboost Installer.app"
    )

    dmg="$work/package/voboost-installer-$product_version.dmg"
    node "$installer/src/build/offline-package.ts" build-mac-dmg \
        "$work/universal-app/Voboost Installer.app" "$bundle/closure" \
        "$keys/product.pem" "$keys/fixtures/release-catalog.sig" \
        "$keys/fixtures/restore.sig" "$keys/fixtures/native-executable.sig" \
        "$dmg"
    hdiutil verify "$dmg" >/dev/null

    # The product sources must be unchanged by packaging.
    "$product/release/local-beta1-ci.sh" "$workspace_root" "$work/snapshot-after.tsv"
    node "$product/tools/release/local-source-admission.ts" capture "$workspace_root" "$work/sources-after.json"
    cmp "$work/sources-before.json" "$work/sources-after.json"
    diff <(sed -n '/^repository\t/p' "$work/snapshot-before.tsv") <(sed -n '/^repository\t/p' "$work/snapshot-after.tsv")

    # Evidence: the local package is development-only, never a release input.
    node "$product/tools/beta1-evidence.ts" inventory "$bundle/closure" "$work/package" "$work/artifact-set.json"
    printf '{}\n' > "$work/public-identities.json"
    for role in agent-catalog product native-executable restore; do
        raw=$(xxd -p -c 64 "$keys/$role.pub")
        digest=$(shasum -a 256 "$keys/$role.pub" | cut -d ' ' -f1)
        jq -c --arg role "$role" --arg raw "$raw" --arg digest "$digest" '. + {($role):{rawPublicKeyHex:$raw,rawPublicKeySha256:$digest}}' "$work/public-identities.json" > "$work/public-identities.next"
        mv "$work/public-identities.next" "$work/public-identities.json"
    done
    snapshot_sha=$(shasum -a 256 "$work/snapshot-before.tsv" | cut -d ' ' -f1)
    artifact_set_sha=$(shasum -a 256 "$work/artifact-set.json" | cut -d ' ' -f1)
    closure_inventory_sha=$(shasum -a 256 "$work/closure-inventory.json" | cut -d ' ' -f1)
    jq -cn --slurpfile identity "$work/source.json" --arg releaseIdentity "$product_version" --arg snapshotSha256 "$snapshot_sha" --arg sourceInventorySha256 "$(shasum -a 256 "$work/sources-before.json" | cut -d ' ' -f1)" --arg artifactSetSha256 "$artifact_set_sha" --arg closureInventorySha256 "$closure_inventory_sha" --arg manifestSha256 "$(shasum -a 256 "$bundle/closure/voboost.json" | cut -d ' ' -f1)" --arg manifestSignatureSha256 "$(shasum -a 256 "$bundle/closure/voboost.json.sig" | cut -d ' ' -f1)" --arg packageSha256 "$(shasum -a 256 "$dmg" | cut -d ' ' -f1)" --argjson packageSize "$(stat -f %z "$dmg")" --slurpfile publicIdentities "$work/public-identities.json" --slurpfile artifactSet "$work/artifact-set.json" --slurpfile receipt "$bundle/receipt.json" --rawfile snapshot "$work/snapshot-before.tsv" '{schemaVersion:2,sourceMode:"local-working-tree",source:$identity[0].source,definitionSha256:$identity[0].sha256,releaseIdentity:$releaseIdentity,authority:"persistent-local-test-only",androidCertificateSha256:$receipt[0].androidCertificateSha256,publicIdentities:$publicIdentities[0],evidenceAuthority:"not-created-before-vehicle-gate",sourceSnapshot:{inventorySha256:$sourceInventorySha256,sha256:$snapshotSha256,finalVerified:true,repositories:($snapshot|split("\n")|map(select(startswith("repository\t"))|split("\t")|{name:.[1],head:.[3],tree:.[4],statusSha256:.[5]}))},artifactSet:$artifactSet[0],artifactSetSha256:$artifactSetSha256,closure:{inventorySha256:$closureInventorySha256,manifestSha256:$manifestSha256,manifestSignatureSha256:$manifestSignatureSha256,requiredQnxInventory:true},package:{file:("voboost-installer-"+$releaseIdentity+".dmg"),size:$packageSize,sha256:$packageSha256,reopened:true},privateKeysPersisted:true,privateKeysLocation:"explicit-retained-authority",runtimeReadiness:"ready-for-local-vehicle-gate",vehicle:"not-run",publication:"forbidden"}' > "$work/local-build-evidence.json"

    mkdir "$output"
    cp -R "$bundle/closure" "$output/closure"
    cp "$dmg" "$output/"
    cp "$bundle/receipt.json" "$bundle/closure-inventory.json" "$output/"
    cp "$work/snapshot-before.tsv" "$output/source-snapshot.tsv"
    mkdir "$output/inputs"
    cp "$definition" "$output/inputs/"
    cp "$work/sources-before.json" "$output/source-inventory.json"
    cp "$work/local-build-evidence.json" "$output/"
    mkdir "$output/public-roots"
    cp "$keys"/*.pub "$keys"/*.pem "$output/public-roots/"
    "$product/release/local-beta1-ci.sh" "$workspace_root" "$work/snapshot-final.tsv"
    node "$product/tools/release/local-source-admission.ts" capture "$workspace_root" "$work/sources-final.json"
    cmp "$work/sources-before.json" "$work/sources-final.json"
    diff <(sed -n '/^repository\t/p' "$work/snapshot-before.tsv") <(sed -n '/^repository\t/p' "$work/snapshot-final.tsv")
    printf '%s\n' 'schema=2' "evidenceSha256=$(shasum -a 256 "$output/local-build-evidence.json" | cut -d ' ' -f1)" > "$output/output-identity.txt"
}
