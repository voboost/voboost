# Third-party materials

The root MIT license applies to original Voboost work. It does not relicense external libraries, their modifications, original copyright notices, or identified OEM materials. Preserve the applicable upstream notices when distributing those components. Build and test dependencies retain their own licenses even when they are absent from a release binary.

Rust release-tooling dependencies are pinned in release/Cargo.lock; Node dependencies in package-lock.json. Their individual licenses and notices remain applicable when their code is distributed. Gradle, Android platform and OEM inputs in the component trees are not relicensed by this repository. The OEM screenshot tools/tests/fixtures/launcher132-first-apps-page.png depicts third-party UI and is not included in the Voboost MIT grant.

Shared formatting rules in `config/config-*` retain the [codestyle MIT notice](licenses/codestyle/LICENSE). See the component notices for [agents](src/agents/THIRD_PARTY.md), [app](src/app/THIRD_PARTY.md), [inject](src/inject/THIRD_PARTY.md) and [installer](src/installer/THIRD_PARTY.md).
