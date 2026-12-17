# Complete removal

**English** | [Русский](uninstall.ru.md)

The `uninstall` operation restores the proven original state and removes every Voboost object. It has no fixed reboot count: each reboot occurs only when the current phase proves it necessary, and only complete absence verification proves success.

## Owners and entry points

In the vehicle, the [settings agent](agent-settings.md) reserves one request. The `ui-qinggan` executor opens the stock dialog. Cancellation or delivery failure allows a retry. `confirmed` only records user consent; after `accepted` or `busy` the panel sends no further request. The daemon owns removal. The [Android app](application.md) neither shows the dialog nor initiates removal. The socket checks the system UID and process name `com.qinggan.app.setting`. The production [handler](../src/inject/daemon/src/uninstall.rs) publishes the same file request as the desktop entry point. An in-memory flag is used in the unit test. A duplicate normally gets `busy`, except for allowed resumption after a cluster failure.

On the normal desktop path, the GUI asks for confirmation. The installer invokes the installed management command. With a verified inventory, `desktop-uninstall-authority.json` is saved with mode `0600` before the empty marker. In schema 2, `requested` binds the transaction and boot to `requestNonce` and `manifestSha256`. A retry keeps the original nonce. Exclusion lasts through output and flush. Empty output without that evidence cannot confirm preparation. Even a full request receipt does not prove the irreversible phase started.

```text
/data/voboost/voboost-inject --request-desktop-uninstall
```

Both entry points publish a durable request on Android. The installed software uses the installation inventory and original files recorded on Android and QNX. If QNX is provisioned, the installed Android service delivers the original signed request over pinned mTLS. Android can remove the package and its overlays while QNX is unavailable. The protected request, journal, and bootable recovery runtime stay in place through that wait. Init resumes the Android transaction across reboots. The desktop observes progress and independently checks Android absence after the final boot. Disconnecting the desktop after admission leaves the request and journals on the device.

The desktop selects this route via the installed program's `--uninstall-protocol` response. It uses the existing recovery path for older installations and when the installed program is missing or cannot execute. Recovery relies on device probes and retained evidence for each object.

An explicit fresh installation also supports a vehicle already removed through Settings while the computer was disconnected. It first proves complete Android absence and the stock QNX surfaces. If old host credentials remain, their exact private directory is preserved under its original basename followed by `-unconfirmed-<boot-id>-<nonce>`. Each preservation selects a new random nonce, so an earlier archive from the same boot remains intact. The active slot is then available for a fresh pairing. This preserves recovery material without claiming a signed removal result for the old pairing. An installed product, unknown surface, changed directory, or collision at the newly selected preservation destination blocks this path.

On macOS distinguish normal removal, resuming cleanup and preparing a fresh installation. Without a retained host pairing, check for a cluster before admitting a new request. Unknown is not absent. A stock-state check for a fresh installation does not establish signed removal of a previous pairing. The packaged installer still needs two checks: refusal on a copied installation without pairing, and full removal after a fresh install with retained pairing. See [pairing](installer-cluster-pairing.md).

## Recovery after Android runtime removal

If an earlier teardown has already removed the Android runtime, recovery inputs remain inside `/data/voboost/recovery/<transactionId>`: private pairing material, the original signed request and recovery components. They are removed last. An unavailable QNX does not prove its absence and does not authorize discarding these inputs.

After Android cleanup and a new boot, the installer verifies all ordinary Android surfaces except the retained root and separately verifies the allowed inert recovery contents. Successful checks yield `partial`, containing `android-clean` and the pending `cluster` domain. The installer preserves pairing and refuses a fresh installation on that result. Full completion still requires complete absence, including recovery.

Once the ordinary `voboost-inject` has been removed, a closed ADB operation reads public authority from the single protected transaction directory. The installer verifies the original signed request against the Android key in retained desktop pairing and checks the QNX pairing identity. A stored `completed` value is not a receipt and never authorizes key retirement. This reader starts no agents and installs no additional program on the device.

