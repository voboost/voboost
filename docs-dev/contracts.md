# Contract registry

**English** | [Русский](contracts.ru.md)

Each contract has one owner. Components in the same checkout share schemas and fixtures; consumers validate inputs independently.

| Contract | Owner | Producer | Consumers |
| --- | --- | --- | --- |
| source definition | `voboost` | product release request | product compositor |
| `voboost.json` and signature | `voboost` | product compositor and release signer | installer, app, daemon/system programs |
| `channel.json` and signature | `voboost` | product signer, separate channel hosting | app |
| APK evidence | `voboost` observation of final signed APK | pinned Android tooling | audit; compositor repeats extraction |
| `agents.json` and signature | `src/agents` | agent build and product signer | product compositor, daemon, implant boundary |
| agent selection/generation | `src/inject` | native subsystem | implant and runtime status consumers |
| operation and installed status | `src/inject/contract` | device-owned system programs and daemon | installer, app where required |
| uninstall request | Settings-host and root daemon boundary | `SettingsUninstall` through the runtime executor | daemon/uninstaller |
| packaged artifact source | `src/installer` | platform packager | common installer core |

Distinguish the [release definition](release.md) schema 2, the manifest schema, catalog schema 2 and settings schema 2. Matching numbers or basenames do not make them interchangeable.

## Product manifest

[`voboost.schema.json`](../release/voboost.schema.json) defines the cross-language JSON value contract. [`SCHEMA-CONFORMANCE.md`](../release/SCHEMA-CONFORMANCE.md) separates Draft 2020-12 constraints from semantic raw-byte, duplicate-key, order, hashing, catalog-correlation, and signature checks.

The app artifact row always contains exact APK size/SHA-256, `packageName = "ru.voboost"`, `versionCode` in `1..=2100000000`, and signer `certificateSha256`. Agent DEX identities must exactly match the separately signed catalog.

[`restore.schema.json`](../release/restore.schema.json) defines an acyclic recovery document bound to release identity, exact source-definition digest, and canonical restorable closure digest excluding the restore pair. Its raw signature is verified under a separately configured restore-role key before product manifest authoring.

`verify-manifest` takes an artifact directory without the manifest pair. `verify-product-closure` requires those same regular files plus `voboost.json` and its raw 64-byte Ed25519 signature. Reject symlinks, missing or extra entries, unknown or repeated keys, duplicate names or singleton roles, unsafe paths, invalid sizes or hashes and an inventory without an agent DEX. Order by role rank and filename. Verify the signature and then every artifact. Count the actual manifest rows, not a fixed historical total.

The channel pointer carries only `schemaVersion` (1), `channel`, `releaseIdentity`, `manifestUrl`, `manifestSize` (1 byte to 4 MiB) and `manifestSha256`. The product verifier requires HTTPS, host and absolute path, at most 2,048 bytes, without user information, explicit port or fragment. Sign the exact compact UTF-8 document, including its single final LF, as for the product manifest.

## Agent catalog

`agents.json` uses strict schema 2 with one logical agent ID and target-scoped `platform`, `domain`, and `entryAbi`. Android targets use `android` / `android` / `android-java-v1`, require `entryClass`, and bind each module to its exact DEX bytes. QNX targets use `qnx` / `cluster` / `voboost-agent3-v1`, omit `entryClass`, and reference native ELF bytes. Process, file, size, SHA-256, and boot policy remain target-specific. `clusterRuntime` identifies the native runtime when a QNX target exists; `core` identifies Android `agent-common.dex`. Schema 1 is rejected; there is no migration.

The required QNX inputs include one `voboost-cluster-daemon` multicall ELF, `voboost-cluster-startup.sh`, `libvoboost-cluster-inject.so`, `libvoboost-runtime-cluster.so`, and `libagent-font-cyrillic.so` under their canonical `qnx-*` roles. ELF rows use ABI `qnx-aarch64`; the startup script omits ABI. Match additional ELF files for the [PW indicator](cluster-pw-visual-observer.md) and other modules to the actual catalog. Product compatibility requires `agentCatalogSchema = 2`.

The [daemon’s settings](storage.md) are the only source of user choices. Cluster delivery is a derived signed projection; courier delivery or module loading does not establish `applied`. Signed target observations and the current generation determine runtime status.

