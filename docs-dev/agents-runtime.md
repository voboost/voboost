# Agent runtime

**English** | [Русский](agents-runtime.ru.md)

Agent source and release production live in [`src/agents`](../src/agents). Agents are independent artifacts of the complete Voboost release and are never embedded in `voboost-app.apk`.

## Release output

For Android, one product commit supplies:

- `agent-common.dex` with the shared runtime and `ru.voboost.reflect`
- one unique `agent-*.dex` for each logical module, shared by its cataloged target processes
- `agents.json` with logical agents and target-level `file`, `entryClass`, size, and SHA-256
- at release signing, `agents.json.sig`, a raw 64-byte Ed25519 signature over exact catalog bytes

The current logical agents and targets are declared in the [release profile](../src/agents/release-profile.json) and adjacent Agent.json metadata; [agent status](agents-status.md) records their source classification. Android translation resource APKs are separate artifacts produced by [translation tooling](translation-tooling.md), rather than DEX modules. These inventories do not establish runtime admission.

Each checkbox defaults to off, including pedestrian warning and Forced EV. The Settings host follows the startup mode rather than a checkbox. A fresh [plan](../src/inject/daemon/src/plan.rs) starts with sections off. Do not reset saved choices when the catalog changes.

## Selection and generation

The native subsystem verifies the signed catalog, reads root-owned `vehicle.json`, evaluates applicability, dependencies, conflicts, and enabled intent, and computes the selected target closure. The app downloads changed bytes but does not compute or submit an authoritative selection.

An accepted set becomes one immutable generation containing the catalog pair, exact selection receipt, `agent-common.dex`, and each distinct module DEX in the signed catalog. Applicability affects only the derived `agents-selected.json` and the modules loaded into each process. Check [QNX and resource files](contracts.md) too. An atomic pointer replacement does not establish that `current`, `previous` and the plan agree after interruption. Incomplete or rejected input cannot become active.

## Process delivery

`voboost-inject` admits a process by stable PID/start time, exact `argv[0]`, UID, SELinux context, and catalog target. The injector loads the ABI-matched implant. The implant creates one common classloader and a child loader for each target module received through retained descriptors; it accepts no arbitrary device DEX path.

A logical module is built once; all of its process targets reference that same DEX. The generation stores and verifies the file once, while selection, loading, and status remain target-specific. Retained generation files do not authorize accepting an unsupported catalog schema. The [catalog contract](contracts.md) distinguishes Android DEX from QNX ELF modules.

## Runtime contract

`AgentEntry` verifies the generation and starts only entries assigned to the current process. Each agent resolves its structural Java contract before mutation. Unknown or ambiguous OEM capabilities fail closed.

Agent-to-daemon and daemon-to-agent pipes carry bounded typed state, status, logs, desired configuration, and acknowledgements. Each connection is bound to generation, process start time, and epoch. Stop closes new callback admission, drains bounded work, removes owned hooks and subscriptions, restores confirmed state, and reports cleanup.

Loaded DEX remains in memory for the life of the process. Deselecting a module can itself trigger a process restart; it does not unload that module in isolation.

## Settings surface

Each OEM UI process has one host agent. Feature agents contribute through one process-local registry; they do not install independent menu hooks. The host discovers live OEM constructors, factories, containers, symbolic resources, theme, dimensions, measurement, and drawing. Missing or ambiguous structure produces an exact unsupported result instead of a partial or approximate surface.

## Sources and gates

[Agents](../src/agents/src/main/java/ru/voboost/agents) use the [Java reflection runtime](../src/agents/src/main/java/ru/voboost/reflect). Compatibility checks live beside each feature. For example, the [Launcher contract](../src/agents/src/main/java/ru/voboost/agents/launcher/apps/LauncherAppsContracts.json) specifies the package, process and required class members. The [selector](../src/agents/src/main/java/ru/voboost/agents/AgentContractSelector.java) requires exactly one complete match and no pending probes.

