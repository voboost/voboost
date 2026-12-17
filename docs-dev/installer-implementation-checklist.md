# Implementation checklist

**English** | [Русский](installer-implementation-checklist.ru.md)

## Contract first

- Before changing a protocol, trust boundary or persistent operation, describe the [contract beside the tests](contributing.md): result, failure and recovery after restart
- Name the test that checks each outcome. If another environment is needed, explain what is missing and what to observe there
- A build, lint, suite run or source scan alone does not prove a scenario’s behavior

## Security and data flow

- Verify signatures, canonical bytes, size, SHA-256, role, and closed inventory before use
- Do not accept commands, device paths, phases, or privileged-program arguments from the GUI
- Hold the per-device lock throughout the operation, publish temporary files atomically, and recover fail-closed
- Do not write secrets, tokens, license content, or unnecessary personal data to logs

## Frontend

- Make loading, error, empty, and cancellation states explicit
- Provide EN and RU variants for all user-facing strings and preserve placeholders
- Do not report success before terminal verification
- Check [G01–G11](installer-gui-test-cases.md), including continuation without license acceptance, settings preservation and transport loss before and after request acceptance

## Tests and documentation

- Add focused regression tests for normal and hostile paths
- Keep EN and RU documentation, glossaries and [installer commands](../src/installer/package.json) in sync
- Do not edit architecture documentation or plans mechanically to satisfy parity

## Local gates

From `src/installer`, perform the [build checks](installer-build.md), including formatting, lint, TypeScript, Rust fmt and Clippy. Run:

- `npm test -- --run` — Vitest, including the [frontend module inventory](../src/installer/tests/offline-runtime-surface.test.ts)
- `npm run test:build` — resources and [offline packaging](../src/installer/tests/offline-package.test.ts)
- `npm run test:rust` — Rust tests with temporary verification keys
- `npm run test:adb-loopback` — [simulated ADB transport](../src/installer/scripts/test-adb-loopback.mjs), not physical USB

From the product root, run `npm --prefix tools run docs:check` and `git diff --check`. Review the changed files and both language versions. Record the results and what they do not prove.

## Delivery evidence

Record source/host, CI/signing, published bytes, packaged GUI, device/reboot/SELinux, and vehicle evidence separately. Evidence from one layer does not replace another.
