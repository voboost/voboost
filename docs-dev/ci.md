# Continuous integration

**English** | [Русский](ci.ru.md)

CI uses one product revision. Ordinary checks run without release keys. A build cannot publish a release or change the OTA channel.

## Required source inputs

`verify.yml` requires the `verify`, `inject`, `installer` and `app` jobs to succeed. Only tests require the pinned external `voboost-components`. For native builds `native-submodules.ts --init` checks URLs and gitlinks before fetching each level. Only LSPlant’s test dependencies `lsparself` and `lsprism` remain empty.

Pin external actions to full commits and disable checkout credential persistence. Do not run pull-request inputs with release secrets. The product owns one version; no component may publish a tag, package or completion event independently. The five workflow files include the retired `beta1-ci.yml`, which rejects dispatch.

## Required beta1 sequence

1. Build one local beta1 set with separate test keys. Keep private keys out of the output.
2. Run the local vehicle gate over those exact bytes.
3. Perform verifiable uninstall and record clean state.
4. Plan repository commits against the passed local bytes.
5. Commit and push source; do not call this a product release.
6. Dispatch `beta1-build.yml` on the exact main commit after local evidence admission.
7. Download exact CI artifact IDs and verify their hashes.
8. Run a clean vehicle gate over the CI bytes, then verifiable uninstall and clean-state verification.
9. Make a separate publication decision; if accepted, publish the same CI bytes without rebuild or re-sign.

This is the admission policy, not an automated sequence. In step 1 the [local build](build-modified.md) checks the working tree snapshot (`local-working-tree`) and local signing identities. This does not replace the CI build from the exact commit (`exact-source`). Do not push before step 3 passes and the proposed commit tree matches the tested snapshot. The build dispatch itself does not request or validate local vehicle receipts. A successful build does not establish admission.

## Evidence and publication

Manual `beta1-evidence-ingest.yml` checks `main` and matching workflow and product commits. It requires `provisioned` [publication trust](../release/1.0.0-beta1-trust.json), currently `unprovisioned`. Build keys cannot substitute for this trust. The workflow checks the digest, canonical bytes and raw Ed25519 signature before attaching the producer: repository, workflow path, commit and blob, ref, run and attempt, job and artifact name.

`verify.yml` reads `src/agents` metadata at the clean `GITHUB_SHA` without running agent code. Before the inject Android build, `generateNativeRegistry` produces the release registry for `VOBOOST_NATIVE_REGISTRY`.

Manual `beta1-build.yml` accepts the first attempt at the exact `voboost/voboost` main commit, not component pins. `sources` checks the tree and resolved v2 digest. Concurrent runs are grouped by commit without cancelling a running build. The single `closure` job checks QNX interfaces, then imports the Android and four Ed25519 signing roles together and builds from source. Cleanup runs even after a failed step. This is not isolation by signing role, nor signing only prebuilt bytes.

`verify-final` reopens the original bundle by ID and checks its receipt, APK certificate, catalog, executable, restore and product signatures, embedded keys and inventory. Three packaging jobs consume that same verified input ID, without secrets. Retain the two distinct final IDs, archive digests and hashes of the unpacked contents for `beta1-final-signed-closure` and `beta1-installer-packages`.

Verify reviewers, branch and tag protection, token scopes, secret names, concurrent dispatches and runner and network isolation on the service. Local workflow checks establish none of these.

The [evidence validator](../tools/beta1-evidence.ts) matches the product commit, tree, workflow blob, definition and trust hashes and four component subtrees. A sorted inventory binds component, filename, size and SHA-256. Each passing receipt binds that same inventory, a sequence number, distinct nonce, ordered timestamp and previous receipt hash. Local evidence starts with build, then vehicle, uninstall and clean state. CI vehicle evidence starts at vehicle, binds the exact build attempt and both final artifacts and must match a fresh inventory from downloaded bytes.

Only `publish-release` in the [publication workflow](../.github/workflows/beta1-publication.yml) gets `contents: write`. It requires admission, `confirm_publication` and an enabled publication variable. The optional `update-channel` is separately gated and only verifies an already published signed pointer. It cannot create or replace it.

## Related pages

- [Build](build.md)
- [Release](release.md)
- [Testing](testing.md)
- [Security](security.md)

The product license covers original code and the three installer SVGs. The historical license archive is not required.
