# Launcher agent

**English** | [Русский](LauncherAgent.ru.md) | [Agent catalog](../../../../../../../../../../docs-dev/agents-status.md)

Agent: launcher
Status: stable
Target processes: com.qinggan.app.launcher | com.qinggan.app.setting | system_server | com.qinggan.systemservice

## Compatibility

chip = 8155 | nxp
vehicle = free | dreamer
android = 9 | 11
powertrain = ev | hybrid
market = china

One logical `launcher` agent owns the launcher application projection, the Applications contribution in Settings, and the application window policy. All target rows share the same canonical DEX and entry class.

The launcher executor preserves native descriptors and full order, including hidden slots. Settings receives a bounded generation-owned inventory through daemon state requests; checkbox mutations are committed only by the daemon. Inventory reads and mutation acknowledgement polling run off the UI thread.

Applications needs a complete, consistent set of daemon pages from the current generation (at most 32 pages and 256 items). The worker checks every two seconds. Loss of the set withdraws the tab until recovery. This does not guarantee coverage of every stock item: `captureInventory()` skips a screen with ambiguous native tokens and does not publish on NXP.

Window policy applies baseline landscape to eligible user-installed non-IME apps. A separate path can apply supported density and display settings to eligible original apps with a configured user/package binding. This is not an option on every stock row. A locale override requires both daemon-derived `i18n-ru` enablement and a Russian primary system locale. It applies the system `LocaleList`, including regional variants and fallback order. Ending the condition restores only a still-owned override.

The window executor admits Android API 28 and 30, then probes the corresponding ActivityRecord constructor, configuration, window services and visible work-area contract. Missing or ambiguous capabilities fail admission. This source support does not establish complete Android 9/11 device or vehicle acceptance.

The window executor reads `getGlobalConfiguration()` from the owning ActivityManagerService on API 28 or ActivityTaskManagerService on API 30 under the existing Android configuration lock. It refreshes each activity override on configuration updates, after `setProcess(...)` attaches a cold launch, and before `ensureActivityConfiguration(int, boolean, boolean)` delivers a configuration or relaunches an activity. The complete locale override is verified by reading back the requested activity configuration. Missing or empty system locale disables locale overriding without substituting a language. The derived Russian flag is not a user option; changing Russian enablement changes the system_server desired configuration and triggers reconciliation. This does not change the global locale, the launcher's own language, or the application admission rules.

## Launcher application executor

### Purpose

The stock launcher does not show separately installed applications in its application grid. The agent adds applications that Android exposes to launchers and preserves the icon arrangement chosen by the user.

### How it works

The agent adds one icon per enabled user-installed application with a launcher entry, excluding system apps, their updates, the launcher itself and packages already represented by native items. It keeps the current label and uses the selected launch Activity for both the icon and the launch request.

A duplicate package in the typed catalog is an error. Append only missing tokens, ordered by label, then package name. Never claim an existing token. Keep duplicates, unknown entries and dragged positions. A visible reorder replaces only visible slots, reserving hidden and unavailable ones. Installation, update and removal request a fresh projection, not a reset.

### Implementation details

`AgentContractSelector` selects exactly one contract: the `com.qinggan.launcher.base.*` family or `com.qinggan.app.launcher.*` for NXP. The selected bindings are the only source of classes and reflective handles. Verify public method names, return types, argument order and modifiers. For hidden fields require exactly one declared type and modifier match, regardless of its name. Fail before grid mutation on zero or multiple candidates. Resolve resources by package, type and name rather than compiled IDs.

Both families share catalog, order, click launch, account-scoped rollback and diagnostics. NXP captures its baseline only after stock `AllAppBarView.initApps(int)`, holds weak view references and calls `reLoad(int)` after reconciliation or uninstall. Remove only tokens recorded as Voboost-owned.

Before changing the launcher, the agent verifies the complete stock class and method contract for grid loading, item creation and binding, click handling, account selection, and order persistence. If the contract is unsupported, the agent terminates startup without changing the grid.

Resolve the host Application in the scheduled main-thread task. Stop cancels pending construction or waits off the main thread for a running constructor. A recoverable startup failure resolves readiness once, even if cleanup fails. Incomplete cleanup keeps the runtime for retry and blocks replacement. Do not convert `ThreadDeath` or a VM error, including a reflected cause, into an ordinary failure.

A terminal failure after readiness atomically fences new reconciliation and every retained OEM callback before its fault is queued. It then unregisters, rolls back, and unhooks synchronously; failed cleanup retains retry authority while callbacks remain pass-through. Reconciliation's compensation boundary begins before temporary snapshot publication and baseline reload, so every staging, commit, or reload failure restores and reloads the prior projection or enters cleanup-pending fail-closed state.

