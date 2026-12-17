# Builds

**English** | [Русский](build.ru.md)

Run commands from a single Voboost checkout. Start with Git, GNU Make, Node 24.13.0 and npm 11.6.2. Component builds also need Rust 1.98.0, JDK 17, Android SDK 34 and the [native toolchain](native.md).

## Setup

```sh
make init
```

The [root target](../Makefile) checks the URLs and pinned revisions of native submodules, fetches them, prepares [unit test references](../tools/unit-references.ts) and installs dependencies from the lockfiles in `tools`, `src/inject` and `src/installer`. The first run needs network access. If a step fails, fix the cause and rerun the command. `init-native` runs only the first step; it is not a second setup command.

`make init` does not install the Android SDK. Before `make test`, install Android SDK Platform 34 and Build Tools 34.0.0. The [resource tests](../src/agents/build.gradle.kts) use `android.jar` and `aapt2` from that SDK. Prepare system libraries and the Gradle and Cargo caches separately as well.

To [select the SDK for tests](../tests/build.gradle.kts), set `ANDROID_SDK_ROOT` or `ANDROID_HOME` to its path. One variable is enough. If you set both, point them to the same SDK. `ANDROID_SDK_ROOT` takes precedence.

The standalone documentation check needs the [external components checkout](repository.md). Product unit tests use the pinned references instead of that checkout.

## Choose a task

| Command | Result |
|---|---|
| `make lint` | Checks code without fixes or tests |
| `make lint-fix` | Edits sources and reruns lint |
| `make test` | Runs host unit tests via `tests/gradlew -p tests --offline unitTest` |
| `make test-e2e` | Runs [Voyemu scenarios](testing.md) on a prepared macOS host |
| `make test-candidate` | Checks a candidate in stages, including emulator tests |
| `make clean` | Removes `build/` and `tests/build/`, including reports. Save any evidence you need first |

For documentation, run `npm --prefix tools run docs:check`. The broader `npm --prefix tools run check` also checks contracts and tooling. Neither publishes a release.

## Local macOS build

```sh
make build WORKSPACE=/absolute/parent AUTHORITY=/absolute/local-keys OUTPUT=/absolute/new-output
```

Use a checkout path without spaces. The `make -C src/inject build-android` step checks the absolute `CARGO_TARGET_DIR` path before creating it. By default that path includes the whole checkout path followed by `src/inject/target`. See the [native build constraints](native.md).

Set `WORKSPACE` to the checkout’s parent, `AUTHORITY` to an existing private directory of test keys (mode `0700`) and `OUTPUT` to a new durable path outside sources, temporary directories, builds and caches. Its sibling `<OUTPUT>.work` must not exist either.

The [builder](../tools/release/build-closure.ts) holds a single checkout lock through packaging. It creates the intermediate bundle inside the repository at `build/local-<UUID>/local.bundle`. The DMG and verification results belong in `OUTPUT`. See [how to verify a local build](build-modified.md).

## Component entry points

| Directory | Host check | Release output |
| --- | --- | --- |
| `src/app` | `./gradlew check` | `voboost-app.apk` from `buildRelease` |
| `src/agents` | `./gradlew check` | `buildRelease`: `agents.json`, `agent-common.dex` and one `agent-*.dex` per Android module. Releases require a signature |
| `src/inject` | Cargo/Make checks | `voboost-daemon`, `voboost-inject`, system programs, flat ABI libraries, init and SELinux inputs |
| `src/installer` | frontend and Rust checks | platform-specific package from one verified product closure |

## Verify the output

The product compositor receives final component bytes, agent catalog evidence, and the source definition. It independently runs pinned Android tools over the exact signed APK, requires `versionCode` to equal the source-pinned `android.versionCode`, and hashes the same file; any retained APK evidence is for comparison only. Equal component bytes are reused; unexpected different bytes with the same producer key stop the release.

`restore.json` binds Product SemVer, exact source-definition digest, and the canonical restorable-closure digest excluding the restore pair. Its raw Ed25519 signature is verified before manifest composition. Installer packages are rebuilt because they contain the new manifest, release identity, and license notices.

## Reproducibility boundary

A component host build proves only the named build. The app adapter performs two clean minified builds at the same commit and toolchain identity and requires byte-identical unsigned APKs. Protected signing then creates one exact signed APK; pinned Android tools extract and bind its package, `versionCode`, signer certificate, size, and SHA-256 before `voboost.json` is authored. No release byte is rebuilt or re-signed after the vehicle gate.

## Related pages

- [Repository](repository.md)
- [Release](release.md)
- [Testing](testing.md)
- [Security](security.md)
