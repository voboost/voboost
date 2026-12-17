# Security model

**English** | [Русский](security.ru.md)

Voboost treats the network, release hosting, app-provided candidates, WebView input, OEM processes, and arbitrary device paths as untrusted. Trust is granted only by fixed embedded roots, exact signed bytes, closed schemas, and repeated verification at privilege boundaries.

## Signed identities

| Identity | Protects | Consumers |
| --- | --- | --- |
| Android APK signature | package `ru.voboost`, source-controlled `versionCode`, signer certificate | PackageManager, installer, daemon APK verifier |
| Product release role | exact `voboost.json` bytes and complete artifact identities | installer, app, daemon/system programs |
| Channel pointer, checked with the product key | exact `channel.json` bytes | app, publication verifier |
| Agent catalog role | exact `agents.json` semantics and DEX identities | release verifier, daemon, implant boundary |
| Restore role | exact product-derived `restore.json` authority | init-owned recovery programs |
| Native executable role | exact final bytes and runtime role of privileged executables | install/update/recovery verifiers |

Keep release private keys in protected signing environments. Local test keys and the separate evidence signer do not confer publication rights. Consumers use embedded trust roots, not keys read from the release, channel pointer, app storage or `/data/voboost`.

## Verification layers

The app rejects a bad channel or product manifest before downloading the release files. The daemon repeats product signature, schema, compatibility, inventory, size/SHA-256, catalog, and candidate-byte checks before root mutation. Less-privileged verification never grants authority to a more-privileged consumer.

Inspect the exact signed APK with build-tools 34.0.0 `aapt2` and `apksigner`. Require v2 or v3, one signer and one certificate digest. Match `ru.voboost` and `versionCode` in `1..=2100000000` against `android.versionCode`. Bind the observed identity to the file size, SHA-256 and product commit, not just the `src/app` tree. Retained evidence cannot replace fresh extraction.

The final check limits the APK to 128 MiB and 4,096 entries. Require exactly one `assets/config/release-public.pem` in the central directory, at most 4,096 bytes both compressed and expanded. Extract the 32-byte Ed25519 key from canonical SPKI PEM and compare it with the product key pinned for that build. A valid Android signer does not excuse a missing, duplicate, malformed or substituted key. Publication must also match the separately provisioned [trust document](ci.md).

Product authoring also verifies canonical `restore.json` and its raw Ed25519 signature under the configured restore-role public key. The document binds Product SemVer, exact source-definition SHA-256, and a canonical digest of every restorable artifact row except the restore pair itself, avoiding a cyclic hash.

Agent applicability is computed by the native subsystem from verified catalog semantics and root-owned vehicle facts. OEM target processes and agents receive no general root-filesystem access. Each agent is constrained by catalog ID, target, capability, state ownership, and typed pipes.

## Filesystem and process boundaries

All root paths are fixed or derived from validated transaction/generation identities. Symlinks, hard links, special files, unexpected children, wrong owner/mode, and identity changes during reads are rejected. Publication uses durable atomic replacement.

Process injection requires stable PID and start time, exact process name, UID, SELinux context, executable and ABI. Admission is repeated after stopping the thread group. On failure the injector attempts to restore temporary ptrace state. Detaching alone does not prove full restoration.

## Evidence boundary

Host tests cover product parser/schema behavior, APK evidence binding, native contract and role-signature fixtures, process-admission negatives, and SELinux policy compilation. Cross-consumer product signatures, protected keys, packaged installer authenticity, physical device, SELinux Enforcing runtime, and vehicle behavior remain separate gates.

The post-reboot policy check compares access-vector rules and filename transitions as complete sets, so their serialization order does not affect equality. All other serialized policy data must match after those verified sets are aligned. Changed permissions, transition destinations, types or other policy content remain errors; the required-rule and context checks still run on the active policy.