Reloading the same account ID and the very same preferences object preserves dragged order. A change of either restores only additions owned in the previous scope before reconciling the new one. Only setup maps a null ID to `guest`; an empty ID is invalid. A fresh runtime reads native preferences. Test actual guest reboot and account changes separately.

Icon order remains in the launcher's stock storage. For each account and screen, the agent separately records only the items it added, so removing an application or stopping the agent does not affect stock or unknown items.

Rollback cannot complete without resolving the exact account scope. A failure remains cleanup-pending and is retried. Missing or empty stock order still removes the corresponding Voboost ownership metadata; removing the last owned token clears the Voboost preference keys and deletes the empty preference file. Android reporting that deletion failed keeps cleanup pending for retry. Failed rollback or unhook retains only the authority needed for cleanup retry and blocks replacement.

Successful stop releases the agent context, Android context, main-thread handler, config, capabilities, contract ID, and readiness callback.

Discovery also requires `Process.isApplicationUid(ApplicationInfo.uid)`. Non-application UIDs are excluded even when a migrated APK has no system flags; ordinary and multiuser application sandbox UIDs remain eligible. Debug candidate records include UID, flags and the classification result. This does not identify OEM provenance when an emulator gives a migrated OEM APK an ordinary application UID and non-system flags; that runtime case requires its observed diagnostics.

### Icons on both screens

Classic on the primary screen uses the Cloud Space/HiCar frame at its native position and size for inseparable backgrounds, retaining rim and top reflection without inverting luminance. Frameless material uses fixed body, shadow and highlight tables (`stock-oem46-regions225-v1`), not a palette sampled at every bind. Speedy Dash (`simple`) and the secondary screen retain application colors inside the rounded Cloud Space silhouette. Resolve `folder_hotseat`, `ic_app_cloudapp_main` and `ic_app_cloudapp` together by name. Do not borrow art from another platform. Preserve the original drawable without style support. Temporary unavailability is not a permanent style choice.

On supported base layouts, one serialized catalog worker prepares static icons for both screens before publication. `cache/icons` stores verified PNG derivatives, not icon order. Limits are 8 MiB per file, 64 MiB on disk and 32 MiB in memory. The algorithm version enters the cache key. Stateful, animated, level-dependent or noncopyable icons keep live rendering without a final static PNG. Capture theme resources on the main thread and preserve the existing path for unknown geometry. Verify persistence across restarts, boot timing and uninstall cleanup separately.

For the Classic primary screen only, confidently two-color opaque raw raster icons can replace their uniform field with antialiased foreground coverage without adding the native frame. A native visible-core metric bounds the foreground. A larger supported raw density is preferred; if the extracted figure is too small, extraction is retried at a larger working resolution bounded to 1024 pixels. Supported raw density variants are selected separately from the unchanged right/Speedy Dash source. Ambiguous transparency or art, unavailable raw assets or a missing metric retain the prior rendering path.

For adaptive XML, read the authored monochrome layer first without requiring API 33 or a uniform decorative background. A validated foreground can still win if the mask would lose opaque detail. If the monochrome is rejected, keep the reason and test the foreground independently. Use a raw raster or render a static vector directly. Recognized fields include smooth planar gradients, not arbitrary artwork. An opaque rectangle or a platform mask alone does not prove separation.

A distinct opaque flat background also allows an inset adaptive foreground to keep its whole body, including decorative details. Require transparent margins of at least one eighth on all sides and a substantial nonrectangular outline beyond the one-sixteenth border test. This exception is not for standalone sources or thin antialias rims. Validated figures and extracted symbols retain holes without an extra frame. Reset authored coverage before loading the full icon after resource or user-badge failure. Keep its background even if the platform mask is transparent.

Frameless material uses upper directional illumination and one shared lower shadow, rather than copying lower object facets as another diagonal light. Pixel-area reduction preserves premultiplied edge coverage; the colored mask retains native partial corner alpha beside the body while excluding remote shadows.

## What still needs verification

Check both displays with the same installed kit. Before and after reboot compare order, selected Activity, label, icon resource, density, theme, cache and screenshots. Gesture success or a cache entry does not prove drawing.

- Switch Classic → Speedy Dash → Classic without restarting Launcher. Live views should refresh in place, retain order and keep the right-hand icons in color. Separately change the theme title during [resource capture](LauncherAppsRuntime.java). A plan whose initial and final titles differ must not reach the screen or cache
- On Android 9 and 11 compare the system `LocaleList`, Activity configuration and rendered language on cold launch, reuse and relaunch. Exercise RU, EN and ZH, regions and fallback order with different translation combinations. The [window executor](../window/LauncherWindowAgent.java) overrides the list only with `i18n-ru` enabled and Russian first
- In the emulator read the Activity configuration before enable, after application and after disabling the agent in one `system_server` lifetime. Match boot, PID and start time. Verify that only owned changes, including the locale list, revert and external edits survive. A new process cannot demonstrate rollback
- With both Launcher and font agents disabled, correlate two page reads with the UI hierarchy and the same endpoint. Exercise focus loss, window, layout or process changes between reads, a busy main thread and timeout. An older runtime without the method means unavailable observation, not an empty page

