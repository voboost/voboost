# Agent development

**English** | [Русский](agent-development.ru.md)

An agent is an independent module for one feature. It runs inside a selected stock process, verifies an available Java contract, and only then installs its hooks.

## One feature per agent

An agent owns:

- one user-facing feature
- its target-process set
- its applicability
- its Java contracts
- its configuration and state
- installation and removal of its hooks
- restoration of recorded original state
- documentation and tests for that feature

One agent's failure must not stop other agents. An agent receives no configuration or state belonging to another feature.

## Status

The [release profile](../../voboost-agents/release-profile.json) controls which agents ship. Every build is a release build and includes `stableAgents` only: `developmentCandidates` stay declarative and never enter the package, and a build configuration with `agentSet: "development"` is rejected. Planned entries describe future work. The generated [agent status page](agents-status.md) lists targets, applicability, documentation, and open checks. Each target still needs to match the agent's runtime contract.

The internal `ui-qinggan` executor ships in every build and starts in Setting and VehicleSetting. It renders UI supplied by agents and has no user toggle. See the [Qinggan executor documentation](../../voboost-agents/src/main/java/ru/voboost/ui/qinggan/QingganExecutor.md).

## Metadata

Every agent keeps `<Name>Agent.json` beside its implementation. See the [Launcher metadata](../../voboost-agents/src/main/java/ru/voboost/agents/launcher/apps/LauncherAgent.json) for an example with a checkbox and multiple target processes.

Metadata defines:

- stable ID
- category and Settings position
- status
- startup priority
- entry class
- exact process targets
- activation mode
- localized title and description
- applicability by chip, vehicle, Android, powertrain, and market
- required UI resources
- conflicts and typed options when present

Metadata carries no separate package, APK path, certificate, stock APK hash, or firmware list.

The [build validator](../../voboost-agents/build.gradle.kts) checks `<Name>Agent.json` before compilation and rejects unknown fields. `id` is unique canonical kebab-case. `class` is the exact entry-class FQCN. `target` is one exact process name or a nonempty array of names. Localized strings contain `en` and `ru`. `order` defines a unique position for each displayed entry. The service agent `settings` uses a negative value.

Use `checkbox` with a boolean `default` for a user toggle. The service agent `settings` uses `config` with an exact `key` and `value`. Planned agents use `disabled`.

The build generates the catalog and Java registry from validated metadata. The [AgentEntry ABI](../../voboost-agents/src/main/resources/agent-entry-abi.json) defines the runtime entry points.

## Separate Settings tab

To publish a tab in Setting, the agent declares the Setting process as a target and publishes a panel through `AgentContext.ui()`. Call `show("settings", tab)` with the feature's tab identifier, set its position and localized title, and publish the panel. The executor mounts it in Setting. The agent closes its publication when it stops. See the [Applications tab implementation](../../voboost-agents/src/main/java/ru/voboost/agents/launcher/apps/LauncherApplicationsAgent.java).

## Target process and package

`target` names the exact Android process. The generated catalog records it as `process` and adds target-level fields for placement and loading.

```json
{
    "process": "com.qinggan.app.setting",
    "boot": false
}
```

Package and process are not always equal. A private process may be named `com.qinggan.audiopolicy.service:fft` while its package is `com.qinggan.audiopolicy.service`. Package is therefore never derived from the process name. When package identity matters, the agent checks it inside its Java contract.

## Applicability

The five applicability axes have closed domains:

- chip: `8155`, `nxp`
- vehicle: `free`, `dreamer`
- android: `9`, `11`
- powertrain: `ev`, `hybrid`
- market: `china`, `global`

A known mismatch excludes the agent. An unknown value is not guessed: the selection remains unknown until a trusted fact becomes available or until a runtime contract handles that boundary explicitly.

## Java contracts

A contract describes process capabilities. It may check:

- current package and process
- class
- instance or static method
- complete argument and return descriptor
- modifiers
- field and field type
- constructor
- Android service
- provider and a bounded value read
- resource by package/type/name
- named static value
- trusted runtime fact
- `allOf`, `anyOf`, and `not` combinations

Declarative JSON is validated at build time and compiled into immutable typed Java definitions. Source JSON is not loaded on the device and cannot be replaced by a local override.

The root of `<Name>Contracts.json` contains `schemaVersion`, `feature`, and a nonempty `contracts` array. A variant defines `id`, `bindings`, a `match` tree, and `semantics`, `reads`, and `actions` when required by the feature. Match uses `allOf`, `anyOf`, `not`, `package`, `process`, `class`, `method`, `staticMethod`, `field`, `staticField`, `staticFieldValue`, `service`, `resource`, `providerValue`, and `runtimeFact`. A binding uses `class`, `constructor`, `method`, `staticMethod`, `field`, `staticField`, `staticConstant`, or `staticStringConstant`. Actions and reads refer to stable binding names instead of performing a second reflection lookup.

A class check uses the exact FQCN and selected class loader. A method check uses the owner, the name only when it is part of a stable API, the complete JVM descriptor, modifiers, and expected staticness. A field check uses the owner, a stable name or a unique structural binding, the descriptor, and modifiers. A resource is checked by package, type, and name; a numeric ID is allowed only as the result of resolving that name at runtime.

The compiler normalizes the DSL, rejects unknown fields, duplicate IDs and bindings, empty logical nodes, incompatible modifiers, and ambiguous structural bindings, then creates typed `AgentContractDefinition` instances and a semantic snapshot. The production build depends only on generated definitions. A DSL change requires simultaneous changes to the schema, compiler, generated-catalog tests, and OpenSpec.

