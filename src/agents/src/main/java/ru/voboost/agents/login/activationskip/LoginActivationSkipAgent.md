# Skip activation screen

**English** | [Русский](LoginActivationSkipAgent.ru.md) | [Agent catalog](../../../../../../../../../../docs-dev/agents-status.md)

Agent: login-activation-skip
Status: stable
Target process: com.qinggan.app.login

## Compatibility

chip = 8155
vehicle = free | dreamer
android = 9 | 11
powertrain = ev | hybrid
market = china

## Purpose

On Chinese firmware, the stock Login application shows the activation screen when the vehicle is not activated. The agent skips this screen and opens the launcher without changing the vehicle activation state.

## How it works

If the vehicle is activated, the agent leaves stock startup unchanged. If the vehicle is not activated, the agent opens the launcher and prevents the stock check from showing the activation screen.

Another check on the same screen before `onStop()` or `onDestroy()` does not open the launcher again. Ending that interval affects only that screen, not a second instance.

A stopped agent does not read the activation state. A callback outside the main thread, a missing context or a nonfatal read or launch failure leaves stock handling in place without marking the screen as redirected. Fatal VM errors and `ThreadDeath` are not recoverable cases.

## Implementation details

The agent hooks `RootActivity.checkActive()`, reads `DeviceUtils.isActive()`, and calls `AppUtils.goLauncher(MyApp.getInstance())` when the value is `false`. Hooks on `RootActivity.onStop()` and `RootActivity.onDestroy()` clear the already-redirected marker for the closed screen.

The package and process must match exactly. A missing process name, different case or a remote-process suffix is not a match. The agent accepts only an empty configuration object, not `null`, an array or even a single key with a null value.

The `qinggan-resume-check-v1` selector requires `RootActivity.checkActive()`, `onStop()`, `onDestroy()`, `DeviceUtils.isActive()`, `MyApp.getInstance()`, `AppUtils.goLauncher(Context)` and `layout/activity_root_blank` with the expected signatures and static or instance roles. Incomplete contracts leave startup unchanged.

The early NXP Free and both global Free families examined lacked this contract. Later broadcasts also use the NXP display methods, so they are not equivalent to the startup decision.

Install lifecycle observers before the decision hook on the main thread. Readiness after all three registrations applies to the next check, not an earlier one. Roll back in reverse order. Stop must wait for an ongoing readiness or failure callback, block further decisions and remove the decision hook first. Retry only failed removals. Closing an already released transaction has no effect.

## What still needs verification

On Android 9 and 11 separately check process discovery, the current selector, registration and removal, first launch, re-entry, failure and startup after disabling. Observe navigation and the unchanged activation state, not just the callback. Tests of the older capability helper do not establish selection by the current adapter.
