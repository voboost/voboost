# Logs

**English** | [Русский](logs.ru.md)

Only `voboost-daemon` writes the shared event log under `/data/voboost/logs`. Inject checks the origin of agent messages and application batches, then forwards them over `/data/voboost/run/owner.sock`. Neither the app nor the agents open the shared files.

## Levels

Exactly three levels are allowed:

- `debug` — checks, decision branches, retries, and skipped actions
- `info` — successful state changes and completed stages
- `error` — an action was not performed, failed, or requires recovery

There is no `warning` level. Turning on debug collection admits debug messages; it does not turn `info` into `debug`.

## Sources

The receiver determines `source` from the connection and its own registration data:

| Source | Transport | How it is determined |
| --- | --- | --- |
| `daemon` | internal writer or private owner protocol | includes Inject diagnostics and messages from the implant without a recognized resident agent |
| `agent` | process-specific pipe | Inject checks the declared ID against the agents resident on that endpoint |
| `app` | framed log batches over `/data/voboost/run/daemon.sock` | peer credentials and package process bind the connection to `ru.voboost` |
| `qnx` | paired Android–QNX channel | the authenticated peer and its source session bind the records to the instrument cluster |

The pipe authenticates a process, not each class in it. An unknown agent ID becomes `declaredSource` on a `daemon` record with component `implant`, not a verified agent identity. The app cannot choose `source`. Inject handles app connections serially, with a two-second frame read deadline and a two-second write timeout. These are not a single end-to-end deadline.

## Record format

Example of a stored event, expanded for readability. Additional endpoint fields depend on the registration:

```json
{
    "schemaVersion": 2,
    "bootId": "11111111-1111-4111-8111-111111111111",
    "writerId": "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
    "sequence": 1042,
    "timestamp": "2026-09-01T08:15:30.123Z",
    "level": "debug",
    "source": {
        "kind": "agent",
        "id": "vehicle-drive-forced-ev"
    },
    "component": "agent",
    "message": "provider read matched",
    "fields": {
        "producerClock": "unix",
        "producerTimestampMs": "1788250530100"
    }
}
```

`sequence` starts at one for each writer and may have gaps. Use `(bootId, writerId, sequence)` to merge tier copies; a restart or recovery creates a new writer. `timestamp` is the UTC time assigned on receipt, not the original event time. An agent ID or QNX session belongs in `source.id`; `app` and `daemon` omit it.

Installer and fallback stderr records use producer-local sequences. QNX batches carry a source session and sequence before the Android daemon assigns its canonical record identity. Their numbers cannot establish an order across processes or writer sessions. Installer CLI diagnostics use JSONL on stderr, leaving stdout for command results and protocols. `VOBOOST_LOG=debug` enables transport detail; the default threshold is `info`.

Owners using change-based diagnostics emit repeated wait observations at `debug` when their diagnostic context changes. Duplicate suppression affects diagnostic output only; checks, retries, and state publication continue. A changed identity, reason, or lifecycle opens a new episode. Independent failures retain separate `error` records.

A stored JSONL line including its newline fits in 16 KiB. The producer record protocol allows up to 64 UTF-8 bytes for the component, 8 KiB for the message and 32 string fields (keys up to 64 bytes, values up to 1024). The message may contain tabs and newlines; field values may not. Escaping and metadata count towards the final limit.

## What the event proves

`runtime` logs `desired-snapshot-queued` after admitting `D` or the atomic `D+A` group. Compare the exact decimal `documentGeneration` and `snapshotSha256` of the original UTF-8 document, not a reserialized object, frame prefix or final newline. `D+A` also carries the request ID. Look for `targetPid`, `targetStarttime` and `endpointEpoch` together only on a matching registration. Do not infer the language from this event or treat it as an acknowledgement.

For a routed `L` message, `desiredDocumentGeneration` describes the request. Check `currentEndpoint.acceptedStatus` separately for a matching `S` and root receipt. A missing receipt is not proof of failure: a functional acknowledgement may lack that evidence. A new endpoint epoch needs its own acknowledgement even if the PID is unchanged.

