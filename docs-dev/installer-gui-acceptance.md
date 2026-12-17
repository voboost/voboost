# Native GUI acceptance

**English** | [Русский](installer-gui-acceptance.ru.md)

The production installer has no automation server. The optional `gui-test` Cargo feature adds `tauri-plugin-wdio-webdriver =1.5.0` and a runtime-only capability. On macOS its HTTP listener binds to `127.0.0.1`. Do not distribute this build or enable the feature in release packaging.

Build the same frontend and packaged resources as the candidate. From `src/installer/src-tauri` build the native executable with `cargo build --release --locked --features gui-test --target aarch64-apple-darwin --bin voboost-installer`. Use the candidate’s public role roots, product version, observation directory and staged ADB resources. Operations use the real installer. The result is a diagnostic build, not the production DMG.

Start the diagnostic app with `VOBOOST_GUI_TEST_SERIAL=emulator-5582` and `TAURI_WEBDRIVER_PORT=4445`, substituting your assigned serial and separate WebDriver port. On macOS the native check requires `emulator-` followed by a canonical even decimal console port from 1024 to 65534. It rejects a loopback alias even if the client accepts it. The backend rejects other serials and filters enumeration to the assigned emulator. Missing or invalid configuration blocks GUI startup. Never use this build on a vehicle.

From `src/installer` run `node tools/gui/client.ts PROJECT_REQUEST.json`. Request, configuration and artifact paths are relative to the **monorepo root**, or absolute within it. Their parent directories must exist. The client connects to a loopback port, opens one W3C session for the batch and attempts to close it afterwards. The session cleanup does not quit the application.

```json
{
  "port": 4445,
  "actions": [
    { "op": "guard", "serial": "emulator-5582" },
    { "op": "wait", "selector": "button", "timeoutMs": 120000 },
    { "op": "tree", "path": "plans/DATE/gui/startup.json" },
    { "op": "screenshot", "path": "plans/DATE/gui/startup.png" }
  ]
}
```

In addition to `guard` and `settle`, the client supports `tree`, `screenshot`, `click`, `value`, and `wait`. `click`/`value` use a CSS selector or an exact `target: {role, name}` accessible target; `value` supplies `text`. `wait` supports `visible`, `absent`, `enabled`, and `text` predicates, with a bounded timeout (120 seconds by default; conditions are polled every 100 ms).

A screenshot with `selector` requests an individual element. In version 1.5.0 of the upstream macOS plugin this endpoint still returns the full window rather than a crop; do not treat cropping as verified. Trees contain rendered controls and visible text, accessible labels, states, CSS bounds, text line counts and overflow flags. `root` points into `nodes`; each node has `index`, nearest included `parent`, and `children` references. The snapshot sets `truncated` as soon as it reaches 5,000 candidates, even if there is no next node.

The checks never read Zustand internals or acceptance tokens. Line counts traverse DOM text nodes and measure their ranges, excluding SVG icons. Native geometry still needs runtime validation. A per-port project lock prevents concurrent client ownership; each request closes only its transport session and leaves the UI open.

## Case set

The minimal set is [G01–G11](installer-gui-test-cases.md). The TypeScript report has exactly those eleven case IDs. Setup goes in `prerequisites`, availability observations in `parameters.G08`. A stage, screenshot or process exit code is not a separate case or full acceptance. G04 (native save and cancellation), G07 (degraded installation), G08 (all availability variants), G10 (loss during mutation) and G11 (shared controls matrix) remain `SKIP` in this runner. G09 requires an external transport fixture. A scripted PASS only covers the checks performed: for example, G06 checks the return to Welcome and CLI absence but does not reopen the installer after removal.

## Automatic cycle

From `src/installer`, `node tools/gui/scenario.ts PROJECT_CONFIG.json` runs one local route: Welcome directly to Connection, install/reopen, three startup-mode values, restore cancellation/confirmation and uninstall cancellation/confirmation. Language is sampled on Welcome; Log is exercised on management and during install/uninstall. Do not repeat entire routes for languages or captures. Device mutations use real GUI controls; CLI only reads independent status. An external owner starts the emulator and diagnostic app.

```json
{
  "port": 4445,
  "serial": "emulator-5582",
  "candidateCli": "PROJECT-CANDIDATE-CLI",
  "candidateCliSha256": "REPLACE_WITH_64_HEX_SHA256",
  "appExecutable": "DIAGNOSTIC.app/Contents/MacOS/voboost-installer",
  "appSha256": "REPLACE_WITH_64_HEX_SHA256",
  "output": "plans/DATE/UNIQUE-GUI-RUN",
  "operationTimeoutMs": 600000
}
```

Use a new output directory for each run. Its parent must exist; reusing a directory may overwrite observations. The ordinary route requires CLI status `absent`. Stop if the baseline is wrong. Arrange a separate authorized cleanup through the existing installer, not an automatic uninstall. The runner compares both executable files with the configured SHA-256 values and checks the native immutable `guard` for schema 1, exact serial and WebDriver port. Production builds do not expose this metadata. Do not inject a substitute into the DOM. The test WebView requests disabled background throttling without activating the window or changing OS settings.

