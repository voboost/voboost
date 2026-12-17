# Direct macOS ADB backend

**English** | [Русский](installer-native-adb.ru.md)

The same macOS executable connects to a vehicle over USB or to a selected emulator over loopback TCP. Both transports share the linked AOSP packet, authentication, transport and shell-v2 code. USB uses IOKit; RSA signing uses Security.framework. The transport launches no `adb` executable and needs no ADB server, OpenSSL or Apple managed entitlement. This does not cover [cluster certificate preparation](installer-cluster-pairing.md). Windows uses its packaged ADB backend. Linux uses a [verified system ADB](installer-adb-resources.md).

For GUI or headless startup, `--device 1234567` selects that USB device; `--device emulator-5588` selects raw ADB at `127.0.0.1:5589`. The emulator suffix must be a canonical even console port, and the backend derives its ADB port as console port plus one. No hostname or separate port option is accepted. The target is fixed for the process lifetime; emulator mode does not scan USB or other ports. Supplying the selector without an operation opens the GUI. Initial discovery, operations and reconnect retain that exact device; if it disappears or is unauthorized, another connected device is not selected. A conflicting operation serial is rejected. GUI selection cannot be combined with `--dry-run`. Without a selector, the normal GUI and CLI discover USB devices. Help and package verification require no device.

[DeviceSerial](../src/installer/src-tauri/src/device_core.rs) accepts an emulator console number from 1024 through 65534, even and written in decimal without leading zeros. Reject duplicate selectors, `--device-serial` and `--adb-server-port`. On macOS a GUI test must agree with its configured emulator before initialization; a raw socket alias is not equivalent. The former diagnostic SDK server and its port offset are not part of this route. The offline `--adb-backend` answer is `direct`.

Voyemu may keep its SDK ADB server for its own control API. The installer does not use or restart that server. Independent test tools such as the launcher frame-time probe may still use external SDK ADB.

The emulator endpoint is a trusted local peer. ADB AUTH proves the host key to the device; it does not authenticate the emulator to the installer. A local process that takes over the raw port can impersonate the emulator and falsify its replies. Explicit target selection and device generations prevent accidental cross-device operations, but do not establish peer identity. This backend does not provide protection against a malicious local peer.

[`src-tauri/build.rs`](../src/installer/src-tauri/build.rs) compiles the source closure listed in [`adb/sources.json`](../src/installer/src-tauri/adb/sources.json) with the Xcode toolchain for arm64 or x86_64, C++20, `-Oz` and deployment target macOS 11.0. It verifies the existing source inventory before compilation, removes intermediate objects and links libc++, CoreFoundation, IOKit and Security. The native build performs no downloads and does not use Android SDK headers.

The AOSP sources retain their copyright and Apache-2.0 notices. `sources.json` records their upstream commits and input identities; [`NOTICES.txt`](../src/installer/src-tauri/adb/NOTICES.txt) contains the retained notice and license. `compat/openssl/rsa.h` declares an opaque compatibility type and contains no OpenSSL implementation. Keep these provenance and legal files with the source.

The Rust caller selects an absolute key directory; the installer uses the host's `.android` directory. Existing RSA-2048 PKCS#1 or unencrypted PKCS#8 keys are reused with a matching ADB public key. A missing private key is generated through Security.framework outside the keychain and written atomically with mode `0600`; a missing `.pub` is reconstructed. Existing private-key bytes are preserved. The backend secures an owned, regular, single-link private key through its verified descriptor and rejects symlinks, hardlinks and foreign owners.

The internal [C ABI](../src/installer/src-tauri/adb/voboost_adb_api.h) exposes asynchronous shell-v2 streams and fixed `root:`, `remount:` and `reboot:` services with bounded queues, deadlines and cancellation. Shell-v2 requires the device feature. Device generations reject operations retained across reconnects. One host creation attempt is allowed per process lifetime; this ABI is not a public compatibility guarantee. The closed C ABI also attaches one emulator console port and reconnects only to that loopback target. Network discovery, remote hosts, pairing and TLS are outside this backend.

A completed control-service stream does not prove that root, remount or reboot succeeded. The caller must inspect the response, reconnect and verify the resulting device state. Host builds and protocol tests do not establish physical USB or vehicle readiness.

## Distinguishing absence from a failed read

Check Android and QNX at separate endpoints. For each, correlate the selected target, connection generation, command result and complete reply. During passive inspection, a confirmed `ENOENT` for the expected object differs from permission denial, disconnect or an incomplete reply. Unavailable observation is not a clean system. The [passive Android read](../src/installer/src-tauri/src/observe_core.rs) matches the exact C-locale `stat` error for this path including newline and exit 1. Neither entry nor link may exist. The parent directory must not be a link and its metadata must match before and after. No sibling metadata is needed. Enumerating state files remains a separate operation.

Repeat on Android 11 with a rebuilt observer. A substitute process cannot test streaming to both systems. Disconnect and reconnect to the original target, timeout, cancellation, error output and physical USB still need packaged installer tests. If the reply is lost after acceptance, reread operation state on that same device.

## Load and disconnects

On the [loopback transport](../src/installer/src-tauri/adb/loopback.cpp), packet assembly and writes have five-second deadlines. This is not an idle timeout between packets on an established connection. The queue before the event loop allows 64 packets and 4 MiB of payload. Local sockets together allow 256 nonempty blocks and 4 MiB. These bounds cover queued payload, not process memory.

Test a torn header, partial payload, bad legacy checksum and STLS request. Cancelling one stream must leave another usable. Control overflow must not appear as successful EOF. Replacing a generation with the same serial must not lose the old device removal event. Repeat shutdown during a blocked write and while waiting for an incomplete packet.
