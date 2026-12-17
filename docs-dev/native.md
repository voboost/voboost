# Native runtime

**English** | [Русский](native.ru.md)

The native runtime lives in [`src/inject`](../src/inject). The Cargo package `voboost-daemon` builds two resident programs: `voboost-daemon` owns runtime state, configuration and file logs; `voboost-inject` owns agent admission and injection. The integrated product still requires a new signed release and runtime acceptance.

## Source boundaries

`src/inject` contains `daemon/`, `injector/`, `implant/`, `install/`, `restore/`, `uninstall/`, `selinux/`, and `shared/`. Shared privileged wire/storage types and APK identity verification are flat modules in [`contract`](../src/inject/contract). Java runtime source is owned separately by [`src/agents`](../src/agents/src/main/java/ru/voboost/agents).

## Process admission and injection

`voboost-inject` checks PID and start time, exact `argv[0]`, UID, SELinux context, executable and ABI before admission. The C injector checks identity again after stopping the thread group. It owns the temporary ptrace state and loads only the matching implant. Check register restoration and signal handling separately on each failure path.

The release uses flat versionless names `libimplant-arm64-v8a.so` and `libimplant-armeabi-v7a.so`. Each contains the statically linked LSPlant and dex_builder libraries and one static C++ runtime.

## Bootstrap and lifetime

`voboost-inject` opens verified generation files through retained descriptors and passes `agent-common.dex` plus only target-specific module DEX. The implant bounds the bootstrap envelope, materializes sealed memory-backed files, attaches to ART, prepares LSPlant, and starts `AgentEntry`.

A successful `dlopen` is not readiness. Java acknowledgement binds generation, process start time, target, and connection epoch. On stop, callback admission must close before hooks and JNI resources are released. Loaded code may remain until the OEM process exits, but no active hook or transport owner may survive cleanup.

## Division of authority

`voboost-daemon` owns persistent runtime configuration, agent state and file logs through a private authenticated protocol. `voboost-inject` owns applicability, generation publication and update admission. The app supplies untrusted candidate bytes; the installer supplies a packaged closure and observes typed operations. Neither can execute an arbitrary native path or select native roles.

## Native vehicle agents

Agent-owned Rust codecs are colocated with their Java agents and declared through `native.source`. Gradle generates the selected native registry before the daemon build. The owner caches enabled selections after a durable config commit. Ordinary startup-mode changes apply on the next boot; the explicit hidden-interface recovery gesture is the exception. No agent config or log history is reread on each native poll. The owner creates a new write-only log session at startup without reading log history.

The owner reads CAN through a bounded Netlink receiver (protocol 21) with kernel sender, group, framing and truncation checks. Unsupported kernel datagrams are discarded, not treated as a receiver failure. Disabled native parts drop their samples; a transport error clears samples and repeated identical waits do not repeat log events. Samples are receive observations, not user choices or proof of ECU freshness.

Before `CanBusService` starts, the owner can send an agent-encoded command through the early native ioctl backend, subject to its admission and input checks. Once the service is detected, the raw backend is retired for the daemon lifetime. Later commands use an authenticated semantic queue through inject and a thin Java transport that calls the OEM setter; Java does not own feature policy, and an unavailable endpoint does not trigger raw fallback. An accepted setter call is not proof of ECU application; fresh CAN receive observations are separate evidence.

This source implementation requires a new signed release and runtime acceptance. The new native CAN driver is absent from Voyemu; receive, NV and property access rights, SELinux runtime behavior and physical 3–5 second timing remain unaccepted.

Agent-owned decoders return named scalar fields. The daemon keeps samples by source and field, so Forced EV state and drive mode do not overwrite one another. Debug events identify the field and its OEM scalar value; unchanged values refresh receive time without repeating a change event.

The device installer resolves static hardware facts before publishing the init service. Normal daemon startup reads the existing trusted `vehicle.json` and does not open NVRAM. Native powertrain admission checks cached facts against current identity axes; missing, corrupt, contradictory or mismatched facts keep Forced EV unavailable. Do not use `voboost-inject --recompute-profile` for a refresh. The [entry point](../src/inject/daemon/src/main.rs) rejects the argument before it can reach that handler. Existing DEX selection consumes the trusted installed profile; native cache binding does not claim per-car identity or global copied-profile detection.

## How the product manifest is verified

