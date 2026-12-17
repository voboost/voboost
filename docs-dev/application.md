# Android application

**English** | [Русский](application.ru.md)

The Android application lives in [`src/app`](../src/app). It builds one headless `voboost-app.apk` from `src/app/src/`; it does not contain agent source, `agents.json`, agent DEX, or OEM UI resources.

## Boundary

The application is the only network courier for OTA. It may read a signed `channel.json`, download and preliminarily verify one immutable `voboost.json`, stream changed artifacts into app-private candidate storage, update its own APK through PackageInstaller, and submit a narrow candidate proposal to the daemon.

The application does not choose applicable agents, publish a generation, write permanent root-owned files, interpret native update roles, or activate a release. The native subsystem independently verifies the complete manifest, compatibility, artifact bytes, agent catalog, vehicle facts, and selected generation before root mutation.

## Scheduling and transport

[`BootReceiver`](../src/app/src/main/java/ru/voboost/BootReceiver.kt) and [`PackageReplacedReceiver`](../src/app/src/main/java/ru/voboost/PackageReplacedReceiver.kt) ask [`OtaScheduler`](../src/app/src/main/java/ru/voboost/OtaScheduler.kt) to schedule one persisted JobScheduler job. [`OtaJobService`](../src/app/src/main/java/ru/voboost/OtaJobService.kt) owns the bounded check, resumable download, descriptor proposal, and retry decision. The interval is 12 hours, not an execution guarantee. Disabled checks return synchronously. An asynchronous job reports completion once and requests retry for failure, cancellation or unavailability, not for a pending, accepted or requested self-update result.

On the abstract stream socket `voboost.ota.v1`, the [OTA client](../src/app/src/main/java/ru/voboost/ota/LocalSocketDaemonOtaGateway.kt) checks UID 0 before sending anything. One request and one response per connection: a four-byte big-endian length, then 1–524288 bytes of canonical JSON including the final LF. Only a proposal sends descriptors, with the header. Reject trailing bytes or response descriptors and close them even on a partial read.

The OTA socket checks the kernel-supplied UID and PID, requires an exclusive ordinary application UID for `ru.voboost` in `packages.list`, and verifies the installed APK against the active or pending signed product. It does not read the process name from `/proc`. Log transport retains its separate peer checks.

## OTA sequence

1. With network access, [ask the daemon](../src/app/src/main/java/ru/voboost/ota/OtaCoordinator.kt) for the active release, artifact identities and any terminal acknowledgement. If unavailable, retry before fetching any document.
2. Verify the raw 64-byte Ed25519 signature before parsing `channel.json` (up to 64 KiB). Stop on an equal or older version. Never switch channels.
3. Fetch `voboost.json` from the signed URL, verify size, SHA-256 and signature before parsing, then check the version and the complete inventory, including resource companions.
4. [Compare by exact filename](../src/app/src/main/java/ru/voboost/ota/OtaPlanner.kt). A missing file or different size or SHA-256 requires download. A role change alone is not this test. Reject over 251 changed files or more than 1 GiB in total before fetching bodies.
5. Use HTTPS with at most two redirects within the original origin by default. Resume a partial file only on `206` with the exact remaining `Content-Range`. On `200` start over. Cancellation must reach the current HTTP call, even after redirection.
6. Verify and sync the files in one private transaction. Publish readiness last. The random 64-digit hexadecimal transaction ID is not the manifest digest.
7. Propose retained descriptors in order: manifest, signature, changed files in manifest order. A newer metadata-only release still needs the first two. The daemon verifies the whole candidate, including unchanged installed files.
8. Only `install-apk` with exactly one changed app permits a PackageInstaller request. After replacement or reboot, propose the same candidate again if the old release is still active and the signed candidate has not changed. A request is not proof of replacement.

## APK identity