`report.json` is replaced atomically after each reported case. It records `PASS`, `FAIL` or `SKIP`, duration, target, captures and case IDs. A failed prerequisite prevents case actions; after a failed case, the rest are skipped without further mutations. For `availabilityOnly: true`, the external owner supplies an unavailable emulator and restarts the GUI at Welcome. The runner checks discovery, disabled Next and Log off/on without installing. All eleven cases stay skipped: inspect the separate G08 parameter, which does not cover unauthorized or unsupported devices.

For G09, `transportGate` coordinates disconnection and reconnection **before** installation. Each reply must match the request nonce, phase and serial and confirm completion via `adb-transport` or `adb-wrapper`. `transportOnly: true` requires this gate and ends before installation. Neither this exercise nor stopping an emulator establishes recovery from physical USB loss during an operation.

`settle` asks for two animation frames on a visible document. After 350 ms without confirmation the script can return `frame-not-confirmed`; it records visibility and active finite animations. This is not the HTTP deadline: `settle` and screenshots allow 120 seconds. The error snapshot and session deletion allow five seconds each. Before capture the runner looks for three identical layout fingerprints within five seconds, then compares fingerprints before, during and after capture. It rejects persistent instability after up to three separately named attempts.

A normal capture has `visualStatus: REVIEW_REQUIRED`. Check the PNG manually; stable DOM does not prove correct rendering. Background timing or missing frames do not count as timing evidence. With `advanceHiddenAnimations` the status is `NOT_ACCEPTED_ANIMATION_TIME_ADVANCED`, not a visual pass. From `src/installer`, run `node --test tools/gui/client.test.ts tools/gui/scenario.test.ts` for failure and missing-fixture regressions.

After install, the runner checks the milestones, clicks Next, captures the finish screen, clicks Finish and waits for WebDriver to stop responding. It reopens the diagnostic `.app` on macOS with `open -g -n`, the same serial and port, then checks the guard, management screen and CLI status (`healthy`, `same`). The app hash was checked at setup. The relaunch does not restart the VM or explicitly forward the visual and theme overrides. Log off/on is exercised during installation and on management, not on the finish screen.

`resumeFromManagement` requires a separate prior report matching the serial and CLI hash, an installation-complete capture reference, a healthy exact installation and the management screen. It resumes at mode selection, skips earlier steps and cannot be combined with fixture-only runs. It does not validate the old PNG. `beforeRestoreGate` and `beforeUninstallGate` optionally pause before those operations for external observations. Supply `{"continue":true}` in the configured file within `operationTimeoutMs`.

The runner rejects a Full diagnostic details checkbox, checks compact logs and adjacent Copy controls. Mutations remain disabled during install/uninstall while Log stays available. An incomplete theme, resize and license-menu matrix is not reported as a G11 pass.

## Native visual capture without focus

Set `VOBOOST_GUI_TEST_VISUAL=1` only when launching a `gui-test` build for genuine visual acceptance. The window is ordinary, visible and unfocused; it never stays above other applications. Launch it with `open -g` and leave it behind the user’s working windows. This is not an invisible background capture. Leave the variable unset for the default test-window behavior; other values are rejected. Production builds do not read this variable or change their window ordering. `VOBOOST_GUI_TEST_THEME` accepts `light` or `dark`; leave it unset to use the default.

WebKit can report `document.hidden=true` and leave finite Fluent animations pending at time zero when a test window is fully occluded, even with inactive scheduling disabled. A DOM node or a two-frame timeout is not evidence of rendered pixels. In visual mode verify document visibility, completed finite animations and the real PNG. `node tools/gui/dialog-diagnostics.ts PORT EXISTING_SESSION PROJECT_REPORT.json` records dialog and ancestor styles, overlap, animation clocks and a bounded finite-animation wait without changing focus or animation time.

## Visible operation progress and layout

The main window starts at 1060×740, can be resized, and has a 900×640 minimum. Short laptop viewports use compact spacing; management facts share two columns when width permits. Keep overflow as a fallback for smaller viewports, long diagnostics and license/log content rather than clipping controls. Ordinary screens must be checked at the default size and at 1280×800 desktop resolution.

During install, restore and uninstall the visible spinner caption follows closed backend milestones: preparation, file transfer, applying changes, restart/reconnection, verification and cleanup. Detailed transport diagnostics remain in the log. These captions describe the current observed phase; they do not invent percentages or claim skipped phases completed. Every gui-test window starts unfocused, including without visual mode; production user launches retain normal behavior. Background captures with advanced hidden finite animations do not prove real animation duration.

## What the diagnostic build cannot establish

Check explicit target retention at launch and reconnect in the actual DMG. A second request is not allowed while the first outcome is unknown. Verify multiwindow linkage and cancellation separately on Android 9. If a pre-gesture snapshot is lost, reacquire only with proof that dispatch did not occur. Observe the effect of an accepted gesture rather than repeating it.

Test cache recovery across reboot during marker creation and removal of the final directory. The secondary display needs its own independent capture and a fresh layout check in the same window and process lifetime. Neither the UI tree nor the primary screenshot substitutes for this result.
