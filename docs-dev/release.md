# Product release

**English** | [Русский](release.ru.md)

Version, tag, GitHub Release and signed channel pointer belong to the product. Components cannot publish independent releases. The [CI workflow](ci.md) builds packages; it cannot publish them.

## Source definition

Only `release/version.toml` is editable (schema 2, `versionCode = 1000022`). It specifies version, channel, compatibility and required gates, never its own SHA. Actual HEAD supplies the commit, product tree, four path/tree pairs and producer keys. Check in a fresh run directory:

```sh
node tools/release/release-identity.ts release/version.toml build/run/inputs
node tools/release/release-identity.ts --verify build/run/inputs/1.0.0-beta1.toml
cargo run --release --locked --manifest-path release/Cargo.toml -- check-definition build/run/inputs/1.0.0-beta1.toml
```

Use the resolved snapshot SHA-256, not the authoring digest. Keep `release/1.0.0-beta1.toml` as v1 history only. Require a canonical SemVer matching the snapshot filename, `stable` without a prerelease or `beta` with a prerelease starting with `beta`, positive compatibility values and nonempty host, emulator, device and vehicle checks. Reject unknown fields, including manual reuse modes and retired repository pins.

## Composition

1. Admit a single clean product checkout and the pinned submodules.
2. Run the component-owned check and release-build entry points.
3. Extract package, version-code, and signer identity from the exact signed APK through pinned Android tools; compare any retained evidence output.
4. If `base_release` is present, require an older verified base with the same source schema. Compare names, sizes, SHA-256 and metadata.
5. Reuse identical component bytes with identical metadata. A change, addition or removal at the same producer key is a reproducibility error. Never mask it by copying old bytes.
6. Regenerate both `restore.json` and its signature even for metadata-only changes. Bind the version, snapshot digest and canonical restorable rows, excluding the pair itself. Verify the raw restore signature.
7. Verify the agent catalog and target DEX closure.
8. Author canonical `voboost.json` with mandatory APK package/version/certificate identity.
9. Sign the final manifest bytes and pass one immutable bundle to all packagers. A build receipt is not a signed vehicle report.

The local flat Rust crate implements definition validation, bounded pinned-tool APK inspection, compare-only evidence output, restore producer/verifier, manifest/channel/restore schema and semantic parsing, closure hashing, automatic byte decisions, local publication planning, and checksums. It performs no checkout, Git tag, upload, or publication. Restore signing runs only when an external raw private-key file is explicitly supplied; no production key is stored in the repository.

The [product builder](../tools/release/build-closure.ts) requires one literal `appVersionCode` matching the frozen counter before component builds. It builds the `machine` profile with the release set even for AVD tests. It rejects emulator-only policy markers. The old `release/build-local-beta1.sh` omits five required QNX files and is not a substitute.

A standalone build reserves the checkout and a new directory under the product’s `build/`. Compare the source snapshots, public identities and toolchain before accepting the renamed bundle. Require `.voboost-bundle-complete`, schema 2 `source-build` receipt and actual file verification. Retain interrupted work; do not clear a reservation on the assumption that all children stopped.

After a [local macOS build](build-modified.md), check the external `OUTPUT` directory for one `voboost-installer-<version>.dmg`, `closure/`, public roots, an input snapshot and reports. The [packaging script](../release/local-installer-steps.sh) writes `output-identity.txt` only after copying the files and rechecking the sources. Do not accept the result without it. Neither a plan nor `runtimeReadiness` proves the emulator or vehicle gate. The intended report says `vehicle: "not-run"` and `publication: "forbidden"`. Keep test keys separate. Neither local nor CI packaging calls for a source companion beside the DMG. Retain readable licenses and notices.

A producer’s signature check does not establish agreement across consumers. Compare acceptance and rejection by the app, native programs and installer on one bundle. Verify shared Android inputs, the absence of source archives in both macOS images and each final file’s provenance separately. These are checks to perform, not results of a CI run.

## Protected publication

In CI, verification and packaging consume the same input bundle by ID. The public package inventory must contain one EXE, two DMGs (arm64 and x86_64) and one tar.bz2. Verify the signed contents independently of the archive hashes.

Publication is disabled by default. After admission, recheck the clean commit, download outside the checkout, rehash both payloads and compare the staged files before creating or validating the annotated tag. Require the same target, title and prerelease flag. Upload missing files only to a matching draft. Never overwrite a mismatch. Download and compare the complete set before publishing. An identical public release needs no change. Do not rebuild, repackage or re-sign.

The [beta1 sequence](ci.md) is local test build, local vehicle gate, verifiable uninstall/clean state, commit planning, source commit/push, exact-SHA CI, exact CI artifact download, clean CI vehicle gate with another uninstall/clean-state receipt, and only then a separate publication decision. Source push is not a product release and is forbidden before the local vehicle sequence passes.

A channel may advance only to a strictly newer version after immutable publication and re-verification. Reuse the verified files without rebuilding. The current job only confirms an existing signed pointer against the admitted version and manifest size and hash. Missing or different bytes fail the check; no new pointer is written.

## Related pages

- [Build](build.md)
- [Updates](updates.md)
- [Security](security.md)
- [Testing](testing.md)
- [`release/` contract](../release/README.md)