Check the exact `voboost.json` bytes against a detached 64-byte Ed25519 signature. The manifest and signature use mode `0600`. [Each role](../src/inject/daemon/src/installed_product.rs) has one authority: installed APK, active generation or file in the product root. Root files require `0700` for executables and `0644` for data. Check the open file, not just its name: type, owner, mode, link count, size and digest. Match libraries to the process ABI. Equal versions do not replace these checks.

## Component implementation and development

The Android 9 and 11 implementation combines two resident programs, in-process code, separate system programs and SELinux policy. Read the requirements alongside the current entry points: some older protocols no longer admit writes.

### Components

- `daemon/` builds two resident programs: `voboost-daemon` owns runtime configuration, state and file logs; `voboost-inject` verifies agent inputs, manages generations, selects eligible processes and starts injection
- `injector/` owns the bounded ptrace transaction, implant loading and cleanup, including the restoration result on interruption
- `implant/` attaches to ART, loads DEX from supplied descriptors, initializes LSPlant, and serves agent runtime channels
- `install/` continues an authorized installation on the device and writes a verifiable operation result
- `restore/` accepts the current stock state after an OEM firmware update as the new baseline and reapplies permitted Voboost changes
- `uninstall/` stops Voboost, restores the baseline, removes Voboost-owned objects, and proves their absence
- `selinux/` contains the policy and system program for fixed policy and label changes
- `contract/` contains the flat `voboost-contract` crate for APK identity, operation, install/generation, canonical product-release and app/daemon status contracts; `shared/` contains implementation helpers that do not belong to that public contract
- `cluster/` contains the [QNX native agent controller](../src/inject/cluster/native/src/controller.rs) and module interfaces
- `test/` and `tools/` contain host tests, contract checks, and release tooling

### Responsibility boundaries

For Forced EV and pedestrian warning, Inject accepts `owned-intent` from the corresponding resident source with key `intent`, `on` or `off` and a positive capture stamp. It sends [SaveDesired](../src/inject/daemon/src/agent_events/desired.rs). The owner binds the producer PID and start time from the connection. For each field in a boot, [ordering](../src/inject/contract/desired.rs) uses request IDs within an origin (producer PID, start time and endpoint epoch). The capture stamp correlates the `I` receipt after `U`; it is not a global ordering clock across origins.

An exact repeat of the latest input and value is `replayed`; changing that value under the same identity is a conflict. An older or equal request for a known origin is otherwise `superseded`. A fresh authenticated OFF blocks automation before the durable write. A failed write can leave that block in memory, not necessarily across a restart. After a lost response, read the owner’s [saved choice](storage.md); a successful save is not CAN readback.

The owner [rejects the old prepare and finish requests](../src/inject/daemon/src/owner/server/intent.rs). It neither writes an auxiliary choice journal for this operation nor replays an old pending action. A field revision takes precedence; without one, an outstanding legacy entry blocks the source. Verify a lost response, a later OFF, an older ON from the same origin and a changed endpoint separately.

The private owner protocol authenticates root peer credentials, the exact executable path and trusted file metadata on every connection. Each process retains at most one successfully role-verified executable descriptor for daemon and inject. An unchanged descriptor identity reuses its Ed25519 result without rereading the binary; replacement or changes to inode, size, links, ownership, permissions, modification or change times require verification again. The cache pins the descriptor, rechecks the current process executable, exists only in memory and never stores firmware compatibility hashes. A cache hit authenticates the executable, not vehicle input authority or permission to send CAN commands.

Neither resident downloads updates or chooses user features. The Android app prepares an untrusted proposal, and `voboost-inject` verifies signatures, closed schemas, complete inventory and process eligibility before publishing a generation and injecting it. It requests persistent runtime changes through the authenticated owner protocol.

`voboost-inject` keeps one synchronous control loop and dispatches blocking injection/rebind jobs for all available distinct PIDs in catalog startup-priority order. Fresh targets and pending retries share that order; retries win equal-priority ties. Each PID has one complete bootstrap owner, and one bootstrap carries all applicable process modules. Only the control loop adopts owned result descriptors, reconciles current desired state and publishes status through the owner. Stop, uninstall and native update handoffs drain active jobs before releasing ownership; old-generation completions remain controlled under their original resident authority. Use the highest priority of enabled members and executors in the process: vehicle, interface, applications, background. An omitted member priority means applications. A target with no members defaults to background. Absent targets do not hold up ready ones. This orders dispatch, not completion.

