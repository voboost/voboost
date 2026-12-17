# Restore after stock firmware

**English** | [Русский](restore.ru.md)

The `restore` operation accepts the current stock firmware as the new original state, rebuilds Voboost system integration, and verifies it after two reboots. It does not restore policy or system files from the previous firmware.

Do not substitute a clean install for restore. Compare [user choices](storage.md) before and after. A change of applicability cannot overwrite a newer choice. In interruption tests stop before and after granting the restore lease: an older operation must not regain control after ownership changes. Compare both boot identifiers and test cancellation or continuation after USB loss separately.

## Owners, inputs, and startup

The installer first [checks the current operation](../src/installer/src-tauri/src/device_core.rs). It observes an admitted restore. For a new request or explicit retry it calls the installed program without uploading another installation kit:

```text
/data/voboost/voboost-restore
```

On Android the program without arguments verifies itself and relays a request to init. The [service](../src/inject/config/voboost.rc) calls `voboost-restore --init-dispatch`. With a request it handles admission, otherwise it checks for work to resume. `--init-continuation` cannot create a transaction. Do not resume another operation. After `failed` require explicit retry, after `complete` finish cleanup only. `--product-system-update` is separate.

Inputs are a signed closed-schema `restore.json`, ARM64 system programs, implant libraries with statically linked LSPlant for ARM64 and ARM32 processes, `voboost.rc`, the installed `ru.voboost` package, the saved persistent inventory and the current stock policy. `restore.json` binds the release, source-definition SHA-256 and canonical recovery digest excluding the restore pair. Verify its raw Ed25519 signature before composition and recovery. Arbitrary paths, commands and additional files are rejected.

## Admission

Check UID 0, the fixed `root:root 0700` executable, `restore` role, `operation.lock` and exclusive ownership. The transaction ID is SHA-256 over the restore document bytes, raw signature, textual active manifest digest and starting boot ID in that order. The flat target in `recovery/<transactionId>/product-target/` comes from the installed APK, active generation and root files. Sizes and digests must match the signed manifest. Inventory version and certificate are not an independent installed-package check.

Do not proceed without the APK or a verified closure. Distinguish a pre-admission failure from `failed` on an admitted operation. Check partial state and warn about loss of settings before choosing a clean installation.

If a prepared removal is found on restart, do not start restore, update or installation over it. Match the installation history to the current transaction. An older record must not reclaim a lock that has already changed hands.

## States

After acquiring the lock, the program creates `recovery/<transactionId>/restore-journal.json` and a root `operation.json` with `operation=restore`, `phase=restore-prepare`, `outcome=running`, and `rebootCount=0`.

```text
restore-prepare
→ restore-firmware-verify
→ restore-policy-backup
→ restore-policy-apply
→ restore-reboot-first
→ restore-runtime-apply
→ restore-reboot-second
→ restore-runtime-verify
→ restore-inventory-commit
→ restore-cleanup
→ restore-complete
```

## New original state

Preserve the policy file and metadata from the current firmware. Unlike installation with its verified open descriptor, restore calls installed `voboost-selinux` by fixed path with no arguments. The schema 4 [policy transaction journal](../src/inject/shared/src/mount_policy_transaction.rs) saves original block protection before enabling writes. Schema 3 does not authorize changing it. The same transaction covers the digest files that init uses to select the compiled policy.

After verification, the compiled policy is published atomically. Before the first reboot, the operation also restores `voboost.rc` from the verified persistent inventory and revalidates its bytes and metadata. The next boot therefore already contains the continuation, relabel, and daemon init services. `operation.json` receives `phase=restore-reboot-first`, `outcome=reboot-required`, `rebootCount=1`, and the boot ID before reboot is requested.

After the first boot ID change, init starts relabeling and restore continuation. Verify policy loading separately from file presence. The runner cleans up managed localization files, publishes root files from the verified target and checks the closure again.

Before the second reboot, the complete set is verified on disk, and `operation.json` receives `phase=restore-reboot-second`, `outcome=reboot-required`, and `rebootCount=2`.

## Verification and commit

After the second boot ID change the runner verifies policy on disk, init, absence of managed localization files and the installed closure. For acceptance separately check SELinux Enforcing, running services and executable identities, package and AppOp. File checks do not prove runtime behavior.

Inventory commit occurs inside `restore-runtime-verify`, before advancing to `restore-inventory-commit`. Replay requires the same transaction journal. Accept an existing backup only with exact pristine bytes and permissions. For an already published member retire only an exact temporary duplicate. `restore-cleanup` removes transient data, then publishes `restore-complete` with `rebootCount=2` and removes the journal and empty transaction directory. `operation.json` remains.

## Idempotency, crash cuts, and rollback

A repeat with the same `transactionId` resumes the journal. Another identifier cannot acquire the lock or replace `operation.json`. Every intent, original boundary, and expected result is synchronized before an external effect.

After a crash cut, an object is compared with the original and expected identities. The expected result is recorded without repeating the step, original state permits the step to be retried, and a third state stops restore without overwriting it.

On loss of the parent channel or timeout the child must restore pristine policy and associated files, reverse mount changes and restore Enforcing. Failure requires a retained journal. A changed boot ID does not prove which policy loaded. Never guess at restoring old firmware or undoing a proven boot. A failed operation requires explicit retry of the same transaction. Count a compensating reboot separately from the two successful-path reboots.

Test interruption during cleanup on both sides of result publication. Journal residue after `complete` blocks another operation. The [regression fixture](../src/inject/restore/src/main.rs) `known_defect_absent_target_allows_deletion_without_authority` characterizes a cleanup helper defect: when `product-target` is missing, it can remove a saved baseline without checking signed authority. The fixture does not establish reachability through normal startup.

## Implementation sources and gates

- [Component checks](../src/inject/Makefile): `make -C src/inject test-restore` at the product root runs Rust tests and Clippy, not device recovery
- The [restore program](../src/inject/restore/src/main.rs) verifies the signed `restore.json` and resumes the same journal. The [global operation lock](../src/inject/contract/operation.rs) prevents a different transaction from replacing unfinished work
- SELinux: compare the [domain rules](../src/inject/selinux/voboost.te) and [path labels](../src/inject/tools/selinux-label-contract.ts) with the actual policy and labels after reboot
- The [installed APK check](../src/inject/shared/src/installed_apk.rs) requires one `base.apk` for `ru.voboost` with the expected size and SHA-256. During an update the app, not the restore program, [requests APK installation](../src/app/src/main/java/ru/voboost/ota/PackageUpdater.kt)
- recovery gate: crash cuts before and after every write, `rename`, fsync, and both reboots
- release gate: the new stock policy becomes the sole baseline, and two boot-ID changes, SELinux Enforcing, and the complete runtime for both ABIs are proven

## Installer observation

The installer pins the selected device and operation identity. After reconnecting it verifies the same device, operation type, transaction and release kit, with monotonic state/reboot counters. The host passes no arbitrary paths, commands or phase names. Restarting GUI/CLI resumes the same operation from device state; launching the program or receiving a terminal report without independent result checks does not establish restoration.

## Next

- [Operation storage](storage.md)
- [Installation](install.md)
- [Uninstall](uninstall.md)
- [Security](security.md)
