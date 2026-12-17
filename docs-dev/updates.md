# Product updates

**English** | [Русский](updates.ru.md)

Every published change creates a new Voboost Product SemVer and one complete signed `voboost.json`. There are no independently published app, agent, or native versions.

Distinguish publication from application. The [installer](installer.md) can offer another verified bundle at the same version for a compatible transition. `--update` preserves settings; a clean install is not an update fallback.

## Discovery and download

Before accessing the network the Android [courier](application.md) asks the daemon for the active release and artifact identities. It verifies the signed channel and fetches the signed manifest only for a newer release on the same channel. It looks up each exact filename and downloads missing files and those with a different size or SHA-256. A newer manifest with unchanged files still goes to the daemon. The app does not compute applicability or activation order.

JobScheduler owns periodic checks and resumption. The app proposes an update over `voboost.ota.v1`. The native subsystem authenticates the peer, receives descriptors for the manifest, signature and files through `SCM_RIGHTS`, and reconstructs the complete candidate without trusting app-selected paths or roles.

## Candidate verification

The app writes changed bytes into app-private storage and publishes readiness last. A proposal contains no shell command, applicability result, or arbitrary root path.

The native subsystem independently verifies the release signature, schema, compatibility, exact inventory and every received or reused file. It computes applicability from `agents.json` and root-owned `vehicle.json` before assembling the complete candidate.

For an offline update, the desktop installer reads the installed signed manifest through a fixed read-only ADB operation. It matches the manifest to the installed identity already observed and checks the version, channel, changed artifacts, and activation plan before preparing the device for writes. The device repeats the plan against its installed manifest under the operation lock. A retry of an accepted update observes the existing transaction.

## Activation by changed role

| Changed bytes | Activation |
| --- | --- |
| Product metadata and product-derived recovery authority only | verify the installed closure and publish the new manifest without reboot |
| Agent catalog or module DEX | create a new immutable generation |
| `agent-common.dex` | rebuild the complete generation |
| `voboost-app.apk` | PackageInstaller replacement and transaction resume |
| `voboost-daemon`, `voboost-inject`, native libraries, init or SELinux | system update and post-reboot verification |
| Mixed roles | one product transaction with compatibility-defined order |

`restore.json` and `restore.json.sig` are regenerated for every product version because they authorize recovery of the complete installed product. An unchanged `src/inject` tree does not authorize reusing those files.

## Commit and rollback

Android publishes the new `voboost.json` after activating the changed Android roles and verifying their recovery inventory. On a paired installation, Android then starts the QNX transition and keeps the product operation pending until it accepts the QNX activation receipt. Android rollback reuses the original transaction journal and retained predecessor files. After the QNX transition starts, recovery continues toward the candidate. Rolling both systems back from that point requires a separate signed transition.

Already loaded DEX remains in an OEM process. If an affected required process still uses the old generation, the update becomes `reboot-required` and waits for user confirmation. In that case Voboost does not kill a target process or reboot automatically.

## Release verification

On one immutable candidate, check schema and parsing, APK identity, file selection, PackageInstaller continuation, native activation and rollback. Run emulator, device and vehicle checks separately. Results apply only to the named artifact and environment.

## Checking replacement of a system executable

Verification binds an open file. In a test, replace its pathname after verification: execution and rollback must use the verified object, not a fresh lookup by name. Interrupt between stop and replacement and check that recovery has a single owner. A missing stop acknowledgement, an incompatible legacy protocol or an unknown outcome must prevent continuation.

After reboot, [verify both running programs](../src/inject/daemon/src/product_candidate.rs). Authenticate the owner connection, record PID and start time and require a configuration reply. [Read the daemon](../src/inject/daemon/src/native_binary.rs) from one descriptor: a regular root-owned `0700` file with one link, exactly the declared size and digest, no growth or metadata changes. Match the running injection host to the trusted installed `voboost-inject` by device and inode. Reread the owner identity on the same connection. A changed owner, stale daemon or swapped injection file blocks activation even at the same SemVer. This does not replace verification of the signed installed inventory.

After a multimedia reboot verify the new manifest, settings and rollback outcome separately. Missing data during handoff must not trigger a native network fetch. This restriction concerns update downloads, not all connections to QNX. Observe DNS requests and outgoing connections on the device itself.

## Check an incomplete transition

1. Match descriptors to changed files in manifest order. Verification and copying use 64 KiB chunks, not one buffer for the release. A missing, extra or substituted member is an error. Resuming after `pending` needs the durable `recovery/<transactionId>/product-proposal.json` journal and the same signed candidate. Changing the release under the same ID is not replay. A removal request blocks update admission but the [shared socket](../src/inject/daemon/src/ota_transport.rs) can still receive cluster receipts.
2. On `install-apk` match the transaction, path, certificate, version, size and SHA-256. Do not commit an intermediate release after APK replacement. For init or SELinux changes the restore service uses the same journal. When its result cannot be verified at startup, retry verification with capped backoff instead of activating a new generation.
3. After switching, publish the signature first and the manifest last. Recheck the complete product including its removal inventory. On mixed APK and native failure after native preparation, recovery can [finish installing the candidate](../src/inject/daemon/src/product_candidate.rs). It needs proof that the new APK is live. Publishing the previous manifest with that APK would create a mixed product. Even `ActivationFailed` on this call does not rule out a later `Accepted`. Do not generalize to the separate protected-system rollback branch.
4. Explicit reapplication of the same version requires a fresh stage, the verified active manifest hash and every artifact. Preserve previous stages. For a consumed stage check its receipt and terminal lifecycle. A complete signed upload not yet consumed can remain without a receipt if there is no pending or failed operation. This does not admit incomplete uploads.

## Related pages

- [Application](application.md)
- [Architecture](architecture.md)
- [Storage](storage.md)
- [Security](security.md)
- [Release](release.md)
