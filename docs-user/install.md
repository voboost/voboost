# Installation

**English** | [Русский](install.ru.md)

The first Voboost installation is performed from a computer over USB. The installer checks the connection, signed bundle, and original vehicle state, shows every action, and resumes the same operation after each reboot.

## Requirements

- A Voyah Free or Dreamer with a supported Android 9 or 11 infotainment system
- A computer running macOS, Windows, or Linux
- The Voboost Installer package for your operating system and processor
- A USB data cable
- USB debugging enabled in the vehicle settings
- Microsoft Edge WebView2 Runtime for the Windows graphical interface
- System ADB on Linux

## Preparing the computer

Download the portable Windows x86-64 EXE, the macOS DMG for your processor, or the Linux x86-64 tar.bz2. Choose `voboost-installer-1.0.0-beta1-arm64.dmg` for Apple Silicon and `voboost-installer-1.0.0-beta1-x86_64.dmg` for Intel. If macOS or Windows warns about an unknown publisher, continue only if you downloaded the package from the official Voboost page.

The Windows EXE contains the complete offline product and extracts only the official ADB trio into a private temporary directory. The macOS DMG contains `Voboost Installer.app` and a root `voboost-installer` command-line link. The Linux tar.bz2 contains the `voboost-installer` command-line executable, licenses and notices.

On Linux, check the system ADB installation:

```text
adb version
```

Install the system ADB package using your distribution's package manager. The installer searches absolute paths in `PATH` and standard system directories. The executable's directory must be owned by root and protected against writes by other users.

## Installing from the graphical interface

1. [Enable USB debugging](https://voyahchat.ru/usb) in the vehicle settings
2. Connect the computer and vehicle with a [suitable cable](https://voyahchat.ru/cable)
3. Start `voboost-installer`
4. If the installer detects multiple devices, disconnect the others or start it with `--device SERIAL` to specify the vehicle
5. Select **Start Installation**
6. Review the planned changes and confirm installation
7. Keep the cable connected until the installer reports success

## Installing from the command line

```text
voboost-installer -i
```

Installation does not display a mandatory license screen or ask for license acceptance. License texts and third-party notices remain available in the distribution.

The CLI starts the operation without a separate confirmation of changes.

## Clean installation and update

A clean `--install` removes the previous Voboost installation and its settings. The installer resumes an interrupted installation of the same verified bundle when it can. For a new installation, it starts or resumes removal, verifies Android and the instrument cluster where applicable, and installs the new bundle in the same command. If a required check fails, the installer reports the reason before sending the new bundle to the vehicle. On profiles that require QNX verification, use the desktop installer with native instrument cluster support.

To keep your Voboost settings, choose **Update** when it is available in the installer. From the command line, use `voboost-installer --update`. See [Updates](updates.md).

## What happens to the vehicle

The first `voboost-daemon` startup requires root privileges and dedicated SELinux rules. Before making changes, the installer saves the original state of the current firmware, temporarily switches SELinux to permissive, installs Voboost, adds the minimum rules required by Voboost, and returns SELinux to enforcing.

Installation reboots the infotainment system twice. ADB disconnects during each reboot, but the operation continues in the vehicle and the installer resumes its display after reconnecting.

## Result

Installation is complete when `voboost-installer` reports success, `voboost-daemon` starts after the reboot, and the Voboost tab appears in the vehicle settings. All user-facing agents are off and all feature sections are collapsed by default.

Open the Voboost tab, open a feature section with its header switch, then enable the features you need. If the tab does not appear, restore the USB connection and [download the logs](logs.md).

## If installation is interrupted

Do not start a new installation or delete files manually. Turn on the infotainment system, restore the USB connection, and reopen `voboost-installer`: it will find the unfinished operation and continue it or show a safe recovery method.

## Next steps

- [using Voboost](usage.md)
- [how Voboost updates](updates.md)
- [restoring Voboost after a stock firmware update](restore.md)
- [removing Voboost completely](uninstall.md)
