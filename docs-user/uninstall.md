# Complete Removal

**English** | [Русский](uninstall.ru.md)

Removal erases Voboost settings and logs in the vehicle. [Save the logs](logs.md) first if you need them. To stop the agents without removing Voboost, [change the startup mode](usage.md).

## Removing from the vehicle

1. Open the Voboost tab in the vehicle settings
2. Open **Uninstall** and select **Uninstall**.
3. Select **Remove** in the confirmation dialog.

**After confirming, do not interact with the infotainment system.** The tab disappears before cleanup finishes. If the infotainment system reboots, wait for it to finish. There is no completion notification in the vehicle. To verify the result, use the installer on a computer.

## Removing from a computer

Connect your computer, choose **Uninstall** in the installer and confirm. Keep the cable connected until the installer reports success.

**The command starts removal immediately without asking for confirmation.** `-u` is short for `--uninstall`:

```text
voboost-installer -u
```

The installer restores the connection after each required reboot and shows the operation's progress.

## What is restored

- Stock system files and settings saved before [installation](install.md) or the most recent [restore](restore.md)
- The current firmware's SELinux policy
- Permissions and system settings changed by Voboost

If the original content cannot be verified, Voboost does not overwrite the file and reports an error.

## What is removed

- The Voboost app
- `voboost-daemon`, its programs, and its libraries
- Agents and their saved settings
- The Voboost automatic startup rule
- SELinux rules added by Voboost
- Logs, updates, and temporary data
- The `/data/voboost` directory

On a computer, the installer checks that the Voboost app, `/data/voboost` directory, startup rules and localization overlays are gone from Android and that modified stock settings have been restored. If your vehicle also requires QNX verification, use an installer with instrument cluster support. If a required check cannot run, the installer explains why and does not confirm removal.

Files in the launcher's icon cache may remain even after successful removal. If Voboost cannot clear that cache, it logs a warning and continues.

## If removal is interrupted

Reconnect the same vehicle. If it accepted the request, wait for the current operation to finish. Android cleanup alone is not enough if the cluster still needs recovery or verification. Choose **Uninstall** again only after the installer checks the state and offers to continue. If the state is unknown or removal fails, [download the logs](logs.md) and leave the files in place.

[All guides](index.md) · [Installation](install.md) · [Restore](restore.md).