The injector does not choose a PID or Java contract, the implant does not read persistent Voboost files, and agents never receive root. Installation, restoration, removal, and SELinux changes run in separate system programs with closed workflows.

[Emulator diagnostics](../src/inject/daemon/src/emulator_diagnostic.rs) distinguish five faults: startup mode rejection, vehicle state reply loss, one transport loss before uninstall admission, native store read failure and native store write failure. In a `startup-mutation-lock` window the [handler](../src/inject/daemon/src/agent_events/desired.rs) rejects the write before sending `SaveDesired` to the owner. Neither a busy operation nor generation lock ownership proves this rejection. On the same signed kit in QEMU under SELinux Enforcing, correlate the [installer receipts](installer.md), JNI retry or cancellation and the Settings message.

Beta1 uses separate trust roles for the Android APK, product manifest, agent catalog, restore authorization, and native executables. `voboost.json`, `agents.json`, and `restore.json` have distinct authority. The native-executable role signs ELF files with a mandatory binding to `daemon`, `inject`, `install`, `restore`, `uninstall`, or `selinux`; the SELinux program is accepted only with `role=selinux`.

The device has no mutable trust store and no runtime key rotation. Public keys are embedded in verifier components, and a key change requires a coordinated release or computer-assisted installation.

`contract/release.rs` consumes the product-owned `voboost.json` schema and shared adversarial fixtures without depending on the product builder. Initial installation uses that signed manifest, one flat `voboost-app.apk`/native/agent closure and a manifest-bound `staging.json`; it computes the first agent selection from daemon-owned vehicle facts and never consumes an app-authored selection receipt. Runtime injection, OTA activation, restore, and active native status use the same signed product authority. `contract/status.rs` defines the channel-independent manifest-digest-bound proposal, active identity, result, and descriptor handoff.

Install, restore, and uninstall request only the reboots required by the current verified phase. Uninstall has no predetermined reboot count: it completes after terminal cleanup and proven Voboost absence.

Native uninstall journals the original block protection. [Verify its restoration separately](security.md): on successful system file mutation the production path relies on reboot rather than an immediate read-only remount. The init worker tolerates a bounded handoff from the triggering daemon. Both require SELinux Enforcing.

Remote calls keep transport outcome separate from the function result. A failed call fences further target calls and reports the failure stage and register-restoration outcome. Register restoration alone does not prove ART managed-stack continuation safety; the Android Launcher stack-walk crash remains under investigation.

Optional LSPlant diagnostics mark DEX/JNI work, entry into the GC critical section, SuspendAll and hook mutation. They use the ordinary channel without waiting for the mutex or a full pipe. Missing markers do not identify a lock owner or prove that a stage was skipped. After Java initialization only Launcher and Settings receive the optional main-thread diagnostic call. Its failure must not undo initialization or change acknowledgement handling.

For the exact managed bootstrap load, native loader/dlsym work retains the whole-group guard. The injector then disables execution clone tracing and detaches peers before ART initialization, retaining execution-TID restoration and cleanup ownership. Failed entry stops initialization; newly created untraced workers are excluded from managed cleanup ownership. Target scheduling and managed continuation still require runtime verification.

Remote diagnostics distinguish saved original PC/LR and their validity from callee stop PC/LR, with fixed native/managed-init/handoff phase labels. These fields are copied from already captured registers; they neither identify a lock owner nor prove a direct caller or ART continuation safety.

For non-return signal stops, bounded callee diagnostics run before original-context restoration. ARM64 reads at most sixteen saved FP/LR pairs inside the exact stopped execution stack, reporting only addresses and availability. Partial, invalid or unavailable chains never claim complete unwinding; unproven ARM32 frame layout remains unavailable. Signal delivery and restoration policy are unchanged.

The production hook bridge requires the per-hook LSPlant publication extension. It publishes the genuine reflected Java backup before target entry activation, outside SuspendAll; rejected publication aborts activation. The Java afterreturn setter is idempotent. Runtime OFF/ON acceptance remains a separate gate.

### Cluster owner epoch

The Android authority epoch for the QNX mailbox belongs to the resident `voboost-daemon`. Inject reads it through the authenticated private owner protocol and does not create or cache a substitute epoch. Restarting inject therefore preserves the QNX owner epoch; replacing the storage daemon creates a new one and invalidates observations and delivery leases from the previous owner. An unavailable owner rejects the operation rather than issuing a local fallback epoch. This identity is separate from the logging writer ID and does not require reading historical logs.