`startup.preparation` records the first scan interval for the process, PID and kernel start ticks, then the preparation stage and outcome. Up to eight attempts share that observation; a replacement starts over. Only accepted dispatches or rebinds have `dispatchMs` and `dispatchAcceptedMs`. A missing observation need not block dispatch. Never subtract Android elapsed time from owner-relative milliseconds. The optional boot-clock sample brackets owner initialization to 10 ms precision, not process creation.

## Application logs before daemon startup

The app uses a bounded in-memory queue (256 entries by default). A process exit can lose records still in memory. The worker groups records and atomically saves each batch as `batch-<id>.json` under the app data directory, typically `/data/user/0/ru.voboost/logs`. The 128-bit ID uses 32 lowercase hexadecimal digits.

A batch closes when the first condition is met:

- an `error` record is added
- the worker reaches its 250 ms collection window (not a delivery deadline)
- 64 records have accumulated
- the encoded batch reaches 256 KiB; a record that would exceed the limit starts another batch

The worker marks the first batch with `.retry` and syncs the directory before sending. It connects before setting the socket read timeout and checks for a root peer before sending bytes. The length-prefixed write and ACK exchange has a separate three-second deadline. Only an exact ACK removes the file. A timeout, disconnect or malformed ACK leaves the same ID and bytes first, even after restart. The worker retries without waiting for new events.

The owner persists the receipt and publishes the batch before acknowledging it. A replay matching the stored, normalized batch reuses its event identities. Different contents under the same ID fail validation. Invalid local batch data goes to quarantine rather than blocking valid batches.

A well-formed ACK for a different ID moves the batch to `batch-<id>.json.quarantined` in the same private directory. The file leaves the retry queue and delivery proceeds to the next batch. The quarantine keeps the eight newest entries by modification time and removes older entries after validating them. The app records at most one quarantine error per episode until a later batch receives a matching ACK. If validation finds an unsafe quarantine entry, trimming fails and preserves that entry. The batch already moved into quarantine stays out of the retry queue.

Enumeration, reading, renaming and removal use a retained directory descriptor. Only application-owned, single-link, mode-`0600` regular files qualify. A symlink, hard link or replaced inode fails validation without reading or deleting its target.

Pending data is limited to 2 MiB and 1015 batches. The app can discard a new batch or evict whole queued batches, lowest maximum severity first (`debug`, `info`, `error`), oldest first on ties. A marked retry and a pending loss notice are protected. Losing an error batch can add one loss notice if it fits; the notice cannot trigger another.

## Daemon storage

An `error` goes to `error`, then `info`, then `debug`. An `info` goes to the last two; a `debug` goes only to `debug`. Each ordinary writer segment holds up to 8 MiB. A failed write can leave only some copies. Never reuse a sequence to fill a gap.

Deferred cleanup targets 128 MiB per tier. When the QNX batch directory exists, 16 MiB of each tier is reserved for QNX and 112 MiB is shared by ordinary segments and committed app batches. These are cleanup targets, not a hard bound of sixteen files or 384 MiB on the whole directory. Receipts are separate: the app inventory allows 4096 batch directories and 32 MiB of receipt data. At capacity a new ID may fail even though an existing one can be retried.

Cleanup validates the inventory, protects active segments and pending QNX data, and checks identity again before removing old files. A retirement marker prevents a retry from restoring an expired tier. Do not delete receipts to free space.

After an append or synchronization failure, the daemon closes that writer's files. A later record retries recovery with a delay starting at 250 ms and capped at five seconds. Recovery creates a new writer ID and starts its sequence at one; it never appends to the potentially torn old tail. The daemon, application batches and QNX batches can all trigger this recovery. Existing immutable batch receipts retain their original record identities when retried.

Logs are separate from `state/`, `operation.json` and the system operation journal. Do not reconstruct the outcome of an interrupted operation from the last visible event.

## Reading stored events