Host Gradle gates prove Java compilation, D8 closure, target placement, catalog generation/signature with the active build identity, stubs, and lifecycle fixtures. Physical injection, OEM UI, device, and vehicle behavior remain separate evidence.

## Component implementation and development

`src/agents` supplies the Java runtime, `agent-common.dex`, one `agent-<id>.dex` per logical Android module or executor, the `agents.json` catalog and OEM test fixtures.

In schema 2 the target owns its process, binary identity and boot policy. Android uses `android/android/android-java-v1` and `entryClass`; QNX uses `qnx/cluster/voboost-agent3-v1` without `entryClass` and requires a root `clusterRuntime` identity. A QNX-only agent can have Settings metadata without an Android registry entry or DEX. All Android targets of a module share its DEX, size, SHA-256 and entry class. Conflicting identities, reuse across modules and filenames differing only by case are rejected.

Production sources are in `src/agents/src/main`. A release generation retains all signed modules. Applicability affects only `agents-selected.json` and which DEX files are loaded. There is no app-embedded agent bundle, `ui-res` or separately authored OEM layout profile.

From `src/agents` run `./gradlew check` for host verification and `./gradlew buildRelease` for component artifacts without version numbers in their filenames. Verify the emulator, device, vehicle, protected signing and publication separately.

For the complete OEM matrix, run `runOemTestDriverBuild` first. Set `-PoemTestDriverInjectProjectDir` to the absolute path of `src/inject` and `-PoemTestDriverOut` to a report path inside the project. Pass the resulting digest as `-PoemDriverSha` and the same absolute path as `-PoemInjectProjectDir` to `check`. Retain the Cargo target and environment across both steps.