Product authoring opens the exact final APK with `aapt2` and `apksigner` from pinned Android build-tools `34.0.0`, requires one verified v2/v3 signer, extracts package/version/certificate identity, and hashes the same file. Product schema 1 accepts `versionCode` only in `1..=2100000000`, and beta1 requires the observed value to equal `android.versionCode` in the selected source definition. A retained APK evidence document is output for audit only; the compositor freshly extracts every field and rejects any substitution before writing the app row of `voboost.json`.

## Storage and uninstall

[Private paths](../src/app/src/main/java/ru/voboost/Paths.kt) use `dataDir`, not `filesDir`: `logs/`, `ota/` and `ota-transaction`. There is no app uninstall marker. On Android 9 open the directory without the unsupported `O_DIRECTORY` flag but retain `O_NOFOLLOW` and check type, owner and inode. [Atomic writes](../src/app/src/main/java/ru/voboost/AppFileAuthority.kt) use a private directory (0700), exclusive single-link files (0600), file sync, identity checks, same-directory rename and directory sync. Do not remove a substituted file during cleanup.

The headless APK has no Activity or uninstall confirmation entry point. The user confirms in [Settings](agent-settings.md). The system daemon admits the request. [Removal completion](uninstall.md) is verified separately.

## Verification

Check the minified APK inventory, lint, package/version/signer, download, resume and all transport errors on the host. The earlier Android 9 emulator exercise used 67 artifacts and a rejected metadata-only proposal. It did not replace the app or prove activation, production SELinux policy, Android 11 or vehicle behavior.

To audit an unsigned APK as in [CI](../.github/workflows/verify.yml), set `VOBOOST_EMBEDDED_PRODUCT_PUBLIC_KEY_PEM` to the path of a temporary Ed25519 public key. Do not pass signing credentials. From `src/app`, run `./gradlew testUnit verifyApkInventory -PvoboostUnsignedRelease=true --no-daemon`.

The [APK inventory check](../src/app/build.gradle.kts) reads the merged manifest and linked resource table from the package. It adds `activity` and `activity-alias` separately to the parsed manifest and requires rejection in both cases. This checks manifest entry points, not every possible uninstall path at runtime. Check the [product manifest schema](../release/voboost.schema.json) and [publication conditions](release.md) separately.

## Related pages

- [Architecture](architecture.md)
- [Updates](updates.md)
- [Contracts](contracts.md)
- [Storage](storage.md)
- [Security](security.md)

## Component implementation and development

The [transaction store](../src/app/src/main/java/ru/voboost/ota/OtaTransactionStore.kt) reuses the ID for the same manifest digest and release. Only `complete` matching ID, release and digest retires it by acknowledgement. Rejection or a mismatched reply does not. Separately, a different admitted candidate can replace even a proposed one so a fix need not wait for a bad release. Newness is checked against the active release, not against the pending one.

[PackageUpdater](../src/app/src/main/java/ru/voboost/ota/PackageUpdater.kt) checks the size and hash while copying, resolves the enabled platform-signed system `com.android.packageinstaller.InstallStart`, then hashes and rewinds the retained read descriptor. It grants the exact UID one read through an opaque URI, unlinks the copy and syncs the directory before starting that activity. No other MIME handler is a fallback.

The [provider](../src/app/src/main/java/ru/voboost/ota/DescriptorBoundApkProvider.kt) retains at most two grants, 1 GiB total, for up to five minutes. Reopening the path is not a recovery strategy. Replay, expiry, revocation or process death invalidates the grant. Test a delayed first open after replacement of the path and a second open with the same URI.

In `src/app`, beta1 CI prepares its immutable signing input with `VOBOOST_EMBEDDED_PRODUCT_PUBLIC_KEY_PEM=<source-pinned-product.pem> scripts/prepare-beta1-unsigned.sh <output-apk>`. The adapter validates an exact Ed25519 SPKI, packages that root without mutating source, verifies the packaged raw root, performs two clean minified builds, requires byte-identical unsigned APKs, rejects stale output, signing inputs, and debug mode, and never receives a keystore. The output must be a new path in an existing directory. Its mode is 0644.

