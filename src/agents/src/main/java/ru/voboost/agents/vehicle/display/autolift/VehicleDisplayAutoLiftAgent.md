# Automatic display movement

**English** | [Русский](VehicleDisplayAutoLiftAgent.ru.md) | [Agent catalog](../../../../../../../../../../../docs-dev/agents-status.md)

Agent: vehicle-display-auto-lift
Status: stable
Target process: com.qinggan.app.vehiclesetting

## Compatibility

chip = 8155
vehicle = free
android = 9
powertrain = ev | hybrid
market = china | global

The agent needs the stock Drive Preferences row, an eligible Android 9 Free configuration, access to the OEM CAN service and a known setting value.

## Behavior

Enabling the agent exposes the stock Screen Control → automatic rising-lowering row in VehicleSetting → Drv pref. Android 9 uses `SCREEN_AUTO_LIFT_CTRL` for both command and feedback (1 on, 2 off). Missing UI or service prevents the agent from showing the setting.

A retired listener, unknown value or selection matching the current state must not send a write. After sending, schedule readback in three seconds. Keep the selection and block further input while waiting. Restore the prior enabled state on completion. On failure try to show a notification and keep the selection until the page is reopened. Leaving the page or disabling the agent restores the OEM row without changing the setting.

The Android 11 reference uses the same OEM row and its own SCREEN_AUTO_LIFT_SWITCH backend. It is outside this agent's scope.

## Verification

Host checks cover named OEM contract resolution, exact command and readback routing, and rejected values. Check the actual OEM row and CAN acknowledgement in the A9 app separately. A Voyemu fixture must supply a valid initial CTRL value; default zero represents an unavailable state. Actual motion and setting persistence require a vehicle.

## What still needs verification

- **Voboost Settings.** On Free Android 9, reopen the tab and verify the saved checkbox. It allows the stock row to appear; it does not set display position
- **VehicleSetting.** On first entry to Drive Preferences, the row should appear only with all required objects and a known state. After panel recreation, the old listener and unrelated switches must not write
- **Service feedback.** When changing the value in the [active row](VehicleDisplayAutoLiftAgent.java), match one `SCREEN_AUTO_LIFT_CTRL` command to the readback three seconds later. Block further taps while waiting. On mismatch, check for one notification, preservation of the visible choice and restored input. Check for a fresh read on re-entry
- **Vehicle.** After a manual position change and the next start, verify display movement and setting persistence. Compare behavior after disabling the agent with the stock baseline. Simulated service feedback cannot establish these results
