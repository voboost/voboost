# Agent development

**English** | [Русский](agent-development.ru.md)

An agent owns one feature. This guide describes the Java path: check the target stock process and its capabilities before installing hooks. [Native agents](native.md) have their own entry points and lifecycle. A catalog row alone never proves either path works on a device.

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

A failure must not stop unrelated agents. Use only your own state and the explicitly shared interfaces. For example, a steering-wheel action can read the current media selection but does not own it.

## Status

The [release profile](../src/agents/release-profile.json) lists the agents that ship in `stableAgents`. The `developmentCandidates` do not ship. Gradle accepts only `voboostAgentSet=release`. A `stable` status does not prove behavior in a vehicle.

The [status page](agents-status.md) includes both groups. The agent name links to the feature explanation; “What to verify” links to a separate section of the same guide. For example, a visible checkbox, a saved choice and the effect on the vehicle require separate observations.

The internal `ui-qinggan` executor ships in every build and starts in Setting and VehicleSetting. It renders UI supplied by agents and has no user toggle. See the [Qinggan executor documentation](../src/agents/src/main/java/ru/voboost/ui/qinggan/QingganExecutor.md).

## Metadata

Every agent keeps `<Name>Agent.json` beside its implementation. See the [Launcher metadata](../src/agents/src/main/java/ru/voboost/agents/launcher/apps/LauncherAgent.json) for an example with a checkbox and multiple target processes.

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

The [build validator](../src/agents/build.gradle.kts) rejects unknown fields. For Java agents, `id` is unique kebab-case, `class` names the fully qualified entry class and `target` lists one or more exact process names. Localized strings contain `en` and `ru` and may also contain `zh`. `order` is unique for displayed entries; `settings` uses a negative value.

For a user toggle declare `checkbox` with `default: false`. This is an initial value, not permission to reset saved choices. The `settings` service uses `config` with `key: voboost-startup` and `value: interface`. Planned agents use `disabled`.

The build generates the catalog and Java registry from validated metadata. The [AgentEntry ABI](../src/agents/src/main/resources/agent-entry-abi.json) lists the declared runtime entry points. Verify each descriptor against Java and JNI: the file still gives `registerArtifact` a second `String` parameter, but both implementations use `byte[]`.

## Separate Settings tab

To publish a tab in Setting, the agent declares the Setting process as a target and publishes a panel through `AgentContext.ui()`. Call `show("settings", tab)` with the feature's tab identifier, set its position and localized title, and publish the panel. The executor mounts it in Setting. The agent closes its publication when it stops. See the [Applications tab implementation](../src/agents/src/main/java/ru/voboost/agents/launcher/apps/LauncherApplicationsAgent.java).

## Target process and package

For Java agents, `target` names the exact Android process. This excerpt shows two fields of a generated target, not a complete catalog record:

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

A known mismatch excludes the agent. Do not infer a required fact from a process name, a label or an unknown value. Test missing, contradictory and mismatched [installation facts](install.md) separately. A successful structural probe does not override a failed applicability check.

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

The compiler normalizes the DSL, rejects unknown fields, duplicate IDs and bindings, empty logical nodes, incompatible modifiers, and ambiguous structural bindings, then creates typed `AgentContractDefinition` instances and a semantic snapshot. The production build depends only on generated definitions. When changing the DSL, keep the schema, compiler and this description aligned. Test the new variant and rejection of invalid input in the generated-catalog tests.

The [selector](../src/agents/src/main/java/ru/voboost/agents/AgentContractSelector.java) checks all candidates. Multiple complete matches are always ambiguous. Otherwise any pending probe yields `PENDING`, even with one complete match. Wait without changing stock state and retry only within the lifecycle budget. Once all probes settle:

- zero — `unsupported`
- one — the agent may continue
- more than one — `ambiguous`

`unsupported` and `ambiguous` install no hooks and change no stock state.

Before installing a hook or performing an action, check that the [binding](../src/agents/src/main/java/ru/voboost/agents/AgentContractBinding.java) is still valid. `revalidate()` compares the selected ID and resolved handles without replacing them. A `SELECTED` status alone is insufficient: check `sameContract()`. Despite the class comment, `execute()` uses the existing handles without reselecting. The caller must stop on a mismatch and roll back partial work. The [drift test](../src/agents/src/test/java/ru/voboost/agents/AgentContractBindingTest.java) demonstrates that ignoring the result still permits an attempt.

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

[AgentState](../src/agents/src/main/java/ru/voboost/agents/AgentState.java) writes `W|timestamp|source|key|value` and reads `R|requestId|source|key`. The reply is `R|requestId|status|value`. The daemon checks the owner and bounds and atomically writes a JSON scalar. `set` does not prove persistence. `setConfirmed` bounds the attempts and requires an exact readback. Use `getDetailed` when an unavailable read must be distinguished from a missing value. There is no general delete. The [conditional media clear](storage.md) compares the expected value before saving an empty string.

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

When installing hooks, resolve the single contract, obtain bindings, read the original state, prepare and install the hooks. For an action that requires confirmation, wait for its acknowledgement and verify the resulting state independently before announcing readiness. Roll back only completed steps in reverse order. Ignore callbacks from a stopped agent, an earlier epoch or a closed generation.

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

Correlate events with the agent ID, generation, process, PID and start time, epoch and severity. Use a stable event name and record expected and actual results without secrets. Do not forward user data, full stack traces or arbitrary stock object strings. The producer record and daemon envelope are different; see [Logs](logs.md).

## Guides and checks

Keep `<Name>Agent.ru.md` and `<Name>Agent.md` beside `<Name>Agent.json` with the same structure and claims. Explain purpose, applicability, contract, actions, state, shutdown and restoration. Name the tests that check each result. Each guide needs exactly one nonempty section named `## Что ещё проверить` in Russian or `## What still needs verification` in English. For each outstanding observation, specify the environment, action and expected result.

When changing status or targets, keep the release profile, metadata, native descriptor if present and both guides aligned. The [generator](../tools/generate-agent-status.ts) matches descriptors by ID. For example, the pedestrian warning agent declares Android processes in [`target`](../src/agents/src/main/java/ru/voboost/agents/vehicle/drive/pedestrianwarning/VehicleDrivePedestrianWarningAgent.json) and the QNX `light` process in [`processes`](../src/agents/src/main/cpp/agents/vehicle/drive/pedestrianwarning/agent.json).

After [setup](build.md), regenerate the summary from the product root and check both versions with the [external reference](repository.md):

```bash
node tools/generate-agent-status.ts
npm --prefix tools run docs:check
```

From `src/agents`, run `./gradlew :testAgentRegressions`. Gradle requires exactly one passing, non-skipped JUnit result for each [selected method](../src/agents/gradle/agent-regressions.txt). This does not replace `./gradlew check` with the [OEM inputs](agents-runtime.md), which also checks DEX ownership. Use `./gradlew buildRelease` for component artifacts.

## Next

- [Agent runtime](agents-runtime.md)
- [Storage and recovery](storage.md)
- [Security](security.md)
- [Verification](testing.md)