Mailbox state reads and commits use the private owner protocol. The owner validates the complete canonical mailbox schema and performs a byte-exact compare-and-swap on the fixed private `cluster/mailbox.json` path. Injection retains the cluster transaction lock while requesting the commit; the owner does not reacquire that lock. An unavailable owner or a conflicting document fails the operation without a local write or mutation replay.

Signed requests, receipts and uninstall reports are also written by the daemon. The protocol selects a fixed document role, never a caller-provided path. Before committing, the daemon verifies the paired signature; receipts and restoration reports must correlate with the retained pending request. Unsafe existing destination files are rejected.

Pairing import sends bounded protected material from the authenticated injector to the owner. The injector retains release-role separation checks; the owner validates the canonical provision, paired signing seed and credentials identity before writing fixed private files. It publishes provision last, resumes matching interrupted imports and performs no writes for an exact completed retry. A missing mailbox under an existing provision is an error, not permission to recreate authority. Persisting pairing data does not by itself verify delivery through the courier.

### Development

Requirements include the Rust version from `rust-toolchain.toml`, Node.js `24.13.0`, npm `11.6.2`, Git, Android NDK `29.0.14206865`, `cargo-ndk` 4.1.2, OpenSSL, and `uncrustify`. Set `NDK_HOME` to a complete shared upstream NDK installation outside project checkouts. Make forwards that path as `ANDROID_NDK_HOME` for `cargo-ndk`; it does not download an NDK. Product builds use the same path in the explicit `androidNdkHome` build input.

From the product root, for the standard macOS SDK location:

```bash
export NDK_HOME="$HOME/Library/Android/sdk/ndk/29.0.14206865"
make -C src/inject check-ndk
```

Voboost and Voyemu can use this same installation. Removing or rebuilding either checkout must not remove the shared NDK. Retain upstream host helpers, including Python scripts used internally by `ndk-build`.

First run [`make init`](build.md) from the product root. Then enter the component directory. The remaining commands in this section, including `make build`, are component targets only:

```bash
cd src/inject
make check
```

`make check` checks prerequisites, not behavior. `test-tooling` runs the [tooling tests](../src/inject/package.json), while `lint` runs [Rust checks and C/C++ static analysis](../src/inject/Makefile). Run the host tests and build separately:

```bash
make test-tooling lint
make test
make build
```

The [local wrapper](../src/inject/tools/with-ephemeral-native-role-keys.ts) creates four temporary Ed25519 pairs, passes paths to the child and removes the directory on return, including on failure. To build Android development artifacts this way:

```bash
npm run dev:android
```

This command runs `make build-android build-selinux` with temporary keys. The Android build [checks the resolved path](../src/inject/tools/test-daemon-versionless-reproducible.sh) before creating the target directory. The absolute `CARGO_TARGET_DIR` may contain only ASCII letters, digits and `_./+-`. Relative paths resolve from `src/inject`. The default is `src/inject/target`, so even a space in the checkout path stops the build. Quoting does not help: CMake and `ndk-build` expand the path as Make words.

`make build` builds the host binaries of the daemon package in the Release profile and does not prove Android, ptrace, init, or SELinux Enforcing behavior. `npm run dev:android` builds Android development components but does not prove installation or operation on a device or vehicle. The [Linux coverage check](../src/inject/tools/check-native-coverage.ts) requires named functions to run and nonzero line and branch coverage separately in `injector.c`, `elf_resolve.c` and `implant.cpp`. An aggregate percentage cannot show that.

After `make build-android` the product builder invokes `node tools/prepare-beta1-unsigned.ts <output-dir>`. The [export inventory](../src/inject/tools/android-artifacts.ts) contains nine unsigned files: six system executables, `voboost.rc` and two implant libraries. The extra `cargo-restore` input is cross-checked, not exported as a tenth file. Export requires the same verified build. It checks ABI, ELF hardening, absence of debug sections and host paths, and unsigned state. It reads no private key and publishes nothing. Output must be absent or empty. Export modes are `0755` for executables and `0644` otherwise. The [restore check](../src/inject/tools/check-restore.ts) also requires ARM64 PIE up to 8 MiB, `linker64`, RELRO, immediate binding, a non-executable stack, dependencies on `libc.so` and `libdl.so` only, equality with Cargo output and inequality with the uninstaller.

