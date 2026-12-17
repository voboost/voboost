# Contributing a change

**English** | [Русский](contributing.ru.md)

Start with the [user guide](../docs-user/index.md) and the [contract](contracts.md) for the affected feature. Prepare the checkout with [`make init`](build.md). Preserve trust boundaries and complete removal.

## Choosing a task

Use the generated [agent status page](agents-status.md) to find the agent's status, target processes, applicability, documentation, and open checks.

The [release profile](../src/agents/release-profile.json) lists the stable agents that every release build ships and the declarative candidates that never enter a package. Internal executors ship in every build. When changing an agent’s status or target processes, keep its metadata, release profile, QNX descriptor if present and both guides aligned. From the product root, run `node tools/generate-agent-status.ts`, then `npm --prefix tools run docs:check`. Separately check catalog composition, visibility in Setting and the affected contracts.

For a system component, first identify its owner:

- product schemas, release definitions, publication, and docs — `voboost`
- application — `src/app`
- agents, reflection runtime, and OEM stubs — `src/agents`
- daemon, native code, and system operations — `src/inject`
- graphical interface, CLI and packaging — `src/installer`

## Before making a change

1. Read the feature's user page
2. Read the component's developer page
3. Read the relevant contract, if one exists
4. Find the source description and its generator
5. Check uncommitted changes and do not disturb someone else's work
6. Reproduce the defect or define the new observable behavior

## Change contracts

For a small, localized fix such as wording, layout, or a default value, edit the source and run focused checks.

For a change to a protocol, trust boundary, or persistent operation such as update or rollback, write or update a short contract beside the tests before implementation. Describe the observable result, what happens after failure or restart, and which tests prove those guarantees. The [update and rollback contract](../src/inject/daemon/src/product_candidate.test.md) is an example.

Update an existing contract in place. For a shared format, change the [owner’s schema](contracts.md) and use shared fixtures to check that the producer and consumers agree on valid inputs and reject invalid ones.

Use a code comment to explain a constraint, such as why a lost reply requires a state read before retrying. Test both branches. Document the result, the environment and what the test cannot establish. Neither an archived change nor a completed task substitutes for observation.

## New agent

Create one package:

```text
ru/voboost/agents/<feature>/
├── <Name>Agent.java
├── <Name>Agent.json
├── <Name>Agent.md
├── <Name>Agent.ru.md
├── <Name>Contracts.json
└── <Name>*.java
```

Rules:

- ID — canonical kebab-case
- Java package — `ru.voboost.agents.<feature>`
- every private file uses the full `<Name>` prefix
- name — the shortest unambiguous form
- metadata JSON — four-space indentation
- a planned agent uses `status: planned` and disabled activation
- production agent code — Java 8 without Kotlin, AndroidX, or lambdas
- shared environment classes appear only when a shared responsibility has been demonstrated

## Agent contract

1. Describe stable packages, processes, classes, members, and descriptors
2. Do not use the APK SHA, certificate, firmware version, or names found only after decompilation
3. Add positive and negative capability variants
4. Compile the JSON into immutable typed definitions
5. Add a debug record for every verification step
6. Require exactly one complete match

If obfuscation may have changed a method or field name, require a unique match by descriptor, modifiers and structure. Without one, do not install the hook or guess the name.

Do not add OEM APKs, decompiled sources, their binary fingerprints, or local paths to the repository. Keep a minimal declarative contract, a stub variant and positive and negative tests. In the agent guide, explain what still needs observation in the stock process.

## Action and confirmation

An agent must separately describe:

- what it reads before the change
- what it preserves as the original state
- one permitted action
- ACK
- readback
- retry
- stop
- restoration
- behavior after a partial failure

Installing a hook does not prove that the feature works.

## Stubs

A stub preserves exact FQCNs, descriptors, and modifiers. Add only the method or field required by a test. A stub contains no simplified helper code and is never linked into a production build.

Create separate capability variants for different contracts instead of one overly broad stub.

## State

An agent uses the daemon state RPC and only its own keys. It must not write SharedPreferences or files belonging to the stock application.

If the original value was not saved, uninstall must not invent it.

## Documentation

Update the Russian document first:

- purpose
- user-visible result
- applicability
- target process
- contract
- action and readback
- state
- stop and removal
- diagnostics
- test results and a separate “What still needs verification” section

After the Russian text is approved, synchronize the English version. Exact identifiers are not translated.

A user-visible change also updates the user pages, roadmap, and changelog. Distinguish plans from changes available to users.

## Checks

At minimum, an agent requires:

- metadata and schema
- contract compiler
- positive match
- zero match
- ambiguous match
- hook/action
- ACK/readback
- stop/restore
- invalid input
- stub variants
- [both versions of the guide and status page](agent-development.md)
- full `./gradlew check` with the [OEM matrix inputs](agents-runtime.md)

From `src/agents`, run `./gradlew :testAgentRegressions` for the focused suite, then the full `./gradlew check` with the driver parameters once the matrix is ready. Use `./gradlew buildRelease` for artifacts. Neither a build nor host tests replace device and vehicle checks. Record the missing observations and test conditions in the agent guide.

Java code and feature contracts live in the [agent packages](../src/agents/src/main/java/ru/voboost/agents). Unit tests live beside the code and in the [shared test directory](../src/agents/src/test/java/ru/voboost/agents). See the [stubs](../src/agents/stubs) for fixtures. [QNX modules](../src/agents/src/main/cpp/agents) have their own process descriptors. See [native runtime](native.md) for injection details.

## Naming

The shortest unambiguous name is preferable to a detailed retelling of context:

```text
install-app
```

Add a qualifier only to distinguish adjacent concepts.

## Commit

One commit contains one complete change:

- the affected contract or schema, if changed
- code
- tests
- generated files, when stored in Git
- RU/EN documentation
- changelog for a user-visible change

Format:

```text
<type>(<scope>): <summary>
```

Do not include unrelated formatting changes, local artifacts, private keys, absolute paths, raw research material, or old verification reports.

## Next

- [Agent status](agents-status.md)
- [Agent development](agent-development.md)
- [Testing](testing.md)
- [Local build](build.md)
- [Release](release.md)