On Android 9 the OTA socket connects before setting the read timeout and does not call `flush()`, which can wait for the peer. The two-second limit applies per operation. On timeout the helper requests asynchronous shutdown and can wait another interval for the worker. It is not a two-second end-to-end bound.

### Build

Use JDK 17 and the Android SDK/NDK versions pinned by Gradle.

```bash
cd src/app
./gradlew testUnit
./gradlew check
./gradlew buildRelease
```

After protected signing in a committed checkout, `./gradlew apkEvidence -PvoboostSourceCommit=<exact-head>` writes canonical `voboost-app-evidence.json` beside the APK. This file is non-authoritative input: product release tooling must independently inspect the same APK package, version code, signer certificate, size, and SHA-256 before authoring `voboost.json`.

Protected packaging requires an external signing keystore and an absolute HTTPS `VOBOOST_CHANNEL_URL` ending in `/channel.json`. Signing material and `local.properties` are never repository inputs.

## Cluster delivery

Cluster delivery uses an independent persisted JobScheduler job and a platform-permission-protected wake receiver. The courier retries a busy or unavailable local lease request after 250 ms and 750 ms, then returns control to JobScheduler if it still cannot acquire a lease. After an unacknowledged result, the courier closes the previous lease and can acquire a fresh one in the same run. An empty mailbox after an unacknowledged result requests another run. The courier relays root-issued signed data over paired mutual TLS. The Android and QNX daemons verify signatures, generations and replay protection. Android descriptor transfer and QNX readiness require runtime verification.

LocalSocket uses two seconds for connection and eight for each Cluster reply read, not the entire exchange. The last inbound descriptor is the credential, outside the file list. Verify every read-only descriptor and digest before forwarding. Use only the paired endpoint and pinned client and server certificates over TLS 1.2 or 1.3. Never send the credential as a file. Return the exact receipt for the same lease and transaction, without trailing bytes or a synthetic result on cancellation.

Cluster delivery exports verified read-only copies through the authenticated OTA socket. Copies receive the dedicated `voboost_cluster_lease_file` label and are unlinked before descriptor transfer. The Android courier may use received daemon descriptors and read that type; it cannot open or write those copies or read the original data and generation files. The existing signed payload and lease checks remain in force.

[Cluster jobs](../src/app/src/main/java/ru/voboost/ClusterScheduler.kt) do not require Internet validation or OTA discovery. The 15-minute repair job is separate from the coalesced wake. The [service](../src/app/src/main/java/ru/voboost/ClusterJobService.kt) allows one delivery, with a 25-second coroutine timeout, distinct from the 30-second lease. Only the current invocation can report completion. A stop requests retry by job ID. A wake during delivery waits for cleanup and queued completion.

The explicit wake and [scheduler recovery](../src/app/src/main/java/ru/voboost/SchedulerRecoveryReceiver.kt) receivers are exported but require `BIND_JOB_SERVICE`. Wake extras have no authority. After root restores execution, `ru.voboost.action.RECONCILE_SCHEDULER` reports `1` and `scheduler-ready` on an ordered broadcast only if OTA, Cluster repair and wake scheduling all succeed. Otherwise expect `0` and `scheduler-failed`. This does not change startup mode or confirm delivery.

## What requires a live target

1. Confirm that Android runs the periodic background job across reboot, network constraints and package replacement.
2. Exercise OTA through native acknowledgement. Compare the signed final APK with the report. Interrupt and resume a download without creating a second transaction.
3. Test actual Android file descriptor transfer. Independently confirm mutual TLS authentication, replay rejection and delivery on QNX.
4. Stop the background process during cluster delivery. Verify job resumption without applying the payload twice.

Message format checks and test certificates do not replace these runs.
