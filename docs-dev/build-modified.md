# Rebuild and install a modified Voboost

**English** | [Русский](build-modified.ru.md)

Build one product checkout. Keep licenses, notices and patches with their source owners.

The Android courier APK carries its MIT documents and Android/JVM dependency notices. Native and Rust notices belong to the installer package and remain available through its Licenses menu; they are not copied into the courier APK. Source notice files and their provenance are retained.

macOS packaging uses ULMO with `udif-chunk-size=8192`, selected by comparing the same prepared volume with UDZO at `zlib-level=9`. The local target is one compressed image. The image key controls chunk size, not an LZMA preset; no undocumented LZMA level is assumed. Frontend assets remain uncompressed inside the executable so the DMG can compress them together.

Android implant statically links the pinned LSPlant and dex_builder libraries, with one static C++ runtime per ABI. LSPlant initialization and hook calls are direct; a separate LSPlant shared library is not shipped. The linker map in `src/inject/implant/implant.map` preserves loader entrypoints and the exception/RTTI/allocation ABI. `make -C src/inject check-prebuilt` verifies exports and dependencies for both Android ABIs. Map changes trigger relinking; do not reuse older prebuilt libraries after changing this contract.

## Prepare the workspace

Run [`make init`](build.md) from the product root. Stay there for the following commands.

Use Node 24.13.0, npm 11.6.2, Rust 1.98.0, JDK 17, Android platform 34, build-tools 34.0.0 and NDK 29.0.14206865. The macOS build requires Xcode command-line tools, CMake, Ninja, `cargo-ndk` 4.1.2, OpenSSL, `keytool`, `jq` and the normal macOS archive utilities. Install the Rust targets `aarch64-linux-android`, `aarch64-apple-darwin` and `x86_64-apple-darwin`. Set `ANDROID_SDK_ROOT` and `ANDROID_NDK_HOME` to the installed SDK and NDK. Fetch the release-tooling Cargo dependencies before invoking the scripts, which use offline Cargo.

Modify the required source. For native third-party changes, retain the pinned upstream base and update the repository-owned patch and its existing source contract in `src/inject/tools/prepare-native-third-party-source.ts` or `prepare-libsepol-source.ts`. Keep signature verification and the coordinated signing roles. Keep historical definitions intact. Record the working tree before building and leave it unchanged through final verification.

## Build with your own authority

On macOS, `make build` requires an existing private directory of local test keys. Only initialize a new set with separate authorization using the [local authority instructions](../release/README.md). Use an absolute `AUTHORITY` and a new durable `OUTPUT` outside sources, temporary directories, builds and caches. Use a checkout path without spaces for the [Android step](build.md).

```sh
cargo fetch --manifest-path release/Cargo.toml --locked
make build WORKSPACE="$(dirname "$PWD")" AUTHORITY="${AUTHORITY:?}" OUTPUT="${OUTPUT:?}"
```

The [macOS script](../release/build-local-installer.sh) starts the [builder](../tools/release/build-closure.ts) with a single checkout lock covering the build, verification and packaging. It uses `build/local-<UUID>/local.bundle` for the intermediate `release` set under the `machine` profile. Before packaging, the [local verifier](../tools/release/local-installer.ts) checks the receipt against the current `local-working-tree` snapshot, public keys and APK certificate. No CI keys are needed.

Check the [contents of `OUTPUT`](release.md) and the final `output-identity.txt`. An intermediate bundle or a DMG alone does not prove that the build completed successfully.

## Install the complete modified build

Use an owner-authorized supported device with the documented USB debugging and root prerequisites. If another APK certificate signs the existing installation, uninstall it with its own installer first. A change of signing roots requires the complete coordinated build; replacing one signed helper does not satisfy verification.

**A clean installation erases settings without another prompt in the CLI.** See [updates](../docs-user/updates.md) to keep settings.

Only proceed with a complete, separately verified image. Mount it and replace the path and serial below with actual values:

```sh
/Volumes/Voboost/voboost-installer --install --device SERIAL
/Volumes/Voboost/voboost-installer --status --device SERIAL
```

A successful host rebuild does not establish device, emulator or vehicle acceptance. Run the applicable acceptance gates against the exact modified package before drawing those conclusions.
