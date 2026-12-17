# Offline installer

**English** | [Русский](installer.ru.md)

The Tauri GUI and CLI of `voboost-installer` share Rust operation code. The installer receives one immutable signed bundle from the product build. It does not select a release online, download artifacts, switch channels or build components.

## Startup routing

Desktop CLI commands run the shared backend directly. Only the graphical installer enters the window event loop, so a terminal command can complete without an OS window restoration prompt.

Before Welcome, the installer performs a bounded inspection of the selected device. An active or failed operation opens **Current operation** before the installer compares release versions. While the operation is running or waiting for a reboot, the screen polls the device status. The device owns execution. A failed Install, Restore or Uninstall can offer **Retry**. Before retrying, the installer checks the operation type, transaction ID and status sequence. Retrying Install also requires the original signed package. For Update, the screen displays the status without a Retry action.

A healthy installation opens Management with startup mode, Restore, logs and Uninstall as supported by device inspection. A degraded installation with recovery authority offers Restore and Uninstall. A paused installation — new injection work is held by an operator request for the running boot — shows `Injection paused`, keeps the actions of a healthy installation and offers Update only after the hold is released. An unknown or unrecoverable state shows diagnostics and disables changes. An absent product enters the installation flow.

The startup selector saves intent for the next vehicle boot. Its canonical receipt confirms durable configuration, not immediate runtime activation. The current boot keeps its existing startup session; saving does not restart inject or wait for its status. The storage daemon remains resident even when the selected startup mode is `none`.

## Typed boundary

For device operations the WebView supplies the ADB serial and action-specific fields, such as `force` for installation or `interface`, `hidden` or `none` for startup mode. A [retry](../src/installer/src/services/management.ts) also specifies the operation, expected transaction ID and status sequence. The [handler](../src/installer/src-tauri/src/commands/management.rs) checks them against the device report. This interface accepts no arbitrary command or manifest path. Rust selects the device executable. For example, the [desktop uninstall request](../src/installer/src-tauri/src/commands/operations.rs) goes to `voboost-inject`, not `voboost-daemon`.

## Offline packages

| Platform | Package | Product and ADB layout |
| --- | --- | --- |
| Windows 10/11 x86-64 | `voboost-installer-<release>.exe` | product closure and official ADB trio embedded in one portable PE |
| macOS arm64 and x86_64 | `voboost-installer-<release>-<arch>.dmg` | separate arm64/x86_64 apps, linked direct ADB, flat closure once in Resources, CLI symlink |
| Linux x86-64 | `voboost-installer-<release>.tar.bz2` | mode-`0755` CLI executable with embedded bundle, licenses and notices; verified system ADB |

Sources come from the product checkout. Readable licenses remain in the application. See [modified builds](build-modified.md).

Windows GUI requires an already installed compatible WebView2 Runtime. The installer does not bundle, download, or install WebView2. CLI arguments are parsed before GUI initialization and remain usable without WebView2.

### What offline checks establish

The [wizard test](../src/installer/tests/offline-runtime-surface.test.ts) inspects module IDs in emitted Vite chunks, including lazy imports. It requires the four main screens and rejects known release selection and download modules. Unused files and erased types are outside the bundle. A name check cannot detect the same functionality under another name. Check command permissions and Cargo dependencies separately. The [CLI parser test](../src/installer/src-tauri/src/lib.rs) rejects five examples of release, channel, catalog, import and download options, including combinations with `--install`.

The [packaging test](../src/installer/tests/offline-package.test.ts) records calls on one macOS path: one ad hoc signature and three strict application checks, before copying, on the working volume and on the final image mounted read-only. Simulated commands cannot establish actual application signing, exclude other signing paths or prove publication. Product signatures are independent. The [beta1 build handoff test](../tools/tests/beta1-product-workflow.test.ts) stops at a stub consumer and does not produce a verified installer.

Deny Internet access on each target OS and run `--verify-package` from the final package. Verify repeated checks of the same bytes and rejection of tampering before device mutation. Test the CLI and, where available, the wizard without a consent prompt, including both macOS architectures from mounted images. On Windows check extraction of only the ADB trio and safe refusal if cleanup encounters foreign files. Test physical USB, ADB loss, continuation and removal separately on a device.

For a [local macOS build](build-modified.md) through `make build`, compare sources, public keys, APK certificate and receipt. The [last stage](../release/local-installer-steps.sh) verifies one universal DMG before creating the [output directory](release.md). Simulate a failure at `hdiutil verify`: the directory must remain absent. On success check the image size and SHA-256, the report digest in `output-identity.txt` and the publication prohibition. Stub commands test that sequence, not signing, mounting or execution of the app.

## Artifact source

