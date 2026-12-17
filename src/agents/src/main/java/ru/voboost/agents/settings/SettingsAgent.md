# Voboost settings tab

**English** | [Русский](SettingsAgent.ru.md) | [Agent catalog](../../../../../../../../../docs-dev/agents-status.md)

Agent: settings
Status: stable
Target process: com.qinggan.app.setting

## Compatibility

chip = 8155 | nxp
vehicle = free | dreamer
android = 9 | 11
powertrain = ev | hybrid
market = china | global

## Purpose

The agent declares the content of the Voboost tab in the stock Settings application: the Voboost startup mode (none/hidden/interface), and one checkbox per cataloged agent grouped into English localization, Russian localization, Vehicle, Interface, Cluster, Unstable, Media and System sections. All host-UI work — hooking the OEM menu, cloning the tab button, composing OEM widgets — is done by the `ui-qinggan` executor agent.

## How it works

The tab is published via `ctx.ui().show("settings","voboost").position(10).panel(...)`. Wait for the first confirmed snapshot rather than showing defaults. Each subsequent snapshot updates the same `(owner, surface, tab)` mount.

Checkbox descriptions come only from the localized catalog metadata. Runtime observations, including cluster delivery or readiness, do not replace or extend those descriptions.

The agent subscribes before reading the latest projection. Send `radio voboost-startup:<mode>`, `checkbox <agent-id>:<bool>` or `group groups/<group-id>:<bool>`. A `U` receipt describes one field and its `userRevision`, not a new process plan. Runtime application and the confirmed projection arrive separately.

The visible startup options are Normal start, Hidden, and Do not start (`interface`, `hidden`, `none` on the wire). This choice is for the next boot, not the current session. To leave **Do not start** mode, use `voboost-installer` on a computer. Confirmed projection and mutation terminal updates share one queued main-thread refresh; it reads the latest state, retains same-revision error/status changes, and is canceled on executor close. A config notification alone does not duplicate publication or confirm an OEM locale change. Settings radio widths are individually measured in source-owned pixels; the functional uninstall description stays to the right of the Button throughout confirmation, submission, failure and accepted removal. Busy state uses the existing indicator; failed delivery uses the transient OEM notification. Theme bindings retain their own metadata independently of section motion. Closing the host captures exact button and OEM margin ownership until queued removal completes; replacement publications and external margin edits remain untouched.

A compatible refresh reuses controls and updates listeners. Android configuration changes and `ACTION_LOCALE_CHANGED` trigger a main-thread refresh from the system locale. Simplified Chinese selects Chinese, Russian requires an admitted provider, otherwise use English. A missing Chinese translation also falls back to English. Neither a language radio nor a saved language override belongs in the profile. Changing owner or radio options requires recomposition. Retired publications and detached views must not receive deferred updates.

The startup hint sits beside the radio choices. A radio with a side hint uses the same row bottom margin as a radio without a hint. A hint placed below the radio supplies its own bottom spacing.

The earlier single localization section was superseded by two independent groups. These are not mutually exclusive language choices.

After version and startup, English localization contains `i18n-en` and `keyboard-en`. Russian localization contains `i18n-ru`, `keyboard-ru`, and `font-cyrillic`. Each agent section has a separate switch. On a fresh install the sections are off and collapsed, and each agent keeps its catalog default. Switching a section off saves one group preference without rewriting the individual choices. Only selected agents are eligible when it is switched back on. Verify actual shutdown and activation separately. The switch reflects the user's input immediately and is disabled until the save completes. A delivery error shows a notification while keeping the last selected value in the current view. The system language is selected on the stock Settings page.

A new keyboard enable immediately excludes its catalog-defined alternative in the local presentation, including during delivery or after a delivery failure. Once durably saved, that choice also supersedes older unsaved conflicting input. Read back both values; a local exclusion alone does not prove that the other preference was overwritten. Newer local input keeps its own request fence; a late receipt or older read cannot restore the previous value. This follows only the catalog `disables` relation, so localization agents remain independent.

## Implementation details

