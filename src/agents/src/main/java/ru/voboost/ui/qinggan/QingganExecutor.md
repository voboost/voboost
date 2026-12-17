# Qinggan settings UI executor

**English** | [Русский](QingganExecutor.ru.md)

The Android runtime starts the `ui-qinggan` executor in Setting (`com.qinggan.app.setting`) and VehicleSetting (`com.qinggan.app.vehiclesetting`) before it first applies the agent plan. The executor observes UI mounts published within each process and renders them using stock controls.

- In Setting, it mounts the Voboost tab published by the settings agent and hosts notifications and the uninstall confirmation.
- In VehicleSetting, it mounts the Outing settings button and dialog. The Outing agent supplies the options and applies the drive-mode policy.

The Setting binding requires the host activity's navigation fields and fragment methods. The VehicleSetting binding requires the drive-preferences fragment's initialization, drive-mode update and view cleanup methods. The Outing button also requires the stock drive-mode container. If a required hook cannot be installed, the executor closes that binding and leaves the surface untouched. Runtime stop closes the bindings and subscriptions.

For removal, distinguish confirmation in the [dialog](SettingsUninstallFlow.java) from request acceptance by the daemon. Cancellation or delivery failure permits another attempt. Do not duplicate a request after `accepted` or `busy`.

Host tests cover mount selection and cleanup. Showing the tab and opening the Outing dialog require separate verification in the target applications.

See the [executor metadata](QingganExecutor.json) and the [settings agent](../../agents/settings/SettingsAgent.md) and [Outing agent](../../agents/vehicle/drive/outing/VehicleDriveOutingAgent.md) documentation.

## Recovery and feedback

With the tab absent, the TBOX hardware-version gesture requires five consecutive taps at intervals of at most 500 ms. Bind on creation or resume without taking over an existing click listener. Allow one `radio voboost-startup:interface` request at a time and revoke callbacks on stop. The short Android message announces the attempt only. The [gesture](HookSystemStartupGesture.java) waits for the daemon snapshot, not a local tab toggle.

A failed save uses a different channel. On the main thread, [SettingsToast](SettingsToast.java) needs a current Activity and calls `QGToast.makeText(Context, CharSequence, long)` for 3,000 ms with `show(displayId + 1)`. No Activity means no display. A missing factory is logged, not replaced by a standard Toast or a section message. Verify the actual screen and duration on the target.

Recognizing a system locale is not the same as translating this panel. [The OEM probe](OemLanguageFallback.java) checks setter, presenter, signal and configuration methods. A partial combination of signal map, support method and native RU/AR lists is not enough. The production `open` path registers [shared locale handling](../../agents/i18n/I18nSettingsLocale.java). Check unknown locale recovery, manual EN/ZH, native RU/AR with and without an active Russian owner, platform readback and displayed radio together. A direct probe fixture exercises a different branch.

## Removal from Settings

Reserve a single request before opening `QGVoyahDialog`. A caller off the main thread waits up to five seconds for window attachment, not for a human decision. Timeout or interruption competes with a single terminal callback. If expiry wins, dismiss even a late window on its UI thread and ignore subsequent callbacks. Preserve interruption. If a callback already won, do not report another failure.

Only confirmation requests progress, before queuing socket work. Keep the caption’s measured space and functional description. The stock Wi-Fi `LoadingView` uses `setRadiusSize(6, 2)` and `color_loading`. Rebind on skin changes and release on detach. Check the busy state independently of whether the native indicator is available.

The [client](../../agents/AgentDaemonClient.java) connects to `/data/voboost/run/daemon.sock` before setting a 3-second socket timeout. It sends one `uninstall-request` with a big-endian length and closes the connection even on failure. Require a matching request ID and a 1–4,096 byte reply. The daemon checks UID 1000 and the exact Setting process. `wrong-peer`, a timeout or an unusable reply does not establish product absence. `accepted` and `busy` prevent a second submission from this panel. Neither proves removal is complete.

## Rendering and measurements

The agent build generates `ComponentSpacing` from checked-in Java snapshots with verified source paths and SHA-256. Apply section insets, gaps between sections and the final gap once. Account for checkbox descriptions without doubling stock offsets. Startup has a side hint, not a description below the radio. Measure each caption plus both insets, respecting its minimum width. Panel actions can wrap and retain vertical padding. Editor actions instead reuse the separate native `save_settings` and `cancel_settings` positions; do not assume automatic stacking.

Queue the latest state independently of the rendering lock. Update labels, hints and widths together after active radio transitions. Preserve the moving indicator and never emit another input on rebind. When replacing a selected tab with the same ID, invalidate a stale checked ID and check the replacement and both OEM selection fields. Keep the original margin only for cleanup of the exact button that still owns it.

Distinguish full `ui.compose` from compatible `ui.render`. Check `effectiveLanguage`, `defaultLocale`, `resourceLocale` and `elapsed_ms`. The [capture](SettingsLayoutEvidence.java) reports `captureId`, decimal-string `desiredRevision`, `snapshotSha256` of the entire original UTF-8 document, `generationId`, `catalogSha256`, `effectiveLanguage`, `count`, `rootWidth`, `surface`, `phase` and `sections`. Missing identity is not a match. Correlate the actual section, body, checkbox and text measurements and both `dialog` actions before a click. Reject retired publications, changed profiles or executor lifetimes. Compare to the original document independently; layout logs are not screenshots.