Provisional and final receipt operations also use the protected recovery directory when inject is absent. The backend verifies each signed QNX receipt before sending it. A bounded private upload is synchronized before exclusive publication; an identical retry preserves the existing file, while conflicting contents are rejected. Final receipts are preferred after an interrupted acceptance.

After QNX finalization, the installer authenticates the original request, final QNX receipt, native uninstall report and new Android absence observation together. A closed completion proof rechecks those exact records and the current boot before admitting the existing emergency cleanup. Ordinary recovery still refuses pending QNX data. The native report and recovery survive ordinary cleanup failures; recovery is removed after the other product objects.

Offline continuation requires the retained protected desktop pairing. Missing pairing does not authorize discarding the device snapshot or accepting an unsigned absence result.

## Preparation and ownership transfer

`voboost-inject` queues the signed Cluster request and starts the device-owned delivery worker. A positively identified pending request allows package and overlay cleanup, with the installed runtime available for recovery after reboot. It then freezes generation activation, stops injection jobs, clears pending retries, and requests a Launcher cache drain. This preparation does not remove every in-process hook or stop every injected agent. The terminal reboot removes the injected code; subsequent absence checks verify the result.

After preparation, `voboost-inject` creates `recovery/<transactionId>/uninstall-journal.json`, publishes the root `operation.json`, and asks init to start the fixed no-argument `/data/voboost/voboost-uninstall`. The program accepts ownership only from init, with UID 0, a fixed `root:root 0700` executable, an `uninstall` role signature, and consistent journal and `operation.json`.

## Admission for destructive steps

Check the permanent inventory, current and original policy, `voboost.rc`, system executables and libraries, user-0 package, AppOp and operation authority. Evidence depends on the object: executables need a signature role and installed file identity, while replaced system data also needs a proven baseline. The journal does not contain two full copies of every object.

An object is not changed when Voboost ownership is unproven, its path or inode changed, a link is present, a bound is exceeded, original data is missing, or current bytes do not match the installed boundary.

[APK removal](../src/inject/uninstall/src/transaction/package.rs) checks user-0 package `ru.voboost`, path, inode, size, v2/v3 certificate and positive `versionCode` twice. Disappearance between observations is an error. If absent at the outset, registration must also be absent. PackageManager gets a version guard. Recheck the exact name in the `-u` listing after the call, not a substring shared by a translation package. Certificate parsing does not replace content signature verification at installation. The observations and removal are not atomic: a privileged reinstall with the same name, version and certificate is not excluded.

## Normal removal with a paired cluster

The following is an example, not a fixed reboot schedule. If a disconnect leaves the outcome unknown, correlate the request, journal and current boot first. A timeout alone never authorizes replay.

1. Android records the removal request and starts QNX restoration. QNX restores its original startup files, reboots once, checks that the previous boot and Voboost processes are gone, and removes its own files. Android verifies and retains the signed QNX receipt. An Android preparation error leaves the QNX request active.
2. Android removes the application and the managed localization overlays, then reboots. The uninstaller resumes from its journal and checks the new boot, Enforcing mode, and package and overlay absence. While QNX is pending, Android can restart the frozen removal service in another boot. The uninstaller verifies the final QNX receipt before removing that service and the remaining runtime.
3. Android restores the original SELinux policy and verifies its own teardown. With QNX already confirmed, the uninstaller removes the remaining recovery data and its own executable, then requests the second Android reboot. The connected installer verifies the final boot after the removal program has gone.

## States and conditional reboots

```text
uninstall-prepare
→ uninstall-agents-stop
→ uninstall-policy-restore-prepare
→ uninstall-app-remove
→ uninstall-runtime-remove
→ uninstall-terminal-cleanup
→ device-owned absence predicate
→ remove `/data/voboost`
→ external absence verification when an installer is connected
```