`SettingsPanelModel` groups the projected rows. `SettingsPanelSpec` emits nonempty Vehicle, Interface, Cluster, Unstable, Media and System sections after the two localization groups. Cluster follows Interface. Absent agents have no placeholders. This grouping does not change catalog categories. For older snapshots without `group`, `legacyGroup` recognizes specific IDs and the `interface` and `vehicle` categories; it sends other entries to Unstable. `SettingsMenuPolicy` and `SettingsMutationPolicy` define captions and the change policy.

Stop unsubscribes the projection and system-language listeners and closes the UI registration; a start while the previous cleanup has not completed is rejected with `settings-cleanup-pending`.

The Qinggan executor resolves radio text selectors through the active OEM skin drawable API. Actions use the same `btn_common_selector` background and `btn_text_common_selector` scalar text color as the native factory-reset action. Section hints use `theme_80_title`. Theme changes retain independent background, text and slider bindings on each existing view. From `src/agents`, `./gradlew verifySettingsSkinColors` verifies these resource paths, state propagation and OEM widget delegation on API28/API30; its sentinel palette is test data, not a claim about unavailable OEM light-skin RGB values. No screenshot comparison is required by this gate.

The daemon resolves incompatible effective choices using the active signed catalog. When two selected keyboards would otherwise run together, it uses their individual choice revisions to decide which can start. Equal revisions stop both. Changing a section never rewrites either choice, and a keyboard in a closed section does not compete for activation.

Media contains `media-apps`, `media-popup-external-apps`, `steering-media-app-switcher` and `steering-media-session`. `vehicle-lighting-rhythm-external-media` belongs here only when present in the confirmed projection. System contains `settings-engineering-menu` and `login-activation-skip`. `phone` belongs to Interface. Uninstall follows the last nonempty group.

## What still needs verification

In the stock Settings process with the installed kit, exercise failure and retry on the same `(owner, surface, tab)` mount without reopening it. Keep EN, RU and ZH screenshots and correlate events with the [requests](SettingsMutations.java).

1. Separately test failed submission, a full queue, policy rejection without acknowledgement, an invalid reply and a reply delayed past the deadline. On failure of the current attempt expect one stock notification on the main thread and intended display. Section content stays intact, checkboxes retain input and startup returns to the confirmed selection. Repeating an identical pending input sends nothing and raises no error
2. Retry after failure. Match the new request, acknowledgement (ACK), field and revision to [republication](SettingsAgent.java) of the confirmed snapshot on the same mount. Row feedback clears and compatible controls stay in place. An older reply must not undo newer input or clear a later error. Repainting must not repeat the notification or cause flicker
3. Race JNI publication with rendering while the UI host monitor is held, then with teardown and replacement. Controls must stay responsive. Queued cleanup removes only the old button and its own margins. The retired mount receives no updates; the new button and external margin edits survive
4. Switch sections and return. Check marks, child settings, independent translations and keyboard conflicts against the [Settings contract](../../../../../../../../../docs-dev/agent-settings.md). Recreate the tab in both themes. Verify section order, animation, spacing, button sizes and full uninstall and editor captions. Tap each button to check the actual screen. On Android 9 and 11 separately compare Binder system locale changes with rendered labels

## Correlating a write

The displayed startup mode starts from `configuredStartup`; lifecycle decisions use effective startup. While a new selection is pending, keep its hint and indicator through repaints from an earlier request. An identical pending input sends nothing. If the current request fails, return the radio to its confirmed value but keep the latest checkbox or section choice. Ask for one temporary notification, without an error in the version section. Missing acknowledgement is not proof that the write failed.

`SettingsMutations` tracks up to 64 outstanding requests, with a 10-second monotonic deadline and 250 ms between sweeps. Submit and poll outside the pending-map lock. Remove only the matching request and let only the current row token finish its operation. Match the request, field, value type and revision; `saved`, `replayed` and `superseded` are owner outcomes, not three new writes. Readback must not erase a newer local choice. A late correlated full-plan acknowledgement is a different path: it may confirm an earlier submission without reinstalling an older plan.
