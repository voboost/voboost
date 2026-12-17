# Initial installation

**English** | [Русский](install.ru.md)

The desktop installer is offline. It contains one signed product closure and does not choose, download, or build another release.

**A new `--install` wipes settings without an additional prompt.** To preserve them use `--update` or, when reinstall is available, `--install --force`. Neither is [restore after firmware replacement](restore.md).

## Before host staging

`--install` first checks for a resumable installation of the same verified bundle. For a new clean installation it uses the shared [removal workflow](uninstall.md) to start or resume cleanup. The installer stages the new bundle in the same invocation only after it verifies the required Android and QNX checks. An unresolved object or missing evidence blocks staging and is reported with the reason. The standalone Linux CLI stops when QNX absence requires the desktop native transport. The `--update` path applies the signed bundle to an installed product and preserves user settings.

## Host staging

The installer verifies `voboost.json`, its signature, APK package, version and certificate, every artifact size and SHA-256, and the exact inventory. For initial installation the [transaction ID](../src/installer/src-tauri/src/product_core.rs) is the SHA-256 of the exact manifest bytes, not a random number. The host writes the transaction identity first under `/data/voboost/install/<transaction-id>/`, then uploads the flat files. Only after complete staging does it start `/data/voboost/voboost-install` without arguments.

The host never sends a shell fragment or arbitrary device path. After the device program admits the transaction, `operation.json` is the only observable authority and the desktop only reconnects and observes typed phases.

## Device sequence

The [device installer](../src/inject/install/src/main.rs) has two reboots on its successful path. Check the journal phase rather than counting ADB reconnects.

1. Verify root, staging authority, product and agent signatures, compatibility, APK identity, and exact inventory.
2. Acquire `operation.lock`, create the WAL, and publish `operation.json` durably.
3. Save the stock state required for Restore and Uninstall.
4. Prepare system programs and libraries for both ABIs. Resolve hardware facts and save them atomically in root-owned `vehicle.json` before publishing the init definition.
5. Stream the verified `voboost-app.apk` to PackageManager on stdin with its exact size. Grant `REQUEST_INSTALL_PACKAGES` and check the installed APK twice. Apply SELinux policy and request the first reboot.
6. Check the changed boot ID and SELinux Enforcing. Compute applicability from stored vehicle facts, publish the first immutable generation and reboot again.
7. Verify running services, installed files, the generation and required target status. Commit the installed inventory and `voboost.json`.
8. Remove temporary data, publish the result while the journal still exists and finish [transaction cleanup](storage.md).

The app does not extract agents after `BOOT_COMPLETED`. `agent-common.dex`, target `agent-*.dex`, `agents.json`, and its signature come from the installer closure and are admitted by the device-owned root operation.

## Interruption

Before `operation.json`, the host may resume only the same transaction and manifest digest. After `operation.json`, desktop restart, ADB reconnect, package replacement, and reboot continue the same device-owned operation. Another operation receives `busy`.

## Verification

For acceptance, repeat this sequence from the packaged installer. Check the staged inventory, resumption, PackageManager identity, SELinux Enforcing, complete immutable generation, active manifest and terminal receipt.

## Interruption during first install

The [property resolver](../src/inject/shared/src/vehicle_profile.rs) checks sources in priority order. An unknown early value may leave room for a later exact match; two conflicting known identities do not. The generic Android 11 `msmnile_gvmq` product does not identify a vehicle. For market, trim outer whitespace and ignore ASCII case only: `zh-CN` identifies China, `ru-RU` and `ar-SA` identify global. Reject substrings, other locales and Wi-Fi country as market proof. Even on a Chinese NXP build, `en-US` alone leaves the market unknown. Property-file hashes in offline tests establish provenance, never compatibility.

Before publishing the init service, save chip, vehicle, Android, powertrain and market in root-owned `vehicle.json`. A fresh single-link file with mode `0644` is synced, renamed and followed by a directory sync. Failure before rename must leave the previous file intact. Normal daemon startup reads the trusted cache, not NVRAM, and does not rewrite it. The [installer](../src/inject/install/src/runtime.rs) can recompute the profile. A shared library function does not make the corresponding inject command available. A missing, contradictory or mismatched profile does not imply a hybrid. Signed applicability and in-process method checks are separate.