### Preparing the stock system

Native source preparation uses pinned build copies under `build/third-party-source/`. Live submodules remain unchanged; unexpected copy/source drift fails before compilation.

Initial provisioning uses adb root, adb remount and a verified setenforce 0 window. The installer restores Enforcing; post-reboot installation verifies Enforcing and rejects Permissive. This exception applies to initial provisioning and its pre-reboot retry. The desktop bootstrap and native SELinux helper inherit the stock shell execution label from private temporary creation, then retain the same inode at their fixed root-owned paths. Signature, byte and permission checks precede execution; product-specific labels are applied by the existing first-boot relabel service.

If the OEM root domain cannot read the loaded policy during initial installation, the signed helper reconstructs the stock boot source from matching firmware sidecars or fixed CIL snapshots through the stock compiler. Android 9 and 11 source selection is bounded and retains optional policy fragments; unsupported formats and unsafe inputs fail. Host fixtures cover source choice and child cleanup; actual installation remains a target gate.

Policy rollback includes the original init SHA selectors (one on Android 9, three on Android 11), including original absence. The committed schema-v2 policy metadata and terminal recovery retain these selectors until exact restoration is verified. A preferred ODM policy is rejected by the current vendor-only publication contract. Host checks do not establish initial stock-root publication privileges or target acceptance.

After opening the store and attempting to initialize native configuration, the owner logs `storage endpoint available` at `debug`. `processStartedBootMs` and `endpointReadyBootMs` use Linux `CLOCK_BOOTTIME`; `startupDurationMs` uses the process monotonic clock. `bootClockUnavailable` records missing or invalid boot time instead of zero. Check for a separate `Native configuration unavailable` error: endpoint readiness is not proof of valid configuration, ECU application or the start of vehicle wake-up.

## What still needs verification after the role split

Test storage access from an unauthorized peer, with an oversized message and after losing the daemon connection. None of these cases permits `voboost-inject` to write the files itself. Check that [log producers](logs.md) can still use their existing message formats. Before an offline transaction changes the owner's files, obtain exclusive operation authority and confirm that the owner has stopped.

With the signed bundle exercise cold start, stop, restart and failure for each process. Settings and log files must retain a single owner. During a hold, check that new work is blocked and existing connections cannot present stale acknowledgements as fresh. Correlate manual cancellation, runtime withdrawal and [stored choices](storage.md). Pausing requires an installed product, a saved plan and a daemon-role request. A hold has no timer. A [record read error](../src/inject/daemon/src/runtime.rs) is reported but does not by itself pause admission. Releasing a hold does not lift a safety fence. Uninstall can use a special maintenance rebind for cache cleanup.

On Android 9 and 11 separately observe process replacement and reconnection, interruption recovery, JNI initialization failure, ART module registration and deferred worker completion. Verify that an old callback cannot affect a new connection and that failure does not leave an unfinished operation. Cross-compilation and host tests do not establish operation under [SELinux Enforcing](security.md).

In an emulator under SELinux Enforcing exercise install, update, rollback and uninstall. Match each running executable to its installed file and signing role. Check wrong-role rejection. For a [mixed update](../src/inject/daemon/src/product_candidate.rs), restored system files do not establish complete rollback until the previous APK is confirmed. On length or digest failure compare the previously published bytes. Testing chunk boundaries during [verification](../src/inject/contract/status.rs) and [copy](../src/inject/shared/src/secure_fs.rs) does not measure peak process memory on target.

Check `vehicle.json` creation before service startup, boot readback and rejection of a corrupt cache. For PW and Forced EV check owner handoff and cancellation of restoration by explicit OFF. On the vehicle measure START or wake to independent ECU feedback. Neither command enqueue nor Java readiness establishes that timing or the physical result.

On QNX, check `gauge`, `point` and `light` separately. Before reading the locale, verify the ABI and size of the [`VbcLocaleHostV1` table](../src/inject/cluster/sdk/include/voboost_locale_host_v1.h). Getting the table does not start a process check.

