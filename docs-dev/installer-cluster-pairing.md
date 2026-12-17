# Protected Cluster pairing

**English** | [Русский](installer-cluster-pairing.ru.md)

Pairing is owned by the existing Rust implementation [cluster_pairing.rs](../src/installer/src-tauri/src/cluster_pairing.rs). The obsolete independent host generator has been removed. Production bootstrap calls `cluster_pairing::prepare` and resumes retained protected material through `cluster_pairing::resume`; there is no separate preparation command.

The implementation creates independent per-device Android and QNX signing seeds, a random pair ID and authority epoch, an IPC secret, transport credentials and native configuration. It does not replace product signing authorities. macOS certificate operations use the system `/usr/bin/openssl`; no separately installed OpenSSL or Python runtime is needed.

Output directories have mode `0700` and private files mode `0600`. Existing output is preserved; failed generation removes only its newly created output. Credentials must not enter logs or source control. Preparation alone does not prove delivery, startup persistence or physical operation.

Existing Rust tests cover wire/config consistency, independent keys, certificates and PKCS#12, file protection, transient material removal, preservation of existing output, invalid profiles and cleanup after a real crypto failure. From the repository root after [setup](build.md):

```sh
npm --prefix src/installer run test:rust -- --offline --lib cluster_pairing::tests
```

Keep `TMPDIR` inside the project and reuse the shared installer Cargo target. Crypto tests require macOS and remove their temporary credentials created beneath `src-tauri`.

## When to retire a pairing

Finishing cluster preparation does not authorize deleting keys. After installation the same computer must be able to read the pairing for the same endpoint. Retain it across disconnects. Proving Voboost absent requires [separate checks](uninstall.md) on Android and, where applicable, the cluster.

Before a new removal request without a matching pair, the [preflight](../src/installer/src-tauri/src/commands/device_workflow.rs) allows 30 seconds for an export. The [parser](../src/installer/src-tauri/src/cluster_uninstall.rs) accepts at most 65,536 bytes. Only a valid schema 1 `absent` reply passes this check. `not-requested` does not mean absent. Reject present, malformed, unknown and oversized replies before a new Android request. There is one narrow exception for a proven noncandidate: an older Android-only installation may already have removed its exporter. Require exit 127, empty standard output and the specific missing `/data/voboost/voboost-inject` diagnostic, not just any failed command.

Passing the export check alone does not authorize removal. If the hardware supports Cluster, ordinary removal still requires retained signed evidence. The [clean installation path](install.md) may verify stock Cluster structure instead. That observation cannot settle a previous paired removal. Reconcile an existing transaction first. Android cleanup alone must not authorize a new installation.

Two packaged macOS runs are still needed. On a copied installation with no matching pairing, check that detecting a cluster prevents a new Android removal request. After a fresh install, check pairing retention across launches and retirement only after verified cleanup. An unreachable cluster is not an absent cluster.