The common core reads package bytes through one closed `ArtifactSource`: exact list, bounded streaming open, and declared identity from `voboost.json`. It rejects duplicate names, overlaps, out-of-bounds data, unsupported compression, undeclared trailing bytes, and any actual size/SHA-256 mismatch.

## Version handling

Restore and Uninstall use recovery authority from the installed product. Management offers **Update** when the installation is healthy, its recovery status is `managed` or `recoverable`, and device inspection reports `upgradeCompatible: true`. The embedded release must have the same or a newer SemVer and a different verified product manifest. Changed package contents at the same version can therefore qualify. Before staging an update, the installer verifies the installed signed manifest and checks the transition and activation plan. Do not change an installation with an unknown schema. The [diagnostic screen](../src/installer/src/screens/UnknownInstallationScreen/UnknownInstallationScreen.tsx) offers another inspection or [log collection](logs.md). This does not require a working daemon. Collection may be incomplete.

## Related pages

- [Install](install.md)
- [Updates](updates.md)
- [Storage](storage.md)
- [Security](security.md)
- [Release](release.md)

## Component implementation and development

`voboost-installer` is the fully offline graphical and command-line tool for installing Voboost, managing an installed release, restoring it after an OEM firmware update, exporting logs, and removing it completely over USB.

The GUI binds asynchronous results to the connected device and operation epoch. Disconnect, reset and remount invalidate older results, including a reconnect with the same serial. Management mode drafts remain within one device session; an untouched draft follows the latest confirmed mode.

### Running

On Windows and macOS, running without arguments opens the graphical interface. **Clean `--install` and uninstall erase settings without another prompt.** `--update` preserves choices; `--install --force` reinstalls without wiping settings. Choose one command:

```text
voboost-installer --status [--device SERIAL]
voboost-installer --update [--device SERIAL]
voboost-installer --install --force [--device SERIAL]
voboost-installer --install [--device SERIAL]
voboost-installer --restore [--device SERIAL]
voboost-installer --logs ABSOLUTE_DIRECTORY [--device SERIAL]
voboost-installer --uninstall [--device SERIAL]
```

On Windows and macOS the main packaged executable also accepts `voboost-installer --device SERIAL` without a headless action to open the GUI for that exact target. It uses the CLI device parser and retains the target across discovery, operations, child helpers and reconnect. An unavailable selected device does not fall back to another device. Without `--device`, existing default discovery remains unchanged.

Normal uninstall retains the committed pristine policy identity before teardown. After the device-owned reboot, stock init inputs may prove policy removal when the loaded-policy read is denied. This post-reboot check keeps SELinux Enforcing. A separate repeat read of the policy may temporarily change the mode. The ten required absence checks, in order, are `root`, `app-data`, `init-file`, `package`, `app-op`, `mounts`, `processes`, `init-services`, `localization-overlays` and `policy`. The overlay check covers Voboost overlay files, cached idmaps and package and overlay registrations.

On macOS, before a new removal request without a [retained pairing](installer-cluster-pairing.md), test three Cluster export results: absent installation, malformed reply and present installation. Only confirmed absence allows further checks. Separately exercise installation and removal with the same computer and endpoint. Keep the pairing until complete cleanup is verified.

If the Cluster connection drops during removal, rerun `--uninstall` on the same device once inspection allows it. The installer checks the retained transaction and its prepared finalizer before continuing. Completion requires a signed QNX absence receipt and the external Android absence checks.

After a normal removal failure, separate diagnostics report SELinux context, enforcement and metadata for the loaded and on-disk policies. For each available source, one read with a five-second deadline retains the exit status and up to 512 bytes of error output. Only a successful complete read supports a marker verdict. This read-only diagnostic is not proof of absence.

The wizard goes from Welcome to Connection without a mandatory license step. The CLI rejects `--eula` and does not wait for terminal confirmation. License texts and third-party notices remain available in the distribution.

On the host check [install and retry without a consent token](../src/installer/tests/use-install.test.tsx), [routing after reconnect](../src/installer/tests/startup-routing.test.tsx) and [readable notices](../src/installer/src/build/readable-licenses.test.ts). Record the names and results of the tests that ran. Use a newly built candidate for package verification without changing the active vehicle installation.

All three builds also provide CLI `--status`, `--mode interface|hidden|none`, `--pause-injection` and `--resume-injection`; Windows and macOS expose the startup mode control on the graphical Management screen. A pause holds new injection work of the installed product for the running boot. It ends with `--resume-injection` or a reboot; the Management screen only reports it as `Injection paused`. On Windows and macOS, adding `--dry-run` to a headless operation validates its arguments without starting the GUI runtime, resolving ADB, contacting a vehicle, or writing logs; `--install` also validates the embedded signed product closure.

`voboost-installer-1.0.0-beta1.exe` is one portable Windows x86-64 executable. Its GUI requires Microsoft Edge WebView2 Runtime, while CLI commands work without WebView2. It extracts only `adb.exe`, `AdbWinApi.dll`, and `AdbWinUsbApi.dll` into a private temporary directory.

