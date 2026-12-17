# Roadmap

**English** | [Русский](roadmap.ru.md)

These are areas of work, not promised dates or release contents. Some features already appear in the [agent catalog](../docs-dev/agents-status.md). Check the compatibility requirements for your vehicle.

## beta1

The `release` build includes only `stable` agents. Agents marked `unstable` remain in the source tree and do not ship.

The beta1 plan covers computer-based installation, updates, management of the installed product, restoration after a stock firmware update, log downloads, and complete removal.

## Launcher and home screen

- App folders
- Navigation bar position and visibility settings
- Additional home-screen cards
- Navigation app shortcuts
- Media app selection and placement

## Navigation and driver display

- Full-screen navigation on Android 9 and 11
- Media projection to the driver display
- Continued playback when the center display is lowered
- Turn-by-turn navigation guidance
- Projected navigation integration

## Audio, phone, and steering wheel

- Navigation guidance over music
- Separate passenger audio
- Full phone numbers for Bluetooth calls
- Switching media apps from the steering wheel
- Active media session controls

## Vehicle features

- Driving mode visibility settings
- Additional Outing mode settings
- Suspension height control on highways
- Suspension state display
- Vehicle and turn signal state display
- Automatic center display raising
- Rhythmic exterior lighting
- Apollo availability display

## Sign-in and system actions

- Skipping the activation screen
- Face ID state display
- Engineering menu access
- TBox reboot

## Longer-term plans

- Features requiring additional system privileges
- Changes to core Android processes
- Features that do not yet have safe and unambiguous vehicle state controls
- Additional agent capabilities delivered through product releases without reinstalling an unchanged app
- Support for other vehicles and hardware platforms

## When a feature becomes available

Before treating a feature as ready for a particular vehicle, check that its agent meets these requirements:

1. Detect compatibility through available stock app capabilities
2. Turn on and off safely
3. Restore the confirmed selection after a reboot
4. Stop all activity after removal
5. Have clear user documentation
6. Pass all required device checks
7. Confirm the result in a vehicle

## How to help

Developers can use the catalog to find open checks and get started with the [contribution guide](../docs-dev/contributing.md).

When reporting a problem, include the Voboost version, vehicle model, and action performed, and review the [log archive](logs.md) before sharing.

[All guides](index.md) · [Changelog](changelog.md).
