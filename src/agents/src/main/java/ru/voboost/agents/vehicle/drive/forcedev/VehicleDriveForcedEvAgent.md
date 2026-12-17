# Forced EV mode

**English** | [Русский](VehicleDriveForcedEvAgent.ru.md) | [Agent catalog](../../../../../../../../../../../docs-dev/agents-status.md)

Agent: `vehicle-drive-forced-ev`
Status: stable
Target processes: com.qinggan.app.vehiclesetting | com.qinggan.app.launcher | com.qinggan.canbus.service

## Compatibility

chip = 8155
vehicle = free
android = 9 | 11
powertrain = hybrid
market = china | global

The daemon owns the saved choice, automatic restoration policy and logs. Java captures stock control input and can substitute Forced EV for Electric in specific OEM requests.

## User choice

After the driver enables Forced EV, restoration retains that preference through restarts and ordinary mode changes. Hybrid and Save retain the preference without forcing a different drive mode. Returning to Electric permits restoration. An explicit OFF cancels restoration; CAN feedback or an OEM startup write alone cannot invent a new user choice. Disabling the agent cancels its own work without sending a release command.

## OEM input

The Java targets are `com.qinggan.app.vehiclesetting`, `com.qinggan.app.launcher` and `com.qinggan.canbus.service`. Compiled contracts probe exact package/process, methods, state fields and constants. Free and Dreamer UI contracts are separate; a matching Java UI contract is not proof of native transport support.

Only the confirmed `notify_force_ev_open` event in VehicleSetting records ON. OFF comes from the exact VehicleSetting click or the Free drawer switch (`handlePowerHold` with `true`, `isH97()` and current mode `5`). Ordinary cycling (`false`) and an unknown state record neither choice. Capture leaves the original action, publication and setter in place even during teardown or a save failure. Handling an Electric gesture is a separate operation.

Both choices transfer to a source-bound process-owned lane. Pending memory ownership is not daemon durability or vehicle application; Java cleanup cannot cancel an already accepted input. The UI thread never waits for root confirmation. A rejected lane reports a feature-specific fault and toast. An explicit OFF immediately blocks local request substitution, even when the lane rejects the choice. A repeated saved ON cannot lift that block. A confirmed change back to ON, a saved ON following a new locally accepted ON input, or a new hook session can permit substitution again.

`AgentInputObserver` owns bounded hook activation and cleanup. Its readiness describes input observation only; it never reports vehicle application. Generation-bound cancellation cannot stop a replacement observer. An entered OFF callback retains its setter guard and cleanup authority until it exits; failed unhook remains available for a repeated stop. Partial installation preserves cleanup ownership, including fatal-error propagation.

## Native codec

Logical and native applicability are limited to hybrid Free with Dongfeng/8155 on Android 9 and 11. The Free contract checks state ID `957`. A Dreamer UI definition with ID `1198` does not grant admission. Native NXP and Dreamer execution is unavailable: Dreamer uses a different OEM Forced EV contract that this codec does not establish. These support dimensions do not replace exact runtime capability probes or independent effect/readback, and do not select named firmware builds. Unsupported roles preserve the saved driver choice.

The passive feedback callback preserves two separate scalar inputs: RX `0x9a` reports `IVI_SOC_MODESET`, while RX `0x73` reports `DRIVING_MODE_SET_FB`. Both decode the checked OEM raw value plus one; reserved value 8 and malformed frames are rejected. The daemon retains each field independently per source with its receive time. These observations do not authorize restoration or prove freshness in the current power epoch.

The owner saves explicit input through `SaveDesired`. The capture timestamp correlates the reply; it does not order choices across connections. For the same field and boot the owner tracks request numbers by origin. A lost acknowledgment does not authorize a new request. Test a late ON from a different process after OFF separately.

`PENDING_JOURNALS` names the legacy `intent` record. The owner rejects the old prepare and finish operations. A saved field revision takes precedence over the record. Without that revision a valid pending record revokes the source and returns an error. It is not replayed. This is distinct from the controller’s pending disarm.

The colocated `VehicleDriveForcedEvNative.rs` declares the codec and controller through `native.source` metadata. The generated registry binds both to the daemon. The controller uses the owner's native context for durable state, current user intent, vehicle power epoch and fresh feedback. It restores only in Electric mode, respects explicit OFF, and bounds transmission retries. Accepted transmission is not proof of application: independent VCU feedback is required. The coordinated owner and transport package still requires runtime acceptance. Run the colocated units through `./gradlew testNativeAgents`.

**Explicit OFF.** Persist the pending disarm, clear lifecycle and armed state, then send semantic `2` in command `0x68`. Preserve independently admitted EPS, retention and propulsion values. Every explicit or recovered OFF requires at least one accepted transmission, even if the initial indication is `2`. Invalidate cached feedback on admission. Only fresh post-admission RX `0x9a` with exactly `2` clears the pending disarm, not another non-forced value, initial `2` or a queued request. Do not repeat a completed release within that revision.

**Deadlines.** Missing inputs wait without transmission. Allow at most three accepted transmissions at least 200 ms apart. The earlier of ten seconds from first submission and two seconds from first acceptance applies. Neither polling nor retries extend it. After timeout do not automatically replay the command. A late confirming `2` may still complete a previously accepted release.

A newer explicit ON supersedes pending OFF. Stop and agent disable never send `2`. Before admitting the new context, drain work already admitted under the previous lease. Controller tests do not prove that handover on production transport.

An explicit ON requires at least one accepted enable `5` at each new intent revision, controller boot activation or observed power activation before RX `5` can report application. This also orders a new ON after an older accepted OFF that may still be queued in the ECU. Observation and first-state seeding do not create an enable command for an already forced mode. Once applied, repeated feedback does not cause another write; a later `2` without new input waits for a new user choice rather than rearming.