The native subsystem computes applicability from the catalog and `vehicle.json`; the app does not produce a selection receipt as authority.

## Operation and runtime transport

The flat [`src/inject/contract`](../src/inject/contract) crate owns canonical operation, install, generation, and APK identity types shared by privileged binaries. Runtime pipe frames bind generation, process start time, endpoint epoch, source agent, bounded payload, and correlated request/ack identity.

## Conformance

The product Rust parser and Draft 2020-12 validator run one shared accepted/rejected corpus. Kotlin app, native contract, and installer parsers must copy the corpus as immutable fixtures or consume an exact release artifact; relative source dependencies are forbidden. A parser difference blocks cutover.

The [wire corpus](../release/wire.rs) has seven typed JSON documents and filename-sorted `SHA256SUMS`. Match every name and byte, including field order and final LF, in both inject and installer mirrors. The complete install uses sequence 36 and the status manifest digest as transaction ID. Unknown inspection omits `installedVersion`. The hidden-mode receipt is distinct from interface and none status. Both examples carry document and lifecycle generations; `killed` is false for interface, true for none. The removal example has ten ordered checks, including `localization-overlays` before `policy`. These are parser fixtures, not live observations.

## Current endpoint status

The daemon owns each injection's optional `currentEndpoint`: PID/starttime, endpoint epoch, registered generation/catalog and desired document revision. Identity integers are canonical decimal strings. Optional `acceptedStatus` contains the revision of an actually accepted S and a root receipt identifying its sequence, daemon PID/starttime and boot. Omission means acknowledgement evidence is unavailable; desired state is not an acknowledgement. Replacing an endpoint, including with the same PID, invalidates its old S. A resident registration can retain its generation during passive cutover while the top-level active generation changes.

Root-attributed L metadata adds the same daemon incarnation and `desiredDocumentGeneration`. Correlation requires current accepted S before and after the fresh observation, independently obtained process/daemon authority, and matching L context. Historical queued logs and agent message text cannot supply a missing acknowledgement. The helper validates correlation; the caller remains responsible for fresh sampling order.

Resident status has a separate 1 MiB read limit. Oversized or truncated input fails closed; endpoint identity is not removed to fit. The beta1 budget covers the reviewed catalog's 52 finite targets with maximum details and receipts, and release checks compare the actual generated catalog. Boot payloads remain bounded at 16 KiB. Host parser and serializer tests establish these boundaries; they do not establish Android or vehicle behavior.

## What to verify with a packaged build

When removing an agent from the plan, match the request and acknowledgement on the real transport. Verify normal exit of the old process, only the latest choices reaching its replacement, and readiness of the remaining agents. A restart must not mask a crash. For Launcher, independently verify page transition after boot, actual JNI observation and cleanup on removal. Parsing a message does not establish a visible result.

## Verify the generation before switching

Distinguish catalog schema 2 from schema 1 of the local `agents-selected.json` receipt. This is unsigned canonical data up to 256 KiB. [Verification](../src/inject/daemon/src/selection.rs) matches the catalog digest, vehicle facts and every agent in order. A known mismatch excludes that agent from selection. With uncertainty alone, keep it selected with exact reasons in chip, vehicle, Android, powertrain and market order. Recheck retained generations against the facts in their receipts, not a later profile refresh.

Verify the complete inventory, including excluded modules, QNX files and declared resources. A module can be stored once across processes of one agent with identical filename case, size, digest, entry class and platform fields. Distinct target files are allowed. Never share a file across agents or duplicate a product row. A separate resource product also contributes its digest to generation identity.

The catalog limit is 1 MiB of exact bytes. Before journaling activation or moving the pointer, the [capacity check](../src/inject/daemon/src/runtime.rs) enables entries in a trial copy of the plan, selects the longest option values and prepares data for every process. Check 60 KiB for each D and A frame and 2 MiB for the bootstrap manifest, including the last allowed byte and the first byte over. The trial copy grants no execution authority.