`voboost-installer-1.0.0-beta1-arm64.dmg` and `voboost-installer-1.0.0-beta1-x86_64.dmg` each contain the matching architecture of `Voboost Installer.app` and a root `voboost-installer` symlink to the same executable. macOS uses linked direct ADB without an external ADB executable. `voboost-installer-1.0.0-beta1.tar.bz2` contains the Linux x86-64 CLI executable with mode `0755` and pinned readable licenses and notices. The Linux CLI [checks system ADB](installer-adb-resources.md) before use.

Packaging neither requires nor exports a source archive alongside the DMG.

Install and Restore perform only the reboots required by the current verified phase. Uninstall completes after an external observer verifies that Voboost is absent.

The CLI supports install, update, restore, uninstall, status, startup mode, logs, help and package verification on all supported platforms. `--update` applies the embedded verified release to an installed product and preserves its settings. The installed application can also initiate an update. Windows and macOS additionally support `--dry-run` and `--diagnostics`. Windows provides `--licenses`. Record runtime acceptance separately for each tested platform.

`--observe --device SERIAL` reads fixed retained files without changing guest state. Native macOS and standalone Linux share one encoded-response and parser limit of 100 MiB (104,857,600 bytes), including HEX expansion and framing. Overflow returns `unavailable`; a truncated response is never accepted. The decoded runtime publication follows the resident owner’s 1 MiB limit; other fixed files retain their 32 KiB limits. Observe stderr and ordinary text commands keep their separate 64 KiB bounds. These limits do not establish runtime or vehicle readiness.

`--observe-native-can CURSOR --device SERIAL` is a closed diagnostic read on desktop and standalone Linux. CURSOR is a canonical unsigned 64-bit decimal. It executes only `/data/voboost/voboost-daemon --observe-native-can CURSOR` on the explicit device, with one bounded wait/read budget; it does not prepare root, install, reboot, change SELinux, or accept shell arguments. The daemon authenticates the resident owner and grants a fifteen-second diagnostic receive lease. The lease can keep the raw receiver open while agents are disabled, without enabling their policies or sending CAN commands.

The returned actual-kernel-RX page carries boot, writer and receiver epochs, contiguous raw sequence numbers, loss/error indicators and the last EAGAIN clock watermark. `active` means the receive queue was drained; unavailable, draining, a cursor gap, stale watermark or an epoch change cannot establish continuous coverage. Policy `discarded` counts are distinct from missing raw records. A cold kernel boundary needs its own closed-ECU proof and cannot be inferred from a new receiver's sampled state. Host CLI/parser tests validate this transport; a packaged runtime acceptance remains a separate required gate.

### Development

Run [`make init`](build.md) from the product root. Then run the following from `src/installer`:

```sh
npm run typecheck
npm run lint:check
npm run format:check
npm test -- --run
npm run test:build
npm run build
npm run test:rust
```

The Rust test helper supplies `VOBOOST_PRODUCT_VERSION` from the product-owned `installed-healthy.json` wire fixture and ignores any inherited release version. It generates disposable test role roots and restores the original `resources-staged` tree after success, failure or a signal. This fixture identity is only for host checks; production packaging still requires frozen version inputs from the product build chain.

See [contracts](contracts.md) and the [user guide](../docs-user/install.md).

The product test suite builds a separate emulator driver for UI, reboot, diagnostic and fixture operations. It uses the packaged CLI for installer operations and Voyemu for the emulator session. Release installers omit the emulator driver. See [Testing](testing.md) for the emulator stages and their verification scope.

The closed `inspect`, `snapshot` and `screenshot` actions may observe an active installation through an already-rooted, Enforcing connection without provisioning root or taking its writer lock. `inspect` reports boot completion; the fixed `sleep` and `wake` keys exercise the emulator power transition. These observations do not establish physical vehicle ACC behavior.

The [test driver](../src/installer/src-tauri/src/commands/emulator_check.rs) opens a [diagnostic window](../src/inject/daemon/src/emulator_diagnostic.rs) (`fault-window`) in QEMU with existing root and SELinux Enforcing. Match the boot, manifest, generation, catalog, PID and target start time. Exercise the five faults separately:

- `startup-mutation-lock` — reject a startup mode change before contacting the owner
- `vehicle-state-reply-loss` — drop a vehicle state read reply without changing stored data
- `uninstall-transport-loss` — drop the connection once after authenticating the peer but before admitting the uninstall request
- `native-state-read-unavailable` — make native store reads unavailable
- `native-state-write-unavailable` — fail native store writes

Within 90 seconds correlate `armed`, the observed effect and `closed` after stdin closure and cleanup. For both storage faults, verify `released`, recovered reads and `native-closed` before the final receipt. Receipts alone are insufficient: check the Java, owner and visible UI outcomes.

