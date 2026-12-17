# Pedestrian warning

**English** | [Русский](VehicleDrivePedestrianWarningAgent.ru.md) | [Agent catalog](../../../../../../../../../../../docs-dev/agents-status.md)

Agent: `vehicle-drive-pedestrian-warning`
Status: stable
Target processes: com.qinggan.app.vehiclesetting | com.qinggan.app.launcher | com.qinggan.canbus.service

## Compatibility

chip = 8155
vehicle = free
android = 9 | 11
powertrain = ev | hybrid
market = china | global

Remembers the driver's disabled pedestrian-warning sound and restores it when the vehicle starts. Turning the sound back on cancels restoration. Enabling the agent initially observes the vehicle; it does not mute sound merely because its checkbox was enabled.

## Execution

The daemon discovers `VehicleDrivePedestrianWarningNative.rs` through `native.source` and the generated registry. The agent owns its native state machine; the daemon owns state, configuration, logs, transport and revocable execution authority. Java supplies structural OEM probes and explicit UI choices, not another CAN writer. The native transport requires the supported Qinggan/Dongfeng capabilities; logical Java applicability alone does not prove that transport support.

The release also ships the agent's QNX module `libagent-vehicle-drive-pedestrian-warning.so` as the `light` target of the same catalog entry. It can hide the OFF indicator for a saved request to disable sound; see the [Cluster PW indicator guide](../../../../../../../../../../../docs-dev/cluster-pw-visual-observer.md) and the [module README](../../../../../../../cpp/agents/vehicle/drive/pedestrianwarning/README.md).

Logical and native applicability are restricted to the Dongfeng/8155 Free on Android 9 and 11, both EV and hybrid. All three Java contracts check state ID `665`. Native execution on NXP or Dreamer remains unavailable. Exact runtime capability probes remain necessary; firmware identifiers and APK hashes do not select support. This restriction does not change Java targets, options or the saved driver choice.

OEM `HUM_VSP_FUNCTION_SW` values are `1` for disabled sound and `2` for enabled sound. The current code probes UI endpoints symbolically and captures their explicit choice. CAN feedback alone is not user intent: OEM startup may also change vehicle state.

A fresh current activation and confirmed saved permission allow bounded restoration. Each command preserves the authoritative `HUM_TBOX_DAILY_REPEAT` field. Missing input, invalid source ownership and stale observations do not become zero values or permission to transmit. An unexplained change after confirmed application pauses restoration until a new choice or activation, without erasing the saved permission.

An explicit choice to enable sound first records pending disarm and clears restore permission, then sends semantic `2`. Require independent feedback `2` after at least one accepted transmission. An initial `2` is insufficient. A new opposite choice supersedes the pending request. Disabling the agent itself does not issue this command.

`Pending` means queued; `Accepted` means a successful driver operation, not ECU application. Polling consumes no attempts. Allow at most three accepted transmissions at least 200 ms apart. The earlier of ten seconds after first submission and two seconds after first acceptance applies. Neither polling nor retries extend it. Do not automatically replay an uncertain operation.

The owner drains an older transmission before admitting feedback to a new choice. Receiver reconnect alone is not a new power activation. Observation age uses the boot clock on Android/Linux so suspend does not preserve old freshness.

A successful state-only stop records clean reconciliation before the controller becomes stopped. A failed stop is reported and retried while disabled; it does not poison a retained controller. Re-enabling before successful cleanup continues that controller and saved state rather than claiming a completed clean stop.

## Tests and acceptance

Colocated native tests run through `./gradlew testNativeAgents`. They cover explicit release and retained debt, pending/accepted transmission, bounded retries, durable-write failures, lease cancellation and state-only stop. OEM methods, the shared transport and owner protocol have separate component and integration tests. Host results do not establish ECU timing, SELinux readiness or physical-vehicle acceptance. The coordinated native/observer package requires an emulator run and real vehicle timing before early restoration is accepted.

## OEM command transport

The CanBusService branch is transport only. Exact structural probes select the existing service and Dongfeng component through ActivityThread; Java never creates a replacement component or intercepts OEM calls. The daemon supplies correlated semantic commands; only its execute grant permits the exact void OEM setter. A normal return means accepted transmission, not vehicle application. Missing or ambiguous service instances remain unavailable. The lifecycle role is `command-transport`; it never reports vehicle application. UI processes keep their input-capture role.

Before installing any input hook, canonical Java admission requires known 8155 Free facts on Android 9 or 11. Logical and native metadata use the same supported roles. Dreamer/NXP and unknown facts remain unavailable without intercepting or suppressing the original UI action or changing the saved desired choice. Exact structural probes remain mandatory for supported roles.

