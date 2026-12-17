# Engineering menu without a password

**English** | [Русский](SettingsEngineeringMenuAgent.ru.md) | [Agent catalog](../../../../../../../../../../docs-dev/agents-status.md)

Agent: settings-engineering-menu
Status: stable
Target process: com.qinggan.app.setting

## Compatibility

chip = 8155
vehicle = free
android = 9 | 11
powertrain = ev | hybrid
market = china

## Purpose

The stock Settings application asks for a password after the hidden engineering-menu gesture. The agent preserves the stock gesture but opens the selected built-in menu without showing the password screen.

## How it works

After the stock sequence of five quick taps on a version row, the agent opens the hardware or client engineering menu according to the selected row. Other protected actions continue to use the stock password check.

If the required menu or current screen is unavailable, the agent leaves the stock password screen in place.

## Implementation details

The agent intercepts only `ValidationView.showValidationView()` and handles validation types `1` and `2`. Type `1` invokes the stock hardware engineering destination, type `2` invokes the client destination, and every other value passes through to the stock implementation.

Before installing the hook, the agent validates the exact classes, methods, fields, and modifiers. An incomplete or ambiguous contract is rejected before the interface is changed.

A stopped callback, a callback off the main thread or a failed invocation leaves stock handling in place. Stop disables intervention before attempting cleanup. If removal fails, keep the handle for retry; a failed removal is not proof of a clean stop.

## Default and verification boundary

The stable release profile includes the agent but its checkbox is off by default. Registration comes from metadata rather than a separate `AgentEntry` branch. Tests with simulated callbacks check the decision and cleanup, not the stock screen or native hook.

## What still needs verification

On Android 9 and 11 check cancellation, return and unchanged handling of unrelated actions without changing any vehicle parameters. Verify restoration after disabling and rebooting.