The owner does not offer live query or follow. The `logs-query`, `logs-follow` and `logs-stop` fixtures exercise a different store; a passing fixture is not a working subscription. The separate `voboost-daemon --logs` mode streams retained records and context (`VBOOSTLOG1`, up to 400 MiB of payload). It attempts independent reads, not an atomic snapshot. The [role check](../src/inject/daemon/src/owner/main.rs) permits `ReadLogSession` for the daemon but not `ReadConfig` or `ReadStartupSession`. Do not rely on this path to supply either configuration. Missing or changing owner identity makes the current session unavailable, not the entire history.

## Export through voboost-installer

For an installed product, **Download logs** is available on Management; an unrecognized installation offers it on its diagnostic screen. The Rust backend owns the native folder picker. In the CLI, specify an absolute path without control characters:

```text
voboost-installer --logs <absolute-directory>
```

The CLI and GUI use the same reader for trusted files at fixed paths. It reads existing product files, including retained segments under `/data/voboost/logs` and available installation progress, directly over ADB. Collection works even when the daemon executable is missing. The reader bounds and validates data on the host, including complete JSONL records and their identities. It requires a rooted shell for private sources and checks file metadata. It leaves unacknowledged batches in the application's private directory.

The collector reads available passive Android diagnostics before requesting `adb root` if needed. It binds the root request and reconnect to the selected device, verifies the resulting shell UID and retries unfinished reads with bounded waits. It keeps observations from different Android boots distinguishable by boot ID. A missing file, an empty file and a failed read have distinct outcomes. For schema 2 the reader merges identical redacted records for the same boot, writer and sequence. Different content under that identity is an error. Legacy top-level schema 1 records use sequence and timestamp instead.

The installer writes one archive on the computer.

```text
voboost-logs-<UTC-date>-<UTC-time>-<32-hex-random-token>.tar.xz
├── manifest.json
├── records.jsonl
└── context.json
```

The UTC timestamp uses `YYYY-MM-DD-HHMMSS`. The manifest keeps `schemaVersion: 1` and `format: "VBOOSTLOG1"`. It records the sizes of the two payload files and binds the collection to the selected device when known. `context.diagnosticBundle.sources` records per-source outcomes, reasons, time, boot ID and volume. The installer includes its current session in the archive. It creates no archive or temporary directory on the vehicle and does not acquire `operation.lock`. The [archive writer](../src/installer/src-tauri/src/log_core.rs) caps the manifest at 64 KiB. It requests POSIX modes 0700 for the private directory and 0600 for files. Creating the tar archive with XZ compression level 9 has a total deadline of 120 seconds. Verify completed data sync before publication, no replacement of foreign files and cleanup on failure. Check Windows permissions separately.

With no completed device reads and no retained records, collection is `failed`; with evidence but outstanding issues it is `partial`. Otherwise it is `complete`. A confirmed missing product file on a clean system is not a read failure. The archive includes the installer session even on `failed`, when the installer also tries to save a separate local log. Both `partial` and `failed` give a nonzero CLI exit code. The GUI reports the result and archive path.

## Instrument cluster events

The Android `voboost-daemon` is the only persistent writer of Voboost events, including records with source `qnx`. QNX buffers events in a bounded RAM queue and forwards them over the paired channel. The daemon acknowledges a batch after persisting it. A retry after a lost acknowledgement uses the same source session and sequence to avoid duplicates. Undelivered events can be lost if the queue fills or the cluster loses power.

Within one QNX daemon process, retries return identical batch bytes until an exact acknowledgement arrives. Drained slots remain reserved in shared RAM until that acknowledgement. After a daemon process restart, those unconfirmed slots become loss markers and contribute to `dropped` in the next source session; the markers and overflow watermark remain in RAM until acknowledged. This count can include a batch already persisted on Android when QNX had not finished processing its acknowledgement. It is explicit accounting of discarded unconfirmed events, not exactly-once delivery across process restarts. A QNX reboot or power loss clears this RAM state. QNX creates no filesystem log.

Android pulls logs independently of the pedestrian warning worker. A new source session starts at batch one; a sequence gap is rejected. The collector reports `delivered` only for a connected session with records matching its boot and source session. A connection without a session is `awaiting-records`; a known connected session with no matching record is `records-unavailable`. Neither means `unsupported`.