Capturing a choice never suppresses the original callback or setter. Saved agent OFF immediately revokes automatic restoration; UI teardown is acknowledged separately. If persistence is unavailable, the original action still runs and the toast reports only that the choice could not be saved for the next start.

The owner saves explicit input through `SaveDesired`. The capture timestamp correlates the reply; it does not order choices across connections. For the same field and boot the owner tracks request numbers by origin. A lost acknowledgment does not authorize a new request. Test a late ON from a different process after OFF separately.

`PENDING_JOURNALS` names the legacy `intent` record. The owner rejects the old prepare and finish operations. A saved field revision takes precedence over the record. Without that revision a valid pending record revokes the source and returns an error. It is not replayed. This is distinct from the controller’s pending disarm.

## Recovery after transport unavailability

The CanBusService target probes getAccStatus together with the existing state getter and publishes bounded observations without issuing a command. The daemon validates the live endpoint, source, boot and time before using them to recover current power/feedback after a real receive gap. Unsupported kernel service datagrams do not reset that state. API observations do not invent a new ignition event or user choice, and a pre-command observation cannot acknowledge a later command.

At startup, observe intent is resolved through the saved arming state owned by the Android daemon before QNX desired state is signed. Explicit ON or OFF overrides that saved value. Missing state remains observe until adoption; unavailable state postpones projection. The same rule is used for current-authority proof checks.

## What still needs verification

On Free Android 9 and 11, check each role in the installed package. Results from the former Java controller do not establish the behavior of the [native controller](VehicleDrivePedestrianWarningNative.rs).

- **Voboost Settings.** Compare the checkbox with the owner’s saved state. First activation alone does not mute the sound. Saving the disabled agent state blocks restoration immediately, even if the hooks are still installed. On Dreamer and NXP verify that the agent leaves the stock action and saved choice unchanged
- **VehicleSetting and Launcher.** Match the [driver’s choice](VehicleDrivePedestrianWarningIntentSession.java) to the stock action and separately to persistence for the next start. On a write failure the stock action must still run and the notification must concern persistence only. After stop, a retired callback must not submit another choice
- **Vehicle.** At startup, owner change and transport recovery, correlate boot and process lifetime, independent ACC observation, command acceptance and fresh readback after acceptance. Measure the delay until the sound actually changes. Rule out delayed replay after cancellation. Reconnection is not a new power cycle
- **[Cluster](../../../../../../../../../../../docs-dev/cluster-pw-visual-observer.md).** In QNX `light`, compare the OFF indicator and neighboring warnings before and after a setting change, restart and disable. Check restoration of the stock indication. A missing icon does not prove silence

**Read timing.** [AgentContractBinding](../../../AgentContractBinding.java) samples `observedAtBootMs` immediately after each distinct read returns (`android.elapsedRealtime`, or `-1` if the clock is unavailable). Snapshot semantics sharing a read use its timestamp. `vehicle.state` records the baseline and changes in read status or match, not identical polls.

The [CanBusService session](../../../AgentCanCommandsSession.java) takes one `sampledBootMs` **before** reading ACC and `HUM_VSP_FUNCTION_SW`. A binding test cannot establish the return times of those calls. Within one boot and process lifetime sample `elapsedRealtime` immediately after each return or exception. Retain the original error and transitions between unavailable, sound on and sound off. Neither daemon receipt time nor a baseline match replaces post-command confirmation.

**Stop between cycles.** Save an armed restoration choice and keep the store unavailable for several full read cycles. Check the attempt limit and the delay between cycles. Unavailability is not a missing key. The controller must wait without reporting a failure. Restore access and check that the controller reads the saved choice again, preserves the armed state and reports readiness exactly once.

In a separate run exhaust one cycle and confirm the first read of the next cycle is **already scheduled** but has not started. Stop or replace the controller, restore access and let the scheduled call come due. From revocation onward the retired instance must not read, write, restart the cycle or report readiness, even if the callback remains queued. Separate waiting and stop tests do not establish this race.

Test a clean stop, abrupt death and a new power cycle separately. `observe` with missing permission seeds it from current feedback (`1` permits restoration, `2` does not), without a command. On a fresh start after a clean stop, `observe` also reconciles a previously armed record; a saved false permission stays false. An unavailable read waits. A retained explicit `on` takes precedence over clean-stop adoption and requires at least one accepted transmission before `1` can count as applied. Check the saved option as well as the permission on both sides of the stop.
