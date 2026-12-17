# Device storage

**English** | [Русский](storage.ru.md)

The target permanent root is `/data/voboost`. The Android app keeps downloads and resume state only in its private sandbox; OEM target processes do not read the product root.

## Why there are two agents.json files

The [root owner](../src/inject/daemon/src/owner/server/desired.rs) stores private settings in `agents.json` with mode `0600`. Only `voboost-daemon` saves choices. Inside a generation the same basename denotes the signed feature catalog. Replacing settings with the catalog would lose choices on update. A running process is not the source of settings either: a feature can be selected but temporarily unavailable.

There is no separate UI language field. Settings follows the system locale, including Simplified Chinese. A document with the obsolete language field is not a valid choice. Translation and keyboard flags are [separate settings](agent-settings.md).

The [schema 2 contract](../src/inject/contract/desired.rs) limits the document to 1 MiB including metadata, with up to 4096 stamped fields and 128 origins per field for its last input boot. Reject an unsupported schema instead of resetting to defaults. `SaveDesired` is a separate owner operation, not a write to a product activation snapshot. It orders concurrent inputs by admission, not by physical tap time. An exact retry of the latest action and value does not advance the revision. Reusing its identity with another value is a conflict. An older request from the same origin cannot reassert a choice.

Check both `userRevision` and the most recent action for each field in `fieldRevisions`. Defaults fill only unset fields. Resolve conflicts in one atomic change without overwriting unrelated fields or child settings. Switching a feature off must stop pending activation before persistence. A Saved receipt confirms storage, not application. After a lost reply, read back from the owner. A late receipt for an older action must not move the checkbox.

A replacement can be visible after rename even if the directory sync failed. That is not a saved receipt. The owner’s `ReadDesired` synchronizes the retained file and directory before replying. Test a failed OFF before and after restart: the in-memory block survives a refresh, but an unwritten request can be lost on restart. Revocation does not necessarily undo an OEM operation already in progress.

Check [catalog conflicts](../src/inject/daemon/src/owner/server/desired_catalog.rs) separately. If the catalog is unavailable, a checkbox choice can be saved without authorizing activation. With a nonempty `groups` map the owner does not rewrite conflicting individual choices during refresh. The [runtime plan](../src/inject/daemon/src/plan.rs) considers only enabled groups, blocks the older conflicting selection and blocks both on a tie. A fresh plan starts with groups off. For a retained document a missing group defaults to on except for Cluster. If the map is empty the owner can repair conflicts using the signed catalog without incrementing the user revision.

Independently exercise write and `fsync` failures, owner restart, catalog changes, restore and rollback with a newer choice. Read back the value and revision each time. If an action is already in flight, verify cancellation or compensation and observe the actual result separately. Completed [removal](uninstall.md), including cleanup before a clean install, ends this history. Do not resurrect it from a previous generation.

When disabling a feature during an OEM write, check that work stops and inspect the actual vehicle state. Do not assume there will be time or permission for a compensating write. Temporary disablement during uninstall must not change saved choices.

For a conditional clear of `media-apps` / `media-selected-package`, the [request handler](../src/inject/daemon/src/agent_state.rs) requires an expected package name of 1–255 bytes. Only ASCII letters and digits, underscore (`_`) and dot (`.`) are allowed. The handler rejects a malformed request, invalid request ID, wrong source or key, invalid package name or unauthorized endpoint before creating the state directory. Check the boundary: a 255-byte name using allowed characters passes validation, but a 256-byte name does not.

Race two actions. The [state owner](../src/inject/daemon/src/owner/state.rs) saves an empty string only if the expected package still matches. A missing or newer choice yields `false` without a write. The protocol distinguishes an error from `ok|false`, but [AgentState.clearIf](../src/agents/src/main/java/ru/voboost/agents/AgentState.java) can return `false` for either. Reread the selection before using a scan result. Verify it after restart and separately exercise JNI with real media apps, a call and steering-wheel controls.

## Key files and directories