1. Call `prepare` for the current process. Repeated requests share one [background probe](../src/inject/cluster/native/src/locale_identity.rs). Failure to start or pass it is final until process restart. Check methods, RTTI, properties and behavior, not firmware or application hashes
2. Call [`observe`](../src/inject/cluster/service/locale_observer.cpp). It neither starts preparation nor waits for it. Expect `WAITING_IDENTITY` while admission is pending, `UNSUPPORTED` on rejection or owner mismatch and `WAITING_UI` when the UI is not ready

On the owner’s current UI frame, resolve the symbols once, read the attached Screen’s actual `Node.Locale` through its property object and descriptor, and copy 1–31 printable ASCII bytes before releasing the shared owner exactly once. Reject missing or undersized output. With enough space, pending or failed observation clears the previous locale, capabilities and Screen identity. Host tests do not prove QNX object lifetime, resource registration or language selection.

Each ABI needs a clean NDK r29 build and a separate target run. Check symbol provenance, ART suspension timing, rejection after a thread change and register restoration on return. If the linker is busy, reacquire a safe point rather than relying on an earlier snapshot. Exercise the ordinary APK, system process and concurrent targets, including endpoint handoff after restart. One target’s result cannot stand in for another.

On Android 9 and 11 exercise [ART loading](../src/inject/implant/implant.cpp) on each target ABI. `Deferred` must not publish readiness. In the same live process with unchanged PID and start time verify a full two-phase retry with fresh pipes and newly read input. Old cleanup must not close a reused descriptor number. Separately induce a hard load failure and verify release of the attempt’s storage without publication or treating the error as `Deferred`.

Trace `memfd` lifetimes: keep DEX descriptors until consumption and sealed companion descriptors available for lazy reads throughout the resident generation. On failed replacement verify disposal of the staged set and continued access to the old set. On successful replacement or process exit verify release of the old set. [Pipe tests](../src/inject/daemon/src/bootstrap_pipe.rs) and `make test-implant` from `src/inject` do not cover this complete ART path.

From the same directory run `make test-selinux-real-policy`. The [three service lookup checks](../src/inject/test/selinux/test_real_policy.c) for `voboost` and `init` with unchanged `su` permissions apply to one policy fixture. On each target under SELinux Enforcing interrupt the pipe and verify session closure without fallback to reading configuration or state from files.

## Recovering supervisor configuration on QNX

Resident and offline changes share the same protected [`operation.lock` inode](../src/inject/cluster/native/src/operation.rs). Contention does not authorize a second writer. After acquisition and before writing, recheck restoration conditions under that same lock: the [service](../src/inject/cluster/native/src/service.rs) checks `restore.lock` and the [update helper](../src/inject/cluster/native/src/install_update.rs) also checks `uninstall-intent.json`. Change the conditions during contention and verify that earlier permission cannot authorize a write. Only initial setup without managed state may create the protocol or repair its own interrupted marker prefix under the same lock. Do not add a missing marker to an existing installation.

On a legacy QNX installation with no operation history, a missing marker does not establish quiescence. Use the supported maintenance route to establish independently both the authority to recover that installation and the absence of active work. Until then reject recovery and retain existing ownership records. Never fabricate operation history. On the host test missing-marker rejection and mutual exclusion between writers in separate processes. On QNX separately verify that offline recovery cannot overlap resident effects, supervisor delivery or live PW. Retain the outcomes of the competing operations.

A controller snapshot showing an earlier stop is not an acknowledgement. Even a repeated `Stop` must be consumed on the original UI thread. An outstanding newer stop prevents the previous completion from reporting `stopped=true`. Test missing frames, a failed stop and a second pending request.

Obtain independent review and the vehicle owner's permission before changing the QNX guest. For delivery through the OEM supervisor the installer may change only the [fixed configuration](../src/inject/cluster/native/src/supervisor_config.rs) at `/etc/clsboot/boot_cfg.xml`. Preserve unrelated XML verbatim. Do not replace executables.

1. During preparation validate file size (up to 1 MiB), schema, path, modes and nonce. Under the exclusive `supervisor.lock` retain the first original presence, mode and exact bytes. Updates must not replace this baseline with a modified copy. After interruption the persistent journal may authorize only exact completion or exact restoration. Preserve foreign state and block continuation. Verify restoration of all original mount flags, including read-only mode. Read back and compare the installed bytes before issuing the `Installation` receipt.
2. Obtain fresh authenticated child replies before and after checking the configuration against the receipt. Match the nonce, child identity and actual parent. Repeat the entire proof immediately before stopping the owner. Reject changes to any of these values or the configuration, as well as pending journal recovery. The current parent must be `sysmgr`; a `clusterboot` receipt is not a substitute.