`qnx-delivery.json` retains the durable source position, a static `failureCategory` (`configuration`, `transport`, `timeout`, `protocol` or `storage`) while delivery is unavailable, and `lastSuccessAt` when a successful pull has been observed. Categories contain no peer-provided text or credentials. An unchanged failure category does not force a health file rewrite. The debug message is repeated only after the stage or category changes or a new failure episode begins. A successful pull clears the failure category; its time is kept in memory while connected and persisted on a status change or batch publication. After an abrupt Android daemon exit, the persisted time can predate later successful idle polls.

## Privacy

Keep the following out of producer messages and fields:

- private or one-time keys
- authorization tokens
- complete HTTP headers
- contents of user files
- VIN or account identifiers
- arbitrary memory dumps

The app masks known authorization, cookie, password, token and secret forms. The owner’s message and field-value filter looks for `token=`, `password=` and `secret=`. Neither filter guarantees anonymization. The archive may include device identity, Android diagnostics and installer context. It is not uploaded automatically. Inspect it before sharing.

## Removal

Collect diagnostics before uninstalling. Removing the app data and shared log removes the local queue and event history, not an archive already saved on the computer. Collection creates no device-side archive to clean up.

## Implementation sources

- The [app queue](../src/app/src/main/java/ru/voboost/AppLogBatch.kt) stores batches and checks the ID in the acknowledgement
- [Agents](../src/agents/src/main/java/ru/voboost/agents/AgentLog.java) send messages through JNI without opening the log file
- The daemon checks the [event format](../src/inject/contract/runtime_log.rs). Separate modules handle [writes](../src/inject/daemon/src/owner/log.rs) and [on-demand export](../src/inject/daemon/src/owner/logs.rs)
- The [installer](../src/installer/src-tauri/src/diagnostic_collection.rs) collects data over ADB, running [each read](../src/installer/src-tauri/src/diagnostic-read.sh) in a separate shell session. [Archive tests](../src/installer/src-tauri/src/log_core.rs) check the `tar.xz` contents and refusal to overwrite an existing file

## Required checks

In the [app queue contract](../src/app/src/test/java/ru/voboost/AppLogBatch.contract.md), losing an acknowledgement differs from receiving the wrong ID. Retain identical bytes and ID at the head for retry in the first case; check quarantine in the second. Under pressure, verify that new debug entries do not displace the in-flight batch or protected errors. Separately check packaged exports on Windows and Linux: transport failure is not an empty log.

- source spoofing and peer mismatch
- repeated batch ID without duplicates
- mismatched ACK, delivery of the next batch, and quarantine trimming with file validation
- limits of 64 records, 256 KiB, and 250 ms
- application queue overflow and nonrecursive loss record
- segment rotation and malformed filesystem objects
- writer replacement, gaps, duplicate tier copies, conflicting identities and receipt exhaustion
- absence of the `warning` level
- bounded ADB reads, fixed paths and file metadata validation
- passive evidence retained across root failure or interrupted USB reads
- partial and failed CLI outcomes and the shared GUI result
- QNX batch retry, deduplication and loss of pending events
- daemon-unavailable context
- absence of application-private batches from export
- absence of export residue on the vehicle

Host tests do not prove the vehicle Settings UI, real SELinux behavior, or diagnostics on a physical device. Emulator and device gates perform those checks.

## When admission is on hold

With a signed kit under SELinux Enforcing, compare the resident status, diagnostics and packaged management CLI. Without a fault, expect `state=paused`, `injectionAdmission=paused`, `health=paused`, managed recovery and startup control. Active and waiting targets are allowed. Existing work may finish but no new injection should start. A fault must remain visible and outrank the hold. After release, require fresh evidence from the same owner. Neither an archive nor a serializer test proves this transition.

## Next

- [Settings agent](agent-settings.md)
- [Contracts](contracts.md)
- [Application](application.md)
- [Native runtime](native.md)
- [Installer](installer.md)
- [Testing](testing.md)
