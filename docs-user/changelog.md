# Changelog

**English** | [Русский](changelog.ru.md)

This page lists changes visible to users. Internal refactoring, tests, and renames that do not change behavior are omitted.

## 1.0.0-beta1

> ’Cause it’s beta than nothin’.

Changes in the candidate. Available packages and features depend on the release and vehicle compatibility.

### Added

- An [installer](install.md) for Windows and Linux x86-64 and separate macOS disk images for Apple Silicon and Intel
- First installation from a computer with operation resumption after required reboots
- Normal start, Hidden, and Do not start startup modes
- Voboost tab in the vehicle settings
- Correct Cyrillic text in the stock semibold font on Chinese-market vehicles
- Russian and English layouts instead of Chinese and English layouts
- English-only keyboard mode
- Third-party apps in the stock launcher on Chinese-market vehicles
- Forced EV restoration after switching to Electric or rebooting
- Restoration of a confirmed disabled pedestrian-warning choice after a CAN restart, with a later manual enable canceling restoration
- One log stream for the app, `voboost-daemon`, and agents
- Diagnostic log downloads through `voboost-installer`
- [Updates](updates.md) that preserve settings and reboot only when required
- Restoration after a stock firmware update
- Complete removal with restoration of the saved baseline state and only the required reboots

[All guides](index.md) · [Roadmap](roadmap.md).