```text
/data/voboost/
├── root.json
├── operation.lock
├── operation.json
├── voboost.json
├── voboost.json.sig
├── voboost-daemon
├── voboost-inject
├── voboost-install
├── voboost-restore
├── voboost-uninstall
├── voboost-selinux
├── voboost.rc
├── restore.json
├── restore.json.sig
├── libimplant-arm64-v8a.so
├── libimplant-armeabi-v7a.so
├── vehicle.json
├── agents.json
├── status.json
├── generations/
├── state/
├── logs/
├── run/
├── install/
├── recovery/
└── uninstall/
```

Artifact basenames are flat and versionless. Directories exist only for transaction, generation, state, log, runtime, and recovery lifetimes.

## Ownership

Permanent files are root-owned with role-specific modes. The app does not write permanent files. A narrowly prepared incoming candidate is treated as untrusted until the daemon reopens it without following links, verifies ownership/type/link count/size/hash, and publishes root-owned bytes.

Every durable document uses bounded canonical parsing and safe publication through a temporary sibling, file `fsync`, atomic rename, and parent-directory `fsync`. Operation and generation publication share `operation.lock`; one active install/update/restore/uninstall excludes competing system operations.

## Generations

One generation contains `agents.json`, its signature, `agents-selected.json`, `agent-common.dex`, and every target DEX in the signed catalog. Applicability affects only `agents-selected.json` and process loading. `current` and `previous` are daemon-owned pointers. Candidate and quarantine directories cannot become active without complete verification. Check the [contract](contracts.md) for the full inventory including QNX and resources.

## Recovery authority

`restore.json` is not a second product manifest and not an inject-only reusable artifact. It binds the release identity, exact source-definition SHA-256, and canonical digest of all restorable artifact rows except the restore pair; excluding itself and its signature removes the hash cycle. Its raw Ed25519 signature, fixed recovery programs, installed inventory, and init-owned services authorize one exact installed product state. If those authorities cannot be verified, the state is `unrecoverable`.

After reboot read the public snapshot through ordinary packaged diagnostics. Compare the real boot ID and uptime, verify private state remains inaccessible and check that management still reports the same installation health.

## Related pages

- [Install](install.md)
- [Updates](updates.md)
- [Restore](restore.md)
- [Uninstall](uninstall.md)
- [Security](security.md)

## Recover an interrupted generation switch

The [activation journal](../src/inject/daemon/src/generation.rs) binds prior and next generations, catalog, selection and both plan hashes, ownership and the directory handoff phase. Plan snapshots have fixed names. Prepare the transition, switch the pointer, publish the plan, reverify the bytes and only then record `accepted`. On failure before this decision restore the previous pointer and reconcile its plan without losing a newer choice. Afterwards a receipt or cleanup error must not roll the generation back. Recovery still rechecks the plan and files. Replay with the same ID can reuse the generation but may go through the journal again.

Marker disappearance is not acknowledgement. Match both catalog and selection hashes and, on success, the generation ID. Files opened by the sender before handoff can still change. Completion therefore relies on frozen snapshots, not rereads of originals. After handback any new content, even under an internal name, belongs to the next validation.

The separate [rejection handler](../src/inject/daemon/src/generation/rejection.rs) has one `rejecting` slot. A rejection receipt carries no generation ID. If selection cannot be frozen safely, only the catalog hash may be used. If the catalog cannot be frozen either, retain the rejection without a receipt. Finish archival before handing back the directory. Before the first deletion inspect the complete tree through open directories without following links. Preserve diagnostics if it exceeds 1024 nodes, depth 16 or 64 MiB. This branch does not authorize installation from the app.

## What changes on save

On catalog replacement check saved fields and the new active set separately. [Plan publication](../src/inject/daemon/src/plan.rs) reconciles defaults with current choices and reads the result back. Disappearance from the set does not establish that stored fields were deleted. Exercise a new conflict, failed write and concurrent user choice before the first read by a new process.

