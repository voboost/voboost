# Logs

**English** | [Русский](logs.ru.md)

Logs help explain why a feature did not start, an update stopped, or `voboost-daemon` failed to launch. The installer saves them as a single archive on your computer.

Voboost uses three levels:

- `debug` — details about checks and decisions
- `info` — successful actions and state changes
- `error` — errors that prevented an action from completing

## Downloading logs through the installer

Connect your computer to the vehicle, open the installer, select **Download logs**, and choose a directory.

In the command line below, replace `ABSOLUTE_DIRECTORY` with the absolute path to an existing directory. Quote paths containing spaces. The directory may contain other files but must not itself be a symbolic link:

```text
voboost-installer --logs ABSOLUTE_DIRECTORY
```

The installer shows the path to `voboost-logs-*.tar.xz` on your computer. It does not create a separate archive in the vehicle.

## Archive contents

- `manifest.json` — archive format and contents
- `records.jsonl` — retained records from the app, the Android daemon, agents and the instrument cluster
- `context.json` — collection results, installer session and available Voboost state

The installer reads retained Voboost files and available Android diagnostics directly over ADB. It can collect diagnostics on a clean or partially installed system, even when the Voboost daemon is missing. The archive includes the current installer session and the outcome for each source. If only some vehicle data can be read, the installer reports a partial result and saves the available data. If no vehicle data can be read, it reports a failure and saves the computer-side installer log. Both outcomes give a nonzero CLI exit code. The installer reports the archive path.

The Android daemon writes the instrument cluster events it receives to the same Voboost log as Android events. The QNX cluster buffers pending events in RAM. A loss of power can erase events that have yet to reach Android.

## Before sharing

The archive belongs to the user and is never sent automatically. It can be opened and reviewed before being shared with a developer.

Automatic filtering masks known secret formats, but messages from Android and stock apps may still contain personal data. Before sharing, check the component versions, vehicle details, agent names and records of your actions.

## After removal

Complete removal erases logs from the vehicle. Archives previously saved on a computer remain until deleted manually.

[All guides](index.md) · [Uninstall](uninstall.md).
