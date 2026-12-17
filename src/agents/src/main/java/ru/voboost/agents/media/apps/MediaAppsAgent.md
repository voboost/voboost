# Third-party media applications in the stock interface

**English** | [Русский](MediaAppsAgent.ru.md) | [Agent catalog](../../../../../../../../../../docs-dev/agents-status.md)

Agent: media-apps
Status: stable
Target processes: com.qinggan.app.launcher | com.qinggan.media

## Compatibility

chip = 8155
vehicle = free
android = 9 | 11
powertrain = hybrid
market = china | global

## Purpose

The stock media interface does not show installed third-party media applications. The agent adds compatible applications to the stock source lists and lets users launch them through the vehicle's normal interface.

## How it works

Eligible user apps need an enabled, exported `MediaBrowserService` and a launchable screen. System apps, including updated system apps, are excluded. Package changes refresh the list. It uses localized labels and icons and orders equal labels by package name. Advancing past the last entry returns to the first.

When an application is selected, the agent connects it to the stock media path, launches it, and preserves the selection across both target processes. Removing the selected application clears the saved selection. Unavailable stock online sources are excluded from the projected list.

## Implementation details

One logical agent runs in two processes: in Launcher it extends the home-screen media sources, while in `com.qinggan.media` it extends the separate source-selection window. Each side verifies the classes and methods it uses before changing the interface and aborts startup when the full contract is unavailable.

The current metadata restricts this agent to hybrid Free vehicles with 8155. Some of the Dreamer and electric Free builds examined lacked required integration points. The declared Android versions do not guarantee that a particular stock interface supplies them.

The owner clears a missing package only if it still matches the saved selection. A stale clear returns false. A successful clear survives owner restart; missing state remains absent. The bridge reads the state again before using the scan result.

## What still needs verification

With three compatible apps check order and wraparound. Compare the Launcher list with QGMedia selection through JNI. Remove the selected app while making a newer choice and repeat after owner restart. Testing the state store on a computer does not test a live rescan or JNI.