In tests interrupt installation, update and restoration at each durable write. Separately change the file contents, mode or presence and verify that recovery preserves the foreign change. Failure ordering, lock behavior, mount recovery and authenticated observations still need QNX tests. Host tests cannot substitute for these results.

## Observe Android services

The [init rules](../src/inject/config/voboost.rc) mark both services `disabled` but not `oneshot`. They do not start automatically with their class. At `post-fs-data` relabeling starts first. Its ready signal starts the installer and owner. The owner's `running` state starts injection. When the owner stops or restarts, init stops injection too. Both processes use UID 0 and context `u:r:voboost:s0`. Verify the actual transition, crash restart and continuous multimedia uptime on a vehicle boot.

The services independently hold `daemon.pid` and `inject.pid` in `run` until exit. Require root-owned `0755` directories and a root-owned single-link regular file with mode `0600`. Before and after writing through the locked descriptor, the name and directory must still identify the same objects. A PID by itself does not prove ownership. Check init's own PID write as well. A second instance of the same role should never reach transport or log initialization.

The injection process handles management commands before taking its own lock. [Installed inspection](../src/inject/daemon/src/management.rs) allows up to 20 waits of 250 ms on contention. It distinguishes healthy, operator-paused, degraded, unknown and unrecoverable states. Check the signature and closure, recovery material, generation, effective plan, process identity, status and APK receipt. If the process executable is inaccessible, the first argument can be used instead. This is weaker than comparing device and inode. Do not promise zero writes on an incomplete installation: reading a missing plan can request default initialization.

Generation recovery waits while the installer owns either reboot, runtime verification, inventory commit or cleanup. Match the phase, outcome and reboot count. The observation delay doubles from 50 ms to one second. Only a stopped service qualifies for a start request, up to five times. Exhaustion does not authorize proceeding. [Generation handoff](install.md) after first boot is a separate phase.

On first admission or a change of effective mode, status is published before productive work and again at the end of the pass. Ordinary passes only need the final publication. This does not confirm immediate application of a next-boot choice. Even an empty agent set is sent as a whole document. Match the process, resident generation, catalog, requested IDs and document number. The ceiling is `i64::MAX - 2`. Exhaustion permits neither wraparound nor reuse.

For effective `none`, the [APK adapter](../src/inject/shared/src/package_execution.rs) requires user 0 alone, disables the package, cancels its jobs, force-stops it and independently verifies disabled state, no processes and no job 22082. Do not complete the transition while confirmation is pending. The service that stops is `voboost-inject`, not necessarily the owner. Only `none` admits a stopped injection process in the mode check. Unknown identity does not qualify. Enabling requires an unlocked user, package verification and the `scheduler-ready` reply. The receipt binds generation, manifest, boot and mode. If reused, also check actual jobs after package replacement.

## Switch generations while processes are running

The [main loop](../src/inject/daemon/src/lifecycle.rs) continues serving the shared socket, including cluster receipts during uninstall. The transport itself rejects OTA for requested or prepared removal. While injection jobs await collection, product mutation proposals and recovery are deferred. The loop then checks the active generation before accepting an incoming one. An uninstall freeze prevents incoming activation. A reboot or self-stop decision skips normal end-of-pass log cleanup.

A busy PID is not free for a new job even if its start time changes or the thread finishes before collection. Close a stale result from another instance without replacing the current connection. If the same instance loaded an older generation, retain control under its original authority. Deliver the current projection for that generation, but do not replay the obsolete job or accept changes to the new generation's settings from it. During shutdown keep serving connections until jobs finish and are joined. A child wait deadline is not proof of exit. When testing this requirement, account for [handler order](contracts.md): a generation check further down the code does not prove rejection on the save path.

Before cleanup verify all retained generations, not just `current` and `previous`. Their pointers are `0444` files with 64 lowercase hexadecimal characters and LF. Protect both generations, any resident ones and directories less than 24 hours old by modification time. An unidentified live target defers cleanup. Comparing the number of targets with distinct IDs can also defer it for several processes sharing a generation. Test corrupt generations and future modification times separately. In-memory attempt, crash and restriction records should not accumulate for retired generations no longer in use.

## Initial loading and reconnection

