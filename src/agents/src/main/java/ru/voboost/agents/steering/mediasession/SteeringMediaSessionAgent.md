# Control the active media session from the steering wheel

**English** | [Русский](SteeringMediaSessionAgent.ru.md) | [Agent catalog](../../../../../../../../../../docs-dev/agents-status.md)

Agent: steering-media-session
Status: stable
Target process: com.qinggan.keymanager.service

## Compatibility

chip = 8155 | nxp
vehicle = free | dreamer
android = 9 | 11
powertrain = ev | hybrid
market = china | global

## Purpose

The stock steering-wheel media buttons do not always control the active third-party media application. The agent routes next-track, previous-track, and play or pause commands to the active Android media session.

## How it works

Short media-button presses are sent to the first playing `USAGE_MEDIA` session that advertises the corresponding action. A paused `USAGE_MEDIA` session may be selected only for play.

Calls or unknown call state at DOWN preserve immediate stock handling. If the call/session prerequisites fail at SHORT, buffered events return to the stock executor. Once dispatch succeeds, later call/session changes cannot hand half the press to the stock executor.

## Implementation details

Before registering with the shared steering hook, check the package and process, the named `TranslatorSink` class, its base and the exact `translate` and `onKeyEvent` signatures. Only `TranslatorSink.translate(Landroid/view/KeyEvent;)Ljava/util/List;` is intercepted here. Missing or ambiguous matches are rejected. Codes `3`, `4` and `6` mean next, previous and play/pause. Require a single translated `KeyEvent` matching both code and phase.

Buffer DOWN `4096` and even an early UP `65536`. Decide once on SHORT `8192`. A standalone SHORT stays stock. Only successful synchronous `MediaController.TransportControls` dispatch consumes the sequence and any remaining matching UP. Before dispatch, an invalid translation, a long press or a failed action returns the original buffered events in order before the current translation. On a long press, for example, the original DOWN precedes the stock seek action. Stop drops an undispatched press without sending a command. Stop or failed startup releases this agent’s registration and contract, not the shared facilities.

## What still needs verification

On Android 9 and 11 check whether the host can call `getActiveSessions(null)`: the manifest fixtures do not declare `MEDIA_CONTENT_CONTROL`. Observe the real hook, an active, replaced or absent session, accepted and rejected commands, calls, disable while held, cleanup and reinjection. Verify actual playback, physical timing and exactly one response. A test double for transport does not exercise Android IPC.
