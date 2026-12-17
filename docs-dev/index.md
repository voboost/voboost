# Developer documentation

**English** | [Русский](index.ru.md)

## Getting started

1. Find the scenario in the [user guide](../docs-user/index.md) and its owner in the [repository](repository.md).
2. Set up the tools and run [`make init`](build.md) at the product root.
3. Choose the relevant [checks](testing.md). Run `make test` for host unit tests or `npm --prefix tools run docs:check` with the [external reference](repository.md) for documentation.
4. Before editing, read [Contributing](contributing.md) and the [style guide](codestyle-integration.md).

[Architecture](architecture.md) explains ownership, [contracts](contracts.md) define formats and limits, and [security](security.md) covers trust boundaries. See the [glossary](../GLOSSARY.md) for terminology.

## Working on a component

| Component | Primary page | Related contracts | Required gates |
| --- | --- | --- | --- |
| Android application | [Application](application.md) | [Contracts](contracts.md), [Storage](storage.md), [Logs](logs.md) | [Testing](testing.md) |
| Agent | [Agent development](agent-development.md) | [Agent runtime](agents-runtime.md), [Agent status](agents-status.md) | metadata, contract, lifecycle, and cleanup gates |
| Voboost tab | [`settings` agent](agent-settings.md) | [Contracts](contracts.md), [Uninstall](uninstall.md) | projection, resource ABI, UI lifecycle, and uninstall-request gates |
| System services | [Native runtime](native.md) | [Contracts](contracts.md), [Security](security.md) | admission, `ptrace` rollback, ABI, FD/JNI lifetime, and cleanup gates |
| System operation | [Install](install.md), [Updates](updates.md), [Restore](restore.md), [Uninstall](uninstall.md) | [Storage](storage.md), [Security](security.md) | crash-cut, idempotency, rollback, and terminal-result gates |
| Installer | [`src/installer`](installer.md) | [Contracts](contracts.md), [Release](release.md) | GUI/CLI parity, fixed endpoint, reconnect, and artifact-verification gates |
| Release and CI | [Release](release.md), [CI](ci.md) | [Build](build.md), [Security](security.md) | readiness, signing, provenance, promotion, and no-rebuild gates |

## What counts as evidence

[Agent status](agents-status.md) describes the source tree and links to individual guides and outstanding checks. It does not establish package contents or test results. The [beta0 snapshot](beta0-state.md) is historical.

For a protocol change, identify the schema owner and update the producer and every consumer. Test valid and malformed messages, size limits and version skew. Regenerate derived files with the owning tool. Record the exact revision, bundle and environment tested.

## UI components and demos

- [Voboost Components](components.md)
- [Component architecture decisions](components-architecture-decisions.md)
- [Component visual testing](components-visual-testing.md)
- [Java component demo](components-demo-java.md)
- [Kotlin component demo](components-demo-kotlin.md)
- [Compose component demo](components-demo-compose.md)
- [Component pixel demo](components-demo-pixel.md)

## Resources, launcher and cluster

- [Translation tooling](translation-tooling.md)
- [Component spacing inputs](component-spacing.md)
- [Launcher client probe](launcher-client-probe.md)
- [Native font runtime](cluster-font-runtime.md)
- [Cluster PW visual observer and mask](cluster-pw-visual-observer.md)
- [Native dependencies](native-dependencies.md)
- [QNX linker inputs](cluster-link-inputs.md)

## Installer

- [Installer themes and styling](installer-themes.md)
- [Internationalization (i18n)](installer-i18n.md)
- [Building and distribution](installer-build.md)
- [Implementation checklist](installer-implementation-checklist.md)
- [Error handling](installer-error-handling.md)
- [Tauri configuration](installer-tauri-config.md)
- [Troubleshooting](installer-troubleshooting.md)
- [Component release contract](installer-cross-repository-release-contract.md)
- [Native GUI acceptance](installer-gui-acceptance.md)
- [Minimal beta1 GUI acceptance](installer-gui-test-cases.md)
- [Direct macOS ADB backend](installer-native-adb.md)
- [Installer ADB resources](installer-adb-resources.md)
- [Protected Cluster pairing](installer-cluster-pairing.md)

## Local development

- [Rebuild and install a modified Voboost](build-modified.md)
- [Voboost Code Style](codestyle-integration.md)
- [Voyemu dispatch reservation journal](voyemu-journal.md) — isolated host component and its safety limits.