The [per-process payload](../src/inject/daemon/src/runtime.rs) differs from the release inventory. Limits are 64 files, a 2 MiB manifest and 64 MiB of aggregate payload. Check lengths and reserve space first, then verify each file again in turn. The common DEX precedes executors and modules with complete process allowlists. Interface and hidden modes register disabled applicable modules too, so they can start later without another load. Registration does not start an agent. None mode and a global disable omit those dormant modules. Java receives artifact bytes read from sealed memory files, not paths for Java to reopen.

One owner starts each PID, including retries. [Staging and commit](../src/inject/daemon/src/bootstrap_worker.rs) are distinct 160-byte messages. Match PID, start time, nonce, generation and catalog. Only complete delivery, thread restoration and successful helper exit authorize a separate worker with its own JNI attachment. The 20-second limit is checked when polling the outcome, not in the record receiver itself. Test late replies both before and after polling. A timeout must not forcibly unwind Java. Retire old channels before retry. Even if settings revert to their old values, a changed document revision cancels the old attempt.

Reconnecting a ready process replaces both pipes without restarting Java. Neither a parsed generation nor successful register restoration suffices. Match the handoff acknowledgement, retained catalog and process lifetime. In the first frame of up to 155 bytes, Settings eligibility and accepted document revision are independent. An old frame with no flag cannot establish Settings eligibility. Hidden and none modes can retain but not create it. Cache-only maintenance requires a revision.

[Reconnection retries](../src/inject/daemon/src/resident_recovery.rs) do not end at the third transient failure. From each failed completion wait one second, then five, then one minute each time. This applies to `InitFailed`, `Pending` and `RegisterDeferred`, not every rejection. Replacing pipes does not reset the count. Require an accepted current ready status for every selected agent or acknowledgement of the empty set after disabling them. An older generation qualifies only through the exact verified resident, endpoint and current document.

Test two different publication orders. For Java, publish the genuine original method before hook activation outside thread suspension. For native ART hooks, store the original address before threads resume. On JNI failure check exceptions and null results, release references and detach only a thread attached by the worker. Losing a pipe must not change the process-wide `SIGPIPE` handler. Symbol provenance matters particularly for the `JNI_GetCreatedJavaVMs` fallback: the last [loader](../src/inject/implant/implant.cpp) branch uses `RTLD_DEFAULT` without rechecking the library through `dladdr`.

## When to stop retrying

Discovery requires an exact catalog name and one matching PID. The `system_server` exception applies only to the signed Launcher target and never authorizes a restart. Check process start time on both sides of the maps read, all four UID fields and the SELinux context, not a firmware list or APK hash. The maps limit is 8 MiB and 65,536 lines. Reject partial or conflicting ABI evidence. [Map-based ABI detection](../src/inject/daemon/src/reconcile.rs) recognizes `/system` paths, not every APEX variant known to the native loader.

The [helper](../src/inject/daemon/src/injector.rs) uses the signed `voboost-inject`. Separate IPC steps have 20-second deadlines. This is not an overall time bound. Parent death differs from an IPC error while the parent survives. In the latter case the parent forcibly terminates the helper and waits for proof of exit even past the reporting deadline. Even if context restoration is uncertain, the [native code](../src/inject/injector/injector.c) attempts group detach and returns `unsafe-cleanup` (−8). This does not guarantee safe continuation.

A busy linker or C library before entry requires fresh group verification. Once the loader has run and timed out, even restored registers do not prove that it released locks. A [safety marker](../src/inject/daemon/src/loader_quarantine.rs) survives `loader-unresolved` (−12), unsafe cleanup or interruption. Do not retry a call, bootstrap abort or reconnection for the same process lifetime even after service restart. Match kernel boot, PID, start time and name. The check for 128 current-boot entries counts staging files too. Never evict records based on diagnostic status to free space.

## Related pages

- [Architecture](architecture.md)
- [Agent runtime](agents-runtime.md)
- [Storage](storage.md)
- [Security](security.md)
- [Testing](testing.md)
- [Installation](install.md)
- [Restoration](restore.md)
- [Full uninstall](uninstall.md)
- [Contract registry](contracts.md)
- [Product schema checks and semantic validation in code](../release/SCHEMA-CONFORMANCE.md)
- [Update and rollback: contract and recovery tests](../src/inject/daemon/src/product_candidate.test.md)
