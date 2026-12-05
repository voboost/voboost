# Using Voboost

**English** | [Русский](usage.ru.md)

The Voboost tab in the vehicle settings controls agents and startup mode. Choose the system language separately in the stock settings. Agent selections and startup mode are saved across reboots.

## Tab sections

- **English localization** — English translation and English-only keyboard
- **Russian localization** — Russian translation, Russian and English keyboard, and the Cyrillic font fix
- **Vehicle** — driving features and vehicle settings
- **Interface** — launcher and phone features
- **Unstable** — features for development and verification
- **Media** — media app and steering-wheel controls
- **System** — activation and engineering menu features
- **Uninstall** — complete Voboost removal

Startup options appear at the top of the tab. Feature sections depend on the installed build. See the [agent catalog](../docs-dev/agents-status.md) for each feature’s compatibility.

## Turning features on and off

A checkbox shows your selection immediately and stays disabled while Voboost saves the change. If saving fails, a notification explains the problem and the checkbox keeps your latest selection so you can retry. Voboost confirms separately whether the selected feature is running.

Turning a section off stops all agents in it while keeping their individual selections. Turn the section back on to run only the agents you had selected.

## Feature examples

### Localization

The Russian localization agent adds Russian with English for untranslated text. The English localization agent translates supported Chinese text that remains in the English interface.

You can turn on both localization agents. Choose the display language separately in the vehicle’s stock settings.

### Cyrillic in the semibold font

`font-cyrillic` fixes Cyrillic text in Chinese-market stock apps that select an unsuitable semibold font. Latin and Chinese text continue to use the stock fonts.

### Russian and English keyboards

`keyboard-ru` replaces the Chinese and English layouts with Russian and English layouts. `keyboard-en` keeps only the English layout.

These agents are mutually exclusive: enabling one disables the other. If both features are off, the vehicle uses the stock keyboard.

### Third-party apps in the launcher

`launcher` shows installed apps that can be opened from the stock launcher on Chinese-market vehicles. The list updates automatically after an app is installed, removed, or updated.

### Forced EV

`vehicle-drive-forced-ev` remembers the user's Forced EV selection and restores it after the vehicle switches to Electric or reboots. The agent does not enable Forced EV on its own: the user must select the mode first.

### Pedestrian warning sound

The pedestrian warning agent remembers a confirmed choice to turn the warning sound off and restores it when the vehicle starts. Turning the sound back on cancels restoration.

## Startup modes

The Voboost mode can be changed at the top of the tab:

- **Normal start** — selected agents run and the Voboost tab is visible
- **Hidden** — selected agents run and the Voboost tab is hidden
- **Do not start** — Voboost and its agents do not start

To restore the tab, select **With the Voboost tab** in the installer.

## Managing an installed release from a computer

When the installer finds Voboost, it opens Management instead of Welcome. From there you can change the startup mode, run Restore, download logs, or start Uninstall. Upgrade appears only when the installer contains a newer compatible release.

If the installer contains the same version, management actions remain available and reinstall is replaced by Restore. If it is older, Restore, logs, mode, and Uninstall remain available, but downgrade is not offered. An active operation always opens Current Operation and resumes before any other screen.

## After a reboot

Voboost remembers the startup mode and your agent selections. In **Normal start**, the tab shows whether selected features are running.

## Next steps

- [how Voboost updates](updates.md)
- [downloading logs](logs.md)
- [restoring Voboost after a stock firmware update](restore.md)
- [removing Voboost completely](uninstall.md)