Check that vehicle facts are frozen before generation selection. An incomplete read cannot be replaced with another vehicle's cache.

For cache acceptance, install the final signed bundle on the vehicle. Verify that the installer populated `vehicle.json` and that write restrictions apply and SELinux is in `Enforcing` mode on every Android boot.

After restart, verify native pedestrian warning (PW) and Forced EV (FEV) behavior separately. Their [startup requirements](../src/inject/daemon/src/owner/native/compatibility.rs) differ: PW allows both `ev` and `hybrid`, while FEV requires a confirmed `hybrid`. FEV must not start if the cache is missing or corrupt. Host tests do not replace vehicle tests.

Exercise interruption on both sides of inventory publication and during the PackageManager APK stream. Before publication there must be enough data to identify partial installation; afterwards match that exact transaction. Check rejection of expired first-boot evidence and records from a superseded installation. A newer operation must not resume the old one. On USB loss reread status before retrying: a lost reply does not mean the device never started.

## How the generation handoff resumes

At `install-agents` with one recorded boot, the [observer](../src/inject/daemon/src/generation.rs) correlates the operation pointer and journal under a shared lock. With a writer active it waits without staging files or starting the installer. A stable digest mismatch, invalid permissions or a replaced lock file is an error, not contention. If the initial snapshot had no operation, a later publication is not part of it.

For first installation the daemon prepares `next` from the frozen product itself. The directory belongs to the daemon, has mode `0700` and contains an empty `ready` marker. References to untrusted app files in the checks do not authorize the app to publish generations. Updates have a separate product candidate path.

If a receipt already exists, match the transaction, APK, catalog, selection and active generation. A retry needs no restaging or journal or receipt rewrite. The observer releases its lock before calling init. It sends no new request while the service runs. Within one process, the same root and transaction allow up to five retry requests at minimum intervals of 1, 2, 4 and 8 seconds. A rejected request consumes a turn. Continuation on the next poll is not guaranteed.

## Which checks to distinguish

- **Before install.** The [package absence probe](../src/inject/install/src/fresh.rs) needs exit 1 with empty stdout and either empty stderr or exactly `Error: package ru.voboost was not found` followed by LF. Any other error leaves the state unknown. Never adopt an old or partial installation as a new release. Let the original signed runner complete or roll back, then verify clean removal.
- **Before mutation.** Check all entries relative to the open directory: root-owned single-link regular files with mode 0600. In addition to up to 1024 artifact rows allow the manifest, signature, `staging.json` and, for a kit containing the QNX daemon, optional `cluster-install-setup.json`. An extra file within the limit still fails. Before verified journal ownership, return an admission failure, not a fabricated transaction result.
- **After APK delivery.** A nonzero installation exit requires separate successful observation of the installed APK. [Path lookup](../src/inject/shared/src/installed_apk.rs) makes up to four requests within two seconds, up to 500 ms each. On error it can look for a single matching file directly inside a package directory under `/data/app`. Size, digest and stable file identity are checked during the read. The reported version and certificate digest come from the verified kit. Two matching reports do not mean two independent certificate queries.
- **Between reboots.** At `install-agents` allow 120 seconds for boot completion. A changed boot, removal request or timeout must prevent reboot two. Separate [observer acceptance](../src/inject/install/src/acceptance.rs) applies only to a prearmed root Android QEMU check. Preparation allows Permissive, the decision requires Enforcing. Verify the original 900-second expiry. Rejection is final. This does not replace the generation acknowledgement.
- **At completion.** Publish the new inventory at `install/state.json` after its five referenced documents. The [reader](../src/inject/shared/src/installed_state.rs) permits the old location `uninstall/install-inventory.json`, not both records together. Verify the entire temporary inventory, including the frozen kit and generation acknowledgement, before deleting it. Publish the result before removing the journal. Remove `recovery/install-terminal.json` last.

## Related pages

- [Installer](installer.md)
- [Storage](storage.md)
- [Restore](restore.md)
- [Uninstall](uninstall.md)
- [Security](security.md)
