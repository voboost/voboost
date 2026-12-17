# Minimal beta1 GUI acceptance

**English** | [Русский](installer-gui-test-cases.ru.md)

A case represents distinct behavior, not a screenshot. Record one PASS/FAIL/SKIP per ID, with reasons and evidence; record parameter outcomes separately. Environment preparation is a prerequisite, not a user case. Earlier evidence does not pass a new candidate.

Record candidate and diagnostic executable hashes, serial, theme and scale; verify session ownership and initial product state. One owner mutates the device through GUI. Independent status reads are allowed. Follow the [diagnostic launch restrictions](installer-gui-acceptance.md).

## Main route

| ID | Actions | Acceptance |
| --- | --- | --- |
| G01 | Welcome → Continue → connection → preparation | No license acceptance step. Back preserves the selection. Model, versions and available operations match the device. |
| G02 | Clean install, finish, reopen installer | Accumulated milestones remain visible; duplicate mutations are blocked; installation survives required reboots; reopening reaches management. |
| G03 | Select hidden, none, interface and read configuration back | Each selection is persisted; selection does not immediately stop the running product. Next-boot behavior belongs to runtime acceptance. |
| G04 | Export logs, then cancel another save | Archive is readable and contains logs; cancellation is not an error and does not mutate the device. |
| G05 | Cancel Restore, then confirm it | Cancellation changes nothing; confirmation restores the product and reports the observed outcome. |
| G06 | Cancel Uninstall, then confirm it; reopen installer | Cancellation preserves installation; progress is visible and duplicate operations blocked; independent absence verification and clean-install route succeed. |
| G07 | Select Reinstall on a compatible degraded installation of the same version | Where available, reinstall preserves settings and does not prompt for license acceptance. Unknown or incompatible states still block changes. Another version is a separate host test parameter. |

## Errors and shared controls

| ID | Actions | Acceptance |
| --- | --- | --- |
| G08 | No device → connect; also unauthorized and unsupported targets | Each parameter has a clear message and correct disabled actions; connection recovers routing. Record each cause separately. |
| G09 | Disconnect transport before mutation, reconnect | Stale discovery cannot start installation; discovery restores the valid route. |
| G10 | Disconnect during mutation, reconnect and perform permitted recovery/retry | No false success, concurrent mutation or uncontrolled retry; state is reread and recovery completes. Transport loss and VM power loss are distinct faults. |
| G11 | Shared controls once: RU/EN, both themes, default/minimum window size, Log off/on, copy, license menu | No clipping, wrapped buttons, inaccessible controls or notification-induced content shift; logs open/copy and licenses are readable. Also check Log availability and mutation locks during G02/G06. |

Run G01–G06 as one sequence. Do not reinstall for language, screenshots or Log variants. G07 needs a separate degraded baseline. The [diagnostic runner](../src/installer/tools/gui/scenario.ts) does not exercise it. Do not count a healthy installation or a skipped scenario as proof. Component tests parameterize backend errors for restore/uninstall rather than repeating the native route for every identical error; G10 remains a genuine integration check. Label fixtures explicitly. Emulator transport loss does not prove physical USB behavior.

## Report each case once

For every ID record actions, expected/observed result, candidate, environment and evidence. Capture distinct main-route screens, dialogs and different errors; link the first capture when revisiting an unchanged screen. JSON records values and enabled states. Diagnostic intermediate frames are attachments, not new cases. Language, theme and Log are G11 parameters, not multipliers for every operation; check stable screens without reinstalling.

Illustration/icon-only changes do not require installation or vehicle FEV/PW reruns. Backend changes require the affected operation and recovery case; the final candidate runs the main route.

## Automation boundary

Component tests cover the direct Welcome-to-Connection transition, compatibility/version/health matrices, dialog cancellation, command errors, localization and shared controls. Use the local native GUI when the real operation is required. A missing fault fixture means `SKIP` in the earlier runner. Packaging independently excludes WebDriver and diagnostic transport from production. Screenshots support visual review, not device-state verification. This plan does not require an emulator in CI.

[GuiReport](../tests/common/installer-gui/GuiReport.java) checks the report, not the application. For `PASS` it requires a verified fixture and a nonempty evidence reference. Any prerequisite other than `PASS`, or a case or parameter with `FAIL`, stops further changes. For a legacy `SKIP`, missing prerequisites or a missing fixture mean `BLOCKED`; an unselected case or a case after a failure means `NOT_RUN`.

G08 needs all three results: no device, unauthorized device and unsupported device. For G11, pass G02 and G06 and all shared controls. Record the log and lock checks for each operation between its own start and finish. Both operations must be closed before G11 passes. The report checks this order, not whether the operations ran. Full integration and emulator acceptance still require a real run.