The phase is not renamed for a reboot. When the journal identifies a specific object, an observation unavailable in the current boot, and a post-boot verification predicate, `operation.json` retains the current phase and receives `outcome=reboot-required`. After the boot ID changes, the operation returns to the incomplete phase instead of incrementing a predetermined phase counter.

For one-based phase N, `running`, `reboot-required`, and `failed` use sequences `3N-2`, `3N-1`, and `3N`. Before removing the root, the watchdog publishes `uninstall-absence-verify` with `reboot-required` and a proven reason. A failure retains a short safe message and the same journal for an explicit retry; while the root exists, the installer observes all progress through `operation.json`.

A reboot is permitted, for example, when a current process retains an inode being removed, policy must be checked after boot, or init still observes a removed service. It is not performed for convenience, to wait for time to pass, or to repeat an already proven step.

## Restoration and removal

The operation restores the current firmware's stock policy, the original AppOp, and proven original bytes of changed system objects. Restoring stock vehicle choices does not preserve Voboost preferences. Publication is atomic and restores owner, mode, and label.

PackageManager removes the APK. The operation separately removes verified runtime objects, generations, agent state, logs and transaction data. The running uninstaller hands terminal cleanup to a disabled init service with a fixed endpoint and exact journal so that the service can remove the uninstaller executable, `voboost.rc`, and the `/data/voboost` root itself.

Terminal cleanup accepts no paths from arguments or the journal, creates no new log, and writes no diagnostics outside the operation. Until the root is removed, `operation.json` and the journal expose state. After root removal, only external verification can provide a result.

## Absence verification and result

`voboost-installer` or another trusted external observer verifies the absence of:

- the user-0 `ru.voboost` package and its AppOp
- application directories `/data/user/0/ru.voboost`, `/data/user_de/0/ru.voboost`, and the `/data/data/ru.voboost` alias
- `/data/voboost` and every known mount or bind-mount trace of that root
- `/system/etc/init/voboost.rc` and Voboost init services
- processes whose executable, mapped libraries, or open files belong to Voboost
- Voboost policy types, transitions, and permissions in the active policy
- system programs and Voboost libraries at the recorded installation paths

Before the terminal reboot the init service records the reason, predicate SHA-256 and current boot ID. While installed services still exist they can repeat an intermediate check after the boot changes. Do not allow a reboot loop for an unchanged observation. Once the last service is removed it cannot check the next boot.

The result must also cover known Android localization overlays and their PackageManager and OverlayManager registrations. For QNX on an applicable profile, verify restoration of the original `boot_cfg.xml` state and absence of Voboost startup entries, runtime components and pairing data through trusted observations. If a required observation or the original state is unavailable, report the affected object and reason as a blocker. An inapplicable check requires positive platform evidence. Repeating removal on a clean system still requires current evidence.

The device does not retain `uninstall-complete` because the root has been removed. When removal starts from a computer, the installer produces a local result bound to the `transactionId`, last boot ID, and complete absence-check set. Removal from vehicle Settings follows the same device-owned path and does not require a running installer. The tab disappearing does not prove completion. It cannot serve as a final report once removed.

## Idempotency, crash cuts, and cleanup

Before removing each object, the journal persists the intent and boundaries. After interruption, the program observes the object first: absence counts as success, the installed boundary permits deletion to be retried, the original boundary proves restoration, and a third state blocks the step.

Removing one object never permits another to be skipped. An error does not move an already safely restored object back to the Voboost state. While the root exists, another run with the same `transactionId` resumes the journal; after root removal, only absence verification is allowed.

A foreign object is never removed to force completion. `complete` is not inferred from one missing marker file, process exit, or PackageManager success.

## Partial-state checks