`buildRelease` rejects the development set. The signed `startupPriority` (`vehicle`, `interface`, `applications` or `background`) is independent of display order. Use the current profile and metadata, not a historical count of modules. `signAgents` reads `VOBOOST_AGENTS_SIGNING_KEY` only at execution (Base64 of PKCS#8 DER). With no key it signs with a disposable in-memory identity and verifies locally. That signature does not establish release trust.

## Settings and acknowledgements

Settings mutation submission and pending-queue publication are serialized. ACK polling uses a protected snapshot without holding the queue monitor across transport or projection application; only the owning mutation may remove its entry and release its row token. Deadlines use monotonic time.

A failed submission, rejected receipt or timeout for the latest write triggers a transient OEM notification, not a message in the first section. Keep the visible selection separate from confirmed state. A missing acknowledgement does not prove that saving failed. On reopening or timeout, read back owner state rather than replay the write. An identical pending tap is a no-op. Even a failed attempt gets its own row token so an older reply cannot clear its error.

Settings vertical spacing is generated from the verified `voboost-components` source snapshot in `tools/component-spacing/`. Section top/bottom, typed child margins and description gaps use one generated accessor; OEM internal row offsets are normalized before applying those defaults. Inter-section and trailing panel spacing are each applied once. The source snapshot adds no external repository, AAR, fonts or resources to the runtime closure.

Verify snapshot extraction with `./gradlew generateComponentSpacing verifyComponentSpacing`; intentional source-default updates are described in [spacing tooling](component-spacing.md). Live Settings acceptance remains separate from host fixture measurements.

Authored Qinggan action buttons measure translated content with `WRAP_CONTENT` and preserve OEM style and vertical padding, applying the verified components horizontal padding to both section and editor actions. Parent constraints cap their width; wrapped text can grow in height. Editor action pairs stay horizontal while their content fits and stack with the existing OEM gap when it does not. Generated spacing ownership is registered only for the declared accessor source in the DEX graph; unknown compiled classes remain rejected.

Voboost Settings supports English, Russian and Simplified Chinese. The profile code is `zh`, not a system-language override; display helpers accept `zh-CN` without changing the OEM system locale or vehicle facts. Legacy EN/RU catalog text falls back to English when Chinese is absent. Current agent captions, common uninstall dialog/status messages and validation copy include Chinese.

The startup hint explains the selected radio option. None starts no agents or interface and requires a computer with `voboost-installer` to restore startup. Hidden keeps agents running without the tab; several rapid taps on the TBOX version under System request its return. Interface keeps agents running with the tab visible immediately. A visible selection explains its mode and does not claim a persisted change; confirmed projections remain authoritative after pending or rejected mutations.

## Startup diagnostics

Hook installation emits six bounded `hook.install.frontier` info records: callback construction enter/complete, callback method lookup enter/complete, and native bridge enter/returned. Records contain only the target method identity and, after return, whether a backup exists; no invocation values are included. The last observed frontier narrows an unfinished startup stage without changing hook or startup behavior. Native bridge entry is not proof that LSPlant completed; correlate it with native stage markers.

A field receipt (`saved`, `replayed` or `superseded`) updates presentation, not the running set. Match the request, field, value type, row token and user revision. The separate whole-snapshot confirmation and live update paths share the `AgentPlan` parser. The host integration test exercises Chinese retranslation without withdrawing the tab. Only radio titles get the section’s horizontal inset.

The optional `AgentEntry.scheduleMainThreadSnapshot(String)` diagnostic is invoked by the verified native caller after successful init return. It schedules one DEBUG main-thread snapshot per successful runtime generation on an independent worker, never on the main Handler or canonical update thread. Output is capped at 24 class/method/line/native frame records plus process/PID/Java-thread/state stages, with no arguments, paths or arbitrary thread names. Task ownership is registered before execution. Stop/replacement uses atomic cancellation without Task.cancel interruption/logging or joining a possibly blocked VM stack call; late output is fenced and every record identifies its generation. Sampling is labelled `post-init-worker` / `may_precede_ptrace_release`: a hijack frame is not proof of the original OEM Binder caller until correlated after lease release.

Launcher and Setting also have an independent pre-init observation with a two-second delay. If init finishes first, the worker reports `dropped` without collecting a stack. Stop and replacement fence late output. The font read markers cover resource open, bounded read and close without bytes or paths. A missing terminal record leaves the observation incomplete.

The native hook bridge must publish the genuine reflected backup through `HookCallback.setBackup` before the target trampoline becomes callable. Java re-publication after return is idempotent; unhook retains the backup for already dispatched callbacks. Host scripted bridge tests verify callback stock semantics; native ordering and live-target acceptance remain separate evidence.

## Native applicability

The optional `native` metadata object requires `source` and permits only an additional `applicability` object. Without that override the native executor inherits all five logical axes: chip, vehicle, android, powertrain and market. An override contains a nonempty subset of those axes and nonempty, unique value lists drawn from the logical values. Unknown axes, widening, empty lists and wrong scalar types are rejected. The generated native registry contains the effective intersection in canonical axis order; unspecified axes inherit the logical values. Java target/catalog applicability is unchanged. These are semantic capability dimensions, not firmware identities or hash compatibility gates.

The shipped Pedestrian Warning and Forced EV agents target 8155 Free on Android 9 and 11. Forced EV additionally requires a hybrid powertrain. Runtime probes confirm the required properties and interfaces on the selected vehicle. `verifyNativeApplicabilityMetadata` checks metadata inheritance and narrowing, and `testNativeRegistry` checks the generated identifiers, sources and effective metadata. Agent tests separately check runtime probes and the observed effect.

## Vehicle recovery observations

Early OEM settings and CAN-service discovery run on a bounded worker queue. Temporary missing inputs are retried after 250 ms; access or structural errors retain a diagnostic and retry after one second. The owner poll never sleeps or walks `/proc`. A failed readiness check before ioctl remains waiting and does not consume command retries or discard received feedback. Each later attempt rechecks current user intent, input revision and sample freshness. An ioctl with an unknown result is not blindly repeated. Process discovery skips known SELinux domains outside the runtime target set; an unreadable context remains eligible for the existing bounded discovery retry. APK scheduler recovery waits for Android boot completion and does not gate native vehicle agents.

The native owner distinguishes a short CAN frame, an unsupported kernel datagram, an empty receive queue and a transport failure. Unsupported messages are consumed without closing the socket or erasing the known power state; they never become vehicle feedback. The receive loop remains bounded and counts unsupported datagrams separately.

The current CanBusService executor publishes probed getAccStatus/getVehicleState readings through the authenticated existing command channel. The owner accepts only the registered process/endpoint, declared source/state, current boot and bounded observation time. These readings are current OEM API observations, not new CAN events. After a real receive gap they can restore the same power session without inventing an ignition cycle. Feedback sampled before an accepted command cannot confirm its result. User OFF remains authoritative while any recovery is pending.

Cluster injection retries pending UI dispatch in its existing worker without requiring an external observer. Only an OEM-dispatched callback may establish its UI owner before the first engine frame. A submitted task is not an applied agent. Temporary symbol absence is retried; successful resolutions are cached. Agent application and diagnostics do not require each other's completion.

The native RX diagnostic snapshot retains `firstTargetFrames` for `0x6a`, `0x73` and `0x9a` independently of its rolling journal. Each entry contains the original raw frame, receive boot time, sequence and receiver epoch. It records the first receipt by this daemon process, including frames discarded by working-state policy; it does not prove when the ECU first transmitted the frame or cover time before subscription. Reopening the receiver preserves these entries; restarting the daemon starts a new observation.

## When an agent has actually stopped

Deselecting and stopping an agent are separate checks. Induce failure partway through a multi-hook installation. Check that before reporting failure the agent removes only its own reversible hooks in reverse order. Incomplete rollback must retain ownership for cleanup. Verify continued operation of other agents and the stock app. The full sequence needs a dedicated test, not a result for one callback. On the target correlate the six `hook.install.frontier` records with JNI and LSPlant stages in the same process.

After restart verify the new process instance receives the latest confirmed selection, excludes removed agents, restores the remaining agents and retains user data. Old events must have no effect. Check UI restoration on the main thread.

Run [uninstall](uninstall.md) preflight for the entire active group of real agents in one operation, including a case where one still has pending cleanup. Preparation does not confirm removal of all hooks. Start CLI and Settings removal and emergency cleanup cases with generated icons present. Before purging the Launcher cache confirm writer quiescence from the same process’s response to the current request. Without a response do not infer cache cleanup even if uninstall continued. Under SELinux Enforcing verify preservation of unrelated files and complete absence of residue after the last required reboot.

For a [release](release.md), verify the catalog signature with the protected role’s public key and compare published catalog and signature bytes with the verified bytes. A local DEX build proves neither.

When a confirmed snapshot drops a running agent, the default `RESTART_PROCESS` asks for one restart without calling the removed agent’s `stop()`. An `IN_PLACE` agent attempts its own cleanup first. Failure can fall back to restart. While restart is pending, later snapshots change the requested state without scheduling another restart. A refused restart does not prove the agent stopped.

`verifyProcessRestart` checks the process, package and UID. A single eligible foreground task with matching base and top takes precedence over a running service. Multiple candidates permit no arbitrary choice. Fallbacks are an owned service, the package launch Activity or no alarm. Android restarts persistent system applications itself. Only a correlated root acknowledgement permits the alarm and exit of the current PID. Exiting does not prove recreation.

`verifySettingsRestartSelection` checks a one-use hint in the Activity Intent, not a saved preference. Only a registered own tab in `interface` mode can be restored in another PID on the same boot and code generation, at most 30 seconds later. The executor can recover its hint from the matching framework record if the OEM clears the Intent. Only one matching task may move to front. One main-queue continuation reconciles content if the owned radio is still checked; a stock selection or host closure cancels it.

## Snapshot and cleanup ordering

The catalog pins the exact bytes of `src/main/resources/agent-entry-abi.json` in the component. Before `init` the implant registers executors, modules, artifacts and the generation. Late registration and duplicate module IDs are rejected. Repeating an artifact ID with identical bytes is allowed. The ABI includes `registerExecutor` but the post-D8 method list omits it. Both the list and the ABI file still declare `registerArtifact(String, String)`. Java and JNI use `registerArtifact(String, byte[])` to pass sealed file contents. Check the name and descriptor within a single method: the current regular expression can match a later method’s type. A matching file digest cannot detect this. The process document uses schema 1, not the storage schema. Its immutable `runtimeFacts` are separate from options. Changing a fact requires a new context. An unknown required fact leaves contract selection pending.

A profile is mandatory exactly when the process snapshot includes Settings. A JSON null means absent. An older valid document is ignored. Equal `documentGeneration` requires identical content; conflicting content or an invalid document stops the managed set. Omission revokes the profile. A valid `hidden` or `none` update may retain an already active Settings host with unchanged facts outside uninstall cleanup. It cannot create one. The UI shows `configuredStartup` for next boot, falling back to effective `startup` only when the field is absent.

For a valid snapshot the context is created before the agent. A nonfatal construction error affects only that slot. Exact replay does not retry construction; a newer snapshot can. Callback faults are ordered within the lifecycle. A retryable fault leaves the agent active; only its key can clear it. Revoke the channel before cleanup. A `VirtualMachineError` or `ThreadDeath` is not a recoverable failure, including through reflection and publication.

When cleanup is pending, the old controller retains ownership. Its retry loop allows three retries at 250 ms intervals. A later reconciliation can probe an exhausted cleanup for late completion. During replacement, only the latest pending initialization survives. Even immediate cleanup waits for queued status sends before handoff. Explicit stop cancels the replacement. Missing process identity leaves initialization retryable without advancing the generation. Early failure reports use a separate serialized publisher. Both queues hold at most 64 waiting reports; overflow drops the oldest. Draining the queue does not prove daemon receipt.

## Optional startup evidence

The first `startupApplication` from the current backend may precede or follow readiness. Neither implies the other. Never relabel it after a document or lifecycle change. Both generation numbers in the receipt are decimal strings. `observedAtBootMs` uses Android elapsed realtime, not the daemon’s receipt time. Report `matchedNoop` or `writeVerified` with 1–16 unique matching desired/actual pairs. Contract and semantic names allow 96 characters each, intent 64. This Java interface does not establish a native vehicle result.

Serialized status permits 128 bytes for a reason, 8 KiB for details and 64 KiB for the document. If optional evidence overflows, fall back to base details or the entire base report. Oversized base status is still invalid. Successful callback admission and release are silent; rejection, reentrant drain, interruption and timeout remain diagnostic.

## Component checks

The component wrapper pins Gradle 8.9. A batch-file syntax check is not a Windows run. `verifyRepositoryLayout` delegates to `verifyProductionDexOwnership`; it is not a blacklist of paths. Check the descriptors after D8, not just package names. `AgentBinaryPatchPlan` belongs to `font-cyrillic`, generated `ComponentSpacing` to `ui-qinggan`. Neither belongs in common. Check that one child loader cannot load a sibling module.

`verifyReleaseCoverage` uses descriptor placement and combines JVM and OEM fixture execution data. It enforces line and branch floors and selected test inventories, not execution under ART. The old `SettingsAndroidRuntimeIntegrationTest` inventory is commented out. Verify the real host lifecycle separately. The OEM driver digest binds the executable bytes, not a compatible vehicle.

## Related pages

- [Agent development](agent-development.md)
- [`settings` agent](agent-settings.md)
- [Native runtime](native.md)
- [Updates](updates.md)
- [Security](security.md)