The [shared format](../src/inject/contract/agent_catalog.rs) is compact schema 2 JSON with fixed ordering, escaped non-ASCII text and final LF. Schema 1 in an old error message does not imply compatibility. Localized text uses `en`, `ru`, then optional `zh`, each 1–512 bytes before escaping. Omission differs from `null`. The [runtime parser](../src/inject/daemon/src/catalog.rs) bounds the input, checks signature length and parses the catalog **before** cryptographic verification. Trust it only after verifying the original bytes including LF against the detached 64-byte Ed25519 signature with the agent catalog key. This does not attest firmware or OEM methods.

Allow 1–64 distinct targets per agent with `boot=false`. Android requires a DEX and entry class. QNX accepts `gauge`, `point` and `light` with `libagent-<id>.so` and no Java class. Require `clusterRuntime` for `libvoboost-runtime-cluster.so` exactly when QNX targets exist. Never dispatch native targets through ART. The catalog limits total file size to 256 MiB, counting shared modules once. The allowed stable ID list has 19 entries. Checking an individual entry does not require every input catalog to contain all 19.

## What a message confirms

- The [choice handler](../src/inject/daemon/src/agent_events/desired.rs) accepts request IDs from 1 through `2^63−1` and checks source authority. The `U` receipt carries the field, saved value, revision and disposition relative to earlier requests. After a lost reply read the value from the owner. Never let a late receipt override a newer choice.
- An ordinary option message has the form `E|<request-id>|<source>|option|<agent>/<key>:<value>`. The Settings panel and an agent editing its own option have distinct permissions. [Routing](../src/inject/daemon/src/agent_events.rs) handles `SaveDesired` before the older generation equality and catalog enum checks. Generic field validation does not exclude arbitrary strings. Independently test rejection of writes from another generation and writes of unknown options. Rejection at apply time does not imply the saved file was unchanged.
- To confirm a snapshot after saving, queue `D` then `A` together for one endpoint, with the same document and the request ID on the acknowledgement. A standalone `D` does not confirm a request. Keep the highest pending ID separately for mutation and restart. Retry limits are 20 failures or 15 seconds. Match the endpoint epoch. A pre-rebind reply cannot confirm a post-rebind snapshot.
- A [restart permit](../src/inject/daemon/src/process_restart.rs) following agent removal is good once within 10 seconds. A duplicate does not extend it. Issuance requires the current revision, generation and old endpoint. Exit accounting checks PID, process name, expiry and single use. That is not independent proof of the exit cause. Rule out PID reuse and a crash between request and reply. No permit is available for `system_server`.

## Endpoint queues

One [drain](../src/inject/daemon/src/agent_log.rs) makes up to eight reads of 8192 bytes. Preserve a partial line. On exceeding 256 KiB discard the rest through LF. Never repair invalid UTF-8 by substitution. The [outbound queue](../src/inject/daemon/src/downlink.rs) allows 256 KiB per descriptor and up to 64 KiB per flush. After `EAGAIN` resume at the saved offset. Overflow or write failure disables that endpoint, not its peers.

When `none` takes effect, already connected processes can retain previously admitted enabled agents. A fresh process or uninstall cleanup cannot inherit that set. Before stopping, `voboost-inject` prepares final documents for existing endpoints. All queues share a 750 ms flush deadline. Check consumption of the last complete frames with simultaneous `POLLIN` and `POLLHUP`. A drained queue is not proof of application.

## Observe the launcher page

The [command](../src/inject/daemon/src/launcher_page.rs) `--observe-launcher-page` of `voboost-inject` requires root and a fresh 64-character lowercase hexadecimal ID. Request and reply pass through private `run/launcher-observe`. Boot, process incarnation, PID file lock and installed executable are checked around the reply. In schema 2 the worker itself reports `producerContext`. This is not an independent check of a remote security context or protection against a root administrator. Missing evidence means unavailable.

The request expires in 7 seconds, with a worker wait of up to 5 seconds. For a single unambiguous endpoint, `P` checks the settled app list on display 0, idle and not computing layout. Match generations and bracket the entire observation between dispatch and receipt. A page holds 12 positions. Preserve the actual first position and offset. Never report a later page or timeout as page one. Observation does not enable disabled features. A matching reply to `C`, not dispatch of that command, confirms cache cleanup. It does not establish page state.

## Related pages

- [Architecture](architecture.md)
- [Security](security.md)
- [Storage](storage.md)
- [Testing](testing.md)
