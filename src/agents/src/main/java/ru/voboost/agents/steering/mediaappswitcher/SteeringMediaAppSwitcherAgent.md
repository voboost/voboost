# Switch media applications from the steering wheel

**English** | [Русский](SteeringMediaAppSwitcherAgent.ru.md) | [Agent catalog](../../../../../../../../../../docs-dev/agents-status.md)

Agent: steering-media-app-switcher
Status: stable
Target process: com.qinggan.keymanager.service

## Compatibility

chip = 8155 | nxp
vehicle = free | dreamer
android = 9 | 11
powertrain = ev | hybrid
market = china | global

## Purpose

A stock short press of the star button switches the audio source but cannot cycle through user media applications. The agent assigns this action to opening the next suitable application.

## How it works

A short press opens the next enabled user media application and returns to the first after the last. If no suitable application exists or launch fails, the stock action runs.

Installing, removing, enabling, or replacing applications updates the list. The agent does not change other presses or user-defined button assignments.

## Implementation details

Before registering with the shared steering hook, resolve exactly one `TranslatorSink` and `KeyManagerSink` contract for the expected package and process, including `translate(KeyEvent): List` and `onKeyEvent(KeyEvent): boolean`. A firmware name, APK hash or decompiler alias cannot replace this check. Only `3090/8192 → [65/8192]` is owned: exactly one translated event with the same short phase. A different phase, the B50X target `3123`, multiple results and other keys stay with the stock handler.

The list contains enabled user apps with an enabled, exported `MediaBrowserService` and a launchable activity. Sort by label, then package name. Suppress the stock result only after `startActivity` returns successfully, not merely after resolving an intent.

Before each matching press read the selection shared with `media-apps`. A change replaces the local position; a recorded clear starts the next cycle at the first app. If the store cannot be reached, keep the local position. A successful launch advances it even if publishing the new selection fails.

## What still needs verification

Check both fixed and model-dependent mappings across all eight translator phases. Compare the selection before and after a change, a clear, app removal and process restart. A host fixture with synthetic state does not establish JNI delivery, launch permission, package visibility or physical button behavior.
