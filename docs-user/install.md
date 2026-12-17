# Installation

**English** | [Русский](install.ru.md)

**A clean installation removes the previous copy of Voboost and its settings.** To keep your feature choices and startup mode, [update Voboost](updates.md). After a stock firmware update, [restore Voboost](restore.md). If you already started an installation, [resume it](#if-installation-is-interrupted).

## Requirements

The installer checks compatibility on each Voyah Free or Dreamer running Android 9 or 11. The model and Android version alone do not establish compatibility. If the check fails, [save the logs](logs.md).

**Chinese-market Voyah Free (Qualcomm 8155, Android 9):** if the installer selects the QNX instrument cluster, preparing it requires macOS. Start the clean installation on a Mac. Windows and Linux cannot perform this step.

## Preparing the computer

Choose the package on the official release page. The filenames below are examples for `1.0.0-beta1`. If Windows or macOS warns about an unknown publisher, verify the source before proceeding. The distribution includes licenses and notices. Installation does not require a separate license acceptance step.

### Windows

On Windows 10/11 x86-64, run `voboost-installer-1.0.0-beta1.exe`. The graphical interface requires Microsoft Edge WebView2 Runtime. The installer does not download it. The command line works without WebView2. The EXE includes the ADB tools.

### macOS

Choose `voboost-installer-1.0.0-beta1-arm64.dmg` for Apple Silicon or `voboost-installer-1.0.0-beta1-x86_64.dmg` for Intel. Open the disk image and launch `Voboost Installer.app`. The `voboost-installer` link at the root of the image runs the command-line interface. You do not need to install ADB separately.

### Linux

Linux x86-64 uses the command line. Install ADB with your distribution's package manager. The installer looks for `adb` in absolute directories in `PATH` and standard system directories. The directory containing the executable must belong to root and deny writes by other users. Check ADB and extract the archive:

```sh
adb version
tar -xjf voboost-installer-1.0.0-beta1.tar.bz2
```

## Connect the vehicle

1. [Enable USB debugging](https://voyahchat.ru/usb) in the vehicle.
2. Connect the computer to the vehicle's USB Type-A port with a [data cable](https://voyahchat.ru/cable). If there are two ports, use the one closer to the driver. Authorize debugging on the vehicle display.
3. Disconnect other ADB devices or specify the vehicle's serial number with `--device SERIAL`.

## Installing from the graphical interface

1. Select **Continue** on the welcome screen. Wait for the check and verify the selected vehicle. For a first installation, select **Start Installation**.
2. Keep the vehicle powered on and the cable connected until the installer reports success.

## Installing from the command line

[Connect the vehicle](#connect-the-vehicle) before running the command.

**The command starts installation without asking for confirmation.** `-i` means `--install`. For a new clean installation, the installer removes the previous version and settings, then checks Android and the instrument cluster where applicable. If a required check fails, it will not send the new bundle. QNX checks require an installer with instrument cluster support.

From the extracted Linux archive directory or the root of the macOS disk image, run:

```sh
./voboost-installer -i
```

On Windows, use the actual EXE name. For example, in PowerShell:

```powershell
.\voboost-installer-1.0.0-beta1.exe -i
```

In other guides, `voboost-installer` stands for the path to the program on your computer.

## What happens to the vehicle

The installer saves the original firmware state and sets up permissions for the Voboost background service. This requires root privileges and changes to SELinux rules. ADB disconnects when the infotainment system reboots. Once the vehicle has accepted the request, it continues the same operation. The installer resumes showing progress when the connection returns.

## If installation is interrupted

Reconnect the same vehicle and reopen the same installer. If the request has not reached the vehicle, check the cable and debugging permission. If the installer finds an operation in progress, follow it rather than starting another one. An interrupted installation can resume with the same verified bundle when the vehicle's state allows it.

Android installation can finish while the instrument cluster still needs attention. If the cluster check is incomplete or the installer cannot determine the vehicle's state, [save the logs](logs.md). Do not delete files manually or switch releases.

## Result

Wait for the installer to report success. In normal startup mode the Voboost tab appears in the vehicle settings after reboot. User features start off on a fresh installation. [Open a section and enable the features you need](usage.md). If the tab is missing, check the startup mode and [download the logs](logs.md).

[All guides](index.md) · [Uninstall](uninstall.md).
