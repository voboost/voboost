# Inheritance

- Use the shared [product configuration](docs-dev/codestyle-integration.md). Keep wrappers and locks with their owning builds.
- Use the [common Russian glossary](GLOSSARY.ru.md) for Russian prose.

# Ownership

- This repository owns product version/source definitions, release composition and verification, cross-component fixtures, shared schemas, and user/developer documentation.
- `release/` is a standalone Rust crate with `main.rs` beside `Cargo.toml`; schemas, source definitions and release scripts live there. `tools/package.json` owns Node-based evidence and documentation tooling.
- Component production sources and builds live in the same checkout: [app](src/app/AGENTS.md), [agents](src/agents/AGENTS.md), [inject](src/inject/AGENTS.md), and [installer](src/installer/AGENTS.md). Read their rules when crossing those boundaries. The root Makefile invokes `tests/gradlew -p tests` for `make test`. Keep `tests/` a separate Gradle project for product orchestration and host tests; do not add `app/`, `agents/`, `reflect/`, or `ui/` modules to it.
- Start with [repository ownership](docs-dev/repository.ru.md), [contracts](docs-dev/contracts.ru.md), and [release tooling](release/README.md). Verify executable claims against the current implementation; historical plans are evidence, not instructions.

# Release inputs and artifacts

- Source definitions in `release/` own product SemVer, the resolved product commit and component trees, Android versionCode, compatibility and required gates. Do not introduce independent component release identities or manual build/reuse decisions.
- Compose from final artifact bytes and verified inputs. Source revision, built artifact identity and runtime evidence are separate claims; a hash or signature alone does not prove fresh construction or vehicle readiness.
- `release/fixtures/wire/` is the product-owned wire corpus. Use the documented generator and synchronization command for intentional changes; keep consumers byte-identical rather than editing mirrors independently.
- Keep private signing material out of source, reports and artifacts. Follow the explicit authority-directory contract in `release/README.md`; never create or replace signing authorities as an incidental verification step.
- Local release commands, component builds, device gates and remote publication are distinct operations. Do not infer commit, push, signing, device or publication authorization from a documentation or research task.

# Documentation and research

- User documentation lives in `docs-user/`, developer documentation in `docs-dev/`; keep paired English/Russian pages aligned. Apply the common documentation skill and link to owning sources instead of duplicating their architecture in these instructions.
- Follow the shared change contract rules and the [contribution guide](docs-dev/contributing.ru.md). Before changing a protocol, trust boundary or persistent operation, describe the observable result, failure and restart behavior beside the tests. Keep the owning schemas, named tests and paired guides aligned.
- Save product-specific plans and reports outside source repositories in timestamped `../plans/YYYY-MM-DD/YYYY-MM-DD-HH-mm-*.md`; component-specific reusable files belong in the owning project. Preserve one-off research code and results as Markdown examples. Do not use the workspace's `local-builds` as a research working directory or introduce research worktrees.
- Keep the shared architecture review as a short question/evidence index plus links to project reports. Record source-supported, host-reproduced and Android/vehicle-verified results separately, with remaining gates; do not put session history in AGENTS.md.

# Verification commands

- Use the Node/npm versions declared in `tools/package.json`; pinned CI toolchain details live in `.github/workflows/verify.yml`.
- `npm --prefix tools run check`: documentation checks and the Node tests under `tools`.
- `npm --prefix tools run docs:check`: links, pairs, Russian formatting, generated agent status and structure tests. Use the [pinned external reference](docs-dev/repository.md).
- `node tools/generate-agent-status.ts`: regenerate both summaries after updating the release profile, metadata, applicable QNX descriptors and paired guides. Use `--check` for read-only verification.
- `cargo test --manifest-path release/Cargo.toml --locked`: release-tooling host suite. The separate Android-tools integration gate and its prerequisites are documented in `release/README.md`.
- `node tools/release/release-identity.ts release/version.toml build/current/inputs` then `cargo run --manifest-path release/Cargo.toml --locked -- check-definition build/current/inputs/1.0.0-beta1.toml`: validate the beta1 source definition.
- `cargo run --manifest-path release/Cargo.toml -- verify-wire-fixtures release/fixtures/wire`: verify the product wire corpus.
- Select checks appropriate to the change. These commands document entry points, not permission to run builds, mutate artifacts or contact devices during read-only work.

# Evidence

- Follow [testing and evidence](docs-dev/testing.ru.md): record exact source/artifact, environment, action and observed result. Host, emulator, device and vehicle gates are independent.
- A successful release-tooling test or composed closure does not establish Android/OEM behavior. Report unavailable prerequisites and unrun required gates explicitly.