Exactly one complete contract must match at startup:

- zero — `unsupported`
- one — the agent may continue
- more than one — `ambiguous`

`unsupported` and `ambiguous` install no hooks and change no stock state.

## Forbidden selectors

- stock APK SHA
- OEM signing certificate
- firmware name or version
- numeric resource ID as a cross-firmware selector
- one-character names produced only by decompilation
- method name without a complete descriptor
- arity in place of argument types

`font-cyrillic` is the single explicit exception: before applying a binary transformation, it verifies the exact size and SHA-256 of `semibold.ttf`. That digest selects only supported font bytes, not a vehicle, firmware, APK, or process.

A contract contains no binary fingerprints of OEM APKs, certificates, installation paths, firmware names, or local paths to research materials. A one-character or otherwise obfuscated name does not become a production dependency: only a stable public identifier or a unique structural binding is allowed, with zero-match and ambiguous-match both terminating safely without a hook.

## Naming and layout

Agent code lives below `ru/voboost/agents/<feature>` in package `ru.voboost.agents.<feature>`.

For ID `some-like`, every private file uses the complete `SomeLike` PascalCase prefix:

```text
SomeLikeAgent.java
SomeLikeAgent.json
SomeLikeAgent.md
SomeLikeAgent.ru.md
SomeLikeContracts.json
SomeLikeContract.java
```

Every private file in an agent directory starts with the same prefix. Shared files at the root of `ru.voboost.agents` start with `Agent` or `Hook`.

Names use the shortest unambiguous form. Words already implied by operation or scope are not repeated.

## Stubs

Stubs reproduce only stock API fragments needed by tests:

- exact FQCN
- method or field descriptor
- modifiers
- constructor
- capability-present and capability-absent variants

A stub is not a production dependency and does not prove that a contract is present in a vehicle. It provides a reproducible test for an already researched contract.

## State

An agent does not write stock-application SharedPreferences. The daemon owns persistent state under `/data/voboost/state/<agent-state-key>.json`.

Through state RPC, an agent may:

- write only its own key
- read only its own key
- receive a typed value
- acknowledge a mutation
- restore recorded original state after restart

`state/` contains no install, update, restore, or uninstall state.

`AgentState.set` sends `W|timestamp|source|key|value`, and `AgentState.get` sends `R|requestId|source|key`; the daemon replies with `R|requestId|status|value`. The daemon derives the file name from source and key, verifies ownership and bounds, and atomically writes a JSON scalar. `AgentState.setConfirmed` retries a bounded number of times and accepts success only after an exact readback of the same value. The current API has no separate state-deletion operation.

Before its first mutation, an agent records the original value and whether it was present. A repeated start does not overwrite the original value with the current modified value. `stop` removes callbacks and hooks, prevents new actions, waits a bounded time for callbacks already in progress, restores the recorded value, and confirms restoration by readback. If restoration cannot be confirmed, the data remains available for the next attempt and the agent reports `failed`.

## Lifecycle

```text
selected
→ contract check
→ hooks installed
→ waiting for observed readiness
→ active
→ stop requested
→ hooks and subscriptions removed
→ recorded original state restored
→ stopped
```

After an error, an agent first stops changing stock behavior and performs all available cleanup. It publishes `failed` only after that cleanup.

Installation is transactional: resolve the single contract, obtain bindings, read original state, prepare hooks, install them, perform the permitted action, wait for the ACK, perform an independent readback, and publish readiness. An error at any step rolls back only the completed steps in reverse order. A callback that arrives after `stop requested`, an epoch change, or generation closure is discarded by a fencing check.

## Diagnostics

An agent uses its exact ID as source and log tag. Every meaningful step emits a structured record with:

- predicate
- observed result
- expected value
- `MATCH`, `NO_MATCH`, `SKIPPED`, `PENDING`, or error reason
- hook installation and removal
- action and readback
- state save and restoration

Records travel to the daemon through the shared transport. Agents do not write logcat or files inside a stock process.

A record contains `agentId`, generation, process, PID/starttime, epoch, a `debug`, `info`, or `error` level, a stable event ID, result, and expected and actual values without secrets. Full stack traces, user data, and arbitrary `toString()` output from stock objects are not sent. The transport is documented in [Logs](logs.md).

## Documentation and OpenSpec

Every agent owns:

- `<Name>Agent.ru.md`
- `<Name>Agent.md`
- capability `openspec/specs/agent-<exact-id>/spec.md`
- named Gates for directly verified scenarios
- `Unverified` declarations for observations that require another environment

Agent documentation explains purpose, applicability, contract, actions, state, shutdown, evidence, and remaining limitations. Russian and English versions have the same structure and claims.

Runtime sources are in `voboost-agents/src/main/java/ru/voboost/agents`, feature code and metadata are in its subpackage, host tests are in `voboost-agents/src/test/java/ru/voboost/agents`, stubs are in `voboost-agents/stubs`, and capabilities are in `voboost-agents/openspec/specs`. Verifiable requirements receive named gates; researched behavior that has not been proven in the required environment remains `Unverified` and does not raise agent status.

Main verification:

```bash
./gradlew check buildRelease
npm run openspec:validate
npm run docs:check
```

## Next

- [Agent runtime](agents-runtime.md)
- [Storage and recovery](storage.md)
- [Security](security.md)
- [Verification](testing.md)
