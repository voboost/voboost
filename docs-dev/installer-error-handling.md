# Error handling

**English** | [Русский](installer-error-handling.ru.md)

## Packaged release

The installer does not download a release catalog. It checks signature, schema, inventory, sizes and digests of the embedded kit before product transfer. This does not guarantee rejection before ADB contact: for example, normal install in the [Windows and macOS CLI](../src/installer/src-tauri/src/commands/cli_runner.rs) selects the device and inspects its current operation first. Use `--verify-package` for a device-free check. Keep keys, tokens and unnecessary user paths out of error details.

## Device and release selection

Distinguish no device, `unauthorized`, `offline`, and multiple devices. Recheck the canonical serial and selected release before every change. A stale request response cannot replace a newer selection.

## Process execution

Every typed operation defines a time and output bound. Cancellation and timeout terminate the child process tree to the extent guaranteed by the platform and never turn partial stdout into success.

## Reboots and reconnection

For install and restore, match each observed reboot to the current phase. Do not restart the count on resume. Uninstall has no fixed count: after every phase, the device decides whether another reboot is required for cleanup, while the computer verifies monotonic state and waits for reconnection.

Do not wait for `uninstall-complete` from a device after the product root is gone. The external observer produces the result. Distinguish a verified transaction, a system already free of product files and [incomplete removal](uninstall.md), including a missing cluster reply.

On disconnect distinguish refusal before acceptance from a lost reply after acceptance. Match the serial, operation, transaction and status sequence. Do not retry while the outcome is unknown. After Android cleanup check [cluster state](installer-cluster-pairing.md) separately.

## Restarting the installer

Restarting the GUI or CLI reconstructs trusted state from device data. It does not start another operation over an unfinished one or resume a UI phase from application memory alone.

## Optional features

A clipboard, log export, or optional diagnostics failure does not change operation state. Diagnostic data is copied or exported only through an explicit user action.

## Evidence boundary

A host test proves only the observed program branch. Actual ADB, reboots, SELinux Enforcing, device, and vehicle behavior require separate checks.

## When to keep observing

Before mutation the installer locks the selected device on the host. It holds the lock through transfer, reconnects and final verification. A second process targeting the same serial fails without waiting. A different serial does not conflict with this lock. Process death releases the OS lock but does not stop the operation on the vehicle. Read its state first.

Exit 126 or 127 when launching the installer program means execution failed. Do not wait for a nonexistent transaction. On a disconnect after dispatch, only the reply may have been lost. Use `operation.json` on the selected device as the authority. History fills in missed display steps but never authorizes another write. A repeated sequence must match byte for byte. For an advance check the allowed transition and completed reboot count against the [shared table](../src/installer/src-tauri/src/operation_lifecycle.rs), even when intermediate reports were missed.

The operation observer allows 900 seconds for progress. A confirmed advance renews this interval, an identical reply does not. This is not a total installation deadline. Selected-device discovery and post-completion readiness have separate 300-second budgets with pauses of up to two seconds. Require a running daemon, `healthy` or `paused` and no diagnostic error. Install and update also match the package version. Restore uses the installed release. Service readiness does not establish visible vehicle UI.

## What an uninstall reply means

`requested` acknowledges publication, not preparation. Schema 2 checks a nonce and manifest digest alongside the transaction and boot. Schema 1 lacks these fields. Empty legacy output provides no such binding. Malformed nonempty output is not legacy output. If removal finishes before the first poll, match the original boot and policy identity and verify complete absence after a boot change. Disconnect alone does not authorize emergency cleanup.

On Windows and macOS an explicit uninstall can ask a different `running` or `reboot-required` operation to yield through the installed service. A `failed` operation has no live worker to yield. Check recovery authority and writer shutdown separately before emergency cleanup. The [Linux CLI](../src/installer/src-tauri/src/device_core.rs) takes a broader fallback after normal removal errors. Do not assume the GUI safeguards apply there.
