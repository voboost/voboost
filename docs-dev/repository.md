# Repository and sources

**English** | [Русский](repository.ru.md)

One `voboost` checkout contains all four components. Each path and subtree comes from the same product commit.

| Directory or external project | Responsibility |
| --- | --- |
| [`voboost`](..) | Product version, `voboost.json`, `channel.json`, release composition and documentation |
| [`src/app`](../src/app) | Headless Android OTA courier and APK self-update |
| [`src/agents`](../src/agents) | Java agent runtime, DEX/catalog generation, OEM stubs |
| [`src/inject`](../src/inject) | Root daemon, injector, implant, install/restore/uninstall, SELinux, shared contract crate |
| [`src/installer`](../src/installer) | Offline Windows/macOS/Linux installer UX and ADB transport |
| `voboost-site` | Four site targets: two audiences in two languages |
| `voboost-license` | Historical license archive; not a release input |
| [`src/installer/branding`](../src/installer/branding) | Three original SVGs under the product license |
| [`config`](../config) | Shared `config-*` rules |

## Target layouts

`src/app` has root `src/` and one Android application. It has no `app/`, agent project, or Node package.

`src/agents` has root `src/main/java/ru/voboost/agents` and `ru/voboost/reflect`, plus Android fixture subprojects under `stubs/`. It has no top-level `agents/`, `reflect/`, `ui/`, `ui-res/`, or Node package.

`src/inject` keeps `daemon/`, `injector/`, `implant/`, system-program directories, `selinux/`, and `shared/`. Cross-binary contracts are flat modules in [`contract`](../src/inject/contract); the daemon package and binary are `voboost-daemon`.

The Gradle project in [`tests`](../tests/build.gradle.kts) orchestrates checks and `release/` is a standalone Rust crate. Component builds, wrappers and lockfiles stay separate.

## Source-link policy

Link to source under `../src/` relative to the document. The exception is external test data in `../voboost-components` relative to the product root. The [check](../tools/check-components.ts) requires the exact URL, commit, tree and a clean checkout. For docs checks elsewhere set `VOBOOST_DOCS_COMPONENTS_ROOT` to its absolute path. This input is never shipped.

The [pin](../tools/component-pin.ts) is shared by both checks. `make init` caches two fonts, two screenshots and the pinned tree for unit tests. The standalone `npm --prefix tools run docs:check` needs the full clean external checkout.

## Build boundary

The orchestrator invokes each component’s own commands at one revision. See [builds](build.md).

## Related pages

- [Architecture](architecture.md)
- [Build](build.md)
- [Contracts](contracts.md)
- [Release](release.md)