The native policy submits only the semantic commands declared in `COMMANDS`: `IVI_SOC_MODESET=5` to enable and `IVI_SOC_MODESET=2` to release. It does not read neighboring fields or construct CAN frames. The early transport backend calls `encode_command` with admitted neighboring inputs; the late backend calls the probed OEM setter, which preserves those fields through its own implementation. Unsupported states or values cannot be encoded. `Transmission::Waiting` reports a missing prerequisite without starting the transmission deadline or consuming an attempt; `Pending` starts the total operation bound; only `Accepted` starts the separate readback bound and consumes an attempt.

## Verification boundary

Host Java tests exercise input boundaries, OEM passthrough, OFF precedence, stale cancellation, pending ownership and cleanup. Android fixture tests also exercise substitution in the profile restore bundle and its suppression after a rejected OFF. The fixture executes on SDK28; simulated A9/A11 facts do not establish A11 runtime behavior. Native tests cover the state machine independently.

The integrated daemon/inject package, OEM transport transition, SELinux and actual ECU timing require emulator and vehicle verification. Host tests do not prove the early-start target or a ready release artifact.

## OEM command transport

The CanBusService branch is transport only. Exact structural probes select the existing service and Dongfeng component through ActivityThread; Java never creates a replacement component or intercepts OEM calls. The daemon supplies correlated semantic commands; only its execute grant permits the exact void OEM setter. A normal return means accepted transmission, not vehicle application. Missing or ambiguous service instances remain unavailable. The lifecycle role is `command-transport`; it never reports vehicle application. UI processes capture input and run the scoped OEM hooks described below.

Before installing any input hook, canonical Java admission requires known 8155 Free facts on Android 9 or 11. Logical and native metadata use the same supported roles. Dreamer/NXP and unknown facts remain unavailable without intercepting or suppressing the original UI action or changing the saved desired choice. Exact structural probes remain mandatory for supported roles.

Electric eligibility and return transitions use `IVI_SOC_MODESET` (Electric or Forced EV). `DRIVING_MODE_SET_FB` describes the independent Comfort/Sport/Outing selection and does not gate energy-mode restoration. An explicit user OFF still revokes restoration.

The Electric gesture protocol distinguishes its pending command from draining earlier automatic work. `drained` is a terminal uncertain result: it requests readback, never replays Electric or projects Forced EV, and permits the newest driver mode selection. Pending and draining work remains observed until completion. The automatic controller waits for a new mode cycle, explicit intent or power activation after a drained gesture; it does not replay the uncertain action. An explicit OFF invalidates queued UI projections even after acceptance.

## Recovery after transport unavailability

The CanBusService target probes getAccStatus together with the existing state getter and publishes bounded observations without issuing a command. The daemon validates the live endpoint, source, boot and time before using them to recover current power/feedback after a real receive gap. Unsupported kernel service datagrams do not reset that state. API observations do not invent a new ignition event or user choice, and a pre-command observation cannot acknowledge a later command.

The launcher probe includes its local power-mode setter. With confirmed ON, the hook can replace its Electric request (`2`) with Forced EV (`5`). VehicleSetting can make the same substitution for `IVI_SOC_MODESET` inside an OEM profile restore bundle, leaving other entries untouched. During profile save, VehicleSetting can keep `5` when live feedback is already Forced EV and the OEM would encode `2`.

## What still needs verification

Tests of the retired Java controller do not establish the installed native role. Distinguish a deliberate press, observed CAN state and ACC power. Correlate input timing with actual readback across startup, owner change and manual cancellation. On OFF check cancellation of pending ON and absence of delayed application, including a transition from Electric.

**Read timing.** [AgentContractBinding](../../../AgentContractBinding.java) samples `observedAtBootMs` immediately after each distinct read returns (`android.elapsedRealtime`, or `-1` if the clock is unavailable). Snapshot semantics sharing a read use its timestamp. `vehicle.state` records the baseline and changes in read status or match, not identical polls.

The [CanBusService session](../../../AgentCanCommandsSession.java) takes one `sampledBootMs` **before** reading ACC and `IVI_SOC_MODESET`. A binding test cannot establish the return times of those calls. Within one boot and process lifetime sample `elapsedRealtime` immediately after each return or exception. Record reception of each RX field and command completion separately. Do not substitute delivery time. Trace the transitions from unavailable to nonmatching to matching. Matching values before and after a command cannot by themselves establish its effect.

**Stop between cycles.** Save an armed restoration choice and keep the store unavailable for several full read cycles. Check the attempt limit and the delay between cycles. Unavailability is not a missing key. The controller must wait without reporting a failure. Restore access and check that the controller reads the saved choice again, preserves the armed state without substituting the initial mode and reports readiness exactly once.

In a separate run exhaust one cycle and confirm the first read of the next cycle is **already scheduled** but has not started. Stop or replace the [controller](VehicleDriveForcedEvNative.rs), restore access and let the scheduled call come due. From revocation onward the retired instance must not read, write, restart the cycle or report readiness, even if the callback remains queued. Separate waiting and stop tests do not establish this race.

Test `observe` separately from explicit ON. With no saved permission the controller seeds it from current mode `5` versus other valid readings. A clean stop records an inactive lifecycle. On the next start in `observe` an armed controller adopts the current mode again; a saved false permission stays false. An unreadable record is not a missing one.

While the Electric command is pending, a repeated tap resumes polling instead of sending another command. The hook can defer a different mode selection. Closing the observer requests cancellation and reports cleanup pending until the result is known. Only the latest deferred selection may still run once after close, with its generation current and view attached. Check OFF during this interval as well.