## Independent page and cache checks

The optional `AgentEntry` methods use schema 1 with exactly `schemaVersion`, `operation`, `requestId`, `generationId`, `catalogSha256` and `documentGeneration`. Request ID and catalog digest are 64 lowercase hexadecimal digits. Match the current process, code and document. Reject duplicates and inexact integers. A missing optional method is not evidence of page state or cache cleanup.

`observeLauncherPage` accepts `launcher-page-observe` up to 2,048 characters, a generation ID of 1–128 characters and a positive document number. It needs no active Launcher or font feature. Require two equal main-thread reads of one focused MainActivity window (type 1, display 0), a common root and token, idle pagers and stable layout. The outer `home_view_pager` must show item 1. Read the actual `all_app_view` inner position and offset, even on later or partial pages. This observer checks page count against 12 items per page; it does not use the saved order. Sort visible items by adapter position and reject duplicates. The local token is not an Accessibility window ID.

The wait is 1,500 ms. Discovery limits are 32 activity records, 512 views per search, 64 per label search, 48 attached children and 256 characters per label. The 16 KiB response limit applies after escaping non-ASCII UTF-16 units. Overflow returns `capture-failed` with the request and capture times but no observation. Check native boot and process identity separately.

`quiesceLauncherIconCache` accepts `launcher-cache-quiesce` up to 1,024 characters, a 64-digit lowercase hexadecimal generation ID and a nonnegative document number. Even without a live agent it closes file-cache admission until process restart. Wait for constructors, writers and retained cleanup owners outside the entry and controller locks. Do not stop unrelated agents. A document or controller change during that wait prevents acknowledgement without reopening the cache. Before deletion verify the native reply against the request and process lifetime, then check that OEM files survive.

## Applications and visibility

Use the car language (EN, RU or ZH, otherwise English). Launcher comes first, then separately sorted user and original applications. A folder has one checkbox, not one per child. An installed item is identified by Android user and package across screens. Stock items use native identity in the user, account and contract scope. A section checkbox sends one request for the observed group, not a replacement order.

Only `installed` rows expose the disclosure arrow in this panel. Expanding does not change visibility. Density is 160 by default; the choices are 160, 210, 240 and 300, plus 0 for per-app inheritance. `fit` accounts for the measured left dock and top bar, `left-inset` only the dock, `fullscreen` neither. Do not infer successful stop or uninstall from a button event or Android confirmation request.

At most 16 per-app preference requests can be active. A completed failure does not take a slot. Retrying replaces only that identity. Acknowledgement may precede configuration: wait for the selected field to match, with a 10-second deadline checked by the worker. A failed visibility request can retain the requested checkmark and show a temporary message. Neither that mark nor a save receipt alone proves that the grid changed.

## Checking a rendered icon

Use the exact Activity icon if nonzero, then the application icon, then the platform default. Missing Activity metadata is not a zero icon. Do not select a different component. The `activity-source-v2` identity includes the resource owner and ID. A theme change during capture invalidates the plan. Style keys use dimensions, code generation, algorithm and actual material or mask, not the title or physical screen alone. Identical colored variants can share an entry.

For frameless metal, 127 × 120 in a 150-unit canvas is a starting envelope, not a hard limit. Tall figures and sparse closed contours may occupy more space. When wide rendering is allowed, a width-to-height ratio of at least two permits 200 units in 202. Restore native width on reuse. Leave 19 units before the label at 155: move up first, scale down only as needed. Keep transforms, padding and native animations intact. Check stock binding against the actual themed drawable on both screens, not just a matching name.

Only a narrowly classified black authored mask with stable interior opacity levels uses opacity for internal shading. Denser details become darker, not holes. Do not generalize this to all translucent sources. For an optional metal load or rendering failure, check cancellation and security or fatal causes before trying the normal framed source. A dynamic icon may require its own copy per holder or a live reload.

Check digest, dimensions and decoding before disk reuse. The cache manages up to 128 `.vbi1-<sha256>.bin` entries and their atomic sidecars; preserve unrelated files. `icon.ready` can be emitted for one prepared variant, not necessarily a pair. Correlate each screen’s first `icon.draw` or retained `icon.prepared-draw` with the exact source, style, key, outcome, boot, PID/start ticks, code and catalog generation. Require an authenticated record, independent process observation and preparation no later than first draw on the same elapsed clock. Later cache hits cannot prove an earlier draw. Canvas is not evidence of display by the compositor.
