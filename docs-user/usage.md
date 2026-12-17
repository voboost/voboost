# Using Voboost

**English** | [Русский](usage.ru.md)

The Voboost tab in the vehicle settings controls agents and startup mode. Choose the system language separately in the stock settings. Agent selections and startup mode are saved across reboots.

## Tab sections

- **English localization** — English translation and English-only keyboard
- **Russian localization** — Russian translation, Russian and English keyboard, and the Cyrillic font fix
- **Vehicle** — driving features and vehicle settings
- **Interface** — launcher and phone features
- **Cluster** — theme options on compatible instrument clusters
- **Media** — media app and steering-wheel controls
- **System** — activation and engineering menu features
- **Uninstall** — complete Voboost removal

Startup options appear at the top of the tab. The `release` build contains no `unstable` agents, so the Unstable section does not appear. See the [agent catalog](../docs-dev/agents-status.md) for each feature’s compatibility.

## Turning features on and off

Turn on the switch in the section header, then select the feature you want from the list that opens. Turning the section off stops its features but preserves your selections. When you turn it back on, Voboost starts only the compatible features you selected.

A check mark shows your choice immediately. It does not confirm that the setting was saved or that the feature is running. You cannot tap the checkbox again while Voboost waits for a reply. If the request cannot be sent, Voboost explains why and keeps your selection visible.

If confirmation does not arrive within 10 seconds, the setting may still have been saved. Check its state before retrying. Once the save is confirmed, check separately that the feature works.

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

Choose a mode at the top of the tab or on your computer. The labels differ:

| In the vehicle | In the installer | At the next startup |
|---|---|---|
| Normal start | With the Voboost tab | The tab is visible and selected compatible features run |
| Hidden | Without the Voboost tab | The tab is hidden and features run |
| Do not start | Do not start | The tab and agents do not start. This does not remove Voboost or erase your settings |

To bring the tab back, connect your computer, open the installer, select **With the Voboost tab** and choose **Apply mode**.

## Managing an installed release from a computer

If an operation is in progress, the installer shows it first. For an installed copy of Voboost, it shows versions, status and available actions. If it cannot determine the state, check the connection and debugging permission instead of reinstalling.

[Updating or reinstalling](updates.md) keeps your settings. [Restore Voboost](restore.md) after a stock firmware update. [Save any logs](logs.md) you need before [uninstalling](uninstall.md).

[All guides](index.md).
