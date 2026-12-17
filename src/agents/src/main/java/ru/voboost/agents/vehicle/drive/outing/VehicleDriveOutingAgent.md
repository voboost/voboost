# Outing drive-mode settings

**English** | [Русский](VehicleDriveOutingAgent.ru.md) | [Agent catalog](../../../../../../../../../../../docs-dev/agents-status.md)

Agent: vehicle-drive-outing
Status: stable
Target processes: com.qinggan.app.vehicle | com.qinggan.app.vehiclesetting

## Compatibility

chip = 8155
vehicle = free | dreamer
android = 9 | 11
powertrain = ev | hybrid
market = china | global

## Purpose

At the stock speed limit, the system exits Outing and selects Comfort. The agent can keep Outing active or return to the mode selected before Outing instead of selecting Comfort.

## How it works

The Outing exit target can be Comfort or the previous mode, and the automatic exit on the next upward speed-limit crossing can remain enabled or be disabled. The previous mode is the last confirmed mode from the current vehicle-on session; when it is unknown, the stock transition to Comfort remains in effect.

When Outing is confirmed, Settings opens a full-screen editor. Edits change a draft. Closing without Save clears it. Saving does not immediately change the current drive mode.

## Implementation details

In `com.qinggan.app.vehicle`, the `registered-outing-speed-fallback` adapter requires the `ui97` `VoiceListenerService`, its CAN feedback contract and the delayed `DriveModeViewManager.setDriveMode(2)` fallback. Before installing policy hooks or reporting `ready`, it requires a single `ui97` and no `ui` in the current process's Android service registry. It checks at bootstrap, then suspends policy callbacks before Android creates or stops a service and rechecks the stable registry after the transition. It does not poll. An unavailable or ambiguous service leaves OEM behavior unchanged. If confirmation is lost after `ready`, the policy stops and the agent withdraws readiness for that activation. Some Free and Dreamer implementations use 40 km/h while others obtain the threshold from `APPUtils.outingSpeed()`. The OEM can make an immediate automatic Comfort request when that service starts above the threshold while the live mode is Outing. Inside `onCreate` a hook recognizes this request only on that service’s manager, with confirmed live Outing and a Comfort target. During the Android service transition the policy is suspended and the request runs stock even with hooks installed. Test this path separately from the delayed request. Previous-mode restoration requires a confirmed mode from the current ACC generation. A service transition preserves that history only when the same `ui97` instance and the same observed ACC session are confirmed again. Explicit driver selections remain available. Suppressed automatic fallback does not announce Comfort; a replacement notification names only the confirmed actual mode. Other speed and CAN-signal paths remain stock.

In `com.qinggan.app.vehiclesetting`, `drive-preference-outing-editor` probes `DrivePreferenceData` and adds a button at `vehiclesetting/drv/drive_mode_tip_container` only for confirmed Outing. Qinggan owns the screen. Verify the initialization, mode-update and view-destruction methods. The Individual editor opener is not required and its stock behavior stays intact.

Save takes a snapshot of the draft. Submit only changed options, `exit-target` before `above-speed`. Replacing the screen after the first acknowledgement does not cancel the second submission; stopping the runtime does. The writes are not atomic. Track only the latest request for each key. Poll every 250 ms while work is pending, with a ten-second limit for missing replies. On failure restore confirmed values and notify the user. Only a confirmed daemon snapshot changes vehicle policy. Closing the publication retracts the screen and subscriptions; stale callbacks cannot bring them back.

Process/package identity and exact class, method, field and type probes select the adapter. The vehicle probe depends on the synthetic `VoiceListenerService$5$1` fallback class and its owner fields. Matching these structural symbols does not verify the code inside a different firmware's runnable. The declared compatibility matrix is a candidate scope, not evidence of runtime acceptance on every firmware.

## Verification boundary

The retained Free Android 9 6.0.3 sources identify VehicleAir APK SHA-256 `6a1c57f9ccc2e78863007eb5f074640bba8438b990f364fcaf77eb6e99397b5a`, its registered `ui97.VoiceListenerService`, the upward 40 km/h crossing and the 300 ms delayed Comfort request. The APK path referenced by its `APK_ORIGIN.md` is currently unavailable, so fresh bytecode verification was not possible. Host tests cover policy decisions, canonical submission and lifecycle; injected OEM UI, reboot persistence, actual CAN feedback, ACC and physical speed behavior require separate acceptance. Startup publication alone does not prove that the shared executor has materialized a usable editor.

Retained Free Android 11 sources (CN 6.11.1 and 7.3.1; RU rc7.1 and rc1) contain the same `ui97.VoiceListenerService$5$1` delayed fallback, Outing mode value 4, Comfort target 2 and VehicleSetting surface. The older A11 versions use 40 km/h; newer versions obtain the threshold from `APPUtils.outingSpeed()`. The agent intercepts the delayed runnable, so it preserves each OEM threshold instead of implementing a second speed detector. These are source findings, not an A11 runtime pass.

## What still needs verification

Check the editor, rendering with the stock Individual template and the actual vehicle mode separately. Compare save, cancel and reopen. Editor confirmation is not evidence that the vehicle applied the mode.
