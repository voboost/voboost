# Restoring After a Stock Firmware Update

**English** | [Русский](restore.ru.md)

Voboost must be restored from a computer after a stock firmware update. New firmware may replace system files, startup rules, and the SELinux policy, so continuing to use the old installation is unsafe.

Restore does not roll back the stock firmware. It accepts the new stock state as the baseline, reinstalls compatible Voboost components, and preserves the user's previous selections where they remain applicable.

## Requirements

- A computer with `voboost-installer`
- A [USB data cable](https://voyahchat.ru/cable)
- [USB debugging](https://voyahchat.ru/usb) enabled
- System ADB on Linux

## How to restore

1. Connect the computer to the vehicle
2. Start `voboost-installer`
3. Select **Restore** under **Restore after a firmware update**
4. Check that you want the current firmware to become the new baseline for removing Voboost
5. Confirm the operation
6. Keep the cable connected until the installer reports success

From the command line, use:

```text
voboost-installer -r
```

`-r` is short for `--restore`.

## What happens

Voboost checks the new firmware and saved data, takes the current firmware state as the new baseline and reinstalls compatible components. If the Voboost app is missing, Restore makes no changes to the vehicle and prompts you to perform a regular installation.

The infotainment system may reboot during recovery. The computer connection temporarily drops during each reboot, and `voboost-installer` resumes the same operation after reconnecting.

## What is preserved

Voboost preserves the startup mode and confirmed agent selections. If an agent is no longer compatible with the new firmware, it will not run; other compatible features continue to work.

## Result

Wait for `voboost-installer` to report success. The `-r` command waits for the `voboost-daemon` service to become ready. This does not confirm that SELinux is in `Enforcing` mode. That requires a separate check on the device.

In **Normal start** mode, check feature status in the Voboost tab. The other modes hide the tab.

The new stock state becomes the baseline for future [complete removal](uninstall.md): removal restores this state, not files from the previous firmware.

## If restore is interrupted

Do not start an installation over an unfinished restore. Turn on the infotainment system, restore the USB connection, and reopen the same `voboost-installer`: it will continue the saved operation or show why it stopped.

[All guides](index.md) · [Startup modes](usage.md) · [Logs](logs.md).