Emergency CLI removal also restores the exact original init digest selectors before deleting recovery data. It reads only fixed root-owned backup authority, validates the complete Android 9/11 selector set, rechecks its bytes after stopping services and preserves recovery on drift or symlinks. An incomplete selector backup is an error, never a successful cleanup.

Initial installation uses adb root, adb remount and a verified setenforce 0 provisioning window. The installer restores Enforcing; post-reboot native installation verifies Enforcing and rejects Permissive. This exception applies to initial provisioning and its pre-reboot retry, not ongoing agent operation.

### License texts in release packages

The English Voboost license, its Russian translation and original bundled-component notices are readable files in `Voboost Installer.app/Contents/Resources` on macOS and beside the extracted Linux executable. In the macOS application menu or Windows Help menu, **Licenses…** opens a separate window with component groups, full terms and document search. It reads the packaged notices without accepting installation terms or contacting a vehicle. On Windows, `voboost-installer-1.0.0-beta1.exe --licenses C:\absolute\new-directory` verifies the embedded package and exports its exact license set into a new directory without using ADB or opening the GUI. The Android APK contains the shared product notices in `assets/licenses/`. Original third-party terms remain separate from the Voboost license.

### Protected writes and resumption

Protected resource-file transactions capture the exact block-device identity and original read-only flag before durably publishing the remount journal. For ext4/f2fs, writable remounts use the shared protected-block path. Normal completion and watchdog recovery restore the filesystem to read-only before restoring its original block flag. Recovery compares the retained journal with the inherited transaction, target, mount topology and original flags; incomplete authority or restoration failure retains the journal and blocks further writes. The journal requires the current schema and explicit original flags; it does not infer protection from the device after an interrupted unlock.

When Windows or macOS finds an unfinished update whose protected proposal identifies the embedded package, `--update` and `--install --force` can follow the retained transaction without uploading the package again. The standalone Linux CLI rejects `--install --force` while an operation is active or failed. If a protected-system step fails, the device publishes the failure and its reason and retains the recovery journal.

### What to check after a failure

- GUI instruction overrides for `--platform` are `win-old`, `win-new`, `mac-old`, `mac-new`, `linux-old` and `linux-new`. An override replaces OS and connector detection, not the ADB transport. Otherwise the Windows UCM or macOS Thunderbolt probe is only a hint. No probe result defaults to USB-C
- Short options `-i`, `-r` and `-u` select install, restore and uninstall. On Windows and macOS installation success prints `Install completed: transaction <id>`. The standalone Linux CLI records install and restore transaction IDs in the debug log. Do not require them on stdout. A dry run does not establish [readiness](installer-error-handling.md)
- Windows and macOS preparation logs a DEBUG `Install preparation receipt:` for each observed attempt, including transport failure and a separate attempt to restore Enforcing. Check sequence, step, outcome, exit code, lengths and digests of returned streams. Phase and boot fields come from the already accepted report, not additional probes. Successful recovery does not cancel the original failure
- Check a startup change receipt for a canonical version, matching requested and confirmed modes, and exact schema-1 JSON with final LF (up to 4096 bytes). Persistence does not mean the tab has already changed

### When checking for absence changes state

When all ten checks pass, no additional boot is needed for Android evidence. If only policy is unproved, a separate [repeat check](../src/installer/src-tauri/src/commands/uninstall-absence-observer.sh) can temporarily change SELinux mode on a loaded-policy read failure and must verify a return to Enforcing. A separate [admission result read](../src/installer/src-tauri/src/commands/uninstall-admission-read.sh) also uses a temporary window. Neither is passive diagnostics or the normal post-removal check.

If direct proof is still missing, verify stock policy, selectors and CIL inputs before an ordinary reboot. Require a new boot ID, unchanged inputs and complete checks afterwards. Boot evidence substitutes only for an explicitly denied loaded-policy read. Invalid evidence on this path must not trigger emergency cleanup. Check the cluster separately.

For a live process, listing descriptor names is insufficient. Check access to their targets, including deleted but still open files. Distinguish access denial from process exit. In emergency recovery restore an originally missing selector as absent rather than creating an empty file.

### What diagnostics reads

On Windows and macOS `--diagnostics` accepts no path or command. The [script](../src/installer/src-tauri/src/device_core.rs) keeps private access results separate from the public `status.json` projection. The helper error file must belong to root and have one hard link. It returns at most the last 8192 bytes. The public file must be regular, root-owned, mode 0644 with one hard link and no symlink. Its size must not exceed 1 MiB at the check before reading. Capture the snapshot before sampling boot and uptime, so a concurrent publication alone cannot make the time upper bound precede the snapshot. This is neither [log collection](logs.md) nor a readiness check.