After interruption confirm the original filesystem, restored protection flags and SELinux Enforcing independently. A denied read of active policy is not proof of clean state. Package execution and recovery across reboot still need target evidence. File hashes protect integrity; compatibility depends on actual methods, resources and behavior.

## Protected mounts during removal

The [uninstall resolver](../src/inject/shared/lifecycle_mounts.rs) maps a fixed target through its existing parent to the current mount. Match mount and parent IDs, device, root, mount point, filesystem type and source. Inventory limits are 256 KiB, 1024 lines and 4096 bytes per line. A shared boundary needs one operation, separate ones need one per affected boundary. Even an unselected alias of the same filesystem can make a single target ambiguous. The `overlay` exception requires a lower layer at the same mount point, upper and work directory indicators and an underlying ext4 or f2fs partition covering the target.

Revalidate the boundary before writes and preserve `nosuid`, `nodev` and `noexec`. For a block device require exact major and minor numbers, root ownership and no final symlink. The schema 2 journal records the original protection flag before mutation. Recovery first remounts read-only, then restores the original flag if recorded. A legacy journal without that flag cannot establish its old value. After interruption the next authorized invocation checks each entry independently in reverse order. One failure does not cancel the other checks. Retain the journal and all errors on incomplete recovery.

**Limit of the guarantee.** In the production uninstall path for init or policy changes, a successful mutation removes the journal without immediately remounting read-only. A helper test with immediate restoration does not exercise that path. Separately verify interruption between journal removal and reboot, the original block flag and state after boot. [Resource writes](../src/inject/shared/src/protected_system_transaction.rs) and [install-time policy publication](../src/inject/shared/src/mount_policy_transaction.rs) have their own journals and recovery procedures.

## Compare SELinux rules with execution

Do not treat the domain as a sandbox. Both the [policy source](../src/inject/selinux/voboost.te) and the [process watcher](../src/inject/daemon/src/process_watcher.rs) include `bluetooth` alongside `system_app` and `system_server`. The signed process name restricts the program, not every process in that kernel domain. The resident domain has rules for stopping services as well as starting them. On update, a separate one-shot [init service](../src/inject/config/voboost.rc) requests reboot after checking the operation.

Three removal services use `voboost_uninstall`: the primary runs once, the watchdog and successor can restart. A separate one-shot service resumes resource removal. To clean up launcher caches, policy gives the removal domain more access to app data than directory search and attribute inspection. Check path, UID and name restrictions in code independently of type-based grants. Separately verify denial of resident writes to protected removal files.

Match [label rules](../src/inject/selinux/file_contexts) against the [open-directory walk](../src/inject/selinux/voboost-selinux.c). The file type of `voboost-restore` is `system_file`, its service domain is `voboost_restore`. The installed inventory persists at `install/state.json` with a dedicated type. The specific rule for `candidate` and `update-journal.json` inside installation staging does not cover `product-proposal.json` in recovery. Compare labels at creation, rename and a fresh walk after boot.

For app-owned `generations/next`, verify the user-0 app owner and keep the MLS range, changing the type only on that directory. Never traverse its contents. Conversely, daemon-prepared root-owned installation staging is walked recursively. For every entry check the name against the opened object before and after the operation. Never publish relabel readiness on substitution.

Distinguish bootstrap binaries. `voboost-restore` is PIE, whereas `voboost-selinux` is a static ARM64 ET_EXEC: NDK r29 bionic lacks the required static PIE self-relocation. The program verifies its own signature. No-argument transformation requires a correlated journal and phase `install-policy-apply` or `restore-policy-backup`. Updates have separate modes. Caller paths are not accepted. After 30 seconds the alarm handler stops a running compiler child if present and exits with code 7 without logging. This timer is separate from the mount transaction watchdog.

## Related pages

- [Architecture](architecture.md)
- [Contracts](contracts.md)
- [Storage](storage.md)
- [Release](release.md)
- [Testing](testing.md)
