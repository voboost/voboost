# Building and distribution

**English** | [Русский](installer-build.ru.md)

## Tools and version sources

The interface is built with TypeScript and Vite, and the desktop shell with Tauri and Rust. Node.js, npm, Rust, Tauri, and dependency versions come from repository files and lockfiles. A release build does not update them automatically.

Every supported Rust command uses the release profile, including local Tauri startup, tests, Clippy, CI cross-target checks, and packaging. The repository does not create a separate `target/debug` tree. Vite may still run its frontend development server, but the desktop Rust binary remains a release build.

Run [`make init`](build.md) at the product root. Three SVGs come from [branding](../src/installer/branding). Vite serves `/logo.svg` and `/logo-dark.svg`, dropping one final LF for the dark variant. The macOS script reads the full original. From `src/installer` run:

```text
npm run typecheck
npm run lint:check
npm run format:check
npm test -- --run
npm run test:build
npm run build
npm run test:rust
npm run lint:rust
```

## Platform packages

- macOS uses separate `arm64` and `x86_64` DMGs with matching application executables, linked direct ADB, and one flat signed product closure in `Contents/Resources`
- Windows x86_64 uses one portable executable containing the closure and the exact ADB trio
- Linux x86_64 uses one CLI tar.bz2 with pinned readable licenses and notices without bundled ADB and preserves executable mode `0755`

Beta1 has no operating-system-trusted desktop publisher: macOS packages are ad-hoc signed, while Windows and Linux packages are unsigned. The interface must explain possible system warnings in advance and must not obscure the file's origin.

The local macOS package gate consumes already-built and already-signed product inputs; it does not build Android components or create product signatures:

```text
node src/build/offline-package.ts build-mac-dmg \
  <Voboost Installer.app> <flat-signed-closure> \
  <product-public-key.pem> <product-role.sig> <restore-role.sig> <native-executable-role.sig> \
  </absolute/output/voboost-installer-<releaseIdentity>.dmg> [arm64|x86_64]
```

The command uses linked direct ADB and its pinned notice, without an external ADB executable. The optional final `arm64` or `x86_64` argument selects one application slice for a separate DMG. It requires both Mach-O slices in the application executable, exact `CFBundleDisplayName`/`CFBundleName` `Voboost Installer`, exact `CFBundleExecutable` `voboost-installer`, an exact signature/hash-verified closure, and fixtures binding the product, restore and native-executable roots embedded in both slices. It ad-hoc signs the final resource-bearing app, verifies the root CLI symlink resolves to that same executable, creates the DMG, attaches it read-only, repeats the complete package checks from the mounted image, and detaches it. Any missing or mismatched input fails without retaining the output.

The image root contains only `Voboost Installer.app` and the CLI symlink. Packaging rejects source archives and never exports one beside the DMG.

## Offline invariant

The desktop installer has no product download location, channel selector, release catalog, or local manifest import. Its GUI and CLI use only the signed `voboost.json` and exact flat closure packaged for that installer release. Network availability cannot change the selected release or any device artifact.

## Building without keys

The ordinary installer CI job checks source and package constructors without private keys, release coordination, artifact upload, or publication authority.

The product repository builds and signs the complete closure from one exact product commit. Installer packaging receives those immutable signed bytes, verifies the product manifest and inventory, and does not rebuild or sign Android components. Private keys never enter the frontend or final package.

## Publication

[Publication](release.md) belongs to the product release process, not the installer packager. Beta1 packages cannot be published until the local vehicle gate, clean uninstall proof, approved source push, CI build, exact CI-package vehicle gate, a second clean removal, and a separate user decision have all completed.

## Image sources and runtime assets

Keep the seven original connection PNGs in `src/assets/images/` as editable source assets. The frontend imports only the reviewed WebP files from `src/content/index.ts`; unimported source PNGs are not copied into the Vite output. Five illustrations have light/dark WebP pairs flattened over the actual `webLightTheme`/`webDarkTheme` backgrounds, and the two genuine system captures retain separate theme variants. The unused legacy public PNG stays removed.

Lossless PNG recompression must preserve the canvas, all decoded RGBA samples including RGB under transparent pixels, and color, density, and orientation metadata. Reject an optimizer result that changes those contracts. Android fixture PNGs belong to test APKs in `src/agents` and are not installer runtime assets. Keep their existing resource/Canvas consumer tests as a separate check. Compress ICNS PNG payloads without removing representations or changing non-PNG records; verify native `NSImage` decoding and pixels after reassembly. `tests/connection-illustrations.test.ts` checks retained PNG sources and WebP runtime selection; `tests/macos-icon.test.ts` checks the native icon representation and packaging contract.

## Evidence boundary

Local checks prove source and workflow structure. Actual CI configuration, signing, published bytes, packaged GUI, connected device, reboots, SELinux Enforcing, and vehicle behavior require separate evidence.

## Check the finished package

Test the distribution, not the staging directory. Reopen every package and compare its inventory and embedded public roots with one verified bundle. Replacing or removing a source after package selection must not silently change the installation. Separately match the embedded catalog version to the manifest and exercise rejection of a stale catalog.

Clean offline launches still need confirmation: the portable EXE with WebView2 and CLI without it on Windows, both disk images with the matching executable architecture and CLI link on macOS, and extraction with mode `0755`, notices and system ADB on Linux. Check that the DMG contains no source archive. Structural checks do not demonstrate execution or publication.

Test DMG construction with `umask 077` as well. On the mounted image require `0755` for directories and the executable and `0644` for regular data files including `CodeResources`. Run `--verify-package` through the app executable and the root link. Expect exactly `<releaseIdentity>: exact offline closure verified` and a newline. No device is needed. Also test `--install --dry-run` at both entry points and the other dry runs through the link.

Transfer begins with the installer-generated `staging.json`, followed by verified inventory files in name order. Never use a fixture file count as a substitute for inventory checks. Reject empty sets, duplicate names and a supplied staging descriptor. The installer must close the child’s stdin before waiting for it to finish so the receiver can observe EOF.

Match npm, Cargo and Tauri versions against the full release identity including `-beta1` before packaging. The [shared CLI check](../src/installer/src/build/packaged-cli-contract.ts) runs only help and package verification on the shipping executables. Require exit zero and empty stderr. It does not exercise device commands or every parser branch. DMG construction checks dry runs separately.

Linux ships an archive containing the ELF and the exact license and notice set, not a standalone ELF. Check USTAR headers, zero UID, GID and timestamps, `0755` and `0644` modes, checksums, padding and two final zero blocks. After bzip2 level 9 compression, bound decompression and compare the executable byte for byte. Keep the archive checksum in release metadata, not inside the archive.
