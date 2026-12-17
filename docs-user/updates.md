# Updates

**English** | [Русский](updates.ru.md)

Choose **Update** to keep your settings. A clean installation with `--install` erases them. If you updated the vehicle's stock firmware, first read [how to restore Voboost](restore.md).

## Updating from a computer

1. Connect the vehicle, open the installer for the version you want and wait for the check.
2. Compare the installed version with the installer version. Choose **Update** if available. The installer uses the bundle already on your computer.
3. Wait for confirmation. Check the version, startup mode and [selected features](usage.md).

The equivalent command is:

```text
voboost-installer --update
```

If **Reinstall** is available, it reapplies the bundle without erasing settings. The equivalent command is `voboost-installer --install --force`. Do not omit `--force`: that changes what the command does. If the action is unavailable, check the vehicle's state rather than forcing a retry.

If an update was interrupted, check its status first. On Windows and macOS the installer can resume monitoring an update with the same bundle. On Linux `--install --force` is unavailable while an operation is running or after it fails. Do not substitute a clean installation.

## Automatic updates

For automatic updates the app downloads only changed files. Voboost verifies the entire signed bundle before applying it. If only an agent changes, the unchanged app does not need to be reinstalled.

## Reboot

If replacing running components requires an infotainment reboot, wait for the prompt and confirm. When updating from a computer, keep the cable connected until the installer reports the result.

## Failure and rollback

If the connection drops, reconnect the same vehicle to the same installer. Before retrying, check the operation status and compare the installed version with the one you intended to install.

An error does not always mean a rollback. Voboost may keep or restore the previous verified bundle. If the update covers both the app and system components and Android has already replaced the app (APK), Voboost tries to finish installing the complete new version instead. Do not delete files manually. If the result is unclear, [download the logs](logs.md).

[All guides](index.md) · [Uninstall](uninstall.md).