The [owner](../src/inject/daemon/src/owner/server.rs) can save a startup mode even while the operation lock is held. This does not guarantee the installer offers the action. The first change preserves the previous mode for the running boot. Further changes and a same-boot service restart do not replace it. A corrupt session record does not authorize substitution of the new selection. TBOX tab recovery from hidden mode separately tries to apply `interface` immediately. If the save succeeds but the session update fails, check tab and effective mode independently.

[Disablement](../src/inject/daemon/src/owner/server/native.rs) revokes automation admission and cancels commands without waiting for hook removal. The 15-second limit bounds UI cleanup acknowledgement, not continued write permission. Re-enabling clears the wait. Each connected Android process needs a document omitting the agent and a confirmed number at least as high as the one sent. If no live downlink is visible, the [check](../src/inject/daemon/src/runtime.rs) counts removal even without that reply. Losing the connection does not prove process exit or restoration of stock behavior.

Check the neighboring feature when examining legacy input journals. [Recovery](../src/inject/daemon/src/owned_intent.rs) checks Forced EV and pedestrian warning in sequence and returns the first error. The plan handler fences Forced EV on that error even if the second check failed. Do not claim isolation without separate fault cases and observations of both agents.

## Resuming an interrupted operation

The [shared protocol](../src/inject/contract/operation.rs) distinguishes authority from observation. System changes require exclusive nonblocking ownership of `operation.lock`. The journal in `recovery/<id>/<operation>-journal.json` (up to 64 KiB) determines the phase. A proposal-based update uses a single `product-proposal.json` instead. Check owner, mode, link count and stable identity relative to open directories without following symlinks. Require 0755 for the root, 0700 for private directories and 0600 for the journal, lock and status.

In `operation.json` (schema 1, up to 4096 bytes, final LF), a repeated sequence must have identical bytes. For one-based phase N, `3N−2`, `3N−1` and `3N` denote running, reboot required and the phase result. Never persist `busy`. Match operation, transaction, path, journal digest, boot and both counters. An update counts recorded boots after activation and rollback. Even a rollback can report `complete`: verify the resulting product state. Removal requires external proof, not a local `complete` record.

Persist the journal before status. If interrupted between writes, ordinary continuation admits only the same unfinished operation without decreasing either counter. To reconcile a terminal result the runner must derive the exact preceding status from the journal and compare it to the surviving bytes. A matching sequence is not enough. After `failed`, a same-boot reboot retry during install or restore must not republish a lower sequence. The common hash helper can represent an absent journal by 64 zeros. Matching zeros alone do not authorize continuation.

After `complete`, the result remains readable even without the journal. Only its own runner finishes cleanup. Remaining install or recovery transaction directories or `recovery/install-terminal.json` block another operation and generation changes. For `install-agents` a separate acknowledgement binds the transaction ID to the APK, catalog, selection and generation digests. App staging acceptance cannot replace it.

The `logs/install-progress.jsonl` history (up to 64 KiB) follows status publication. It drops a torn tail, suppresses an identical last line and starts over for a new transaction. Neither disconnection nor the last line proves the outcome. Before another install phase, including after boot, the worker checks `run/desktop-uninstall-request`. On detecting an entry it yields to removal, preserving recovery data. This neither interrupts a write in progress nor relies on a Settings-owned file.

## Read agent state

The [owner](../src/inject/daemon/src/owner/state.rs) limits the source ID and key individually to 96 bytes, the filename including separator and suffix to 198 bytes, and the data to 4096 bytes. Authority depends on actual resident agents. [Exceptions](../src/inject/daemon/src/agent_log.rs) are the shared media-package selection for two steering agents and restricted final operations when withdrawing vehicle features. These do not grant access to other agents’ settings.

Only two flags contribute to `persistentVehicleState`: `forced-ev-armed` and `pedestrian-warning-armed`. During [status preparation](../src/inject/daemon/src/agent_state.rs) only an actual boolean read yields `value`. No entry gives `missing`, an error or other type gives `unavailable`. Neither means `false`. Android boot time includes suspend and rounds down to 10 ms. Never invent missing time or boot metadata. Logging a value in `vehicle-state-observed` after a write requires a matching independent readback. The revision describes the request, not application in the vehicle.