- Vary every required inventory member, an extra file, foreign or missing SELinux context, owner, mode, link count, size and replacement during a read. Test primary, recovery and emergency programs with a signature for another role and require refusal before mutation.
- On failure before preparation commits, verify unchanged choices and readmission of jobs. Lifting the freeze does not prove every process received a compensating document. After commit, a service start failure requires continuation of the same operation.
- With startup `none` and a confirmed daemon stop, verify Launcher cache cleanup. Match PID and start time, endpoint, generation, catalog, revision and nonce. Queuing or EOF does not establish a completed cache drain.
- On Android 9 interrupt after `COMMIT`, at recovery-state, executable, root and init-file removal, and at the reboot request. Observe the init service and cgroup, resumption and absence after boot.

These are acceptance conditions. A host inventory parser test cannot exercise service handoff and device filesystem changes.

## Implementation sources and gates

- [Request delivery](../src/agents/src/main/java/ru/voboost/agents/settings/SettingsUninstall.java) and [dialog](../src/agents/src/main/java/ru/voboost/ui/qinggan/SettingsUninstallFlow.java)
- [Daemon](../src/inject/daemon/src/uninstall.rs) and [installer checks](../src/installer/src-tauri/src/commands/device_workflow.rs)
- [Duplicate prevention](../src/agents/src/test/java/ru/voboost/agents/settings/SettingsUninstallRequestGateTest.java) and [dialog transitions](../src/agents/src/test/java/ru/voboost/ui/qinggan/SettingsUninstallFlowTest.java)
- release gate: crash cuts for every destructive step, a conditional reboot only with new evidence, and complete absence verification after the last boot

Cluster cleanup progress precedes Android uninstall admission. Its retained status does not claim an Android operation or require an uninstall WAL that has not yet been created. Local receipt-lock contention is retried with a bounded backoff; remote teardown is not replayed by this retry policy. A terminal preparation failure is published as `prepare-failed`, distinct from `prepare-rolled-back`, and keeps the request's original boot and nonce for desktop correlation. Only a new validated user publication may restart the failed worker in the resident process. A CLI-local in-memory reset cannot do so.

## What to verify at handoff

- A request is not a committed operation. The [preparation marker](../src/inject/daemon/src/uninstall.rs) `uninstall_do.json` belongs beside the recovery journal, not among permanent originals. After an ambiguous write, recheck the marker and operation binding. At lease handoff the [primary worker](../src/inject/uninstall/src/transaction.rs) permits up to 20 waits of 250 ms only for `operation busy`. An action precedes its durable phase. Check idempotence on interruption between them.
- If the injected launcher survives disconnection, maintenance can rebind that same instance without activating agents. Successful [cleanup](../src/inject/uninstall/src/cache_cleanup.rs) covers only `.vbi1-<64 lowercase hex digits>.bin` and its `.bak` and `.new` siblings under `cache/icons`. Corruption does not change ownership. Normal removal checks the boot and transaction. A no-endpoint record is not a reply: independently check remaining processes before and after cleanup.
- **Cache failure does not block removal.** [Preparation](../src/inject/daemon/src/runtime.rs) can continue without a reply. At package removal a cache cleanup failure yields a warning, while resource and package errors propagate. Successful package removal does not establish cache absence.
- Keep the same boot binding until terminal cleanup. Restoring policy on disk does not load it in the kernel. Recovery also needs the original digest files, including records of original absence. Check the combined platform and mapping file on Android 9 and the platform, `system_ext` and product set on Android 11. A preferred ODM policy precludes relying on vendor publication.
- The [watchdog and successor](../src/inject/shared/lifecycle_uninstall_terminal.rs) run in separate init services. Use `watchdog.sock` under the private transaction directory without truncating the ID. The watchdog commits before `ACK`, verifies the successor and persists the reboot reason before `GO`. After executable removal verify continuation by an already running survivor. A retained service definition alone cannot start a missing executable. Check [mount state](security.md) separately.

## Next

- [Operation storage](storage.md)
- [Security](security.md)
- [Testing](testing.md)
