# Tauri configuration

**English** | [Русский](installer-tauri-config.ru.md)

## Source of truth

Within `src/installer`, the application configuration is `src-tauri/tauri.conf.json`, permissions are in `src-tauri/permissions/app.toml`, and capabilities are in `src-tauri/capabilities/default.json`. Do not edit generated schemas manually. Permission changes must be minimal and accompanied by a test of the command that uses them.

## GUI window lifecycle

The installer uses one main window. Closing it does not prove cancellation of an operation already accepted by the device. On restart [inspect the device](installer-error-handling.md) rather than resuming a UI phase from memory.

## Bundled resources

The bundle includes only resources named by the build pipeline: platform-specific [ADB resources](installer-adb-resources.md), localized content, and verified release inputs. Staging verifies existence, type, size, and digest; unrelated working-tree files must not enter the package.

## TypeScript build tools

Build scripts live in `src/build`, use shared helpers, and run through `package.json` scripts. They must work from a clean checkout, use canonical paths, and not depend on globally installed packages.

## Development and release signing

Local development uses only explicitly permitted development roots. Release keys are available to separate protected environments and never enter the frontend or publisher. Successful local signing is not evidence of production signing.

## Rust toolchain

Rust dependencies are pinned by `Cargo.lock`; `cargo fmt`, clippy with warnings denied, and tests are mandatory. For each OS, name the test that exercises child process behavior and note what still needs checking on that platform. A single process exiting does not prove that all its descendants stopped.
