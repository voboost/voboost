# Media popup for third-party applications

**English** | [Русский](MediaPopupExternalAppsAgent.ru.md) | [Agent catalog](../../../../../../../../../../docs-dev/agents-status.md)

Agent: media-popup-external-apps
Status: stable
Target process: com.qinggan.app.islandapp

## Compatibility

chip = 8155
vehicle = free | dreamer
android = 9 | 11
powertrain = ev | hybrid
market = china | global

## Purpose

The agent uses the stock media popup to show tracks from third-party applications.

## How it works

Use the first playing `USAGE_MEDIA` session with a nonblank title. Remove characters below U+0020 from the text and trim its edges. The last displayed package, media ID, title and artist identify a repeat. An identical notification does not reopen the popup or extend its three-second timer.

Stock content takes priority only once the stock client successfully attaches a media item or updates the one on screen. An empty or duplicate stock request leaves one scheduled hide. The agent’s own attachment is not a stock takeover.

## Implementation details

The agent reuses `IsLandMediaClient` and its existing views. Missing or ambiguous methods or fields, an unresolved placeholder or no access to active sessions must not alter stock behavior.

The client was identified in the examined Chinese and global 8155 samples. This does not prove runtime access in another build.

At early startup the agent observes initialization. When enabled later it looks up exactly one initialized client in the existing `IslandCenter` list on the main thread. Every render replaces the previous image with the new bitmap or the stock `medialand_icon` placeholder.

## What still needs verification

Test late enable, a track with and then without artwork, nested stock updates and a return to a stock source. Late artwork or an old hide callback must not overwrite or close the current item. A host `ImageView` test with simulated callbacks does not verify LSPlant, access to sessions or the actual display.
